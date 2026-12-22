package com.lykeke.launcher.music;

import android.view.View;

/**
 *
 * <p><b>它解决的是哪一个时刻</b>：挑墨色要采样「这几个字压着的那张面」，
 * 而采样（{@code ui/BackdropLuminance} → {@code ui/WallpaperBlur}）要三样东西
 * <b>同时</b>成立：
 * <ol>
 *   <li>视图<b>有宽高</b>（要取自己压着的那块壁纸的矩形）；</li>
 *   <li>视图<b>在窗口上</b>（要有 window token）；</li>
 *   <li><b>壁纸模糊位图已就绪</b>——它由 {@code wallpaper/WallpaperView} 在
 *       <b>异步解码</b>完成时（{@code WallpaperBlur.prepare}）才产生。</li>
 * </ol>
 * 构造期与 {@code onAttachedToWindow()} 那一次，三条<b>一条都不成立</b>
 * → 面亮度恒为 {@link Double#NaN} → 墨色只能按档兜底：
 * <b>日档取黑、夜档取白</b>。而日档的壁纸常常是<b>夜景</b>，
 * 于是「黑字压深色壁纸玻璃」——实测日档竖轨与空态块只有 1.94~2.78:1。
 *
 * <p><b>为什么只等一次布局不够</b>：布局回来的那一刻，壁纸位图<b>常常还没解码完</b>
 * （解码在一条「wallpaper-decode」子线程上跑）。所以「等布局」只能解决前两条，
 * 第三条要另外等——本类用一个<b>定时重试</b>把三条一起等齐。
 *
 * <p><b>为什么不订阅「壁纸位图就绪」那个回调</b>：那个回调由
 * {@code desktop/WallpaperBackdropView} 持有，而音乐页在 {@code music} 包里，
 * 两边互不认识；为此在 {@code ui} 包里新开一条广播等于<b>为一次补刷引入一条新链路</b>。
 * 本类的做法是「问一个已有的事实」——{@code WallpaperBlur.current()} 是不是 null，
 * 那是采样链自己认的那一份真值，不新增第二份状态。
 *
 * <p><b>重试很便宜</b>：每一次只问两件事（模糊位图在不在、视图有没有尺寸），
 * 真正重刷（整页上色）<b>只做一次</b>——条件齐了就把重试停掉。
 * 老车机上那 250ms 一次的判据不读像素，不构成负担。
 *
 * <p><b>切档不靠它</b>：日夜切档由 {@code IThemeApplier.Listener} 那条链
 * （{@code MusicPageView#onThemeChanged}）自己刷，档位一变就有新的实测面。
 *
 * <p><b>分层</b>：只 import {@code android.view.View} 与 {@code ui} 包里的既有类，
 * 不碰 {@code domain} / {@code data} / {@code net}。
 */
final class MusicAdaptiveInkRefresher {

    /** 重试间隔（毫秒）。 */
    private static final long RETRY_DELAY_MS = 250L;

    /**
     * 最多重试多少次（250ms × 24 ≈ 6 秒）。
     *
     * <p><b>为什么有上限</b>：视频 / 动态壁纸<b>永远</b>没有静态模糊位图，
     * 那种机器上采样注定采不到——此时按档兜底就是既有的正确行为，
     * 不该一直重试下去。
     */
    private static final int MAX_ATTEMPTS = 24;

    /** 宿主视图（音乐页根）。 */
    private final View host;
    /** 条件齐了之后要做的那一次刷新（重刷整页按档上色）。 */
    private final Runnable refresh;
    /** 已经发起过（避免重复挂定时任务）。 */
    private boolean started;
    /** 这一轮已经刷过（刷完就停）。 */
    private boolean finished;
    /** 已重试的次数。 */
    private int attempts;

    /**
     * @param host    宿主视图（音乐页根）
     * @param refresh 条件齐了之后刷一次
     */
    MusicAdaptiveInkRefresher(View host, Runnable refresh) {
        this.host = host;
        this.refresh = refresh;
    }

    /**
     * 开始等「视图有尺寸 + 壁纸模糊位图就绪」。
     *
     * <p>可重复调（页面被摘下又加回时）：上一轮的等待会被重置。
     */
    void start() {
        if (host == null || refresh == null) {
            return;
        }
        started = true;
        finished = false;
        attempts = 0;
        host.postDelayed(retry, RETRY_DELAY_MS);
    }

    /**
     * 停掉等待（页面被摘下窗口时调）。
     *
     * <p><b>为什么要有这一口</b>：页面被摘下时视图没有 window token 了，
     * 采样条件永远不齐——但重试<b>仍在跑</b>（{@code postDelayed} 排在主线程队列里，
     * 与视图在不在窗口上无关）。让它白跑完 6 秒就是白占着主线程。
     */
    void stop() {
        started = false;
        finished = true;
        host.removeCallbacks(retry);
    }

    /**
     * 条件还没齐：再等一次。
     *
     * <p><b>为什么第一次要延 250ms</b>：布局与壁纸解码都已经过去了，
     * 正常情况下这时条件已经齐了；延这一点只是给「壁纸位图刚解码完」留个余量，
     * 免得多跑一轮。
     */
    private final Runnable retry = new Runnable() {
        @Override
        public void run() {
            if (!started || finished) {
                return;
            }
            if (!canSample()) {
                if (attempts < MAX_ATTEMPTS) {
                    attempts++;
                    host.postDelayed(this, RETRY_DELAY_MS);
                }
                return;
            }
            finished = true;
            refresh.run();
        }
    };

    /**
     * 采样条件齐了吗。
     *
     * @return true 表示「字压着的那张面」现在量得到
     */
    private boolean canSample() {
        if (host.getWidth() <= 0 || host.getHeight() <= 0) {
            return false;
        }
        if (host.getWindowToken() == null) {
            return false;
        }
        // 采样链自己认的那一份真值：模糊位图在不在。
        // 视频 / 动态壁纸没有它——那种机器上这一条恒为 false。
        return com.lykeke.launcher.ui.WallpaperBlur.current() != null;
    }
}
