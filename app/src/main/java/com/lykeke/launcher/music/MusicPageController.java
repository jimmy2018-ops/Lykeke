package com.lykeke.launcher.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudPlaySource;
import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.data.RadioServiceClient;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.radio.IRadioLink;
import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioResult;
import com.lykeke.launcher.radio.RadioSession;
import com.lykeke.launcher.radio.RadioSnapshot;
import com.lykeke.launcher.radio.RadioStatus;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 音乐全屏页的播放编排（domain 层）。
 *
 * <p>UI 只注册 {@link Listener} 并调 next/prev/toggle；本类负责<b>按来源分发</b>：
 * 本地文件走曲库，云盘走 WebDAV。不碰播放器内部、不碰 MediaStore、不起第二根线程。
 *
 * {@link CloudPlaySource} 多态，同时把五块各有生命期的职责拆成专类：
 * <ul>
 *   <li>{@link LocalLibrary}——扫盘与曲目快照（后台慢慢跑的那一路）；</li>
 *   <li>{@link CloudMusicSource}——云盘这一路的全部（内含凭据闸门 + 目录状态机）；</li>
 *   <li>{@link CloudCredentialGate}——能不能连云盘（手里握密码明文的那一处）；</li>
 *   <li>{@link CloudTracks}——云盘目录与云端切歌（另一套状态机）；</li>
 *   <li>{@link LyricRequestQueue}——取词调度与过期丢弃。</li>
 * </ul>
 * 拆之前本类一度涨到 888 行，撞 {@code 项目约定.md} §2 的 500 行门槛——
 * 那不是"注释太多"，是四种生命期塞进了一个对象。
 *
 * <p>老车机防护：全程只用一条 IO 线程；所有回调都切回主线程；
 * 页面关闭时必须 {@link #close()} 释放播放器与线程，防止重建堆积。
 */
public class MusicPageController implements MusicSourceHost {

    private static final String TAG = "MusicPageController";

    /** 进度刷新间隔，500ms 足够跟上手势点按，又不至于占满 CPU。 */
    public static final long TICK_INTERVAL_MS = 500L;

    /** 切云盘的结果码：已切过去 / 没配置 / 密码要重输（状态均未变）。 */
    public static final int CLOUD_OK = 100;
    public static final int CLOUD_NOT_CONFIGURED = 101;
    public static final int CLOUD_UNAVAILABLE = 102;

    /**
     * 页面监听，全部在主线程回调。
     *
     * <p>接口体搬到 {@link MusicPageListener}（同一签名、同一个名字可读），
     * 只为让本类守住 500 行门槛——八条回调连同注释占 40 行，与播放编排无关。
     */
    public interface Listener extends MusicPageListener {
    }

    private final Context app;
    private final LocalLibrary library;
    private final LyricFetcher lyricFetcher;
    private final ExoPlayback playback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "lykeke-local-music");
            t.setPriority(Thread.MIN_PRIORITY + 2);
            return t;
        }
    });
    private final ProgressTicker progressTicker;
    private final LyricRequestQueue lyricRequests;
    private final CloudMusicSource cloudSource;
    private final PlaybackProgress progress;
    /**
     *
     * <p>类型是 {@link IRadioLink}，生产实现是 data 层的 {@link RadioServiceClient}——
     * 全工程接触 {@code bindService} / {@code Parcel} 的只有它一个；本类只调它的
     * 「连 / 断 / 会话 / 等级」四句话。接口化是为了让
     */
    private final IRadioLink radio;

    /**
     *
     * <p>替代原先「停歌 → connect() → 紧跟同步查 canControl()」那三步——那段代码在
     * 绑定回调到来之前就下了结论，于是每台车第一次点收音机都失败（P1-1），
     * 而歌已经在判定之前被停掉了（P1-2）。时序与成败判定全部收进
     * {@link RadioSourceSwitch}，本类只提供它的 {@link RadioSourceSwitch.Host} 出口。
     */
    private final RadioSourceSwitch radioSwitch;

    /**
     *
     * <p>五个 public 出口 {@code queue} / {@code setQueueTracks} / {@code moveQueueTrack} /
     * {@code removeQueueTrack} / {@code clearQueue} 都转发给它；队列规则的实现与单测在
     * {@link PlayQueue} / {@link QueueHolder} / {@link QueueStore}。抽出去的理由与
     */
    private final QueueHolder queueHolder;

    private final MusicPageNotifier notifier = new MusicPageNotifier();
    private boolean started;
    private CloudPlaySource source = CloudPlaySource.LOCAL;
    private boolean closed;

    public MusicPageController(Context context) {
        this.app = context.getApplicationContext();
        this.library = new LocalLibrary(app, CapabilityGate.getInstance().sdkInt());
        this.lyricFetcher = new LyricFetcher(app);
        this.playback = new ExoPlayback(app);
        this.lyricRequests = new LyricRequestQueue(io, main, new LyricRequestQueue.Sink() {
            @Override
            public void onLyric(List<LyricLine> lines) {
                notifier.lyric(lines);
            }
        });
        this.progressTicker = new ProgressTicker(main, TICK_INTERVAL_MS,
                new ProgressTicker.Sink() {
                    @Override
                    public void onProgress(int positionMs, int durationMs) {
                        publishProgress();
                    }
                }, null);
        this.cloudSource = new CloudMusicSource(app, playback, cloudSink);
        this.progress = new PlaybackProgress(playback);
        this.radio = new RadioServiceClient(app);
        // **必须在 radioSwitch 之前造**：radioSwitch 构造时就要这个 host。
        this.radioSink = new RadioSinkHost(playback, notifier,
                new RadioSinkHost.Source() {
                    @Override
                    public CloudPlaySource current() {
                        return source;
                    }
                }, new RadioSinkHost.Sink() {
                    @Override
                    public void switchTo(CloudPlaySource next) {
                        source = next;
                    }
                });
        // 原先「本车机有没有收音机」由 data 层自己再查一次 PackageManager，
        // 与能力门的探针是同一件事的两份真相。
        this.radioSwitch = new RadioSourceSwitch(radio, new MainTimer(), radioSink,
                EffectiveGate.get());
        // android.* 的那个类，控制器本身只认 KeyValueStore 抽象。
        this.queueHolder = new QueueHolder(
                new QueueStore(new SharedPrefsKeyValueStore(StorageRepository.getInstance(app))), MusicStores.recent(app));
        wirePlayback();
    }

    /**
     * 挂播放内核的两条回调（播完自动下一首 / 出错报给界面）。
     *
     * <p>从构造函数里拆出来只为守住 50 行门槛：两条回调各带一层 {@code main.post}
     * 的匿名类，二十多行与「装配副手类」不是同一件事。
     */
    private void wirePlayback() {
        playback.setOnCompleted(new ExoPlayback.OnCompleted() {
            @Override
            public void onCompleted() {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        playNext();
                    }
                });
            }
        });
        playback.setOnError(new ExoPlayback.OnError() {
            @Override
            public void onError(final String reason) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        notifier.playFailed(currentAsSong());
                        AppLog.w(TAG, "播放内核报错：" + reason);
                    }
                });
            }
        });
    }

    /**
     * 页面监听，全部在主线程回调。传 null 等价于退出页面。
     *
     * {@link #startIfNeeded()} 的 {@code started} 守卫在进程启动时就被桌面音乐卡置成
     * true，后打开的页面于是永远收不到 {@code onSongs}（实测预热扫到 6 首、界面显示
     * 「还没有歌」）。现在 {@code scanIfNeeded()} 挪到了守卫之前，
     * 每次挂监听都会先问一次曲库。
     *
     * <p>本方法与 {@link #restoreListener} 是同一件事（都是「挂一个监听 + 启动」），
     * 直接委托过去，避免两份一模一样的分支。
     */
    public void setListener(Listener l) {
        restoreListener(l);
    }

    /**
     *
     * <p><b>为什么不能直接 close()</b>：桌面的音乐卡片切源要这个控制器
     * 一直处于启动态（进度节拍在跑、曲库已扫），全屏页关掉只是「这一页走了」，
     * 不是「整个桌面不再需要播放」。本方法只<b>摘回调</b>，{@code started} 标志与
     * 已扫曲库一概不动，因此下次开页 {@link #setListener} 接回来即可。
     *
     * 但那会让人以为内部记着某个宿主监听。实际行为是：{@code listener} 非 null 就挂它，
     * 为 null 就 {@code notifier.attach(null)}（此后零监听）。桌面卡片的进度不走这个
     * notifier，而走系统通知 {@code NowPlaying} 与桌面歌词通道，所以「零监听」不影响卡片。
     *
     * @param listener 要换挂的监听；为 null 表示摘掉回调（等价于 {@code setListener(null)}）
     */
    public void restoreListener(Listener listener) {
        if (closed) {
            return;
        }
        if (listener != null) {
            notifier.attach(listener);
            startIfNeeded();
            scanIfNeeded();
            //
            // 曲库页 / 队列页与音乐页共用同一份控制器，进出时监听者会被换走；
            // 回来时只挂监听不重报当前曲的话，音乐页就停在占位态：
            // 实测进度条已在走（0:06 / 0:40）、AudioFocus 已请求、ExoPlayer 已 Init，
            // 但标题仍是「音乐」、副标题仍是「点一下开始播放」、按钮仍是「播放」。
            notifyTrack(playback.isPlaying());
            return;
        }
        notifier.attach(null);
    }

    /**
     *
     * <p><b>为什么不走 {@link #restoreListener}(null)</b>：曲库页与音乐页共用同一份控制器。
     * 曲库页构造时先把自己挂成监听者，紧接着宿主把音乐页从 overlay 里摘掉——
     * 音乐页 {@code onDetachedFromWindow} 里无条件摘监听，于是把<b>刚挂上的曲库页</b>
     * 摘成了 null。实测后果：MediaStore 查回 2 行、扫出 1 首歌，
     * {@code notifier.songs} 因 listener 为 null 而静默，界面停在「曲库是空的 / 0 首」。
     *
     * <p>摘监听仍不碰 {@code started} 与已扫曲库，与 {@link #restoreListener}(null) 一致。
     *
     * @param who 正在退出的那一页（监听者实例）；不是当前监听者时无副作用
     */
    public void detachListener(Listener who) {
        notifier.detachIf(who);
    }

    /**
     * 首次真正有人听时启动：起进度节拍、扫一次曲库、挂上 U 盘插拔监听（只跑一次）。
     *
     * 启动时就 {@code setListener(...)} 过，{@code started} 于是早在用户打开曲库页之前
     * 就是 true；后到的页面被直接挡掉，永远收不到 {@code onSongs}
     * （实测：启动预热扫到 6 首，曲库页显示 0 首）。
     *
     * <p>修法不在本类：领缓存的入口是 {@link LocalLibrary#scanIfNeeded}，
     * 由 {@code LauncherPages} 在挂曲库页时直接调一次
     * （{@code controller().library()} 的公开入口），本类不再多一个旁路方法。
     */
    private void startIfNeeded() {
        // 原来 scanIfNeeded() 在守卫之后，桌面音乐卡启动时就把 started 置成 true，
        // 后打开的音乐页 / 曲库页于是永远领不到曲库（实测预热扫到 6 首、界面显示 0 首）。
        // scanIfNeeded() 自身幂等（已扫过 / 正在扫直接返回），可以每次挂监听都问一遍。
        scanIfNeeded();
        if (started) {
            return;
        }
        started = true;
        progressTicker.start();
        library.startWatching(io, main, librarySink);
    }


    /** 页面关闭：停定时器、停播放、收线程。可重复调用。 */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        started = false;
        progressTicker.stop();
        playback.setOnCompleted(null);
        playback.setOnError(null);
        playback.release();
        lyricFetcher.close();
        lyricRequests.close();
        cloudSource.close();
        library.release();
        radioSwitch.close();
        radio.release();
        io.shutdown();
        notifier.attach(null);
    }

    public int songCount() {
        return library.size();
    }

    /**
     *
     * <p><b>为什么要有这个出口</b>：空状态文案里写了「插上 U 盘，或把歌拷进车机的 Music
     * 文件夹」，还跟了一句「按下面的『重新扫描曲库』」。那句话必须真能按到——
     * 只靠 {@link LocalLibrary} 的插拔广播重扫，在「歌已经拷进车机内部存储」这条路径上
     * 完全不会触发，用户会对着空列表一直等。
     *
     * <p><b>为什么先清空再由库自己重扫</b>：交给 {@code LocalLibrary#rescan}，
     * 它内部先清空旧曲目再一次扫完（拔掉的 U 盘上的歌不会留在列表里）。
     * 本类只转一手，不自己维护第二份「扫描中」标志。
     */
    public void rescanLocalLibrary() {
        if (closed) {
            return;
        }
        library.rescan(io, main, librarySink);
    }

    /**
     *
     * 的转发，而那个方法只在「蓝牙那颗枚举值」存在时才有区分力。枚举值删掉之后
     * 全工程两种来源都由本工程出声，这个判定恒为 true、区分不了任何东西——
     * 留着它就是一条「看似能用实际恒真」的路径。需要区分来源的地方一律直接比
     * {@link CloudPlaySource}，只有一处：{@link #isCloudSource()}。
     */
    @Override
    public CloudPlaySource source() {
        return source;
    }

    /** 当前是否云盘态。 */
    public boolean isCloudSource() {
        return source == CloudPlaySource.CLOUD;
    }

    /** 云盘当前目录（非云盘态为根目录）。 */
    public String cloudDir() {
        return cloudSource.dir();
    }

    /** 云盘条目快照（只读）。 */
    public List<CloudEntry> cloudEntries() {
        return cloudSource.entries();
    }

    /** 云盘当前条目（非云盘态为 null）。 */
    public CloudEntry currentCloudEntry() {
        return isCloudSource() ? cloudSource.current() : null;
    }

    // ---------------- 来源切换 ----------------

    /**
     *
     * <p><b>为什么不能同步判定</b>：{@code bindService} 是异步的，{@code connect()} 返回
     * {@code if (!radio.canControl())}，那一刻等级必然是 {@code LEVEL_IDLE}，
     * 于是每台车<b>第一次点收音机都失败</b>。现在改由 {@link RadioSourceSwitch} 等回调：
     * 连上（等级 READY）才真正切过去，连不上就把播放器还回去。
     *
     * <p><b>切过去的动作只发生在成功回调里</b>（见 {@link RadioSink}）：收音机是车机自己的
     * 模块出声，不停本工程的播放器就是两路同时在响；但「停」必须等到确定能切之后，
     * 否则失败路径就是「歌被杀、来源没换」。
     *
     * <p><b>返回值只有四种情况</b>：{@link #RADIO_OK}（本来就连着，已经切好）、
     * {@link #RADIO_CONNECTING}（请求已发出，结果稍后到）、
     * {@link #RADIO_UNSUPPORTED}（本机没有这个服务）、{@link #RADIO_UNAVAILABLE}
     * （发不出绑定 / 上一次还没收口）。
     *
     * @return {@link #RADIO_OK} / {@link #RADIO_CONNECTING} / {@link #RADIO_UNSUPPORTED}
     *         / {@link #RADIO_UNAVAILABLE} / {@link #RADIO_BUSY}
     */
    @Override
    public int useRadioSource() {
        return radioSwitch.request();
    }

    /** 收音机连接是否在途（界面显示「正在连接…」，测试断言防重入）。 */
    public boolean radioConnecting() {
        return radioSwitch.connecting();
    }

    /**
     * 收音机连接后的动作出口（{@link RadioSourceSwitch.Host}）。
     *
     * {@code main.post} 的匿名类合计五十多行，与「播放编排」不是同一件事，
     * 而控制器正卡在 500 行门槛上。搬走之后本类只剩「造它」一句，
     * 行为一个字节没变（切失败仍只还原播放器、不动来源）。
     *
     * <p><b>在构造器里造而不是字段初始化</b>：它要 {@code playback}，
     * 而 {@code playback} 也是 final 字段、在构造器里才赋值——
     * 字段初始化先于构造器体，那时 {@code playback} 还是 null。
     */
    private final RadioSourceSwitch.Host radioSink;

    /**
     * 收音机操作出口（界面调）；非收音机态返回 null。
     *
     * <p>返回可空对象而不是把十几个方法摊到本类上：控制器已有八条回调与三档分发，
     * 再摊「切波段 / 上下调频 / 播暂停」会让它越过 500 行门槛，而那些规则属于
     * {@code radio/RadioSession}。界面拿到 null 就当成「现在不是收音机态」。
     *
     * @return 会话；未切到收音机、或没有这台服务时为 null
     */
    public RadioSession radioSession() {
        if (source != CloudPlaySource.RADIO || radio == null) {
            return null;
        }
        return radio.session();
    }

    /** 收音机当前可用性等级（非收音机态返回「不可用」）。 */
    public int radioLevel() {
        return radio == null ? RadioAvailability.LEVEL_UNSUPPORTED : radio.level();
    }

    /** 读一次收音机快照（同步）。未切到收音机时返回不可用快照。 */
    public RadioSnapshot radioSnapshot() {
        RadioSession session = radioSession();
        return session == null ? RadioSnapshot.unavailable() : session.readSnapshot();
    }

    /**
     * 切回本机文件源：先释放播放器，避免两路音频打架。
     *
     * 本工程开始放本地歌了，车机收音机还在响——两路同时在响，而且用户
     * 已经看不到「收音机」这几个字了。这里发的是暂停而不是关闭（码 2），
     * 因为关闭会把收音机整个关掉，下次切回来要重新打开。
     *
     * 那次绑定还挂着回调；不取消的话它一会儿成功、把来源从本地又拽回收音机。
     * {@link RadioSourceSwitch#abort()} 顺手把先前暂停的歌接回去（取消不报失败，
     * 所以不给提示）。
     *
     * {@code playback.release()} 现在已经连焦点一起还（见 {@code ExoPlayback#release}），
     * 所以从收音机切回来之后，收音机态的焦点被释放、本地真正起播时再重新申请——
     * 音乐声道上始终只有一个主人，中间也不会出现「旧主人已放手、新主人还没上手」的空窗
     * （本机档的起播路径 {@code playAt} 一定会走到）。
     */
    @Override
    public void useLocalSource() {
        radioSwitch.abort();
        if (source == CloudPlaySource.LOCAL) {
            return;
        }
        if (source == CloudPlaySource.RADIO) {
            stopRadioQuietly();
        }
        source = CloudPlaySource.LOCAL;
        clearPlaybackState();
        notifier.track(current(), false);
        notifier.sourceChanged(source);
    }

    /** 离开收音机态时停掉它；失败不影响切源。 */
    private void stopRadioQuietly() {
        if (radio == null) {
            return;
        }
        RadioSession session = radio.session();
        if (session != null && session.connected()) {
            session.pause();
        }
        radio.disconnect();
    }

    /**
     *
     * <p><b>切不过去时状态不变</b>：没配地址 / 密码解不开，一律保持当前来源并返回对应
     * 结果码，界面据此提示——绝不切到一个空白的云盘列表里。
     *
     * @return {@link #CLOUD_OK} / {@link #CLOUD_NOT_CONFIGURED} / {@link #CLOUD_UNAVAILABLE}
     */
    @Override
    public int useCloudSource() {
        radioSwitch.abort();
        CloudMusicSource.SwitchResult result = cloudSource.open();
        if (result != CloudMusicSource.SwitchResult.OK) {
            return result == CloudMusicSource.SwitchResult.NOT_CONFIGURED
                    ? CLOUD_NOT_CONFIGURED : CLOUD_UNAVAILABLE;
        }
        source = CloudPlaySource.CLOUD;
        playback.release();
        lyricRequests.clear();
        notifier.track(null, false);
        notifier.sourceChanged(source);
        AppLog.w(TAG, "已切到云盘 根=" + cloudSource.dir());
        return CLOUD_OK;
    }

    /**
     * 云盘态下进入一个目录；非云盘态或目录非法时什么都不做。
     *
     * @param dir 目标目录
     */
    public void openCloudDir(String dir) {
        if (isCloudSource()) {
            cloudSource.openDir(dir);
        }
    }

    /** 云盘态下返回上一级；已在根目录返回 false（界面据此收起页面）。 */
    public boolean cloudUp() {
        return isCloudSource() && cloudSource.up();
    }

    /**
     *
     * <p>策略：<b>缓存优先，未命中先下载再播</b>（{@code docs/云盘音乐接入方案.md} §3.3
     * 的保守侧设计）。下载期间界面显示"缓冲中"，不显示假进度。
     *
     * @param entry 条目
     */
    public void playCloudEntry(CloudEntry entry) {
        if (isCloudSource()) {
            cloudSource.play(entry);
        }
    }

    /** 配置被改动之后重建云盘连接（设置页保存后调用）。 */
    public void reloadCloudConfig() {
        cloudSource.refresh();
        if (isCloudSource()) {
            useCloudSource();
        }
    }

    // ---------------- 播放控制 ----------------

    public LocalSong current() {
        return library.current();
    }

    /**
     * 播放 / 暂停。
     *
     * 直接问它只会得到「没在播 → 试着 resume → 失败」，然后把收音机的暂停当成
     * 「本地没歌」再起一首本地歌。所以先按来源分流，再进各自的逻辑。
     */
    public void toggle() {
        if (isRadioSource()) {
            RadioResult result = radioToggle();
            if (!result.ok) {
                notifier.playFailed(null);
            }
            return;
        }
        if (playback.isPlaying()) {
            playback.pause();
            notifyTrack(false);
            return;
        }
        if (playback.resume()) {
            notifyTrack(true);
            return;
        }
        if (source == CloudPlaySource.CLOUD) {
            cloudSource.playOrFirst();
            return;
        }
        playAt(library.index() < 0 ? 0 : library.index());
    }

    /**
     * 收音机态的播放 / 暂停：发码 17 / 码 18，回来后重读一次状态再通知界面。
     *
     * <p>重读的原因：这两个方法的返回值只表示「指令被受理」，真正的状态在服务内部
     * （观察到的实现里 {@code play()} 会先判一次内部播放标志）。界面要显示的是状态，
     * 不是「受理」。
     */
    private RadioResult radioToggle() {
        RadioSession session = radioSession();
        if (session == null) {
            return RadioResult.failed("收音机未连接");
        }
        RadioResult result = session.togglePlay();
        if (result.ok) {
            notifier.track(null, RadioStatus.isPlaying(radioSnapshot().status));
        }
        return result;
    }

    /** 当前是否收音机态。 */
    public boolean isRadioSource() {
        return source == CloudPlaySource.RADIO;
    }

    /** 上一首：按当前来源分发。 */
    public void playPrevious() {
        step(-1);
    }

    /** 下一首：按当前来源分发。 */
    public void playNext() {
        step(1);
    }

    /**
     * 环形切歌，按来源分发。
     *
     * 「把频率往相邻格挪一步」（码 4）——能用，但每次只走 0.1 MHz，扫过一片空白频段
     * 要按几十下。取证文档 §9.2 确认方向值（FORWARD=0 / BACKWARD=1）之后，
     * 改回码 5 {@code seekAsync}，由底层调谐器自己找到下一个有信号的台。
     *
     * <p><b>方向映射只有一处</b>：{@code +1 → FORWARD}、{@code -1 → BACKWARD} 由
     * {@code RadioProtocol#directionOf} 决定，本方法不自己写 0 / 1。
     *
     * @param direction {@code -1} 上一首 / {@code +1} 下一首
     */
    private void step(int direction) {
        if (source == CloudPlaySource.RADIO) {
            RadioSession session = radioSession();
            if (session == null) {
                return;
            }
            RadioResult result = session.seek(direction);
            if (!result.ok) {
                notifier.playFailed(null);
                return;
            }
            // 搜台后重读一次状态：车机那边已经把频率换了，界面要显示的是新台
            notifier.track(null, RadioStatus.isPlaying(radioSnapshot().status));
            return;
        }
        if (source == CloudPlaySource.CLOUD) {
            cloudSource.step(direction);
            return;
        }
        stepQueue(direction);
    }

    /**
     *
     * <p><b>为什么不再按曲库下标步进</b>：队列页允许上移下移与移除，用户看到的顺序已经
     * 不等于曲库顺序。还照曲库走的话，界面上「当前曲高亮」停在第三行，按下「下一首」
     * 播的却是曲库里的另一首——队列页当场变成一张假的列表。
     *
     * <p><b>队列空了怎么办</b>：冷启动后队列还没建立时，用户按「下一首」不该毫无反应。
     * 那就退回原口径（曲库环形步进）——`{@link #playAt(int)}` 会用曲库顺序重建队列，
     * 下一次起播后两条口径又重合。
     *
     * @param direction {@code -1} 上一首 / {@code +1} 下一首
     */
    private void stepQueue(int direction) {
        if (queueHolder.queue().tracks().isEmpty()) {
            playAt(SongIndex.wrap(library.size(), library.index(), direction));
            return;
        }
        playTarget(queueHolder.step(direction, library.songs()));
    }

    /**
     * 播队列游标指向那一首（队列步进 / 队列页点歌共用）。
     *
     * <p>{@code -1} 表示这一首在曲库里已经找不到（歌被删 / U 盘被拔），此时只报一次
     * 「这首播不了」，队列游标照样停在这一项——把游标退回去会让「下一首」反复回到同一首。
     *
     * @param target 曲库下标
     */
    private void playTarget(int target) {
        if (target < 0) {
            notifyTrack(false);
            notifier.playFailed(null);
            return;
        }
        library.setIndex(target);
        LocalSong song = library.current();
        if (song == null || !playback.play(song.path, song.title)) {
            notifyTrack(false);
            notifier.playFailed(song);
            return;
        }
        notifyTrack(true);
        lyricRequests.submitLocal(lyricFetcher, song);
    }

    /**
     *
     * <p><b>它复用既有播放内核</b>：远端曲目的播放来源是
     * {@link ExoPlayback.Source}（{@code remote(url, headers, label)}），
     *
     * <p><b>为什么不进队列</b>：队列按<b>本机文件路径</b>存身份
     * （{@code QueueStore} / {@code PlayQueue}），
     * 远端曲目没有那个路径。硬塞一个假路径进去，用户按「下一首」就会跳到一个
     * 打不开的文件上——那正是本工程反复禁止的「画出来按了没反应」。
     * 远端曲目的「上一首 / 下一首」暂不支持，规范 §8.14 已登记这一条。
     *
     * <p><b>失败必须回调 {@link Listener#onPlayFailed}</b>，界面据此给一句人话
     * （与本机歌同一条路，不另开一路提示）。
     *
     * @param source 远端播放来源；{@code null} 时什么都不做
     * @param song   这一行对应的界面曲目（报错时界面要显示它的曲名）
     * @return true 表示已交给播放内核
     */
    public boolean playRemote(ExoPlayback.Source source, LocalSong song) {
        if (source == null || closed) {
            notifier.playFailed(song);
            return false;
        }
        // 远端歌与本机歌**不同时出声**：先停掉本机这一路，焦点由播放内核自己申请。
        playback.release();
        if (!playback.play(source)) {
            notifier.playFailed(song);
            return false;
        }
        notifier.track(song, true);
        return true;
    }

    /**
     * 播放本地曲库里的第 index 首（越界自动钳制）。
     *
     * 的含义是「就按现在这个曲库顺序放，从这一首开始」，所以这里的队列按曲库顺序整条重建、
     * 当前下标指向这首。队列页自己拖动出来的顺序只在 {@link #stepQueue} 那条路上生效
     * （它走 {@link #playTarget}，不重建队列）——两条路的语义必须分开，否则用户刚在队列页
     * 排好的顺序，按一次「下一首」就被曲库顺序冲掉了。
     *
     * @param target 目标下标；曲库为空时返回
     */
    public void playAt(int target) {
        if (library.isEmpty()) {
            scanIfNeeded();
        }
        library.setIndex(SongIndex.clamp(target, library.size()));
        LocalSong song = library.current();
        if (song != null) {
            queueHolder.syncTo(library.songs(), song.path);   // 点歌 = 按曲库顺序整条重建队列
        }
        playTarget(library.index());
    }

    /**
     * 跳到指定位置。
     *
     * <p>两种来源都由本工程自己的 {@link ExoPlayback} 出声，所以只有一条路由：
     * {@link MusicSessionTracker#seekTo(long)} 不再有生产调用方（见该类注释）。
     *
     * <p><b>失败必须回调 {@link Listener#onSeekRejected()}</b>，且返回 false。
     *
     * @param positionMs 目标毫秒
     * @return true 表示已交给播放器
     */
    public boolean seekTo(int positionMs) {
        if (closed || positionMs < 0) {
            notifier.seekRejected();
            return false;
        }
        boolean accepted = progress.seekTo(positionMs);
        // 脱敏：只记目标毫秒、来源类型与成败
        AppLog.w(TAG, "seek 目标=" + positionMs + "ms 来源=" + source.token
                + " 结果=" + (accepted ? "已提交" : "拒绝"));
        if (!accepted) {
            notifier.seekRejected();
        }
        return accepted;
    }


    /**
     * 队列本体（冷启动时已从盘上恢复）。返回<b>对象本身</b>而非副本：界面只读
     * {@code tracks()} / {@code groups()} / {@code index()} / {@code current()}。
     */
    public PlayQueue queue() {
        return queueHolder.queue();
    }

    /** 整体换一批曲目并立刻落盘（点歌单 / 点收藏某一首）。越界下标钳到首/末。 */
    public void setQueueTracks(List<String> paths, int startIndex) {
        queueHolder.setTracks(paths, startIndex);
    }

    /**
     *
     * <p><b>只是为了把批带进队列，不改播放路径</b>：本方法落盘之后，
     *
     * <p>{@code groups} 允许 {@code null}（全部归「本地曲库」）；长度与 {@code paths}
     * 不一致时由 {@link PlayQueue#setTracks} 按缺项补齐，不会抛。
     *
     * @param paths      曲目路径
     * @param groups     每一行的批；允许 {@code null}
     * @param startIndex 起始下标
     */
    public void setQueueTracks(List<String> paths, List<QueueGroup> groups, int startIndex) {
        queueHolder.setTracks(paths, groups, startIndex);
    }

    /** 挪一条并落盘。当前曲的身份跟着走；越界或原地不动返回 false 且不写盘。 */
    public boolean moveQueueTrack(int from, int to) {
        return queueHolder.move(from, to);
    }

    /** 移除一条并落盘。移掉当前曲时下标指到原来的下一首；越界返回 false 且不写盘。 */
    public boolean removeQueueTrack(int index) {
        return queueHolder.remove(index);
    }

    /** 清空队列并立刻落盘（下标回到 {@code -1}）。 */
    public void clearQueue() {
        queueHolder.clear();
    }

    /**
     * 播队列里指定的那一首（队列页点确定键）。<b>不改队列顺序</b>，只把当前下标移到这一首；
     * 不用 {@link #playAt(int)}，那个按曲库顺序重建队列，会把队列页排好的顺序冲掉。
     *
     * @param path 曲目路径；{@code null} / 空串 / 队列里没有这一首时什么都不做
     */
    public void playQueuePath(String path) {
        if (path == null || path.trim().isEmpty() || isCloudSource() || isRadioSource()) {
            return;
        }
        playTarget(queueHolder.select(path, library.songs()));
    }

    // ---------------- 内部 ----------------

    private void scanIfNeeded() {
        library.scanIfNeeded(io, main, librarySink);
    }

    /**
     * 曲库出口：初次扫盘与 U 盘插拔重扫共用一份，避免两条路径各写一遍回调。
     *
     * <p>全部在主线程回调（{@code LocalLibrary} 已用 {@code main.post} 切过）。
     */
    private final LocalLibrary.Sink librarySink = new LocalLibrary.Sink() {
        @Override
        public void onSongs(List<LocalSong> songs) {
            notifier.songs(songs);
        }

        @Override
        public void onFinished(int total) {
            if (library.needsPickHint(total)) {
                notifier.track(null, false);
            }
        }
    };

    /** 云盘态的结果出口：翻成 {@link Listener} 回调（全部已在主线程）。 */
    private final CloudMusicSource.Sink cloudSink = new CloudMusicSource.Sink() {
        @Override
        public void onEntries(String dir, List<CloudEntry> entries, boolean loading, String message) {
            if (!closed && isCloudSource()) {
                notifier.cloudEntries(dir, entries, loading, message);
            }
        }

        @Override
        public void onTrack(CloudEntry entry, boolean playing) {
            if (closed || !isCloudSource()) {
                return;
            }
            notifier.track(CloudSongAdapter.toSong(entry), playing);
            if (playing && entry != null) {
                lyricRequests.submitCloud(lyricFetcher, entry);
            }
        }

        @Override
        public void onFailed(CloudEntry entry) {
            if (!closed) {
                notifier.playFailed(CloudSongAdapter.toSong(entry));
            }
        }
    };

    /** 换源清场：放掉播放器、清空歌词（两路音频不许同时在响）。 */
    private void clearPlaybackState() {
        playback.release();
        lyricRequests.clear();
    }

    /**
     * 当前该报给界面的曲目形状：本地态给本地曲目，云盘态给云盘条目。
     *
     * <p>这是全类唯一一处"按来源取曲目"的出口——{@link #notifyTrack}、
     * 出错回调、seek 回调都从这里拿，避免三处各判一次来源。
     */
    private LocalSong currentAsSong() {
        return isCloudSource() ? CloudSongAdapter.toSong(currentCloudEntry()) : current();
    }

    private void notifyTrack(boolean playing) {
        notifier.track(currentAsSong(), playing);
    }

    /** 一次进度回调；没有真实值时 {@link PlaybackProgress} 已退化成 {@code (0, 0)}。 */
    private void publishProgress() {
        if (notifier.listening()) {
            int[] sample = progress.sample();
            notifier.progress(sample[0], sample[1]);
        }
    }

    /**
     * {@link RadioSourceSwitch.Timer} 的主线程 Handler 实现。
     *
     * <p>抽接口只为单测能推进时间：{@code Handler.postDelayed} 在 JVM 上拿到的是空壳
     * （本工程单测跑在 {@code returnDefaultValues} 桩实现上），真跑起来的超时永远不触发。
     * 生产路径就是这里这两句 {@code post} / {@code removeCallbacks}，没有别的含义。
     */
    private final class MainTimer implements RadioSourceSwitch.Timer {
        @Override
        public void postDelayed(Runnable task, long delayMs) {
            main.postDelayed(task, delayMs);
        }

        @Override
        public void cancel(Runnable task) {
            main.removeCallbacks(task);
        }
    }
}
