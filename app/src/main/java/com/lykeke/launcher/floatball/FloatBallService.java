package com.lykeke.launcher.floatball;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.GlobalActionBridge;
import com.lykeke.launcher.desktop.DockBarWindowApplier;
import com.lykeke.launcher.desktop.QuickActions;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.OverlayStack;
import com.lykeke.launcher.domain.OverlayStackRegistry;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.pet.PetWiring;

/**
 * 桌面悬浮球：全局悬浮窗口，常驻一颗气泡，点击展开菜单。
 *
 * 「回桌面 / 返回 / 最近任务」这三项挪到悬浮球上——这是本类存在的主要理由。
 * 三项全部依赖无障碍服务（系统级 HOME / BACK / RECENTS 只有
 * {@code AccessibilityService#performGlobalAction} 能做），因此统一走
 * {@link GlobalActionBridge}。服务没开时三项<b>一起置灰</b>并弹出开启路径：
 * 三项依赖的是同一把钥匙，只灰两项会让用户以为「回桌面不用开、返回要开」，
 * 找不到规律；置灰只压透明度、点击仍然响应并给出提示，所以「灰的」不等于「死的」。
 *
 * （56dp 高 / {@code bg_item_selector} / {@code textColor=@color/fg} / 16sp）。
 * 六项排成两列的高度算过：一列 6 项要 396dp，240dpi 的 1024×600 屏只有 400dp，
 * 加窗口偏移后必然超屏；两列后 204dp，320dpi 的 300dp 屏也放得下。
 *
 * 用户挪不动这颗球。现在拖动与点击的分流在 {@link FloatBallDragController}（越过系统
 * {@code getScaledTouchSlop()} 才算拖动，因此不会一拖就误触菜单），边界夹取与落点落盘在
 * {@link FloatBallLocator}（四边内缩含状态栏与导航栏，球拖不出去、压不到两条栏），
 * 菜单方位在 {@link FloatBallMenuPlacement}（气泡在四角都能往有空间的一侧展开）。
 * <b>无触摸屏的退路</b>是菜单最后一行「复位到右上角」：方向键走到底按确认即可归位。
 *
 * <p><b>常驻态窗口带 NOT_FOCUSABLE</b>，不与磁贴抢焦点；展开菜单时短暂接管焦点让旋钮能走完
 * 菜单，收起即还回去。悬浮窗权限（Android 6.0+）没开时记一条日志并自杀，不弹系统设置页骚扰用户。
 *
 * 220dp 宽、只处理落在自己身上的触摸，用户以为「点空白该有反应」。现在展开时给窗口加
 * {@code FLAG_WATCH_OUTSIDE_TOUCH}，由 {@link FloatBallOutsideTouch} 接
 * {@code ACTION_OUTSIDE} 调一次 {@link #resetToCorner()}；常驻态<b>不加</b>该标志、监听器也摘掉，
 * 否则悬浮球会抢走桌面所有触摸。
 *
 * 点空白 = <b>收起 + 复位到右上角</b>，与菜单项「复位到右上角」共用同一个实现，
 * 只差一声 Toast。复位会清掉落盘，因此下次冷启动也在右上角。
 *
 * {@code onCreate} 都会 {@link #start(Context)}（幂等），桌面 {@code onDestroy} 不再调
 * {@link #stop(Context)}。球是「置顶浮层」，存亡只由用户显式关闭（开放服务的
 * HIDE / TOGGLE）或系统回收决定，不跟某一个页面的生命周期绑。
 *
 * <p><b>没有内存泄漏风险</b>：本服务不持有任何 Activity——窗口用 {@code LayoutInflater.from(this)}
 * 以服务自身为 Context 充气，Toast / WindowManager 同样用服务 Context，落盘走进程级
 * {@code StorageRepository}。桌面那边的静态注入点（{@code KeyActionHost}）在桌面
 * {@code onDestroy} 里已 detach，与球的启停无关。
 */
public class FloatBallService extends Service {

    private static final String TAG = "FloatBall";

    /** 菜单展开宽度：两列 × 「最近任务」四个 16sp 汉字 + 两侧内边距，168dp 会挤断行。 */
    private static final int MENU_WIDTH_DP = 220;
    /** 导航项不可用时的视觉降级：半透明置灰。不新增色值，只压不透明度。 */
    private static final float DISABLED_ALPHA = 0.4f;
    /** 可用态的不透明度：与布局里未设 alpha 时的默认值一致。 */
    private static final float ENABLED_ALPHA = 1f;
    /**
     * 收起菜单到发全局动作之间的等待。
     *
     * <p>窗口标志位的变更由 WindowManager 异步生效：刚点完「返回」那一刻悬浮窗还在焦点上，
     * 立刻发 BACK 会打给自己。等一个窗口事务周期（120ms，远短于人能察觉的卡顿）再发，
     * 动作才落到菜单底下那个应用上。
     */
    private static final long NAV_DISPATCH_DELAY_MS = 120L;

    /** 当前在屏实例：TOGGLE 判定与降级复检的唯一真相源，服务自建自清。 */
    private static volatile FloatBallService instance;

    private WindowManager windowManager;
    private FrameLayout ballRoot;
    private FrameLayout bubble;
    private View menu;
    private WindowManager.LayoutParams windowParams;
    /** 全局动作要在菜单收起之后再发，用主线程 Handler 延后一个窗口事务周期。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean added;
    private boolean menuExpanded;
    /** 落点、边界、菜单方位全在它手里；Service 不再自己算坐标。 */
    private FloatBallLocator locator;
    /**
     *
     * <p>只挂一次、展开时 {@code setOnTouchListener}、收起时摘掉——常驻态留着它，
     * 配合 {@code FLAG_WATCH_OUTSIDE_TOUCH} 会让悬浮球抢走桌面所有触摸。
     */
    private final FloatBallOutsideTouch outsideTouch = new FloatBallOutsideTouch(
            new FloatBallOutsideTouch.Host() {
                @Override
                public void onOutsideTouch() {
                    resetToCorner();
                }
            });

    /**
     * 按用户开关拉起球；页面 {@code onCreate} 用这个入口。重复调用安全。
     *
     * 所以先问 {@link FloatBallSwitch#isEnabled(Context)}，关着就什么都不做。
     * 真的要打开请走 {@link #setEnabled(Context, boolean)}。
     */
    public static void start(Context context) {
        FloatBallSwitch.startIfWanted(context);
    }

    /**
     * 用户显式开关球（开放服务的显示 / 隐藏 / 切换三条广播的唯一出口）。
     *
     * <p>先把选择落盘，再启停服务：熄火断电时「用户关掉了」这件事不能丢，
     * 否则下次进工具箱球又冒出来。开着且球已在屏时启动是幂等的，不会多一个窗口。
     *
     * @param context 任意 Context
     * @param enabled true 表示以后都要球；false 表示以后都不要
     */
    public static void setEnabled(Context context, boolean enabled) {
        FloatBallSwitch.apply(context, enabled);
    }

    /** 球此刻是否真在屏上：服务没起、窗口没加上、已销毁都算不在屏。 */
    public static boolean isShowing() {
        FloatBallService current = instance;
        return current != null && current.added;
    }

    /**
     * 用户是否开着球（落盘的开关值）。
     *
     * <p>开放服务的 TOGGLE 要按「用户的意图」翻转，而不是按「球此刻在不在屏」翻转：
     * 球可能因为没悬浮窗权限 / 被系统回收而暂时不在屏，那时按在屏与否翻转会让用户
     * 点一次关不掉、点两次才关掉。
     */
    public static boolean isEnabled(Context context) {
        return FloatBallSwitch.isEnabled(context);
    }

    /**
     *
     * <p>为什么需要它：常驻窗口带 {@code FLAG_NOT_FOCUSABLE}，收不到按键；而菜单里的
     * 「切换成小宠物」正是外观切换在无触摸屏下的唯一入口。本入口让方控按键与点气泡
     * 走<b>同一条</b>路（{@link #toggleMenu()}，方法体一行未改）。
     *
     * <p>三条安全边界（不建球 / 不崩 / 不改菜单行为）的说明与实现都在
     * {@link FloatBallMenuEntry#toggle()}。调用方都已在主线程，故这里不另投 {@code post}。
     *
     * @param context 任意 Context；本轮不参与判定，允许 null
     * @return true 表示真的翻了一次菜单；false 表示球不在屏（服务没起 / 用户关掉 / 窗口被摘）
     */
    public static boolean showMenu(Context context) {
        return FloatBallMenuEntry.toggle(instance);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (!hasOverlayPermission()) {
            // 此前这里只记一条日志就 stopSelf——用户看到的是「桌宠跟悬浮球一起没了」，
            // 并且给他一条能走的路（悬浮球与桌宠共用一个服务，提示里两样都说到）。
            AppLog.w(TAG, "no overlay permission, ask user to grant");
            FloatBallPermissionPrompt.offer(this, new Runnable() {
                @Override
                public void run() {
                    stopSelf();
                }
            });
            return;
        }
        addBall();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 已经在屏上就什么都不做；start 重复调用不应再加一个窗口
        return START_NOT_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 换分辨率 / 转屏：旧像素落点可能已经在屏外，按新尺寸重新夹一次
        if (locator != null) {
            locator.onScreenChanged();
        }
    }

    @Override
    public void onDestroy() {
        // 待发的全局动作会引用已销毁的 Context，销毁时一律摘掉
        mainHandler.removeCallbacksAndMessages(null);
        if (autoHide != null) {
            autoHide.release();
        }
        if (pet != null) {
            pet.detach();
        }
        // 服务没了它们还在屏上就是「关不掉的鬼窗口」。release 幂等，没开过窗口时是空操作。
        if (overlayWindows != null) {
            overlayWindows.release();
        }
        if (added && ballRoot != null) {
            // 之后任何一次重排都会去动一个不属于本窗口管理器的视图。
            OverlayStackRegistry.detach(OverlayStack.Slot.FLOAT_BALL);
            try {
                windowManager.removeView(ballRoot);
            } catch (Exception e) {
                Log.w(TAG, "remove view failed", e);
            }
            added = false;
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- 窗口与交互 ----------------

    private boolean hasOverlayPermission() {
        // 走 OverlayPermission：API 23 的方法引用关在独立类里，API 19 的 Dalvik
        return OverlayPermission.canDrawOverlays(this);
    }

    private void addBall() {
        ballRoot = (FrameLayout) LayoutInflater.from(this).inflate(R.layout.layout_float_ball, null);
        bubble = (FrameLayout) ballRoot.findViewById(R.id.float_ball_bubble);
        menu = ballRoot.findViewById(R.id.float_ball_menu);
        windowParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                OverlayWindowType.ofCurrent(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // 旧代码用 TOP|RIGHT（x 是「距右边缘」），拖动位移得反着算、边界也要跟着镜像，容易错。
        windowParams.gravity = Gravity.TOP | Gravity.LEFT;
        // 否则首帧会拿工具球的尺寸去夹边界，宠物态会露出一角。
        pet = new PetWiring(this, windowParams, wireFacts());
        pet.attach();
        locator = new FloatBallLocator(this, windowManager, ballRoot, bubble, windowParams,
                // 而本类贴着单文件 500 行门槛。
                this::onBallLongPress);
        locator.restore();
        try {
            windowManager.addView(ballRoot, windowParams);
            added = true;
            locator.attach();
        } catch (Exception e) {
            Log.w(TAG, "add view failed", e);
            stopSelf();
            return;
        }
        // 登记时它本来就在最上，因此这一次登记不会重挂任何窗口。
        OverlayStackRegistry.attach(OverlayStack.Slot.FLOAT_BALL, new BallHook());
        wireAfterAttach();
    }

    /**
     *
     * <p>空调条 / 面板后挂上来时，栈会要求球重挂到最前——球是「永远够得着的唯一入口」，
     *
     * <p>重挂只动窗口的挂载次序，<b>不重建视图、不重置落点、不收起菜单</b>：
     * {@code windowParams} 里此刻正是展开态该有的宽高与标志位，原样交回去即可。
     * 球不在屏（服务已销毁）或窗口被系统摘走时静默收尾，层序只是可视效果。
     */
    private final class BallHook implements OverlayStackRegistry.Window {

        @Override
        public void restack() {
            if (!added || ballRoot == null || windowManager == null) {
                return;
            }
            try {
                windowManager.removeView(ballRoot);
                windowManager.addView(ballRoot, windowParams);
            } catch (RuntimeException e) {
                AppLog.w(TAG, "悬浮球层序重排失败", e);
            }
        }
    }

    /**
     *
     * <p>抽出前后语义逐句相同，只是把「挂上之后才该做的事」收成一个方法：
     * 交互与显隐、菜单按键抢答器、48dp 触摸热区（含首帧后重夹一次）。
     */
    private void wireAfterAttach() {
        wireActions();
        wireAutoHide();
        // 作为抢答器接到根视图的按键链最前面（与桌宠方向键通路共存，见 FloatBallMenuKey）。
        if (pet != null) {
            pet.bindMenuGate(FloatBallMenuKey.listenerFor(menuKeyHost()));
        }
        // 多出来那一圈由 TouchDelegate 转发给球；贴右边缘时球的位置与改动前逐像素相同
        FloatBallTouchArea.attach(ballRoot, bubble, touchSizePx());
        // 首帧布局完成后气泡才有真实宽高，此时重夹一次，位置才真正停对
        ballRoot.post(new Runnable() {
            @Override
            public void run() {
                if (added) {
                    FloatBallTouchArea.attach(ballRoot, bubble, touchSizePx());
                    locator.settle();
                }
            }
        });
    }


    /** 智能显隐的接线（挂前台节拍 + 按开关落态；判定与探测器都在那一格里）。 */
    private FloatBallAutoHideWiring autoHide;

    /**
     * 接上智能显隐（挂前台节拍、按落盘开关先落一次态）。
     *
     * <p>要不要显示、探测器建不建、默认桌面怎么判，全在 {@link FloatBallAutoHideWiring}：
     * 那是「球该不该在屏上」的一整件事，与「球怎么画、怎么拖」分属两格。
     */
    private void wireAutoHide() {
        autoHide = new FloatBallAutoHideWiring(this, windowManager, ballRoot, windowParams);
        autoHide.install();
        // 工具箱弹层打开时球临时隐藏（连触摸一起让），关闭时按用户自己的档回来。
        // 落点一个字节都不改，只改「此刻在不在屏上」。
        FloatBallYield.setListener(new FloatBallYield.Listener() {
            @Override
            public void onYieldChanged(boolean yield) {
                if (autoHide != null) {
                    autoHide.applyYield(yield);
                }
            }
        });
    }

    private void wireActions() {
        wireNavigation();
        wireAppActions();
        bubble.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pet != null) {
                    pet.onUserTouched();
                }
                toggleMenu();
            }
        });
        // 拖动与点击的唯一分流点：越过系统 slop 才算拖动，因此拖动不会顺手弹出菜单
        bubble.setOnTouchListener(new FloatBallDragController(bubble,
                FloatBallDragController.touchSlopOf(bubble), locator));
        // OnTouchListener 吃掉了 ACTION_DOWN，View.onTouchEvent 不会再跑，
        // performLongClick 永远不会被调到；真正生效的长按只有 FloatBallDragController 那一条。
        // 两条长按通路同时存在正是本工程反复出过的问题（两套计时各触发一次），故删掉多余那条。
        // 菜单展开时窗口可获焦，BACK 收起而不是让焦点跑到别处。
        // 否则方控把菜单叫出来之后就收不回去（展开态按键全落在这个窗口上，桌面收不到）。
        FloatBallMenuKey.bind(menu, menuKeyHost());
        wirePet();
    }

    /** 把按键与外观这两条桌宠出口接上（实现全在 {@code pet/PetWiring}）。 */
    private void wirePet() {
        if (pet != null) {
            pet.attach();
        }
    }

    /**
     *
     * <p>实现在 {@link FloatBallMenuFacts}——与 {@code PetFacts} 同一处置：
     * 匿名内部类要占本类十行，而本类贴着单文件门槛。
     */
    private FloatBallMenuKey.Host menuKeyHost() {
        return new FloatBallMenuFacts(this);
    }

    /**
     * 服务侧提供给桌宠的窗口与菜单事实。
     *
     * <p>拆成两截只为单函数行数门槛：前半截是「窗口与气泡在哪」，
     * 后半截是「怎么挪、怎么重挂」。两截拼起来才是完整的 {@link PetWiring.Host}。
     */
    private PetWiring.Host wireFacts() {
        return new PetFacts(this);
    }

    /** 气泡尺寸变了（工具球 36dp / 宠物 61dp）：等一帧后重夹，否则宠物会露出一角。 */
    void settlePosition() {
        if (locator == null || ballRoot == null) {
            return;
        }
        ballRoot.post(new Runnable() {
            @Override
            public void run() {
                if (added) {
                    locator.settle();
                }
            }
        });
    }

    /** 桌宠全部接线；工具球档时它内部不建任何桌宠视图。 */
    private PetWiring pet;

    /** 切换外观：菜单项「切换成小宠物 / 切换成工具球」的唯一入口。 */
    private void switchAppearance() {
        if (pet != null) {
            pet.toggleAppearance();
        }
    }

    /**
     *
     * <p><b>为什么改</b>：用户实报「长按悬浮球没弹出菜单」。此前长按走的是
     * {@code switchAppearance()}——它确实生效了，但效果只是球悄悄换了一身皮，
     * 屏幕上没有任何菜单出现，用户看到的就是「长按没反应」。长按在用户心里是
     * 「把这颗球能做的事列出来」，而菜单里正好有「切换成小宠物」，切换并没有被拿掉，
     * 只是回到了它本该在的位置。一个手势只做一件事：不同时切外观又开菜单。
     */
    void onBallLongPress() {
        if (pet != null) {
            pet.onUserTouched();    // 长按也算「用户还在」：休眠态立刻醒
        }
        Log.i(TAG, "bubble long press -> expand menu");
        expandMenu();
    }

    // ---------------- 桌宠要的窗口事实（转发目标，见 PetFacts） ----------------

    /** 窗口根视图。 */
    View ballRoot() {
        return ballRoot;
    }

    /** 气泡子视图。 */
    View bubbleView() {
        return bubble;
    }

    /** 菜单是否展开。 */
    boolean menuIsExpanded() {
        return menuExpanded;
    }

    /** 窗口是否已挂上。 */
    boolean windowAdded() {
        return added;
    }

    /** 窗口管理器（桌宠重挂窗口时要用）。 */
    WindowManager windowManagerRef() {
        return windowManager;
    }

    /** 当前窗口参数对象。 */
    WindowManager.LayoutParams windowParamsRef() {
        return windowParams;
    }

    /** 把桌宠挪一段位移并落盘：与手指拖动同一条出口（夹边界 / 写窗口 / 落盘都在 locator）。 */
    void moveBy(int dx, int dy) {
        if (locator == null) {
            return;
        }
        locator.onDrag(locator.originX() + dx, locator.originY() + dy);
        locator.onDragFinished();
    }

    /** 展开菜单（桌宠确认键的出口）。 */
    void expandMenuForPet() {
        expandMenu();
    }

    /** 屏幕密度（桌宠把 16dp 步长换成像素）。 */
    float density() {
        return getResources().getDisplayMetrics().density;
    }

    /**
     *
     * <p>只在这一个方法里读，热区尺寸的唯一真相源就是那条 dimen。</p>
     */
    private int touchSizePx() {
        return getResources().getDimensionPixelSize(R.dimen.float_ball_touch_size);
    }

    /** 导航三项：回桌面 / 返回 / 最近任务，全都需要无障碍服务。 */
    private void wireNavigation() {
        // 「回桌面」的三条路（含「本应用是默认桌面」那条不要授权的）收在 HomeAction 里，
        // 判定纯函数在 ReturnBallPolicy（差距表 #30）
        HomeAction.bind(homeHost(), ballRoot, R.id.item_home);
        bindNavItem(R.id.item_back, GlobalActionBridge.ACTION_BACK);
        bindNavItem(R.id.item_recents, GlobalActionBridge.ACTION_RECENTS);
    }

    /**
     *
     * <p><b>底、焦点底、字色三样在同一次切档里换完</b>——
     * 换一半就是半档状态（白底白字、黑底黑字）。实现全在
     * {@link FloatBallMenuSkin}，本类只管「什么时候换」。
     *
     * <p><b>为什么在展开时刷</b>：菜单收起时不可见；而且展开那一刻它才有尺寸，
     * {@code applyOpaqueGlassPanel} 自己会等一次布局回来再铺（0×0 那一次铺底直接取消）。
     */
    private void applyMenuSkin() {
        FloatBallMenuSkin.apply(menu);
    }

    /** 给 {@link HomeAction} 的宿主出口：收菜单 + 延后发动作 + 跳无障碍设置，全是已有实现。 */
    private HomeAction.Host homeHost() {
        return new HomeAction.Host() {
            @Override
            public void collapseMenu() {
                FloatBallService.this.collapseMenu();
            }

            @Override
            public void dispatchNavLater(int action) {
                FloatBallService.this.dispatchNavLater(action);
            }

            @Override
            public void openAccessibilitySettings() {
                AccessibilitySettingsOpener.open(FloatBallService.this);
            }
        };
    }

    private void wireAppActions() {
        bindAndCollapse(R.id.item_drawer, () -> QuickActions.launchMusic(FloatBallService.this));
        bindAndCollapse(R.id.item_task, () -> QuickActions.launchCamera360(FloatBallService.this));
        bindAndCollapse(R.id.item_close, () -> QuickActions.launchToolbox(FloatBallService.this));
        // 复位：resetAnchor 自己只做复位 + Toast，菜单由 bindAndCollapse 在其后收起
        bindAndCollapse(R.id.item_reset_anchor, this::resetAnchor);
        // 切完不收起菜单——用户可能只是想看看换过去什么样，再切回来。
        bindItem(R.id.item_appearance, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance();
            }
        });
        // 上限、位置、落盘全在 OverlayWindowWiring 里，本服务只负责转发这一次点击。
        // 顺序与改前逐字一致：collapseMenu() 在前，openNew() 在后。
        bindItem(R.id.item_overlay_window, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                OverlayWindowWiring windows = overlayWindow();
                collapseMenu();
                windows.openNew();
            }
        });
    }

    /**
     * 绑定一个「先做动作、再收起菜单」的菜单项（音乐 / 360 环视 / 工具箱 / 复位四项）。
     *
     * <p>顺序与逐项写匿名类时一致：动作先跑，{@code collapseMenu()} 后跑。
     * 复位项也是这样（{@link #resetAnchor()} 自己只做复位 + Toast，不收菜单）。
     */
    private void bindAndCollapse(int id, final Runnable action) {
        bindItem(id, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
                collapseMenu();
            }
        });
    }

    private OverlayWindowWiring overlayWindows;

    /** 取（必要时建）多浮动窗口的装配：只有真正点开时才建，出厂态不进构造路径。 */
    private OverlayWindowWiring overlayWindow() {
        if (overlayWindows == null) {
            overlayWindows = new OverlayWindowWiring(FloatBallService.this);
        }
        return overlayWindows;
    }

    /**
     *
     * <p><b>为什么菜单里必须有这一项</b>：拖动只有触摸能做，而本工程要求全部功能
     * 都能用方向键走完。球一旦被拖到挡路的地方，没有触摸屏的车机就再也挪不回去——
     * 这一项是那条退路的唯一入口，所以它落在菜单里、参与焦点链，而不是挂在气泡长按上。</p>
     *
     * {@link #resetToCorner()}，区别只有一条——菜单项弹一声 Toast，点空白不弹。
     * 复位同时清掉落盘：下次冷启动也回右上角，不会「复位完重启又跳回老位置」。</p>
     */
    private void resetAnchor() {
        resetToCorner();
        Toast.makeText(this, R.string.float_ball_anchor_reset_done, Toast.LENGTH_SHORT).show();
    }

    /**
     * 收起菜单并复位到右上角（两条入口共用的唯一实现）。
     *
     * 用户否掉了——点空白是个「我不想在这个位置操作了」的收手动作，球回右上角才是预期。</p>
     *
     * <p><b>顺序不能反</b>：{@link #collapseMenu()} 内部会调
     * {@code locator.restoreCollapsed()} 把球还原到「展开前那个落点」，随后
     * {@link FloatBallLocator#reset()} 才把它覆盖成右上角。反过来先 reset 再 collapse，
     * restoreCollapsed 会把右上角又盖回老位置——看起来就是「复位没生效」。</p>
     */
    private void resetToCorner() {
        collapseMenu();
        if (locator != null) {
            locator.reset();
        }
    }

    /**
     * 绑定一个导航项：服务不可用时只弹开启路径，不发动作。
     *
     * <p>点了先收起菜单再发动作：动作要落到菜单底下的那个窗口上，悬浮窗还占着焦点时
     * 发出去等于把 BACK 打给自己，所以还留了 {@link #NAV_DISPATCH_DELAY_MS} 的间隔。
     */
    private void bindNavItem(int id, final int action) {
        bindItem(id, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!GlobalActionBridge.isAvailable()) {
                    String name = getString(R.string.global_action_title);
                    AccessibilitySettingsOpener.announceAndOpen(FloatBallService.this,
                            ExitFallbackPolicy.blockedHint(name), name);
                    return;
                }
                collapseMenu();
                dispatchNavLater(action);
            }
        });
    }

    /** 菜单收起后延后一个窗口事务周期再发动作，让悬浮窗先让出焦点。 */
    private void dispatchNavLater(final int action) {
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!GlobalActionBridge.deliver(action)) {
                    Toast.makeText(FloatBallService.this, R.string.float_ball_action_failed,
                            Toast.LENGTH_SHORT).show();
                }
            }
        }, NAV_DISPATCH_DELAY_MS);
    }

    /**
     * 把监听器挂到菜单项上。
     *
     * 里各写一份，现收到这里一处；两条入口的可见行为逐字不变。
     */
    private void bindItem(int id, View.OnClickListener listener) {
        View item = ballRoot.findViewById(id);
        if (item != null) {
            item.setOnClickListener(listener);
        }
    }

    /**
     * 按当下无障碍授权态刷新三项导航项的外观。
     *
     * <p>每次展开菜单都刷新一次：用户可能刚从系统设置里开了开关回来，菜单必须立刻跟上，
     * 而不是等悬浮球重启。
     *
     * 它不是默认桌面就真的做不到，而回桌面在本应用是默认桌面时还有「拉自己的桌面 Intent」
     * 这一条不要授权的路。所以那一项走 {@link ReturnBallPolicy#shouldDimReturnHome}，
     * 另两项仍只看无障碍服务。
     */
    private void refreshNavAvailability() {
        boolean ready = GlobalActionBridge.isAvailable();
        applyNavState(R.id.item_home, !ReturnBallPolicy.shouldDimReturnHome(
                ReturnBallPolicy.returnHomePath(ready, HomeAction.isDefaultHome(this))));
        // 返回 / 最近任务没有不要授权的替代路：没开就置灰，点下去给「说明 + 一键跳设置」
        boolean blocked = ExitFallbackPolicy.navActionsBlocked(ready);
        applyNavState(R.id.item_back, !blocked);
        applyNavState(R.id.item_recents, !blocked);
    }

    /** 单个导航项的可用 / 不可用外观；不可用只压透明度，不换背景、不改文字。 */
    private void applyNavState(int id, boolean ready) {
        View item = ballRoot.findViewById(id);
        if (item == null) {
            return;
        }
        item.setAlpha(ready ? ENABLED_ALPHA : DISABLED_ALPHA);
    }

    /**
     *
     * <p>每次展开菜单都刷一次——用户可能刚长按切过，菜单里那行必须立刻跟上，
     * 否则显示的文字与实际相反。实现只一处，见 {@link PetWiring#refreshMenuLabel()}。
     */
    private void refreshAppearanceLabel() {
        if (pet != null) {
            pet.refreshMenuLabel();
        }
    }

    /**
     *
     * <p>包内可见是为了让 {@link FloatBallMenuEntry} 能叫到它——与 {@code settlePosition} /
     * {@code expandMenuForPet} 同一处置。<b>方法体一个字没动</b>：开合语义仍在这里，
     * 外部入口只是「取实例 → 判在屏 → 转发」。
     */
    void toggleMenu() {
        if (menuExpanded) {
            collapseMenu();
        } else {
            expandMenu();
        }
    }

    /**
     * 展开：菜单可见 + 窗口可获焦 + 焦点落第一项，旋钮即可遍历。
     *
     * {@code focusableInTouchMode}（触摸模式下 {@code dispatchKeyEvent} 要求子树持有焦点，
     * 否则整棵树收不到按键），菜单项同样开（否则 {@code requestFocus} 不生效、方向键遍历不到）。
     */
    private void expandMenu() {
        if (menu == null || locator == null) {
            return;
        }
        // locator.rememberCollapsed() 的回滚点覆盖成「菜单展开后那个位置」，
        // 收起时球就回不到用户拖好的落点。开合翻转仍是 toggleMenu() 的事。
        if (menuExpanded) {
            return;
        }
        refreshNavAvailability();
        refreshAppearanceLabel();
        // （§6.2：日间纯黑 / 夜间纯白）。
        //
        // 改前每一行的底都是布局里写死的 `@drawable/bg_item_selector`，
        // 焦点支取旧的 `focus_border`（#38BDF8 高饱和蓝）——
        //
        // 悬浮球是**独立浮窗**，不在 `LauncherTheme` 的换档链里，
        // 所以焦点底要在这里自己按当前档切。
        // 恒深的硬玻璃，不分档、没有模糊底与折射）与**行字色**
        // （改前写死 `@color/fg` 近白，换成按档的浅底之后日间档会白字压白底）
        // 也在同一次切档里换掉。
        applyMenuSkin();
        locator.rememberCollapsed();
        menu.setVisibility(View.VISIBLE);
        FloatBallMenuKey.enableKeyFocus(ballRoot);
        // 所以展开时摘掉、收起时重挂（restoreCollapsed 之后）。
        FloatBallTouchArea.detach(ballRoot);
        windowParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        // 只在这一刻加，收起时立刻清掉（见 collapseMenu），常驻态一个触摸都不多听。
        windowParams.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        int density = (int) (getResources().getDisplayMetrics().density + 0.5f);
        // 这里只把菜单那一列的宽交出去。改前写成 windowParams.width = 菜单宽，
        // 于是气泡被挤在同一块矩形里、整块盖住——详见 FloatBallLocator#placeExpanded。
        int menuWidth = MENU_WIDTH_DP * density;
        locator.placeExpanded(menu, menuWidth);
        windowManager.updateViewLayout(ballRoot, windowParams);
        watchOutside(true);
        // 浮窗成为焦点窗口后，系统按「它」的标志位决定两条栏的可见性：菜单展开时窗口从
        // NOT_FOCUSABLE 变成可获焦，系统栏会在这一刻弹回来。给浮窗贴上同一组沉浸式标志位
        // （唯一实现在 DockBarWindowApplier，不在这里写第二份）。
        DockBarWindowApplier.applyImmersiveTo(ballRoot);
        View firstItem = ballRoot.findViewById(R.id.item_home);
        if (firstItem != null) {
            firstItem.requestFocus();
        }
        menuExpanded = true;
    }

    /**
     * 收起：还原常驻态（不抢焦点、宽度自适应气泡、回到拖好的落点）。
     *
     * 与 {@code toggleMenu} 同一处置，<b>方法体一个字没动</b>。
     */
    void collapseMenu() {
        if (menu == null || locator == null) {
            return;
        }
        // 留着监听器的常驻态会把桌面触摸全抢走。
        watchOutside(false);
        menu.setVisibility(View.GONE);
        windowParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        windowParams.flags &= ~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        // 宽高都由 FloatBallLocator.restoreCollapsed 一起还原成 WRAP_CONTENT：
        locator.restoreCollapsed();
        windowManager.updateViewLayout(ballRoot, windowParams);
        // 收起后浮窗不再是焦点窗口，标志位留着不产生副作用；桌面的基类会在焦点回来时重贴
        menuExpanded = false;
        // 等一帧再挂：此刻根视图的实测宽还是菜单宽，挂上去的会是一块比窗口还大的矩形。
        ballRoot.post(new Runnable() {
            @Override
            public void run() {
                if (added && !menuExpanded) {
                    FloatBallTouchArea.attach(ballRoot, bubble, touchSizePx());
                }
            }
        });
    }

    /**
     *
     * <p>监听器挂在窗口根视图上：{@code ACTION_OUTSIDE} 发给的是窗口本身，
     * 也不经过任何子视图的命中判定，所以挂在根上最稳。收起时传 {@code null} 摘掉——
     * 气泡自己的拖动监听在 {@code bubble} 上，两者不是同一条通道，互不影响。
     *
     * @param watch true 挂上（菜单展开），false 摘掉（常驻态）
     */
    private void watchOutside(boolean watch) {
        if (ballRoot == null) {
            return;
        }
        ballRoot.setOnTouchListener(watch ? outsideTouch : null);
    }
}
