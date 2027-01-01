package com.lykeke.launcher.cluster.skin;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.ClusterDisplayFinder;
import com.lykeke.launcher.cluster.ClusterDisplayHealHost;
import com.lykeke.launcher.cluster.ClusterDisplayHealer;
import com.lykeke.launcher.cluster.ClusterLyricOverlay;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;

/**
 * 三带式仪表皮肤覆盖窗（二期 C）：把 {@link ClusterSkinView} 挂到仪表盘那块副屏上。
 *
 * <p><b>它是什么</b>：一块<b>透明、不吃触摸、不抢焦点</b>的窗，铺满副屏，
 * 上面画 {@link ClusterSkinView} 的三带画面（中环 + 左车道卡 + 右导航卡 / 歌词卡）。
 * 副屏原本的画面（仪表盘自己的实现）还在下面，皮肤是叠上去的一层——
 * 所以「关掉皮肤」＝撤掉这扇窗，原生仪表立刻露出来，不需要它配合。
 *
 * <p><b>公开契约（对外一字不差，界面层只认这五个）</b>：
 * <ul>
 *   <li>{@link #show(Context)}：显示。开关没开也可以显式调用（幂等）；</li>
 *   <li>{@link #hide()}：撤掉（幂等）；</li>
 *   <li>{@link #isShowing()}：此刻在不在副屏上；</li>
 *   <li>{@link #applyEnabled(Context)}：按 {@link ClusterSkinSettings} 的落盘值显示或撤掉；</li>
 *   <li>{@link #refreshTheme()}：重读日夜档并换一帧。</li>
 * </ul>
 *
 * <p><b>与底部歌词条的关系（防重叠但不越权）</b>：两者都在副屏上。皮肤的右卡列
 * （x=1500..1860 的逻辑带）画歌词行，而底部歌词条贴在屏幕下沿
 * （{@code Gravity.BOTTOM}）。两者<b>纵向不重叠</b>：曲目行在 {@code TRACK_TOP..TRACK_BOTTOM}
 * 之内，歌词条在下沿之外。
 *
 * <p>但如果副屏很矮（缩放后右卡下沿逼近屏底），真叠上了——这时皮肤的歌词卡是
 * <b>更完整</b>的那一份（整行 + 进度擦除），因此皮肤显示期间让歌词条让位：
 * 走 {@link ClusterLyricOverlay#hide()} 一次。**这一步只在皮肤真的挂上之后做**，
 * 且<b>不动</b> {@link ClusterSkinSettings} 的落盘开关——「显示过皮肤」不等于
 * 「用户关掉了歌词条」，那条偏好必须原样留给车主。
 *
 * <p><b>让位是可逆的</b>：只让位、不永久关掉。哪一次挂窗真的执行过让位，
 * 就记在 {@link #yieldedLyric} 里；{@link #hideNow()} 撤窗时按这个标记把歌词条
 * 恢复回去（{@link ClusterLyricOverlay#show(Context)}）。
 * <b>未让位过，或用户本来就关着歌词条，绝不调 show</b>——那不是「恢复」，是越权弹窗。
 * 判定本身在纯函数 {@link #shouldYieldToLyric} 里，可 JVM 单测。
 *
 * <p><b>与导航飞屏 Presentation 并存</b>：飞屏那扇窗归 Presentation 自己管，
 * 本类既不找它也不动它；两扇同类型窗口的叠放次序在 API 19 上只由加入顺序决定，
 * 而本类加窗<b>晚于</b>飞屏（飞屏由导航投屏侧拉起），因此皮肤天然压在飞屏之上，
 * 正是「皮肤是副屏最上层的那张皮」应有的样子。层序语义仍统一由
 * {@code domain/OverlayStack} 与 {@code cluster/ClusterLayerOrder} 表达——
 * 这里不新增槽位（同 z 槽位会破坏 {@code OverlayStackTest} 的「同 z ↔ 互斥」不变量）。
 *
 * <p><b>低分辨率不启用</b>：副屏是 1024×600 以下时 {@link ClusterSkinView#isDisplaySupported}
 * 为 false，本类直接不挂窗（画上去字挤成一片比没有更糟），只记一条日志。
 *
 * <p><b>线程</b>：对外方法都在主线程调；非主线程自动切回主线程。
 *
 * <p><b>生命周期</b>：数据跟随（{@link ClusterSkinDataBinder}）只在 show→hide 之间活着，
 * hide 时连节流计时、待发任务一起清干净。
 */
public final class ClusterSkinOverlay {

    private static final String TAG = "ClusterSkin";

    /** 数据跟随；非 null 表示皮肤正在跟随信号。 */
    private static ClusterSkinDataBinder binder;

    /** 皮肤窗；非 null 表示已经挂上副屏。 */
    private static ClusterSkinView view;

    /** 视图所在的副屏 WindowManager，撤窗要用同一份。 */
    private static WindowManager windowManager;

    /** 最近一帧待画状态：视图还没建好时先存着，建好即补画。 */
    private static ClusterSkinState pendingState;

    /** 宿主希望显示（用于丢弃「hide 之后才轮到执行」的过期 show）。 */
    private static boolean wantVisible;

    /**
     * 本次挂窗有没有真执行过「让歌词条让位」。
     *
     * <p>只在本类真调了 {@link ClusterLyricOverlay#hide()} 时置 true，
     * 撤窗时据此把歌词条恢复回去（见 {@link #hideNow()}）。已显示时走的幂等分支
     * 不得重置它——否则「播一次 show 就把让位记录抹了」，撤窗后再也不恢复。
     */
    private static boolean yieldedLyric;

    /** 副屏尺寸不达标时不挂窗：记下来，避免每次 applyEnabled 都重复算。 */
    private static boolean unsupportedDisplayLogged;

    /**
     * 挂窗时拿到的应用级 Context，撤窗时恢复歌词条要用同一份。
     *
     * <p>只持应用级（{@code getApplicationContext()} 已由调用方取），不会钉住 Activity。
     */
    private static Context restoreContext;

    private ClusterSkinOverlay() {
    }

    // ---------------- 对外契约 ----------------

    /**
     * 在仪表盘副屏上显示皮肤。
     *
     * <p><b>不看开关</b>：这是显式显示入口，设置页预览、调试入口都可以直接调；
     * 「跟开关走」的是 {@link #applyEnabled(Context)}。
     *
     * <p>幂等：已经显示时只把最新一帧补画一遍，不重复加窗、不重复接信号。
     *
     * @param context 任意 Context
     */
    public static void show(Context context) {
        final Context app = applicationContext(context);
        if (app == null) {
            return;
        }
        wantVisible = true;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                showNow(app);
            }
        });
    }

    /**
     * 撤掉副屏皮肤。可重复调用；没显示时是空操作。
     *
     * <p>撤窗即停跟随：{@link ClusterSkinDataBinder#stop()} 会把广播监听、取词跟随、
     * 待发补帧任务全部摘掉，之后不会再有任何回调碰已销毁的视图。
     */
    public static void hide() {
        wantVisible = false;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                hideNow();
            }
        });
    }

    /** 皮肤此刻在不在副屏上（复位/说明文案入口据此判「有没有皮肤」）。 */
    public static boolean isShowing() {
        return view != null;
    }

    /**
     * 按落盘开关显示或撤掉。
     *
     * <p>宿主（桌面 resume / 设置页开关）只需要调这一个方法：开就 {@link #show(Context)}，
     * 关就 {@link #hide()}。开关本身不在这里写——写盘只发生在 {@link ClusterSkinSettings}。
     *
     * @param context 任意 Context
     */
    public static void applyEnabled(Context context) {
        Context app = applicationContext(context);
        if (app == null) {
            return;
        }
        if (ClusterSkinSettings.isEnabled(app)) {
            show(app);
        } else {
            hide();
        }
    }

    /**
     * 重读日夜档并换一帧。
     *
     * <p>由宿主在日夜模式切换时调（也可由设置页在改主题后调）。没显示时是空操作——
     * 下次 {@link #show(Context)} 会自己从信号源取当前档，不需要本方法预先记账。
     *
     * <p><b>不重建跟随</b>：原先这里 stop + start 一次，代价是歌词取词线程被拆一遍、
     * 节流计时被清、amap 监听被摘再挂。日夜档已在 {@link ClusterSkinDataBinder} 的
     * {@code onDayNightModeChanged} 里跟上广播，本方法只做「重读一次当前档 + 立即出一帧」。
     * 幂等、轻量：重复调只是多画一帧同画面。
     */
    public static void refreshTheme() {
        runOnMain(new Runnable() {
            @Override
            public void run() {
                if (view == null) {
                    return;
                }
                ClusterSkinDataBinder current = binder;
                if (current != null) {
                    current.refreshDayNight();
                }
                render();
            }
        });
    }

    // ---------------- 显示 / 撤销 ----------------

    private static void showNow(Context app) {
        if (!wantVisible) {
            return;
        }
        if (view != null) {
            render();                       // 已经挂着：只补画最新一帧（不动 yieldedLyric）
            return;
        }
        Display display = ClusterDisplayFinder.findClusterDisplay(app);
        if (display == null) {
            AppLog.w(TAG, "本机无仪表盘副屏，跳过皮肤");
            startHealing(app);
            return;
        }
        ClusterDisplayHealHost.stop();      // 找到了：把自愈停掉，不留空转的定时器
        if (!displaySupported(display)) {
            if (!unsupportedDisplayLogged) {
                unsupportedDisplayLogged = true;
                AppLog.w(TAG, "副屏分辨率不满足皮肤最低要求，不启用");
            }
            return;
        }
        Context displayContext = displayContextOf(app, display);
        if (displayContext == null) {
            return;
        }
        WindowManager manager = windowManagerOf(displayContext);
        if (manager == null) {
            AppLog.w(TAG, "副屏取不到 WindowManager，跳过皮肤");
            return;
        }
        ClusterSkinView built = new ClusterSkinView(displayContext);
        try {
            manager.addView(built, layoutParams());
        } catch (RuntimeException e) {
            // 副屏已拔、权限被收回、窗口 token 失效：只放弃这一次，不影响桌面
            AppLog.w(TAG, "副屏皮肤加窗失败", e);
            return;
        }
        view = built;
        windowManager = manager;
        restoreContext = app;
        if (pendingState != null) {
            built.render(pendingState);
        }
        yieldLyricIfOverlapping(built.getWidth(), built.getHeight());
        startBinder(app);
    }

    /**
     * 让位阈值：把贴在屏底的歌词条当成占屏底这么高的一条带子（像素）。
     *
     * <p>取值与理由见 {@link #shouldYieldToLyric} 的类注释：它是个<b>保守</b>常量，
     * 不是量出来的真值（歌词条在副屏上的实际高度本类拿不到）。
     */
    private static final int LYRIC_STRIP_HEIGHT_PX = 120;

    /**
     * 右卡列底沿与贴在屏底的歌词条是否真的叠上了（纯函数，可 JVM 单测）。
     *
     * <p><b>为什么不「一律让位」</b>：皮肤右卡列的下沿在逻辑坐标 600（{@code TRACK_BOTTOM}），
     * 等比完整放下后在 1920×720 的屏上就是 600px，屏高 720——下方还有 120px 留给歌词条，
     * 两者压根不碰。那种屏上把歌词条拿掉，用户看到的是「开个皮肤歌词条就没了」，
     * 而它本可以和皮肤共存。四个支持屏算下来右卡底沿（屏底带起点）分别是：
     * 1920×720 → 600（600）、1280×720 → 520（600）、1600×720 → 560（600）、
     * 1024×600 → 428.3（480）——全部在带子之外，因此都不让位。
     *
     * <p><b>算不准歌词条高度时的保守口径</b>：面内只有「逻辑纵坐标放大 + 居中留白」一份标定
     * （{@link ClusterSkinGeometry}），而歌词条在屏上的纵向区靠的是它自己的视图高度与
     * {@code Gravity.BOTTOM}，本类拿不到。于是改用一条<b>纵向阈值常量</b>
     * {@link #LYRIC_STRIP_HEIGHT_PX}（=120px，按 160dpi 下 1dp = 1px 算：歌词 22sp 一行 +
     * 进度条 3dp + 条距 8dp + 上下留白 2×12dp ≈ 79dp，留出余量取 120）：
     * 把右卡底沿的屏幕像素与「屏底往上这么高」那条带子比，确实转进去才让位。
     * 阈值偏大只会多让位（安全方向：皮肤自己的歌词卡更完整），偏小才会撞在一起。
     *
     * <p><b>只算右下歌词卡</b>（{@code lyricCardRect}）：右上导航卡不画歌词行，
     * 与贴在屏底的歌词条不相干。
     *
     * @param displayWidthPx  副屏像素宽；{@code <=0} 表示宽度还没量出来，按逻辑宽 1920 算
     * @param displayHeightPx 副屏像素高；非正时算不出缩放，不让位
     * @return true 表示两者纵向重叠，应该让歌词条让位
     */
    public static boolean shouldYieldToLyric(int displayWidthPx, int displayHeightPx) {
        int widthPx = displayWidthPx > 0
                ? displayWidthPx : (int) ClusterSkinGeometry.BASE_WIDTH;
        float scale = ClusterSkinGeometry.scaleFor(widthPx, displayHeightPx);
        if (scale <= 0f) {
            return false;
        }
        float cardBottomPx = ClusterSkinGeometry.offsetYFor(widthPx, displayHeightPx)
                + lyricCardBottomLogical() * scale;
        return cardBottomPx > displayHeightPx - LYRIC_STRIP_HEIGHT_PX;
    }

    /** 右下歌词卡底沿的逻辑纵坐标（与导航同在时到轨道底，仅歌词时取卡自底）。 */
    private static float lyricCardBottomLogical() {
        return Math.max(ClusterSkinGeometry.TRACK_BOTTOM,
                ClusterSkinGeometry.LYRIC_TOP_ALONE + ClusterSkinGeometry.LYRIC_CARD_ALONE_H);
    }

    /**
     * 真到该让位时让歌词条让位，并记下「本次挂窗让过位」。
     *
     * <p><b>只在用户本来就要显示歌词条时让位</b>：原本就关着的时候
     * {@code ClusterLyricOverlay.hide()} 是空操作，但绝不能因此把
     * {@link #yieldedLyric} 置 true——否则撤窗时会把用户亲手关掉的歌词条弹回来。
     *
     * @param widthPx  副屏像素宽；{@code <=0} 表示还没量到尺寸
     * @param heightPx 副屏像素高
     */
    private static void yieldLyricIfOverlapping(int widthPx, int heightPx) {
        if (!ClusterLyricOverlay.isWantedVisible()) {
            return;
        }
        if (!shouldYieldToLyric(widthPx, heightPx)) {
            return;
        }
        // 只 hide 一次、不改任何落盘开关（见类头）
        ClusterLyricOverlay.hide();
        yieldedLyric = true;
    }

    private static void hideNow() {
        ClusterDisplayHealHost.stop();
        stopBinder();
        ClusterSkinView current = view;
        view = null;
        WindowManager manager = windowManager;
        windowManager = null;
        if (current != null && manager != null) {
            try {
                manager.removeView(current);
            } catch (RuntimeException e) {
                // 屏已经没了，窗口随之销毁，这里不必再补救
                AppLog.w(TAG, "副屏皮肤撤窗失败", e);
            }
        }
        restoreLyricIfYielded();
    }

    /**
     * 把被皮肤让位掉的歌词条恢复回去。
     *
     * <p><b>两道门都得过</b>：①本次挂窗真的执行过让位（{@link #yieldedLyric}）；
     * ②宿主此刻仍希望显示歌词条（{@link ClusterLyricOverlay#isWantedVisible()}）——
     * 桌面 {@code onPause} 先 {@code ClusterLyricOverlay.hide()} 再 {@code hide()} 的顺序下，
     * 第二道门能拦住「Activity 已经退到后台了又把副屏歌词弹起来」
     * （{@code ClusterLyricOverlay.show} 自身没有前后台守卫，它只把 {@code wantVisible}
     * 置 true 并投主线程加窗）。
     *
     * <p>清标记在调 {@code show} 之前：{@code show} 里若再回到本类，不会看到旧标记。
     */
    private static void restoreLyricIfYielded() {
        if (!yieldedLyric) {
            return;
        }
        yieldedLyric = false;
        if (!ClusterLyricOverlay.isWantedVisible()) {
            return;
        }
        ClusterLyricOverlay.show(restoreContext);
    }

    /** 接上数据跟随：只在显示期间活着。 */
    private static void startBinder(Context app) {
        if (binder != null) {
            return;
        }
        ClusterSkinDataBinder created = new ClusterSkinDataBinder(app,
                new ClusterSkinDataBinder.Sink() {
                    @Override
                    public void render(ClusterSkinState state) {
                        pendingState = state;
                        ClusterSkinView current = view;
                        if (current != null && state != null) {
                            current.render(state);
                        }
                    }
                });
        binder = created;
        created.start();
    }

    /** 停掉数据跟随并清掉待发帧。 */
    private static void stopBinder() {
        ClusterSkinDataBinder current = binder;
        binder = null;
        if (current != null) {
            current.stop();
        }
    }

    /** 把缓存的那一帧重画一次。 */
    private static void render() {
        ClusterSkinView current = view;
        if (current != null && pendingState != null) {
            current.render(pendingState);
        }
    }

    /**
     * 没找到副屏时启动自愈：按 1.5 s→60 s 退避反复试。
     *
     * <p>与 {@link ClusterLyricOverlay} 共用同一份自愈机制（{@link ClusterDisplayHealHost}），
     * 不另起线程、不另排定时器：副屏常比中控晚上电十几秒，
     * 「第一次找不到就永远不找」是既有缺陷，这里不重复一遍。
     */
    private static void startHealing(final Context app) {
        ClusterDisplayHealHost.start(app, new ClusterDisplayHealer.Listener() {
            @Override
            public void onRecovered() {
                runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        showNow(app);
                    }
                });
            }
        });
    }

    // ---------------- 窗口 ----------------

    /**
     * 副屏窗口参数：透明覆盖层，铺满全屏，不抢焦点也不吃触摸。
     *
     * <p>参数与 {@link ClusterLyricOverlay} 同一套（同一块屏、同一代车机、同样的权限现实），
     * 差别只有两处：这里是 {@code MATCH_PARENT × MATCH_PARENT}（皮肤要铺满），
     * 且不设 gravity（默认铺满整个显示区）。
     */
    private static WindowManager.LayoutParams layoutParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                OverlayWindowType.ofCurrent(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        return params;
    }

    /** 副屏像素尺寸是否够画这张皮肤。 */
    private static boolean displaySupported(Display display) {
        try {
            DisplayMetrics metrics = new DisplayMetrics();
            display.getRealMetrics(metrics);
            return ClusterSkinView.isDisplaySupported(metrics.widthPixels, metrics.heightPixels);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏尺寸读取失败，按不支持处理", e);
            return false;
        }
    }

    /** 副屏 Context：包一层应用主题，窗口与密度都按副屏算。 */
    private static Context displayContextOf(Context app, Display display) {
        try {
            return new ContextThemeWrapper(app.createDisplayContext(display), R.style.Theme_Lykeke);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏 Context 创建失败", e);
            return null;
        }
    }

    private static WindowManager windowManagerOf(Context displayContext) {
        Object service = displayContext.getSystemService(Context.WINDOW_SERVICE);
        return service instanceof WindowManager ? (WindowManager) service : null;
    }

    // ---------------- 小工具 ----------------

    private static Context applicationContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    private static boolean isMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private static Handler mainHandler;

    /** 该在哪个线程跑就在哪个线程跑：主线程直接执行，其余投递到主线程。 */
    private static void runOnMain(Runnable action) {
        if (action == null) {
            return;
        }
        if (isMainThread()) {
            action.run();
            return;
        }
        mainHandler().post(action);
    }

    private static Handler mainHandler() {
        Handler handler = mainHandler;
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            mainHandler = handler;
        }
        return handler;
    }
}
