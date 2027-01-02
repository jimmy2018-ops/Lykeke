package com.lykeke.launcher.cluster;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.skin.ClusterSkinOverlay;
import com.lykeke.launcher.domain.OverlayStack;
import com.lykeke.launcher.domain.OverlayStackRegistry;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;

/**
 * 仪表盘副屏歌词覆盖（UI 层）。
 *
 * <p>把当前歌词行与播放进度画到仪表盘那块 {@link Display} 上：先用
 * {@link ClusterDisplayFinder} 找到副屏，再用副屏 Context 取一份属于该屏的
 * {@link WindowManager}，{@code addView} 一个 {@link ClusterLyricPanel}。全程公开 API，
 * 不建虚拟屏、不要平台签名。
 *
 * <p><b>歌词从哪来</b>：交给 {@link ClusterLyricSource}，它与桌面磁贴各持一份歌词跟随、
 * 互不干扰；本类只把回调结果画到面板上。
 *
 * <p><b>无副屏</b>：{@link #show(Context)} 找不到副屏时只记一条日志并返回，不弹窗、不崩，
 * 桌面照常可用——绝大多数车机只有一个屏，这是常态而不是故障。
 *
 * <p><b>老车机</b>：窗口参数带 {@code FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE}，
 * 副屏上的方向键与触摸仍归仪表盘自己；歌词跟随只在显示期间存在，撤窗即停，
 * 不留静态引用、不空转定时器。
 *
 * <p><b>线程</b>：对外方法都在主线程调用；非主线程调用会自动切回主线程，不会在错误线程上碰窗口。
 */
public final class ClusterLyricOverlay {

    private static final String TAG = "ClusterLyric";

    /** 当前歌词条；为 null 表示没在副屏上显示。 */
    private static ClusterLyricPanel panel;

    /** 面板所在的副屏窗口管理器，撤窗时要用同一份。 */
    private static WindowManager windowManager;

    /** 歌词来源；只在显示期间存在。 */
    private static ClusterLyricSource source;

    /** 最近一次歌词行；面板还没建好时先存着，建好后补画。 */
    private static String lastLine = "";

    /** 最近一次进度 0~1。 */
    private static float lastProgress;

    /** 宿主希望显示；用于丢弃「hide 之后才轮到执行」的过期 show。 */
    private static final LyricWishState wish = new LyricWishState();

    /**
     * 最近一次 {@link #show(Context)} 拿到的应用级 Context。
     *
     * <p>只给 {@link #unsuppressForSkin()} 用：撤掉皮肤时本类要自己把窗挂回去，
     * 而那时手里没有 Context 可传（调用方是皮肤）。持应用级 Context，不钉住 Activity。
     */
    private static Context hostContext;

    /**
     *
     * <p>它是<b>唯一</b>决定「歌词在下还是在上」的地方；真去动窗口只有
     * {@link #restackClusterLyricAfterNavi(boolean)} 一处（也就是 {@link ILayerStack} 的实现）。
     */
    private static final ClusterLayerState layerState = new ClusterLayerState();

    /** 导航此刻是否在投屏（由投屏侧上报）。 */
    private static boolean naviCasting;

    /** 副屏窗口管理器上真去重排层序的执行者；没有副屏时为 null。 */
    private static ILayerStack layerStack;

    private static Handler mainHandler;

    private ClusterLyricOverlay() {
    }

    // ---------------- 对外契约 ----------------

    /**
     * 在仪表盘副屏上显示歌词。
     *
     * <p>重复调用无副作用；已经显示时只把最新歌词补画一遍。
     *
     * @param context 任意 Context
     */
    public static void show(Context context) {
        final Context app = applicationContext(context);
        if (app == null) {
            return;
        }
        wish.show();
        hostContext = app;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                showNow(app);
                applyLayerOrder();          // 歌词上来了：重算「谁在上」（早期迭代 #162）
            }
        });
    }

    /** 撤掉副屏歌词。可重复调用；没显示时是空操作。 */
    public static void hide() {
        wish.hide();
        runOnMain(new Runnable() {
            @Override
            public void run() {
                hideNow();
            }
        });
    }

    /**
     * 皮肤挂上来了：让歌词条<b>临时</b>让位——只撤窗，<b>不动宿主意愿</b>。
     *
     * <p><b>为什么不能复用 {@link #hide()}</b>：那会把「用户要不要这条歌词」一起清掉，
     * 于是皮肤撤窗时再问意愿恒为否，恢复永远不触发。让位是「暂时让开」，
     * 不是「用户关掉了它」——{@link LyricWishState} 把这两件事分开记。
     *
     * <p>幂等：已经让位着时再调只是再撤一次（窗本就不在，空操作）。
     */
    public static void suppressForSkin() {
        wish.suppress();
        runOnMain(new Runnable() {
            @Override
            public void run() {
                hideNow();
            }
        });
    }

    /**
     * 皮肤撤了：解除让位。
     *
     * <p><b>先清抑制、再判意愿</b>：顺序颠倒的话刚清完还是被抑制态，窗口永远回不来。
     * 清完之后要不要把窗挂回去，由 {@link LyricWishState#shouldBeShowing()} 一处回答——
     * 宿主仍想显示才重走 {@code showNow}，期间被 {@link #hide()} 过（桌面退了后台）就什么都不做。
     *
     * <p>幂等：没有可恢复的（没让位过 / 没 {@code show} 过 / 屏不在）时是空操作。
     */
    public static void unsuppressForSkin() {
        wish.unsuppress();
        runOnMain(new Runnable() {
            @Override
            public void run() {
                Context app = hostContext;
                if (app == null || !wish.shouldBeShowing()) {
                    return;
                }
                showNow(app);
                applyLayerOrder();
            }
        });
    }

    /**
     * 更新歌词文本。
     *
     * @param line 当前行；null 或空串表示没有歌词，界面清空
     */
    public static void updateLyric(String line) {
        lastLine = line == null ? "" : line;
        applyIfReady();
    }

    /**
     * 更新进度条。
     *
     * @param fraction 0~1，越界会被钳制，NaN 按 0 处理
     */
    public static void updateProgress(float fraction) {
        lastProgress = clamp01(fraction);
        applyIfReady();
    }

    // ---------------- 显示 / 撤销 ----------------

    /** 找副屏 → 建视图 → 加窗 → 接歌词。找不到副屏就只记日志（并交给自愈接着试）。 */
    private static void showNow(Context app) {
        if (!wish.shouldBeShowing() || panel != null) {
            return;
        }
        Display display = ClusterDisplayFinder.findClusterDisplay(app);
        if (display == null) {
            AppLog.w(TAG, "本机无仪表盘副屏，跳过歌词覆盖");
            startHealing(app);
            return;
        }
        ClusterDisplayHealHost.stop();          // 已经找到了：把自愈停掉，不留空转的定时器
        Context displayContext = displayContextOf(app, display);
        if (displayContext == null) {
            return;
        }
        WindowManager manager = windowManagerOf(displayContext);
        if (manager == null) {
            AppLog.w(TAG, "副屏取不到 WindowManager，跳过歌词覆盖");
            return;
        }
        ClusterLyricPanel built = new ClusterLyricPanel(displayContext);
        try {
            manager.addView(built, layoutParams(ClusterLayerOrder.lyricBelowNavi(
                    layerState.order())));
        } catch (RuntimeException e) {
            // 副屏已拔、权限被收回、窗口 token 失效：只放弃这一次，不影响桌面
            AppLog.w(TAG, "仪表盘加窗失败", e);
            return;
        }
        panel = built;
        windowManager = manager;
        // 之后「导航投屏时歌词让到下方」只经它一处动窗口（见 ILayerStack）。
        layerStack = new WindowLayerStack(manager, built);
        // 副屏上目前只有它一扇我们的窗，登记时不会触发任何重挂；登记的意义是
        // 「副屏将来出现第二块浮窗时，次序同样由 domain/OverlayStack 一处说了算」。
        OverlayStackRegistry.attach(OverlayStack.Slot.CLUSTER_LYRIC,
                new LayerStackHook(manager, built));
        applyLine();
        attachLyric(app);
        applyLayerOrder();
    }

    /** 撤窗并停掉歌词跟随。 */
    private static void hideNow() {
        ClusterDisplayHealHost.stop();          // 宿主不要显示了：自愈也跟着停
        ClusterLyricPanel current = panel;
        panel = null;
        detachLyric();
        layerStack = null;
        OverlayStackRegistry.detach(OverlayStack.Slot.CLUSTER_LYRIC);
        applyLayerOrder();
        if (current == null) {
            return;
        }
        WindowManager manager = windowManager;
        windowManager = null;
        if (manager == null) {
            // 屏已经没了（注销在 attach 成功之后才发生）：自愈仍要跟意图一起清，
            // 否则下一次 show 看不到它的投递，自愈就真没了。
            if (!wish.shouldBeShowing()) {
                hostContext = null;
            }
            return;
        }
        try {
            manager.removeView(current);
        } catch (RuntimeException e) {
            // 屏已经没了，窗口随之销毁，这里不必再补救
            AppLog.w(TAG, "仪表盘撤窗失败", e);
        }
        // 意愿没立着（且自己也没被让位抑制＝宿主真的不要了）：Context 也不留。
        if (!wish.shouldBeShowing() && !wish.isSuppressed()) {
            hostContext = null;
        }
    }

    /**
     * 副屏窗口上真去重排层序的实现（唯一一处改歌词层落点的地方）。
     *
     * <p><b>「让到导航下方」在副屏上是什么意思</b>：导航画面由厂商应用画在它自己的
     * 窗口里，本工程只有一个歌词浮窗，**没有公开 API 能把两个第三方窗口的 z 序对调**
     * （API 19 上同类型窗口的叠放次序只由加入顺序决定，而导航那个窗口不归我们加）。
     * 因此这里取<b>屏幕空间</b>语义：投屏时把歌词窗从顶部挪到底部，导航画面在中上部，
     * 歌词落在它下沿之外——这才是「让到导航下方」在本机真能做到的形态。
     *
     * <p>做法是 {@code updateViewLayout} 改 gravity，<b>不重建窗口</b>：
     * 移除后重加会闪一下，而改 gravity 只重排一次。
     *
     * <p>异常一律吞掉：副屏可能已经拔掉，层序只是可视效果，不该连累桌面。
     */
    private static final class WindowLayerStack implements ILayerStack {

        private final WindowManager manager;
        private final ClusterLyricPanel panel;

        WindowLayerStack(WindowManager manager, ClusterLyricPanel panel) {
            this.manager = manager;
            this.panel = panel;
        }

        @Override
        public void restack(int order) {
            if (manager == null || panel == null) {
                return;
            }
            try {
                manager.updateViewLayout(panel, layoutParams(ClusterLayerOrder.lyricBelowNavi(order)));
            } catch (RuntimeException e) {
                AppLog.w(TAG, "副屏层序重排失败", e);
            }
        }

        @Override
        public boolean lyricVisible(int order) {
            return ClusterLayerOrder.isVisible(order, true);
        }
    }

    /**
     *
     * <p>副屏上目前只有这一扇我们的窗，所以平时不会被调到；一旦副屏出现第二块浮窗、
     * 且它比歌词层高，栈就会要求歌词重挂到最前。重挂沿用同一份窗口参数，
     * <b>不重建视图、不改层序状态</b>——「投屏时让到导航下方」仍是
     * {@link WindowLayerStack} 独家负责的语义，本钩子不介入。
     */
    private static final class LayerStackHook implements OverlayStackRegistry.Window {

        private final WindowManager manager;
        private final ClusterLyricPanel panel;

        LayerStackHook(WindowManager manager, ClusterLyricPanel panel) {
            this.manager = manager;
            this.panel = panel;
        }

        @Override
        public void restack() {
            if (manager == null || panel == null) {
                return;
            }
            try {
                manager.removeView(panel);
                manager.addView(panel, layoutParams(
                        ClusterLayerOrder.lyricBelowNavi(layerState.order())));
            } catch (RuntimeException e) {
                AppLog.w(TAG, "副屏歌词层序重排失败", e);
            }
        }
    }


    /**
     * 没找到副屏时启动自愈：按 1.5 s→60 s 退避反复试，插拔事件立刻重试。
     *
     * <p><b>原先的缺陷</b>：{@link ClusterDisplayFinder} 是一次性尝试。车机上副屏常比中控
     * 晚十几秒上电，第一次 {@link #show(Context)} 找不到就永远不找了——用户看到的是
     * 「歌词投屏从来没出现过」，而没有任何可操作的补救办法。
     *
     * <p><b>为什么把「找不到」当常态而不是错误</b>：绝大多数车机只有一个屏，
     * 那台车上这条分支会一直退到 60 s 一次，成本是一次 {@code getDisplays()}——
     * 没有 IO、没有线程、没有唤醒锁。相比之下「重试 N 次就永久放弃」会让
     * 真的插了副屏的车主必须重启桌面，代价高得多。
     *
     * <p><b>不推翻既有逻辑</b>：找到了之后的建视图、加窗、接歌词、层序重排全部照旧，
     * 自愈只在「找不到」那条分支上加一层节奏；找到就 {@link ClusterDisplayHealHost#stop()}。
     */
    private static void startHealing(final Context app) {
        ClusterDisplayHealHost.start(app, new ClusterDisplayHealer.Listener() {
            @Override
            public void onRecovered() {
                // 副屏回来了：重新走一遍既有的显示流程（它自己会再探一次屏）
                runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        showNow(app);
                    }
                });
            }
        });
    }

    // ---------------- 歌词 ----------------

    /** 接上歌词来源：显示期间才注册，撤窗时停掉。 */
    private static void attachLyric(Context app) {
        if (source == null) {
            source = new ClusterLyricSource(app);
            source.setListener(new ClusterLyricSource.Listener() {
                @Override
                public void onLine(String text, float progress, boolean hasLyric) {
                    updateLyric(text);
                    updateProgress(progress);
                }
            });
        }
        source.start();
    }

    /** 停掉歌词跟随并释放取词线程。 */
    private static void detachLyric() {
        if (source != null) {
            source.stop();
            source = null;
        }
    }


    /**
     * 导航投屏开始 / 结束时通知本类：投屏中把歌词让到导航下方，结束后恢复。
     *
     * <p><b>这是 {@code restackClusterLyricAfterNavi} 的落点</b>：判定在
     * {@link ClusterLayerOrder}（纯函数），状态在 {@link ClusterLayerState}，
     * 真动窗口只有本方法到最后那个 {@link ILayerStack#restack(int)} 一处。
     *
     * <p><b>为什么带参数而不是自带状态</b>：投屏侧才是「导航有没有在走」的真相源
     * （它按引导包判停），本类只收结论。两边各持一份布尔量必然漂——
     * 投屏侧超时判停而本类还以为在投屏，歌词就永远压在下面。
     *
     * @param casting true 表示导航正在投屏
     */
    public static void restackClusterLyricAfterNavi(boolean casting) {
        naviCasting = casting;
        applyLayerOrder();
    }

    /**
     * 按「投屏 + 歌词是否在显示」重算层序；只有真的变了才动窗口。
     *
     * <p>必须在主线程调（窗口操作）。{@link #show} / {@link #hide} 与
     * {@link #restackClusterLyricAfterNavi(boolean)} 都经这里收口。
     *
     * <p><b>副屏皮肤同步也在这里收口</b>：{@code naviCasting} 与歌词窗的显隐都不产生数据事件，
     * 皮肤的数据跟随只在数据 emit 时才重画，于是投屏起止时中央车、歌词显示时右侧胎压
     * 都要等到下一次车速变化才让位。本方法既然是这两份状态的唯一收口，
     * 就在这里叫一次 {@link ClusterSkinOverlay#refreshSignals()}——
     * 皮肤未显示时它一进来就返回，不碰 Handler，也不反向回调本类，因此不会成环。
     */
    private static void applyLayerOrder() {
        final boolean lyricShown = panel != null && wish.shouldBeShowing();
        if (layerState.update(naviCasting, lyricShown)) {
            final int order = layerState.order();
            runOnMain(new Runnable() {
                @Override
                public void run() {
                    ILayerStack stack = layerStack;
                    if (stack != null) {
                        stack.restack(order);
                    }
                }
            });
        }
        ClusterSkinOverlay.refreshSignals();
    }

    /** 当前层序（供投屏侧与单测核对）。 */
    public static int currentLayerOrder() {
        return layerState.order();
    }

    /**
     * 歌词条此刻落在屏幕哪一带：true ＝ 屏底（导航投屏时让到其下方），false ＝ 屏顶。
     *
     * <p>与 {@link #layoutParams(boolean)} 同一口径（都认
     * {@link ClusterLayerOrder#lyricBelowNavi(int)} 这一个判据）：副屏皮肤算「会不会撞上歌词条」
     * 时得按它真实所在的那一带算，不能一律当成屏底。
     *
     * <p>纯读一个状态数，不动窗口。
     */
    public static boolean isAtBottom() {
        return ClusterLayerOrder.lyricBelowNavi(layerState.order());
    }

    /** 导航此刻是否在投屏（复位入口读它，与 {@link #restackClusterLyricAfterNavi} 同一份状态）。 */
    public static boolean naviCasting() {
        return naviCasting;
    }


    /**
     *
     * <p><b>「复位」在这里的真含义</b>：{@code cluster/} 下没有任何落盘键（证据见
     * {@link ClusterPositionReset} 类头），位置是由「投屏中？歌词在显示？」两个运行时事实
     * 现算出来的 gravity。所以复位＝把这两份运行时状态清回出厂档，再动一次窗口。
     * 本方法<b>不写任何存储</b>——写存储才是「新造一套」。
     *
     * <p><b>为什么必须同时清投屏态</b>：只清位置不清投屏态，下一次
     * {@link #applyLayerOrder()} 会按旧投屏态立刻把窗贴回底部，用户看到「点了没反应」。
     *
     * <p><b>窗口怎么动</b>：走既有的 {@link ILayerStack#restack(int)} 唯一执行口，
     * 与投屏层序重排同一条通路，不另加一条 {@code updateViewLayout}。
     *
     * @return {@link ClusterPositionReset#RESULT_DONE} / {@code RESULT_ALREADY_DEFAULT} /
     *         {@code RESULT_NO_DISPLAY}
     */
    public static int resetPosition() {
        if (panel == null) {
            return ClusterPositionReset.noDisplayResult();
        }
        ClusterPositionReset.Plan plan = ClusterPositionReset.plan(
                layerState.order(), naviCasting, wish.isWanted());
        if (!plan.changed) {
            // 本就在出厂档：不动窗口（省一次重排，也避免副屏闪一下）
            return plan.result();
        }
        naviCasting = plan.naviCasting;
        // 归零后交给唯一的层序收口：这样「复位」与「投屏起停」走同一条重排通路，
        // 不在这里另写一份 updateViewLayout。
        layerState.reset();
        applyLayerOrder();
        return plan.result();
    }

    /** 副屏歌词窗此刻在不在（复位入口据此给「没有副屏」的说明）。 */
    public static boolean isShowing() {
        return panel != null;
    }

    /**
     * 宿主是否希望显示歌词条（只读查询）。
     *
     * <p><b>它答的是什么</b>：用户 / 宿主的口径——{@link #show(Context)} 之后为 true，
     * {@link #hide()} 之后为 false。与 {@link #isShowing()} 的区别：那条是「窗此刻在不在屏上」
     * （副屏还没上电时窗挂不上，但宿主的意愿仍是「要显示」）。
     *
     * <p><b>谁在用</b>：宿主与 {@code cluster/skin/ClusterSkinOverlay} 要在皮肤让位歌词条之前
     * 知道「用户到底要不要这条歌词」——原本就关着的歌词条不该在撤窗时被它弹起来。
     * 本方法只读一个字段，不改任何状态；<b>让位不改它</b>（让位另记在
     * {@link LyricWishState#isSuppressed()}）。
     *
     * @return true 表示宿主已经要过显示且还没撤销
     */
    public static boolean isWantedVisible() {
        return wish.isWanted();
    }

    // ---------------- 窗口 ----------------

    /**
     * 副屏窗口参数：透明覆盖层，不抢焦点也不吃触摸。
     *
     * @param belowNavi true 表示歌词要让到导航下方——落到屏幕底部（导航画面在中上部），
     *                  否则留在顶部
     */
    private static WindowManager.LayoutParams layoutParams(boolean belowNavi) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = belowNavi
                ? (Gravity.BOTTOM | Gravity.START)
                : (Gravity.TOP | Gravity.START);
        return params;
    }

    /**
     * 窗口类型：API 26+ 走 {@code TYPE_APPLICATION_OVERLAY}，老车机走 {@code TYPE_SYSTEM_ALERT}。
     *
     * <p>分档逻辑本身只有一处：{@code domain/OverlayWindowType}。本类只负责把本机系统版本
     * 交给它——能力门的画中画常量以前在这里当「覆盖层类型」的标记用，现在不需要了。
     */
    private static int overlayWindowType() {
        return OverlayWindowType.ofCurrent();
    }

    /** 副屏 Context：包一层应用主题（AppCompat 控件要能取到属性），窗口与密度都按副屏算。 */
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

    // ---------------- 绘制与线程 ----------------

    /** 把缓存的歌词行与进度画到面板上；不在主线程时切回主线程。 */
    private static void applyIfReady() {
        if (panel == null) {
            return;
        }
        if (isMainThread()) {
            applyLine();
            return;
        }
        runOnMain(new Runnable() {
            @Override
            public void run() {
                applyLine();
            }
        });
    }

    private static void applyLine() {
        ClusterLyricPanel current = panel;
        if (current != null) {
            current.render(lastLine, lastProgress);
        }
    }

    // ---------------- 小工具 ----------------

    private static Context applicationContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }

    private static boolean isMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    /** 该在哪个线程跑就在哪个线程跑：主线程直接执行，其余投递到主线程。 */
    private static void runOnMain(Runnable action) {
        if (isMainThread()) {
            action.run();
            return;
        }
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
        mainHandler.post(action);
    }
}
