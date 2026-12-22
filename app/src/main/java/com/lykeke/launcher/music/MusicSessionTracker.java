package com.lykeke.launcher.music;

import android.content.Context;
import android.media.session.PlaybackState;
import android.os.Build;

/**
 * 媒体会话跟踪入口（domain 层）：让歌词进度用上播放器的真实位置。
 *
 * <p>音乐应用的通知里只有歌名与歌手，没有「播到第几秒」。API 21 起系统提供
 * {@code MediaSessionManager.getActiveSessions}，能读到每个在播会话的
 * {@code PlaybackState.getPosition()}——公开 API，不依赖任何私有接口。
 *
 * <p><b>权限</b>：{@code getActiveSessions} 要求调用方是已启用的通知监听器。本应用已有
 * {@link PlayingListener}（继承 {@code NotificationListenerService}），直接复用它拿到的
 * 「通知使用权」，不需要新权限，也不用用户再去设置里点一次。
 *
 * <p><b>低版本</b>：媒体会话 API 从 API 21 才有。CS11 安卓车机（API 19）上 {@link #start}
 * 在版本判定处直接返回，歌词继续走 {@link LyricClock} 的估算，行为与升级前一致。
 * 具体的系统接线在 {@link MediaSessionBridge} 里，那个类只在 API 21+ 才会被加载。
 *
 * <p><b>分工</b>：本类只做「版本门 + 状态判定 + 写入 {@link NowPlaying}」，
 * 不碰 {@code MediaSessionManager}；判定逻辑全是静态纯函数，可在桌面 JVM 上直接单测。
 *
 * 的唯一通路，只服务蓝牙来源态。删掉 {@code CloudPlaySource.BLUETOOTH} 之后全工程
 * 两种来源都由 {@code ExoPlayback} 出声、seek 直接交给它，这条通路不再有生产调用方。
 * 本类因此变成<b>只读</b>：读会话、写 {@link NowPlaying}，不向任何外部播放器下指令。
 */
public final class MusicSessionTracker {

    /** 媒体会话 API 的起始版本；低于它继续按时间估算。 */
    private static final int MIN_SDK = Build.VERSION_CODES.LOLLIPOP;

    /** 上一首的曲目，用来判定切歌（切歌要立刻作废上一首的真实进度）。 */
    private static String lastTitle;
    private static String lastArtist;

    private MusicSessionTracker() {
    }

    /**
     * 开始跟踪系统媒体会话。重复调用无副作用。
     *
     * <p>没有通知使用权时系统会拒绝，此时只记日志并保持估算：进度精不精确不该影响听歌，
     * 也不该弹窗打断启动。
     *
     * @param context 任意 Context；内部只取应用级 Context
     */
    public static void start(Context context) {
        start(context, Build.VERSION.SDK_INT);
    }

    /**
     * 按指定系统版本启动（版本号由调用方给，便于在开发机上验证 API 19 的降级路径）。
     *
     * @param context 任意 Context
     * @param sdkInt  系统版本号
     */
    static void start(Context context, int sdkInt) {
        if (context == null || sdkInt < MIN_SDK || Build.VERSION.SDK_INT < MIN_SDK) {
            return;
        }
        Context app = context.getApplicationContext();
        MediaSessionBridge.start(app == null ? context : app);
    }

    /**
     * 停止跟踪并注销回调。可重复调用；真实进度一并作废。
     *
     * @param context 任意 Context；目前用不到，保留是为了让启停成对
     */
    public static void stop(Context context) {
        if (!supported(Build.VERSION.SDK_INT)
                || Build.VERSION.SDK_INT < MIN_SDK) {
            return;
        }
        MediaSessionBridge.stop();
        resetTrackMemory();
        arbiter.reset();
        slot.reset();
        NowPlaying.clearRealPosition();
        NowPlaying.clearRealDuration();
        NowPlaying.setRealPlaying(false);
    }

    /** 这个系统版本能不能用媒体会话 API。纯函数，单测覆盖 19 / 20 / 21 边界。 */
    static boolean supported(int sdkInt) {
        return sdkInt >= MIN_SDK;
    }

    /**
     *
     * <p><b>为什么界面需要它</b>：「请去系统设置里打开通知使用权」这句话在持有
     * {@code MEDIA_CONTENT_CONTROL} 的车机上是<b>假话</b>——那条路根本不需要它。
     * 让用户去找一个用不上的开关，用户会以为功能坏了。
     *
     * <p>三层降级：API 19（无媒体会话）→ false；本机没起跟踪 → false；
     * 其余转发 {@link MediaSessionBridge#usingPrivilege()}。两条低版本判断都就地
     * 走 {@code Build.VERSION.SDK_INT}，与本类的既有写法一致（本类是平台适配层）。
     *
     * @return true 表示这次读会话来自平台签名，不需要通知使用权
     */
    public static boolean usesPlatformSignature() {
        if (!supported(Build.VERSION.SDK_INT)) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            // supported() 已经过滤了此分支；此处为 lint 提供静态可见的 SDK 守卫
            return false;
        }
        return MediaSessionBridge.usingPrivilege();
    }

    /** 播放态是否算「在放」：只认 STATE_PLAYING，缓冲、跳转、暂停都不算。 */
    static boolean playingState(int stateCode) {
        return stateCode == PlaybackState.STATE_PLAYING;
    }

    /** 播放器不报位置时给的是 -1，统一折成 {@link NowPlaying#NO_POSITION} 表示「不知道」。 */
    static long usablePosition(long positionMs) {
        return positionMs < 0L ? NowPlaying.NO_POSITION : positionMs;
    }

    /**
     * 播放态入口：{@code PlaybackState} → {@link NowPlaying#setRealPosition(long)}。
     *
     * <p>只吃「状态码 + 位置」两个原始值，是为了让这段判定不依赖 Android 类、能在桌面 JVM
     * 上直接覆盖——真实位置和估算值混错一次，歌词就会整首跑偏。
     *
     * @param stateCode  {@code PlaybackState.getState()}
     * @param positionMs {@code PlaybackState.getPosition()}
     */
    static void applyPlaybackState(int stateCode, long positionMs) {
        if (stateCode == PlaybackState.STATE_NONE || stateCode == PlaybackState.STATE_ERROR) {
            // 会话说没就没 / 播放器出错：位置与时长都不再代表任何在播的曲目
            NowPlaying.clearRealPosition();
            NowPlaying.clearRealDuration();
            NowPlaying.setRealPlaying(false);
            return;
        }
        NowPlaying.setRealPlaying(playingState(stateCode));
        long position = usablePosition(positionMs);
        if (position >= 0L) {
            // 播放器报 -1 时保留上一次可信位置，绝不拿假的 0 秒当真实进度
            NowPlaying.setRealPosition(position);
        }
    }

    /**
     *
     * <p>只吃一个原始值，与 {@link #applyPlaybackState} 同一形状：判定（0 / 负数 = 没有）
     * 全在这一层，桥接类不写规则。
     *
     * @param durationMs 时长毫秒；≤0 视为「播放器没报」，清掉旧值
     */
    static void applyDuration(long durationMs) {
        if (durationMs <= 0L) {
            NowPlaying.clearRealDuration();
            return;
        }
        NowPlaying.setRealDuration(durationMs);
    }

    /**
     * 曲目入口：媒体会话的元数据 → {@link PlayingListener} 的当前曲目。
     *
     * <p>与通知路径互补：同一首歌以通知为准（通知字段更全），只有播放态变了才重发；
     * 通知还没到时先顶上。非音乐应用（别的 App 也可能开媒体会话）直接丢弃，连切歌锚点
     * 都不动——否则一个不相干的会话就能把当前曲目的进度作废。
     *
     * @return true 表示这首是已采纳的新曲目（调用方据此作废旧位置）
     */
    static boolean applySessionTrack(String pkg, String title, String artist,
                                     String album, boolean playing) {
        NowPlaying track = new NowPlaying(pkg, title, artist, album,
                Boolean.valueOf(playing), 0L);
        if (!PlayingListener.acceptable(track)) {
            return false;
        }
        boolean newTrack = !sameText(lastTitle, title) || !sameText(lastArtist, artist);
        if (newTrack) {
            lastTitle = title;
            lastArtist = artist;
            // 切歌：上一首的真实位置与时长立刻作废，等新曲目自己的 PlaybackState / 元数据到达
            NowPlaying.clearRealPosition();
            NowPlaying.clearRealDuration();
        }
        PlayingListener.acceptSession(track);
        return newTrack;
    }

    /** 清掉切歌判定锚点；停止跟踪时调用，下次启动从零开始。 */
    static void resetTrackMemory() {
        lastTitle = null;
        lastArtist = null;
    }


    /**
     * 仲裁入口：把「系统里有哪几个会话」交给 {@link SessionArbiter}，返回该由谁占位。
     *
     * <p><b>为什么在这里</b>：本类是 track 侧唯一的判定汇聚点（{@link MediaSessionBridge}
     * 只负责把 Android 对象翻成原始值）。仲裁也是「判定」，所以落在这里，
     * 由 {@link SessionArbiter} 承担纯逻辑、本方法承担「版本门 + 转发」。
     *
     * <p><b>API 19 上做什么</b>：媒体会话 API 从 21 才有，低版本直接返回
     * {@link SessionArbiter#NONE}——保持现状，不做任何切换。
     *
     * @param candidates 候选列表；可为 null
     * @param nowMs      当前单调时钟毫秒
     * @return 该占位的会话 key；没有时 {@link SessionArbiter#NONE}
     */
    static String arbitrate(java.util.List<SessionCandidate> candidates, long nowMs) {
        if (!supported(Build.VERSION.SDK_INT)) {
            return SessionArbiter.NONE;
        }
        return arbiter.arbitrate(candidates, nowMs);
    }

    /** 会话消失：若它正占位则清空，下一次由新候选接管。 */
    static void onSessionGone(String pkg) {
        arbiter.onGone(pkg);
        slot.noteWinner(arbiter.currentKey());
    }

    /**
     * 这个会话此刻能不能改写当前曲目。
     *
     * <p><b>三个条件必须同时成立</b>：
     * <ol>
     *   <li>它不是本工程自己的会话（自己播的不走这条路）；</li>
     *   <li>仲裁器<b>已经有结论</b>——{@link SessionArbiter#currentKey()} 非空；</li>
     *   <li>它就是那个结论。</li>
     * </ol>
     *
     * <p><b>第 2 条为什么必要</b>：仲裁只在会话集合变化时跑。没有那一条回调
     * （API 19 上完全没有，或通知使用权还没授）时仲裁器永远是空的，
     * 这时若还按「必须等于赢家」放行，既有链路会被<b>整个挡死</b>——
     * 那等于用一条 P2 优化把原有的取歌名功能关掉了。<b>没有结论就别筛</b>，
     * 行为与本轮之前完全一致。
     *
     * @param pkg  会话包名
     * @param self 是不是本工程自己的会话
     * @return true 表示可以采纳它的曲目
     */
    static boolean shouldAdopt(String pkg, boolean self) {
        if (self) {
            return false;
        }
        String winner = arbiter.currentKey();
        if (SessionArbiter.NONE.equals(winner)) {
            return true;        // 仲裁还没有结论：不筛，保持既有行为
        }
        return slot.shouldAdopt(pkg, false, winner);
    }

    /** 本轮仲裁选中的会话 key（诊断与单测用）。 */
    static String winner() {
        return arbiter.currentKey();
    }

    /** 仲裁器实例（进程内唯一；{@link MediaSessionBridge} 每次会话变化都喂给它）。 */
    private static final SessionArbiter arbiter = new SessionArbiter();

    /** 采纳记录（判「这次是不是换了占位者」）。 */
    private static final SessionSlot slot = new SessionSlot();

    private static boolean sameText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
