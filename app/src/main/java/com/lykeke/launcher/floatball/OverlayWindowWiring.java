package com.lykeke.launcher.floatball;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.widget.WidgetProvider;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>为什么不在 {@code FloatBallService} 里直接写</b>：悬浮球服务已有 800+ 行，
 * 逼近单文件 500 纯代码行的门槛；而「新开一个窗口」这件事要碰 Toast、落盘、屏幕尺寸、
 * 平台宿主四样东西，塞进服务会让那个类同时管「球 + 菜单 + 桌宠 + 多窗口」四件事。
 *
 * 「又不是挂载第三方小部件，只是选在那里一个图标而已，我需要点图标切换程序不会在桌面
 * 自己点吗」。现在每个窗口持有一台 {@link LiveScreenPresenter}：它复用既有的
 * {@code pip/VirtualDisplayController} 建虚拟屏、把目标应用起在那块屏上、画面通过
 * {@code pip/VirtualDisplayView} 显示在浮窗里、触摸经 {@code pip/ReflectiveTouchInjector} 注入。
 * <b>本类一行建屏逻辑都没有新写</b>。
 *
 * <p><b>为什么每个窗口一台 presenter</b>：虚拟屏按包名建。几个浮窗装同一个应用时
 * 各自一台是浪费，但装不同应用时共用一台会出现「A 窗换应用，B 窗画面跟着变」。
 * 每窗一台 + 换应用时先收后建，是唯一不会互相串的写法。
 *
 * <p><b>落到哪个尺寸</b>：默认 {@code 360×480dp}（派单指定：够看清又不挡太多），
 * 可拖动移动，位置按类别落盘回读。
 */
public final class OverlayWindowWiring {

    private static final String TAG = "OverlayWindowWiring";

    /** 新窗口的默认尺寸（dp）：360×480 是派单定的档——够看清一个应用界面，又不至于挡死桌面。 */
    private static final int WINDOW_WIDTH_DP = 360;

    /** 新窗口的默认高度（dp）。 */
    private static final int WINDOW_HEIGHT_DP = 480;

    /** 阶梯步长（dp）：每个新窗口往右下挪这么多。 */
    private static final int CASCADE_STEP_DP = 24;

    /** 窄屏上的窗口下限（dp）：低于它就塞不下标题栏 + 一枚应用名，也没法看清画面。 */
    private static final int MIN_WINDOW_WIDTH_DP = 200;

    /** 矮屏上的窗口下限（dp）。 */
    private static final int MIN_WINDOW_HEIGHT_DP = 320;

    private final Context context;
    private final OverlayWindowController controller;
    private final AndroidOverlayWindowHost host;
    private final OverlayWindowAppStore appStore;
    private final OverlayWindowAppPicker picker;
    private final OverlayWindowWidgetStore widgetStore;
    private final OverlayWidgetPicker widgetPicker;
    /** 窗口 id → 那一个窗的画面编排（关窗时按 id 收回，不靠遍历视图树找）。 */
    private final Map<String, LiveScreenPresenter> presenters =
            new HashMap<String, LiveScreenPresenter>();
    private final Map<String, OverlayWidgetPresenter> widgetPresenters =
            new HashMap<String, OverlayWidgetPresenter>();

    /**
     * @param context 任意 Context；null 时本类全部动作安全空操作
     */
    public OverlayWindowWiring(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
        if (this.context == null) {
            this.host = null;
            this.controller = null;
            this.appStore = new OverlayWindowAppStore(null);
            this.picker = null;
            this.widgetStore = new OverlayWindowWidgetStore(null);
            this.widgetPicker = null;
            return;
        }
        int sdkInt = CapabilityGate.getInstance().sdkInt();
        this.host = new AndroidOverlayWindowHost(this.context, OverlayLayer.windowType(sdkInt));
        this.controller = new OverlayWindowController(host,
                StorageRepository.getInstance(this.context), sdkInt);
        this.appStore = OverlayWindowAppPicker.storeOf(this.context);
        this.picker = new OverlayWindowAppPicker(this.context, this.appStore);
        this.picker.setListener(new OverlayWindowAppPicker.Listener() {
            @Override
            public void onPicked(OverlayWindowAppSlot slot) {
                onAppPicked(slot);
            }
        });
        this.widgetStore = new OverlayWindowWidgetStore(SettingsStores.get(this.context));
        this.widgetPicker = new OverlayWidgetPicker(this.context, this.widgetStore);
        this.widgetPicker.setListener(new OverlayWidgetPicker.Listener() {
            @Override
            public void onPicked(WidgetProvider provider) {
                onWidgetPicked(provider);
            }
        });
    }

    /**
     * 算第 {@code index} 个窗口该摆在哪（纯函数，可单测）。
     *
     * <p>对角阶梯：{@code x = originX + step * index}，到右边界回卷到左边、
     * 纵向同理。回卷时用取模而不是夹取——夹取会让第 4 个之后的窗口全部叠在右下角，
     * 用户看到的就是「开了 6 个但只多出 3 个位置」。
     *
     * @param index  第几个窗口（0 起）
     * @param origin 起点坐标 {@code [x, y]}
     * @param step   每格的步长（像素），必须为正
     * @param limit  可用区域 {@code [maxX, maxY]}（窗口左上角的最大值），必须为正
     * @return {@code [x, y]}
     */
    public static int[] offsetFor(int index, int[] origin, int step, int[] limit) {
        if (origin == null || origin.length < 2 || limit == null || limit.length < 2) {
            return new int[]{0, 0};
        }
        int safeStep = step > 0 ? step : 1;
        int safeX = Math.max(0, origin[0]);
        int safeY = Math.max(0, origin[1]);
        int maxX = Math.max(1, limit[0]);
        int maxY = Math.max(1, limit[1]);
        int at = Math.max(0, index);
        int x = (safeX + safeStep * at) % maxX;
        int y = (safeY + safeStep * at) % maxY;
        return new int[]{x, y};
    }

    /**
     * 新开一个窗口；开不出来时弹一句人话。
     *
     * <p>坑位尺寸与起点都按当前屏幕算，不写死分辨率——三档屏（1080×600 / 1024×600 /
     * 1280×720）共用同一份逻辑。窗开出来之后立刻让它开始「活画面」。
     */
    public void openNew() {
        if (controller == null) {
            return;
        }
        if (controller.isFull()) {
            toast(context.getString(R.string.overlay_window_full, controller.limit()));
            return;
        }
        int[] size = windowSizePx();
        int[] origin = new int[]{stepPx() * 2, stepPx() * 4};
        int[] limit = screenLimit(size);
        int[] at = offsetFor(controller.count(), origin, stepPx(), limit);
        String title = titleFor();
        OverlayWindowStack.Result result = controller.open("app" + controller.count(), title,
                at[0], at[1], size[0], size[1]);
        if (!result.isOpened()) {
            toast(context.getString(R.string.overlay_window_failed));
            return;
        }
        attachView(result.window);
        toast(context.getString(R.string.overlay_window_opened,
                controller.count(), controller.limit()));
        if (appStore.current().isEmpty()) {
            controller.bringToFront(result.window.id);
        }
    }

    /**
     * 新窗口叫什么（纯取值，不参与状态）。
     *
     * <p>窗口标题跟内容走：已经选过应用就用应用名（在
     * {@link OverlayWindowView#setApp} 里覆盖），没选过时用「浮动窗口」。
     */
    private String titleFor() {
        return context.getString(R.string.overlay_window_title);
    }

    /** 把一个刚开出来的窗口接到它的根视图上，并启动它的活画面。 */
    private void attachView(OverlayWindowStack.Window window) {
        if (host == null) {
            return;
        }
        android.view.View root = host.rootOf(window.id);
        if (!(root instanceof android.widget.FrameLayout)) {
            Log.w(TAG, "no root view for " + window.id);
            return;
        }
        // 注册点放在这里的原因见 bindTierFollow 的注释——
        // 没开过窗就注册，等于白占一条回调；没注册就开窗，第一扇窗切档时不跟。
        bindTierFollow();
        OverlayWindowView view = new OverlayWindowView(context);
        view.setOrigin(window.x(), window.y());
        view.setApp(appStore.current());
        // 于是夜间（深色桌面上）它用日间那几个深灰字，压在自家深色底上几乎看不见。
        // 取色仍只有 PageNightMode 一个来源，本类不自己判日子。
        view.setDayNightMode(PageNightMode.mode());

        startLiveScreen(window.id, appStore.current().packageName(), view);
        view.setListener(listenerOf(window.id, view));
        ((android.widget.FrameLayout) root).addView(view,
                new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        // 加窗之后才建屏：屏幕与画面视图都要先真的挂上，量出来的尺寸才有意义
        presenters.get(window.id).start();
        view.focusContent();
    }

    /**
     * 给某个窗口装一台活画面编排，并把「建不了屏就改挂小部件」这条出路挂上去。
     *
     * 它需要窗口视图（拿那块容器）与窗口 id（建/收 {@link OverlayWidgetPresenter}），
     * 这两样只有装配层有。{@code LiveScreenPresenter} 因此不认识小部件那几个类。
     *
     * @param id      窗口标识
     * @param pkgName 窗里要显示的应用包名（可为空）
     * @param view    窗口视图
     */
    private void startLiveScreen(String id, String pkgName, OverlayWindowView view) {
        LiveScreenPresenter presenter = new LiveScreenPresenter(context, pkgName, view);
        presenter.setWidgetFallback(widgetFallbackOf(id, view));
        presenters.put(id, presenter);
        view.setScreenListener(new WindowScreenEvents(presenter));
    }

    /**
     *
     * <p>接手的判据只有一条：能力门 1023 放行（本机 API 19 起就有小部件机制）。
     * 接不了就返回 false，让 {@code LiveScreenPresenter} 落回原来的文案 +「整屏打开」——
     * <b>两条路都在，没有任何一档被删掉</b>。
     *
     * 窗宽高按「内容 + 外壳」重算，于是小部件四周只剩台面内边距（16dp），
     * 不再是一圈死黑（这是用户当面说的「难看」的主因）。
     *
     * @param id   窗口标识
     * @param view 窗口视图
     * @return 出路实现
     */
    private LiveScreenPresenter.WidgetFallback widgetFallbackOf(final String id,
                                                               final OverlayWindowView view) {
        return new LiveScreenPresenter.WidgetFallback() {
            @Override
            public boolean onLiveScreenUnavailable(String reason) {
                if (!FeatureAccess.canOpen(FeatureFlags.FEATURE_APPWIDGET_HOST,
                        CapabilityGate.getInstance())) {
                    return false;
                }
                android.widget.FrameLayout container = view.enterWidgetMode();
                if (container == null) {
                    return false;
                }
                OverlayWidgetPresenter previous = widgetPresenters.remove(id);
                if (previous != null) {
                    previous.release();
                }
                OverlayWidgetPresenter widget =
                        new OverlayWidgetPresenter(context, widgetStore, container);
                widget.setSizeListener(new OverlayWidgetPresenter.SizeListener() {
                    @Override
                    public int[] onContentSizeChanged(int naturalWidthPx, int naturalHeightPx) {
                        return resizeWindowToContent(id, naturalWidthPx, naturalHeightPx);
                    }

                    @Override
                    public void onContentPresenceChanged(boolean hasContent,
                                                         CharSequence message) {
                        view.setWidgetContentPresent(hasContent, message);
                    }

                    @Override
                    public void onTierAvailabilityChanged(boolean enabled) {
                        view.setActionEnabled(enabled);
                    }
                });
                widgetPresenters.put(id, widget);
                widget.start();
                view.focusContent();
                Log.i(TAG, "live screen unavailable (" + reason + "), widget tier engaged");
                return true;
            }
        };
    }

    /**
     *
     * <p><b>为什么允许改窗尺寸</b>：浮窗的内容是小部件，而小部件有它自己的自然尺寸
     * （{@code AppWidgetProviderInfo#minWidth/minHeight}）。窗固定 360×480dp 时，
     * 一个 2×2 的数字时钟（自然尺寸约 180×110dp）被硬撑到 344×380dp——
     * 字与间距一起变形，四周一圈死黑。改窗比拉小部件更对：<b>内容按原比例摆，
     * 窗跟着内容走</b>。
     *
     * <p><b>为什么要先等比缩一次再开窗</b>：自然尺寸可能比整块屏还大
     * （本机那个 MMS 小部件的自然尺寸是 440×440dp，而屏只有 384dp 高）。
     * 若直接按自然尺寸开窗，窗会被屏幕上限夹住、里面的空间比内容小，
     * 小部件再缩到放得下——于是左右留出两条黑边，正是要消灭的东西。
     * <b>先按屏幕上限把尺寸等比缩小，再拿缩小后的尺寸去开窗</b>，
     * 窗与内容正好吻合。
     *
     * <p>尺寸仍然要夹进屏幕可用区（否则窗会被顶出屏幕，关闭按钮点不到）。
     *
     * @param id              窗口标识
     * @param naturalWidthPx  小部件自然宽（px）
     * @param naturalHeightPx 小部件自然高（px）
     * @return 小部件<b>实际显示</b>的尺寸 {@code [宽, 高]}（px）；失败时返回 null
     */
    private int[] resizeWindowToContent(String id, int naturalWidthPx, int naturalHeightPx) {
        if (controller == null || naturalWidthPx <= 0 || naturalHeightPx <= 0) {
            return null;
        }
        OverlayWindowStack.Window window = findWindow(id);
        if (window == null) {
            return null;
        }
        int[] size = fitWindowToContentPx(naturalWidthPx, naturalHeightPx);
        controller.moveTo(id, window.x(), window.y(), size[0], size[1]);
        // 窗 = 内容 + 外壳，所以内容尺寸 = 窗尺寸 − 外壳尺寸。
        // 这里算的是<b>缩放后</b>的那一份，与窗用的是同一个数，不会出现黑边。
        return new int[]{size[0] - OverlayWindowChrome.chromeWidthPx(context),
                size[1] - OverlayWindowChrome.chromeHeightPx(context)};
    }

    /**
     * 「内容 + 外壳」算出的窗像素尺寸（已按屏幕上限等比缩放并夹紧）。
     *
     * <p>口径：<b>内容按自然尺寸等比缩到「屏幕允许的最大内容尺寸」以内</b>，
     * 窗 = 内容 + 外壳（左右各 16dp 台面内边距，上下标题栏 / 操作区 / 间距），
     * 最后整体夹进屏幕可用区。
     *
     * @param naturalWidthPx  小部件自然宽（px）
     * @param naturalHeightPx 小部件自然高（px）
     * @return {@code [窗宽, 窗高]}（px）
     */
    int[] fitWindowToContentPx(int naturalWidthPx, int naturalHeightPx) {
        int[] max = maxWindowPx();
        int[] maxContent = OverlayWindowChrome.maxStagePx(context, max[0], max[1]);
        int[] content = OverlayWindowChrome.fitInside(naturalWidthPx, naturalHeightPx,
                maxContent[0], maxContent[1]);
        int wantedWidth = content[0] + OverlayWindowChrome.chromeWidthPx(context);
        int wantedHeight = content[1] + OverlayWindowChrome.chromeHeightPx(context);
        return new int[]{Math.min(wantedWidth, max[0]), Math.min(wantedHeight, max[1])};
    }

    /**
     * 用户刚选定了一个应用：推给<b>所有</b>已开的窗口，每窗各自重起一块屏。
     *
     * <p>为什么是「所有」：几个浮窗装同一个应用（见 {@link OverlayWindowAppStore} 一个键读到底），
     * 只刷新当前那个会让其余窗还显示旧应用或空态，用户在同一屏上看到两种答案。
     */
    private void onAppPicked(OverlayWindowAppSlot slot) {
        if (slot == null || slot.isEmpty() || host == null) {
            return;
        }
        for (OverlayWindowStack.Window window : controller.windows()) {
            android.view.View root = host.rootOf(window.id);
            if (root instanceof android.widget.FrameLayout) {
                applyToChildren(window.id, (android.widget.FrameLayout) root, slot);
            }
        }
        toast(context.getString(R.string.overlay_window_picked, slot.displayName()));
    }

    /** 把新应用推给某个窗口根下的所有 {@link OverlayWindowView}，并让它的画面重起一轮。 */
    private void applyToChildren(String id, android.widget.FrameLayout root,
                                 OverlayWindowAppSlot slot) {
        for (int i = 0; i < root.getChildCount(); i++) {
            android.view.View child = root.getChildAt(i);
            if (child instanceof OverlayWindowView) {
                ((OverlayWindowView) child).setApp(slot);
            }
        }
        // 换应用＝先收旧屏再建新屏：同一个控制器改包名是不支持的（它构造期就把包名钉死了）
        LiveScreenPresenter previous = presenters.remove(id);
        if (previous != null) {
            previous.release();
        }
        OverlayWindowView view = findView(root);
        if (view == null) {
            return;
        }
        startLiveScreen(id, slot.packageName(), view);
        presenters.get(id).start();
    }

    /**
     *
     * <p>与选应用同一个口径：几块浮窗共存时只刷新当前那块，会让其余窗还显示旧的，
     * 用户在同一屏上看到两种答案。
     *
     * @param provider 新选中的提供方
     */
    private void onWidgetPicked(WidgetProvider provider) {
        if (provider == null || context == null) {
            return;
        }
        for (OverlayWidgetPresenter presenter : widgetPresenters.values()) {
            presenter.switchTo(provider);
        }
        toast(context.getString(R.string.overlay_window_widget_picked, provider.displayName()));
    }

    /**
     *
     * <p>弹层在 {@link OverlayWidgetPicker} 里，内容复用既有的
     * {@code desktop/WidgetPickerView}，本类只负责转发这一次点击。
     */
    public void openWidgetPicker() {
        if (widgetPicker != null) {
            widgetPicker.open();
        }
    }

    /** 在窗口根下找那个 {@link OverlayWindowView}（逐个比类型，不引新依赖）。 */
    private static OverlayWindowView findView(android.widget.FrameLayout root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            android.view.View child = root.getChildAt(i);
            if (child instanceof OverlayWindowView) {
                return (OverlayWindowView) child;
            }
        }
        return null;
    }


    /**
     * 浮窗跟档：切档时把**所有已开着的窗**按新档重刷一遍。
     *
     * 这个 Service 里的 {@code WindowManager} 窗口），<b>不在</b>
     * {@code desktop/LauncherTheme} 的换档链里，也<b>不在</b>工具箱那条链里——
     * 它是一条<b>自己跟自己</b>的链。改前档位只在建窗那一刻取一次
     * （{@link #attachView} 里的 {@code view.setDayNightMode(PageNightMode.mode())}），
     * 于是<b>浮窗开着切档，台面底一动不动</b>。
     *
     * 台面（正文容器）区域在<b>日档与夜档都是纯黑 rgb(0,0,0)</b>——
     * 规范写的「日档纯白 / 夜档纯黑」根本没兑现，
     * 日档浮窗就是一块**黑板**（界面上那行「点「选小部件」在这儿挂一个桌面小部件」
     * 是浅字压黑底，勉强能读，但台面本身不是规范底）。
     *
     * <p><b>为什么走 {@code ThemeApplier} 那一条链</b>：那是进程单例、
     * 桌面与工具箱都已经把「高德广播推来的当前档」喂给它
     * （{@code LauncherTheme} / {@code AmapThemeBridge}）。
     * 浮窗只要注册一条 {@link com.lykeke.launcher.theme.IThemeApplier.Listener}，
     * 就在<b>同一次切档</b>里收到通知——不新开第二条广播接收器
     * （两个接收器各刷一遍，顺序还不确定，中间那一帧会露出上一档的底）。
     *
     * <p><b>刷什么</b>：每扇窗的 {@link OverlayWindowView#setDayNightMode(int)}——
     * 它一处就把<b>台面底 + 我方自己的字色 + 按钮四态底 + 焦点框</b>全换了
     * （见该方法的类注释）。<b>第三方小部件的内容一个字都不碰</b>
     * （§8.10.3 合规红线：那是别的进程画的）。
     *
     * <p><b>为什么注册在「第一次开窗」而不是构造期</b>：本类可能被建出来却一个窗也没开
     * （服务起来、用户没点「新开浮动窗口」）。注册了却没窗，等于白占一条回调；
     * 而没注册就开窗，则第一扇窗切档时不跟。所以注册点放在<b>开窗那一刻</b>。
     */
    private void bindTierFollow() {
        if (tierBound) {
            return;
        }
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier == null) {
            return;
        }
        tierBound = true;
        applier.addListener(tierListener);
    }

    /** 切档回调：把每一扇窗按新档重刷。 */
    private final com.lykeke.launcher.theme.IThemeApplier.Listener tierListener =
            new com.lykeke.launcher.theme.IThemeApplier.Listener() {
                @Override
                public void onThemeChanged(com.lykeke.launcher.theme.ThemeColors colors) {
                    refreshTier();
                }
            };

    /**
     * 按当前档把<b>所有已开着的窗</b>重刷一遍（台面底 + 我方自己的字色）。
     *
     * <p>逐扇窗找它自己的 {@link OverlayWindowView} 再调 {@code setDayNightMode}——
     * 那一处是<b>窗这一层的唯一换档出口</b>，本类不另写一套上色逻辑
     * （两处各写一套迟早漂开）。
     *
     * <p>档位只问 {@link PageNightMode} 一处——那是进程内当前生效的那套色，
     * 随时读都是新的（与 {@code floatball/FloatBallMenuSkin} 同一口径）。
     */
    void refreshTier() {
        if (controller == null || host == null) {
            return;
        }
        int mode = PageNightMode.mode();
        for (OverlayWindowStack.Window window : controller.windows()) {
            android.view.View root = host.rootOf(window.id);
            if (!(root instanceof android.widget.FrameLayout)) {
                continue;
            }
            OverlayWindowView view = findView((android.widget.FrameLayout) root);
            if (view != null) {
                view.setDayNightMode(mode);
            }
        }
    }

    /** 是否已经注册了档位回调（避免重复注册）。 */
    private boolean tierBound;

    /**
     * 打开既有应用选择弹层（「选应用」那枚按钮走这里）。
     *
     * <p>弹层在 {@link OverlayWindowAppPicker} 里，内容复用既有的
     * {@code desktop/DockAppPickerView}，本类只负责转发这一次点击。
     */
    public void openAppPicker() {
        if (picker != null) {
            picker.open();
        }
    }

    /** 单个窗口的出口：关 / 拖 / 置顶 / 选应用 / 整屏打开。 */
    private OverlayWindowView.Listener listenerOf(final String id, final OverlayWindowView view) {
        return new OverlayWindowView.Listener() {
            @Override
            public void onCloseRequested() {
                // 窗口消失本身就是最好的反馈，不再补一声 Toast（关窗后用户正盯着它消失）
                if (findWindow(id) != null) {
                    controller.close(id);
                    releasePresenter(id);
                }
            }
            @Override
            public void onDrag(int x, int y) {
                OverlayWindowStack.Window window = findWindow(id);
                if (window == null) {
                    return;
                }
                int[] limit = screenLimit(new int[]{window.width(), window.height()});
                int clampedX = clamp(x, 0, limit[0]);
                int clampedY = clamp(y, 0, limit[1]);
                controller.moveTo(id, clampedX, clampedY, window.width(), window.height());
                view.setOrigin(clampedX, clampedY);
            }

            @Override
            public void onDragFinished() {
                // 位置在 onDrag 里已经逐帧落盘，这里不需要再写一次（与悬浮球「松手才落盘」相反：
                // 多窗口拖动时窗口不会跟手重绘，逐帧写不会拖慢；松手再写反而可能丢最后一次）
            }

            @Override
            public void onActivated() {
                controller.bringToFront(id);
            }

            @Override
            public void onPickAppRequested() {
                openAppPicker();
            }

            @Override
            public void onPickWidgetRequested() {
                openWidgetPicker();
            }

            @Override
            public void onOpenFullScreenRequested() {
                openTargetFullScreen();
            }
        };
    }

    /**
     * 把选中的应用整屏打开（两条降级路的共同退路）。
     *
     * <p><b>走既有出口</b>：{@code desktop/LauncherManager#launchApp} 是「从桌面启动应用」的
     * 唯一收口（最近任务历史也只在那一处记），本类不新造一条 {@code startActivity} 路径。
     *
     * <p><b>打不开要说人话</b>：应用被卸载 / 没有启动入口时，不静默失灵——
     * 提示一句「可能已被卸载」。
     */
    public void openTargetFullScreen() {
        OverlayWindowAppSlot slot = appStore.current();
        if (slot.isEmpty()) {
            // 还没选：把「选应用」这条路直接打开，别让用户对着按钮按确认键没反应
            openAppPicker();
            return;
        }
        boolean launched = LauncherManager.getInstance(context)
                .launchApp(context, slot.packageName(), null);
        if (!launched) {
            toast(context.getString(R.string.overlay_window_app_unavailable, slot.displayName()));
        }
    }

    /**
     * 收掉某个窗口的画面（幂等：没建过时是空操作）。
     *
     * 关窗时不还号，它会一路攒到系统拒绝分配为止。
     */
    private void releasePresenter(String id) {
        LiveScreenPresenter doomed = presenters.remove(id);
        if (doomed != null) {
            doomed.release();
        }
        OverlayWidgetPresenter widget = widgetPresenters.remove(id);
        if (widget != null) {
            widget.release();
        }
    }

    /** 关掉全部窗口并释放所有虚拟屏（服务销毁时调）。 */
    public void release() {
        // ThemeApplier 是进程单例，不摘的话它会一直钉住本类——
        // 服务销毁后用户改一次时段，就会把已经收掉的浮窗翻一遍配色。
        if (tierBound) {
            tierBound = false;
            com.lykeke.launcher.theme.ThemeApplier applier =
                    com.lykeke.launcher.theme.ThemeApplier.getInstance();
            if (applier != null) {
                applier.removeListener(tierListener);
            }
        }
        if (picker != null) {
            picker.close();
        }
        if (widgetPicker != null) {
            widgetPicker.close();
        }
        // 先收屏与小部件再摘窗：反过来会让虚拟屏短暂合成到一块已经被摘掉的 surface 上，
        // 小部件则会在已摘掉的窗口上继续收广播
        for (LiveScreenPresenter presenter : new HashMap<String, LiveScreenPresenter>(presenters)
                .values()) {
            presenter.release();
        }
        presenters.clear();
        for (OverlayWidgetPresenter widget : new HashMap<String, OverlayWidgetPresenter>(
                widgetPresenters).values()) {
            widget.release();
        }
        widgetPresenters.clear();
        if (controller != null) {
            controller.closeAll();
        }
        if (host != null) {
            host.removeAll();
        }
    }

    /** 当前窗口数（诊断与单测用）。 */
    public int count() {
        return controller == null ? 0 : controller.count();
    }

    /** 窗口栈（诊断与单测用）；没有控制器时返回空栈。 */
    public OverlayWindowController controller() {
        return controller;
    }

    /** 当前装的应用（诊断与单测用）。 */
    public OverlayWindowAppSlot currentApp() {
        return appStore.current();
    }

    /** 此刻还活着的画面编排数量（诊断用：应当与窗口数一致）。 */
    int liveScreenCount() {
        return presenters.size();
    }

    /** 此刻活着的小部件编排数量（诊断用：不超过窗口数）。 */
    int widgetPresenterCount() {
        return widgetPresenters.size();
    }

    // ---------------- 尺寸换算 ----------------

    /**
     * 新窗口的像素尺寸：默认 {@code 360×480dp}，但<b>永远不超过屏幕可用区</b>。
     *
     * <p><b>为什么必须夹一次</b>：车机屏三档（1080×600 / 1024×600 / 1280×720）在常见车机密度下
     * 都放得下 360×480dp，但只要密度一高（例如 320dpi 的调试机，逻辑只有 640×384dp），
     * 480dp 就比整块屏还高——窗口会被系统顶出屏幕，标题栏与「选应用」都点不到，
     * 关上它的唯一入口也随之消失。留一屏边距之后最坏情况也是「窗口占满屏幕」，仍可操作。
     */
    private int[] windowSizePx() {
        int[] max = maxWindowPx();
        int maxWidth = max[0];
        int maxHeight = max[1];
        return new int[]{Math.min(dp(WINDOW_WIDTH_DP), maxWidth),
                Math.min(dp(WINDOW_HEIGHT_DP), maxHeight)};
    }

    /** 屏幕可用区允许的最大窗尺寸（px）：屏幕尺寸减去一格阶梯步长。 */
    private int[] maxWindowPx() {
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int maxWidth = Math.max(dp(MIN_WINDOW_WIDTH_DP), metrics.widthPixels - 2 * stepPx());
        int maxHeight = Math.max(dp(MIN_WINDOW_HEIGHT_DP), metrics.heightPixels - 2 * stepPx());
        return new int[]{maxWidth, maxHeight};
    }

    /** 阶梯步长的像素值。 */
    private int stepPx() {
        return dp(CASCADE_STEP_DP);
    }

    /** 窗口左上角的最大值：屏幕尺寸减去窗口尺寸。 */
    private int[] screenLimit(int[] size) {
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return new int[]{
                Math.max(1, metrics.widthPixels - (size == null ? 0 : size[0])),
                Math.max(1, metrics.heightPixels - (size == null ? 0 : size[1]))};
    }

    /** 按 id 找窗口；找不到返回 null。 */
    private OverlayWindowStack.Window findWindow(String id) {
        java.util.List<OverlayWindowStack.Window> windows = controller.windows();
        for (OverlayWindowStack.Window window : windows) {
            if (window.id.equals(id)) {
                return window;
            }
        }
        return null;
    }

    private static int clamp(int value, int min, int max) {
        int high = Math.max(min, max);
        return Math.min(Math.max(value, min), high);
    }

    private void toast(CharSequence text) {
        if (context != null && text != null && text.length() > 0) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 画面区事件 → {@link LiveScreenPresenter} 的转发（一个薄适配，不掺逻辑）。
     *
     * <p>之所以要有它：{@link OverlayWindowView.ScreenListener} 是 UI 层的接口，
     * 不 import {@code pip}；{@link LiveScreenPresenter} 是编排层，两者都只认自己的词汇，
     * 换算是这一层唯一要做的事。
     */
    private static final class WindowScreenEvents implements OverlayWindowView.ScreenListener {

        private final LiveScreenPresenter presenter;

        WindowScreenEvents(LiveScreenPresenter presenter) {
            this.presenter = presenter;
        }

        @Override
        public void onSurfaceReady(android.view.SurfaceHolder holder) {
            presenter.onSurfaceReady(holder);
        }

        @Override
        public void onSurfaceGone() {
            presenter.onSurfaceGone();
        }

        @Override
        public void onTouch(int action, float localX, float localY) {
            presenter.onTouch(action, localX, localY);
        }
    }
}
