package com.lykeke.launcher.cloud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DefaultDataSource;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.lykeke.launcher.data.AudioFocusAgent;
import com.lykeke.launcher.domain.AudioFocusMachine;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;

import java.io.File;
import java.util.Map;

/**
 * ExoPlayer 播放内核（数据与平台层）。
 *
 * <p><b>为什么换掉 {@code MediaPlayer}</b>：三条硬理由见
 * {@code docs/ExoPlayer集成调研.md} §1——最硬的一条是 {@code MediaPlayer.setDataSource(String)}
 * 无法附加 HTTP 头，WebDAV 的 Basic 认证根本发不出去。
 *
 * <p><b>为什么放在 {@code cloud} 包</b>：它同时服务「本地文件」与「云盘文件」两种来源。
 * 放进 {@code music} 会让 {@code cloud} 反过来依赖 {@code music}；放进 {@code cloud}
 * 则依赖是单向的（{@code music} 用 {@code cloud} 的播放器，反之不知）。
 *
 * <p><b>对外签名</b>：{@code play} / {@code pause} / {@code resume} / {@code seekTo} /
 * {@code positionMs} / {@code durationMs} / {@code isPlaying} / {@code release}——
 * 上层 {@code MusicPageController} 只认这八句话，换不换内核都不用改调用姿势。
 *
 * 回落路径一行都没接线，而 {@code LocalPlayback} 也就此变成一个零生产调用方的 330 行死类。
 * 现在两件事一起收口：注释改成实现的真相，死类删掉（见 P3-3）。
 * 真需要回落时的正确做法是在 {@link #play} 的 catch 分支里另起一条内核，
 * 并配一条单测钉住「主内核抛异常时回落内核接过同一首歌」，而不是留一个没人调的对象在那儿。
 *
 * <p><b>两条硬约束</b>：
 * <ol>
 *   <li>{@link ExoPlayer} 必须在创建它的那个线程上调用——本类所有公开方法都在主线程
 *       使用（调用方 {@code MusicPageController} 的回调本身就是主线程）；</li>
 *   <li><b>懒创建</b>：构造本对象不建播放器，第一次真的点播时才建。车机冷启动门槛
 *       1500 ms，页面上来就建 ExoPlayer 是白花一份初始化开销。</li>
 * </ol>
 *
 * {@code exo.setAudioAttributes(AudioAttributes.DEFAULT, true)} —— 那个
 * {@code AudioAttributes.DEFAULT} 的 {@code usage} 是 {@code USAGE_UNKNOWN}，
 * 而且 {@code handleAudioFocus=true} 把焦点交给 ExoPlayer 自己处理，
 * 上层既看不见焦点事件、也无法按「可压低 / 短期失焦」分档处置。现在改成：
 * <ul>
 *   <li>播放器属性用 <b>{@code USAGE_MEDIA} + {@code CONTENT_TYPE_MUSIC}</b>（媒体用法）；</li>
 *   <li>{@code handleAudioFocus=false}——焦点由 {@link AudioFocusAgent} 申请与释放，
 *       事件由它翻译后回调到本类的 {@link FocusSink}；</li>
 *   <li>{@code setHandleAudioBecomingNoisy(false)}——{@code AUDIO_BECOMING_NOISY}
 *       改由我们自己注册（需要与焦点状态机联动清掉「续播意图」，ExoPlayer 内部那条
 *       只会 {@code setPlayWhenReady(false)}，管不到我们的状态）。</li>
 * </ul>
 */
public class ExoPlayback {

    private static final String TAG = "ExoPlayback";

    /** 一首歌自然播完的回调（主线程）。 */
    public interface OnCompleted {
        void onCompleted();
    }

    /** 出错回调（主线程）：带上人话原因，界面直接提示。 */
    public interface OnError {
        void onError(String reason);
    }

    /**
     * 一个播放来源。
     *
     * <p>两种形态二选一：{@code localFile} 非 null 走本地文件；否则用
     * 是第三形态（SMB）：{@link DefaultDataSource} 不认 {@code smb:}，为 null 时行为不变。
     */
    public static final class Source {
        public final File localFile;
        public final String remoteUrl;
        /** HTTP 头（含 {@code Authorization}）；本地文件为 null。**不许打日志**。 */
        public final Map<String, String> headers;
        /** 显示名（歌名 / 文件名），只用于脱敏日志。 */
        public final String label;
        public final DataSource.Factory dataSource;

        private Source(File localFile, String remoteUrl, Map<String, String> headers, String label) {
            this(localFile, remoteUrl, headers, label, null);
        }

        private Source(File localFile, String remoteUrl, Map<String, String> headers, String label,
                       DataSource.Factory dataSource) {
            this.localFile = localFile;
            this.remoteUrl = remoteUrl;
            this.headers = headers;
            this.label = label == null ? "-" : label;
            this.dataSource = dataSource;
        }

        /** 本地文件来源。 */
        public static Source local(File file, String label) {
            return new Source(file, null, null, label);
        }

        /**
         * 远端来源。
         *
         * @param url     完整 URL
         * @param headers HTTP 头（含认证）；允许 null
         */
        public static Source remote(String url, Map<String, String> headers, String label) {
            return new Source(null, url, headers, label);
        }

        /**
         * 原地改：字段全是 final，且一份 Source 可能正被界面线程与播放线程同时持有。
         *
         * @param factory 取流工厂；{@code null} 时原样返回 {@code this}
         * @return 带工厂的来源
         */
        public Source withDataSource(DataSource.Factory factory) {
            return factory == null ? this
                    : new Source(localFile, remoteUrl, headers, label, factory);
        }

        /** 是否有效（本地文件存在 / URL 非空）。 */
        public boolean isValid() {
            if (localFile != null) {
                return localFile.isFile();
            }
            return remoteUrl != null && !remoteUrl.isEmpty();
        }
    }

    private final Context appContext;
    private final Handler mainThread = new Handler(Looper.getMainLooper());

    /**
     *
     * <p>构造时就建：它只拿一个 {@link AudioManager} 引用与一个状态机，
     * 不注册接收器、不发系统调用，所以不违背「懒创建」那条约束。
     * 接收器与焦点的真正注册都发生在第一次真的点播时。
     */
    private final AudioFocusAgent focus;

    /** {@code AUDIO_BECOMING_NOISY} 接收器；未注册时为 null。 */
    private BroadcastReceiver noisyReceiver;

    private ExoPlayer player;
    private OnCompleted completed;
    private OnError error;
    /** 播完回调已派发（ExoPlayer 在 STATE_ENDED 上可能重复派发，只认第一次）。 */
    private boolean completedDelivered;
    /** 播完/切源后仍要报告的时长（毫秒）：ExoPlayer 释放后 getDuration 拿不到了。 */
    private long lastKnownDurationMs;

    public ExoPlayback(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.appContext = app != null ? app : context;
        this.focus = new AudioFocusAgent.Builder()
                .context(this.appContext)
                .callback(new FocusSink())
                .modern(Boolean.valueOf(focusUsesModernApi()))
                .build();
    }

    /**
     * 焦点接口走新版还是旧版——答案只问能力门，本类<b>不碰 {@code Build.VERSION}</b>
     * （{@code 项目约定.md} §4：分档判定只许落在能力门与平台层，播放内核属于后者之外）。
     *
     * <p>能力门是单例，构造期读一次即可；它本身只是拿一个已经缓存的 int 比大小，零开销。
     */
    private static boolean focusUsesModernApi() {
        return CapabilityGate.getInstance().can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN);
    }

    /** 注册播完回调。 */
    public void setOnCompleted(OnCompleted listener) {
        this.completed = listener;
    }

    /** 注册出错回调。 */
    public void setOnError(OnError listener) {
        this.error = listener;
    }

    /**
     * 播放一个来源。
     *
     * @param source 来源
     * @return 是否已提交播放；真正的解码失败走 {@link OnError}
     */
    public boolean play(Source source) {
        if (source == null || !source.isValid() || appContext == null) {
            return false;
        }
        release();
        completedDelivered = false;
        lastKnownDurationMs = 0L;
        registerNoisyReceiver();
        // 先申请焦点再起播：播放器一起来就出声，事后再申请会让导航的提示音被吞掉半句。
        // 申请结果不用（见 AudioFocusAgent#request 的注释：焦点不是准入许可）。
        focus.request();
        try {
            ExoPlayer exo = new ExoPlayer.Builder(appContext).build();
            exo.setAudioAttributes(mediaAudioAttributes(), false);
            exo.setHandleAudioBecomingNoisy(false);
            exo.addListener(listener);
            exo.setMediaSource(mediaSourceOf(source));
            exo.prepare();
            exo.setPlayWhenReady(true);
            player = exo;
            return true;
        } catch (Throwable t) {
            // 老车机上 ExoPlayer 起不来（内存不足 / 解码器缺失）时必须回落而不是崩
            AppLog.w(TAG, "播放内核启动失败 " + source.label + " : " + t.getClass().getSimpleName());
            release();
            return false;
        }
    }

    /**
     * 播放器自己的音频属性：媒体用法（{@code USAGE_MEDIA} / {@code CONTENT_TYPE_MUSIC}）。
     *
     * <p><b>为什么不直接用 {@code AudioAttributes.DEFAULT}</b>：它的 {@code usage} 是
     * {@code USAGE_UNKNOWN}，系统无法据此判断"这是音乐"，{@code CAN_DUCK} 那一档
     * 也就不一定发得出来。换成媒体用法之后，导航提示音才会以「可压低」而不是
     * 「短期失焦」的口径通知我们。
     *
     * <p>ExoPlayer 2.19.1 的 {@code C.USAGE_MEDIA} / {@code C.CONTENT_TYPE_MUSIC}
     * 与平台常量同值，且这两个字段在 ExoPlayer 内部是<b>纯 int</b>（不构造
     * {@code android.media.AudioAttributes}），所以 API 19 上同样安全——
     * 兼容性由 ExoPlayer 自己在 {@code AudioAttributesV21} 里按版本兜底。
     *
     * <p><b>注意这里的 {@code AudioAttributes} 是 ExoPlayer 自己那个类
     * （{@code com.google.android.exoplayer2.audio.AudioAttributes}），不是平台的
     * {@code android.media.AudioAttributes}（后者 since=21）。{@code Builder} 内部
     * 只攒 int 字段、不带任何平台高版本类型，所以本方法在 API 19 上完全安全。
     * 结论是「名字撞了，实际不是平台类」，不是越界调用。
     */
    private static AudioAttributes mediaAudioAttributes() {
        return new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();
    }

    /**
     * 播放一个已下载到本地的文件。
     *
     * @param path  绝对路径
     * @param label 显示名（日志里只记它，不记完整路径）
     */
    public boolean play(String path, String label) {
        return path != null && play(Source.local(new File(path), label));
    }

    /** 暂停。未在播放返回 false。 */
    public boolean pause() {
        ExoPlayer exo = player;
        if (exo == null || !exo.isPlaying()) {
            return false;
        }
        try {
            exo.setPlayWhenReady(false);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 继续播放。已暂停时生效。 */
    public boolean resume() {
        // 用户手动续播也要重新申请一次：期间可能被别的应用拿走了焦点。
        // 焦点回调里那条续播走 startPlayback()，不会再申请一遍——在 GAIN 回调里
        // 重复 request 会让系统再发一次 GAIN，自己把自己绕进去。
        focus.request();
        return startPlayback();
    }

    /** 真正把 {@code playWhenReady} 打开；不做焦点申请。 */
    private boolean startPlayback() {
        ExoPlayer exo = player;
        if (exo == null || exo.isPlaying()) {
            return false;
        }
        try {
            if (exo.getPlaybackState() == Player.STATE_ENDED) {
                return false;                // 播完了不该「继续」，让上层去下一首
            }
            exo.setVolume(1f);
            exo.setPlayWhenReady(true);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 是否正在播放。 */
    public boolean isPlaying() {
        ExoPlayer exo = player;
        try {
            return exo != null && exo.isPlaying();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 当前播放位置（毫秒）；未就绪返回 0。 */
    public int positionMs() {
        ExoPlayer exo = player;
        if (exo == null) {
            return 0;
        }
        try {
            long position = exo.getCurrentPosition();
            return position <= 0L ? 0 : (int) Math.min(Integer.MAX_VALUE, position);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * 当前曲目总时长（毫秒）；未知返回 0。
     *
     */
    public int durationMs() {
        ExoPlayer exo = player;
        if (exo != null) {
            try {
                long duration = exo.getDuration();
                if (duration > 0L && duration != C.TIME_UNSET) {
                    lastKnownDurationMs = duration;
                    return (int) Math.min(Integer.MAX_VALUE, duration);
                }
            } catch (RuntimeException ignored) {
                // 落到下面的已知值
            }
        }
        return lastKnownDurationMs <= 0L ? 0 : (int) Math.min(Integer.MAX_VALUE, lastKnownDurationMs);
    }

    /**
     * 跳转。
     *
     * <p>未就绪不跳；失败返回 false 让界面<b>回弹</b>，绝不假装成功。ExoPlayer 的
     * {@code seekTo} 本身是异步的，但它在 IDLE 态会静默排队——所以 IDLE 一律拒绝。
     */
    public boolean seekTo(int ms) {
        ExoPlayer exo = player;
        if (exo == null) {
            return false;
        }
        try {
            if (exo.getPlaybackState() == Player.STATE_IDLE) {
                return false;
            }
            exo.seekTo(Math.max(0, ms));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 释放播放器（页面关闭 / 换源 / 切走）。任何状态都安全、可重复调用。
     *
     * 焦点还挂在我们这边；切到收音机之后，导航说话时我们仍然「占着」音乐声道，
     * 该让路的两方都受影响。现在无论有没有播放器实例，焦点与
     * {@code AUDIO_BECOMING_NOISY} 接收器都会一并收掉——这两个动作都必须走到
     * {@code old == null} 的提前返回之前。
     */
    public void release() {
        focus.abandon();
        unregisterNoisyReceiver();
        ExoPlayer old = player;
        player = null;
        if (old == null) {
            return;
        }
        try {
            old.removeListener(listener);
            old.stop();
            old.release();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "释放播放器异常（已忽略）");
        }
    }

    /** 当前是否持有播放器实例（诊断用）。 */
    public boolean isCreated() {
        return player != null;
    }

    /**
     *
     * <p><b>为什么单独一个入口</b>：收音机的声音由车机自己的模块放出，本工程没有播放器实例
     * 可调——但音乐声道仍然是这条会话在用。{@link #play(Source)} 一进去就会
     * {@code release()} 并把焦点收回再申请，用在收音机态会把状态搅乱；
     * 这里只做「确保焦点在手」这一件事，幂等。
     */
    public void holdFocus() {
        focus.request();
    }


    /**
     * 注册 {@code AUDIO_BECOMING_NOISY}：拔耳机 / 蓝牙断开时系统会发它。
     *
     * <p><b>为什么自己注册、不用 ExoPlayer 的 {@code setHandleAudioBecomingNoisy}</b>：
     * 它内部只会 {@code setPlayWhenReady(false)}，改不到我们的焦点状态机——
     * 「等焦点回来续播」那个位会一直留着，下次拿到焦点就把一段用户已经拔掉耳机的歌续上。
     *
     * <p>重复注册无副作用：已注册就直接返回（同一个实例重复 register 会被系统拒）。
     */
    private void registerNoisyReceiver() {
        if (noisyReceiver != null || appContext == null) {
            return;
        }
        BroadcastReceiver fresh = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(
                        intent.getAction())) {
                    onOutputLost();
                }
            }
        };
        try {
            appContext.registerReceiver(fresh, new IntentFilter(
                    AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyReceiver = fresh;
        } catch (RuntimeException e) {
            // ROM 拒绝注册 / 已超出接收器上限：降级成「不做这件事」，不影响播放本身
            AppLog.w(TAG, "音频输出监听注册失败 " + e.getClass().getSimpleName());
        }
    }

    /** 注销接收器；未注册时无副作用。 */
    private void unregisterNoisyReceiver() {
        BroadcastReceiver old = noisyReceiver;
        noisyReceiver = null;
        if (old == null || appContext == null) {
            return;
        }
        try {
            appContext.unregisterReceiver(old);
        } catch (RuntimeException ignored) {
            // 进程正在退 / 已被系统回收：无需处理
        }
    }

    /**
     * 输出口没了：暂停，并且<b>不留续播意图</b>。
     *
     * <p>与焦点事件分开：这里没有人「要」声音，只是耳机被拔了。用户此时的心理预期是
     * 「声音停住」，不是「等会儿自己再响」。
     */
    private void onOutputLost() {
        focus.notifyOutputLost();
        pause();
    }

    /**
     * 焦点事件的承接者：把状态机的结论翻成播放器动作。
     *
     * <p><b>焦点回调在主线程</b>（{@code AudioFocusAgent} 用主线程 Handler 挂的监听），
     * 而 ExoPlayer 也要求在创建它的线程上调用——两者同线程，不需要再切。
     */
    private final class FocusSink implements AudioFocusAgent.Callback {
        @Override
        public boolean isPlaying() {
            return ExoPlayback.this.isPlaying();
        }

        @Override
        public void pause() {
            ExoPlayback.this.pause();
        }

        /**
         * 短期失焦：暂停，并把「等焦点回来续播」记在播放器自己身上。
         *
         * <p>记在 {@link AudioFocusAgent} 的状态机里就够了，这里只做暂停——
         * 续播由 {@link #resume()} 在 {@code ACTION_RESTORE_AND_RESUME} 时触发。
         */
        @Override
        public void pauseForResume() {
            ExoPlayback.this.pause();
        }

        @Override
        public void duck() {
            ExoPlayer exo = player;
            if (exo == null) {
                return;
            }
            try {
                exo.setVolume(AudioFocusMachine.DUCK_VOLUME);
            } catch (RuntimeException e) {
                AppLog.w(TAG, "压低音量失败（已忽略）");
            }
        }

        @Override
        public void restoreVolume() {
            ExoPlayer exo = player;
            if (exo == null) {
                return;
            }
            try {
                exo.setVolume(1f);
            } catch (RuntimeException e) {
                AppLog.w(TAG, "恢复音量失败（已忽略）");
            }
        }

        @Override
        public void resume() {
            ExoPlayback.this.startPlayback();
        }
    }

    // ---------------- 内部 ----------------

    /**
     * 造 MediaSource。
     *
     * <p>远端走 {@link DefaultHttpDataSource}：2.19.1 里唯一「要自定义头就得自己造」的数据源，
     * Basic 认证头在这里注入；再用 {@link DefaultDataSource} 包一层，让它同时认
     * {@code file:} 与 {@code http(s):}，两条来源共用同一套 extractor。
     */
    private ProgressiveMediaSource mediaSourceOf(Source source) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("Lykeke/1.0")
                .setConnectTimeoutMs(8000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(false);
        if (source.headers != null && !source.headers.isEmpty()) {
            http.setDefaultRequestProperties(source.headers);
        }
        DataSource.Factory upstream = http;
        DefaultDataSource.Factory factory = new DefaultDataSource.Factory(appContext, upstream);
        Uri uri = source.localFile != null
                ? Uri.fromFile(source.localFile)
                : Uri.parse(source.remoteUrl);
        MediaItem item = MediaItem.fromUri(uri);
        DataSource.Factory chosen = source.dataSource != null ? source.dataSource : factory;
        return new ProgressiveMediaSource.Factory(chosen).createMediaSource(item);
    }

    /** 会话监听：播完 / 出错都回到主线程，且都只回调一次。 */
    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_ENDED) {
                deliverCompleted();
            }
        }

        @Override
        public void onPlayerError(PlaybackException playError) {
            AppLog.w(TAG, "播放出错 code=" + playError.errorCode
                    + " 类型=" + playError.getClass().getSimpleName());
            deliverError("这个文件播不了（格式不支持或已损坏）");
        }
    };

    private void deliverCompleted() {
        if (completedDelivered) {
            return;
        }
        completedDelivered = true;
        final OnCompleted sink = completed;
        if (sink == null) {
            return;
        }
        mainThread.post(new Runnable() {
            @Override
            public void run() {
                sink.onCompleted();
            }
        });
    }

    private void deliverError(final String reason) {
        final OnError sink = error;
        if (sink == null) {
            return;
        }
        mainThread.post(new Runnable() {
            @Override
            public void run() {
                sink.onError(reason);
            }
        });
    }
}
