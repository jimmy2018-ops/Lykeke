package com.lykeke.launcher.desktop;

import com.lykeke.launcher.dashboard.IDashboardMediaCast;
import com.lykeke.launcher.dashboard.MediaCastInfo;
import com.lykeke.launcher.dashboard.MediaCoverBudget;
import com.lykeke.launcher.keys.MediaCapabilityFactory;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

/**
 * 仪表多媒体卡的接线点（desktop 层）：把 {@link NowPlaying} 翻成 {@link MediaCastInfo}，
 * 推给 {@link IDashboardMediaCast}。
 *
 * <p><b>为什么是 desktop 层</b>：本类是唯一同时认识 {@code music/NowPlaying} 与
 * {@code dashboard/IDashboardMediaCast} 的地方，与 {@link DashboardCastHost}
 * （唯一同时认识高德与 {@code IDashboardCast}）同一个位置、同一种职责。它不拼 OEM 类名、
 * 不 {@code Class.forName}、不改契约。
 *
 * <p><b>与歌词是两条线</b>：{@code cluster/} 那 9 个类管副屏歌词层序，本类<b>完全不碰</b>。
 * 两者都从 {@link PlayingListener} 取播放态，但一个推仪表多媒体卡、一个推副屏层序，
 * 互不推导、互不阻塞。
 *
 * <p><b>降级是零成本的</b>：{@link IDashboardMediaCast#isSupported()} 为 false 时，
 * {@link #attach()} 直接不注册回调——连通知监听的回调表都不进，
 * 之后每来一首歌都不会白做一次翻译。这就是验收第 1 条要的「厂商接口不在位 → 调用零次」。
 *
 * <p><b>封面的两处关口</b>：本类只做<b>第一道</b>（切歌时把「上一首的封面」丢掉，
 * 让 data 层看见 {@link MediaCastInfo#hasCover()} 为 false），
 * <b>第二道</b>（按字节预算压缩 / 跳过）在 data 层
 * {@code DimMediaCastClient} 里。为什么分两处而不是合成一处：
 * 第一道决定「有没有图」，第二道决定「这张图能不能过 Binder」，
 * 前者在纯 JVM 上可测（本类），后者必须碰 {@code Bitmap}（data 层）。
 *
 * <p><b>不持 Activity</b>：只存接口引用与一个「上一首内容」的快照，不持 Context、不起线程。
 */
final class DashboardMediaCastHost implements PlayingListener.Callback {

    /** 封面字节预算：与 data 层实现回答的 {@code coverByteLimit()} 取同一份规则。 */
    private static final MediaCoverBudget BUDGET = MediaCoverBudget.standard();

    private final IDashboardMediaCast cast;

    /** 上一首的内容（不含进度）；null = 还没推过。用于判「切歌了没」。 */
    private MediaCastInfo lastContent;

    /** 是否已注册回调（幂等标记）。 */
    private boolean attached;

    /**
     * @param cast 多媒体卡客户端；null 时整条链路不存在（等同不支持）
     */
    DashboardMediaCastHost(IDashboardMediaCast cast) {
        this.cast = cast;
    }

    /**
     * 生产装配：建客户端 → 不支持就返回 null。
     *
     * <p>为什么在这里就把「不支持」判掉并返回 null，而不是建一个空壳宿主：
     * 调用方 {@code KeyActionHost} 要保持「null 表示本机没这条能力」这一个约定，
     * 免得每个调用点都写一句 {@code if (host != null && host.isSupported())}。
     *
     * @param context 任意 Context；null 时返回 null
     * @return 装配好的宿主；本机厂商接口不在位时 null
     */
    static DashboardMediaCastHost create(android.content.Context context) {
        if (context == null) {
            return null;
        }
        IDashboardMediaCast client = MediaCapabilityFactory.dashboardMediaCast(context);
        if (client == null || !client.isSupported()) {
            return null;        // 降级：整条链路不存在，连回调都不注册
        }
        DashboardMediaCastHost host = new DashboardMediaCastHost(client);
        host.attach();
        return host;
    }

    /**
     * 装配：客户端不支持就<b>什么都不做</b>（不注册回调、不建处理器）。
     *
     * <p>重复调用无副作用。
     */
    void attach() {
        if (attached) {
            return;
        }
        attached = true;
        if (cast == null || !cast.isSupported()) {
            return;     // 降级：零回调、零翻译、零日志
        }
        PlayingListener.addCallback(this);
        NowPlaying now = PlayingListener.current();
        if (now != null && now.isValid()) {
            onPlaying(now);
        }
    }

    /** 撤销回调；宿主销毁时调，否则静态回调表会一直钉住本实例。 */
    void detach() {
        if (!attached) {
            return;
        }
        attached = false;
        PlayingListener.removeCallback(this);
        lastContent = null;
    }

    @Override
    public void onPlaying(NowPlaying now) {
        if (cast == null || !cast.isSupported()) {
            return;
        }
        try {
            MediaCastInfo info = toCastInfo(now, lastContent);
            lastContent = info;
            cast.push(info);
        } catch (Throwable t) {
            // 投递挂了不能连累通知监听循环：只记类型名，不带歌名
            AppLog.w("DashboardMedia",
                    "多媒体卡翻译失败: " + t.getClass().getSimpleName());
        }
    }

    /**
     * {@link NowPlaying} → {@link MediaCastInfo}（<b>纯函数，单测主入口</b>）。
     *
     * <p><b>封面只在切歌时带</b>：{@code NowPlaying} 本身不带封面（那是
     * {@code music/CoverLoader} 的活），本工程也不把封面塞进 {@code NowPlaying}。
     * 所以这里<b>如实</b>给出 null，由调用方在拿到封面后另行补一次
     * {@link #pushCover(byte[])}。不谎报「有封面」是对的：
     * 仪表宁可空着，也不要拿上一首的图糊上去。
     *
     * @param now      当前播放信息；null 或无效 → 空摘要（清卡）
     * @param previous 上一首的内容；仅用于判断「是不是同一首」
     * @return 要推送的摘要；永不为 null
     */
    static MediaCastInfo toCastInfo(NowPlaying now, MediaCastInfo previous) {
        if (now == null || !now.isValid()) {
            return MediaCastInfo.idle();
        }
        boolean playing = Boolean.TRUE.equals(now.playing);
        int state = playing ? MediaCastInfo.STATE_PLAYING : MediaCastInfo.STATE_PAUSED;
        long position = com.lykeke.launcher.music.NowPlaying.realPositionMs();
        long duration = com.lykeke.launcher.music.NowPlaying.realDurationMs();
        boolean sameTrack = previous != null
                && previous.title.equals(now.title != null ? now.title : "")
                && previous.artist.equals(now.artist != null ? now.artist : "");
        // 切歌：进度从头算，绝不把上一首的位置带过去（带过去就是「新歌从 2:31 开始」）
        if (!sameTrack) {
            position = MediaCastInfo.UNKNOWN;
        }
        return new MediaCastInfo(now.title, now.artist, state, position, duration, null);
    }

    /**
     * 封面补推（封面是异步加载的，通常晚于歌名到达）。
     *
     * <p>超预算就<b>整个丢掉</b>：不推半张图、不改尺寸、不重试。
     * 这个判定用 {@link MediaCoverBudget#allowsBytes}，与 data 层同一条规则——
     * 免得出现「这层说过、那层又拦」的两套口径。
     *
     * @param cover 已压好的封面字节；null / 空 / 超预算都忽略
     */
    void pushCover(byte[] cover) {
        if (cast == null || !cast.isSupported() || cover == null || cover.length == 0) {
            return;
        }
        if (!BUDGET.allowsBytes(cover.length)) {
            return;     // 超预算：跳过封面，宁可空着
        }
        if (lastContent == null || !lastContent.hasContent()) {
            return;     // 没有在播内容时推封面毫无意义
        }
        try {
            MediaCastInfo withCover = new MediaCastInfo(lastContent.title, lastContent.artist,
                    lastContent.state, lastContent.positionMs, lastContent.durationMs, cover);
            cast.push(withCover);
        } catch (Throwable t) {
            AppLog.w("DashboardMedia",
                    "封面上报失败: " + t.getClass().getSimpleName());
        }
    }

    /** 播放停止：清卡（不是留着上一首）。 */
    void stop() {
        lastContent = null;
        if (cast != null && cast.isSupported()) {
            cast.clear();
        }
    }

    /** 单测用：当前记录的内容快照。 */
    MediaCastInfo lastContent() {
        return lastContent;
    }
}
