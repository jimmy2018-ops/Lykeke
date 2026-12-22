package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;

/**
 *
 * {@code LauncherActivity} 从 498 行涨到 550 行，撞穿单文件 500 行门槛。
 * 这一块（层清单 → {@link LauncherBackRouter} → 返回钮显隐）是<b>成规模的一整件事</b>，
 * 且与桌面的其它职责（视图组装、Dock、全屏页、日夜）没有耦合，抽出来最干净。
 *
 * <p><b>层清单只有一份</b>：{@link #handleBack()} 与 {@link #hasOpenLayer()} 都问
 * 同一个 {@link LauncherBackRouter}。上一版把它们分在两处（路由一份、显隐一份），
 * 结果是「按钮亮着按了没反应」与「有浮层却找不到返回」这类只在特定顺序下复现的问题。
 *
 * <p><b>返回钮的显隐跟着层清单走</b>：主屏（没有任何可收的层）时按钮 {@code GONE}——
 * 车机主屏不该常驻一个永远用不到的返回目标。每次层状态可能变化之后调
 * {@link #syncBackButton()}，判据由 {@link #hasOpenLayer()} 现算，不缓存。
 *
 * <p>分层：UI 表现层内部接线，不 import domain / data，不落盘、不判系统版本。
 * 业务出口仍是 {@link INavBarController#goBack()} / {@code goHome()}，
 * 本类只是把「有几层、按哪一层」翻译给那个出口。
 */
final class LauncherNavigation {

    /**
     * 浮层收起动画的落地余量（毫秒）。
     *
     * <p>取 {@code MotionSpec} 里最长的那一档（面板下沉）再加一点余量：
     * 早于它就还没置 {@code GONE}，晚太多则按钮亮着的时长肉眼可见。
     * 无动画时这个延后只是白等 320ms 后读到同一状态，没有副作用。
     */
    private static final long SYNC_AFTER_MOTION_MS = 320L;

    private final Activity activity;
    private final FrameLayout root;
    private final INavBarController controller;

    /** 各叠加层的判定与关闭动作提供者（由宿主实现，见 {@link #Layers})。 */
    private final LayerSource layers;

    private NavTouchHost navTouchHost;

    /**
     *
     * <p><b>为什么在这里</b>：它要的是「根容器 + 本类的 handleBack」两样东西，两样都在本类手上。
     * 放在宿主（{@code LauncherActivity}）里会让那个已贴 500 行门槛的类再多三行字段与两处调用；
     * 放在这里，宿主只剩 dispatchTouchEvent 里一句转发。
     */
    private DesktopEdgeBackGesture edgeBack;

    /**
     * 层清单来源：宿主把各层的「开着吗 / 关掉它」递进来，本类不认视图类型。
     *
     * <p>与 {@link LauncherBackRouter.Layers} 一一对应，只是把「宿主自己」换成「任意实现」，
     * 于是本类能被单测替换成假实现。
     */
    interface LayerSource {
        LauncherBackRouter.Layers layers();
    }

    /**
     * @param activity   宿主桌面（取 density 与文案）
     * @param root       根容器（返回钮在里面）
     * @param controller 导航动作出口
     * @param layers     层清单来源
     */
    LauncherNavigation(Activity activity, FrameLayout root, INavBarController controller,
                       LayerSource layers) {
        this.activity = activity;
        this.root = root;
        this.controller = controller;
        this.layers = layers;
    }

    /** 装配返回钮；没有按钮就什么都不做（不抛异常）。 */
    void wire() {
        navTouchHost = NavTouchHost.attach(activity, root, controller);
        if (navTouchHost != null) {
            navTouchHost.setOverlayProbe(this::hasOpenLayer);
        }
        edgeBack = DesktopEdgeBackGesture.create(root, new DesktopEdgeBackGesture.Target() {
            @Override
            public boolean onEdgeBack() {
                return handleBack();
            }
        });
    }

    /**
     *
     * <p>由宿主的 {@code dispatchTouchEvent} 转发；返回 true 表示这一笔已被当返回处理。
     *
     * @param event 触摸事件
     * @return true 表示已收掉一层
     */
    boolean dispatchEdgeBack(android.view.MotionEvent event) {
        return edgeBack != null && edgeBack.onDispatchTouchEvent(event);
    }

    /**
     * 统一的 BACK 策略：从内到外收起一层。
     *
     * @return true 表示被某一层消费（调用方应吞掉按键）
     */
    boolean handleBack() {
        boolean consumed = new LauncherBackRouter(layers == null ? null : layers.layers()).handle();
        syncBackButton();
        return consumed;
    }

    /** 此刻是否有可收的层（返回钮的显隐判据；只读，不关任何东西）。 */
    boolean hasOpenLayer() {
        return layers != null && layers.layers() != null
                && new LauncherBackRouter(layers.layers()).hasOpenLayer();
    }

    /**
     * 叠加层状态变化后刷新返回钮显隐。
     *
     * <p><b>为什么要等一拍</b>：浮层收起走的是动画（{@code OverlayRevealMotion.conceal}），
     * 面板要等动画结束才置 {@code GONE}。只在调用点同步刷一次，读到的是「还开着」，
     *
     * <p>所以分三拍：立刻刷一次（打开的场景生效）→ 动画结束那一帧（{@link #SYNC_AFTER_MOTION_MS}）
     * 刷一次 → 再补一拍兜住 {@code MotionGate} 降级（无动画时 GONE 是同步的，第二拍就对）。
     * 三拍读的都是同一个判据，没有第三套口径。
     */
    void syncBackButton() {
        if (navTouchHost == null) {
            return;
        }
        navTouchHost.syncVisibility();
        postDelayedSync();
    }

    /** 动画收口之后还能再读到「已经关掉」的状态：一拍就够，两拍兜住降级路径。 */
    private void postDelayedSync() {
        if (activity == null) {
            return;
        }
        View decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        if (decor == null) {
            return;
        }
        decor.removeCallbacks(pendingSync);
        decor.postDelayed(pendingSync, SYNC_AFTER_MOTION_MS);
    }

    /** 延后一拍只刷一次，不再自己排队。 */
    private final Runnable pendingSync = new Runnable() {
        @Override
        public void run() {
            if (navTouchHost != null) {
                navTouchHost.syncVisibility();
            }
        }
    };

    /** 返回钮当前是否可见；没接时为 false。装机核对用。 */
    boolean backButtonShowing() {
        return navTouchHost != null && navTouchHost.backButtonShowing();
    }

    /** 摘掉回调（桌面 onDestroy；进程级单例不能钉住已销毁的 Activity）。 */
    void release() {
        if (activity != null && activity.getWindow() != null
                && activity.getWindow().getDecorView() != null) {
            activity.getWindow().getDecorView().removeCallbacks(pendingSync);
        }
        if (navTouchHost != null) {
            navTouchHost.release();
            navTouchHost = null;
        }
    }

    /** 仅供诊断：返回钮视图，可能为 null。 */
    View backButton() {
        return navTouchHost == null ? null : navTouchHost.backButton();
    }
}
