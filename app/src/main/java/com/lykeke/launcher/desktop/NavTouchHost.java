package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 触摸导航接线（ui 层）：右上角悬浮返回钮。
 *
 * 派单的车机规范是「返回必须通过返回键 / 按钮，不依赖边缘滑动」——
 * 左滑返回本质上就是一条<b>画在屏幕底部的边缘手势</b>，与手机的全屏手势同一类。
 * 车机有实体返回键、也有这个返回钮，再留一条隐形手势只会造成两类问题：
 * ①在 Dock 图标上起手时与图标点击 / 拖拽抢事件；②司机扶着屏幕底沿就被判成返回。
 * 判据登记在 {@link TouchGestureRules#allowsEdgeBack()}（恒 false），
 * 本类不再持有任何手势逻辑，只留一个看得见、摸得到的按钮。
 *
 * <p><b>为什么返回钮还必须在场</b>：桌面把实体 BACK 键吞了（否则一按就退回系统原始桌面，
 * 用户会以为应用崩了），所以浮层 / 全屏页里必须有一个「看得见的返回」。
 *
 * <p><b>一个出口</b>：按钮单击 / 长按、实体 BACK、Dock「主页」动作全部落到
 * {@link INavBarController#goBack()} / {@link INavBarController#goHome()}。
 * 本类不自己判「先关菜单还是先关抽屉」——那是 {@link LauncherBackRouter} 的活，
 * 返回优先级只有一处，加一个入口不必改它。
 *
 * <p><b>车机模式：按钮常态隐藏</b>。主屏（没有任何叠加层）不需要一个常驻的返回目标，
 * 常驻只会：①在右上角占一块永远用不到的地方，②把「这里能返回」这件事变得不明确。
 * 因此本类按「当前有没有可收的层」决定显隐——{@link RelayPicker} 说没有可收的层就
 * {@code GONE}（不可见 + 不参与焦点遍历 + 不收触摸），有层才出现并抢焦点。
 * 这与手机上的「返回键只在有返回目标时才亮」是同一条设计。
 *
 * <p>分层：UI 表现层内部接线，不 import domain / data，不落盘、不判系统版本。
 */
public final class NavTouchHost {

    /** 返回钮距上 / 右边缘的留白（dp）：与页内留白同档，不贴边。 */
    private static final int BUTTON_MARGIN_DP = 12;

    /**
     * 「现在有没有可收的层」的判据来源：浮层开没开。
     *
     * <p>由宿主（{@link LauncherActivity}）实现——它知道抽屉 / 菜单 / 全屏页此刻开没开。
     * 返回钮的显隐只问这一句，不问控制器：控制器不知道层清单（见 {@link INavBarController}）。
     */
    public interface OverlayProbe {

        /**
         * @return true 表示此刻有叠加层开着，返回钮该出现
         */
        boolean hasOverlay();
    }

    private final Activity activity;
    private final BackButton backButton;
    private final INavBarController controller;

    private OverlayProbe overlayProbe;

    private NavTouchHost(Activity activity, BackButton backButton, INavBarController controller) {
        this.activity = activity;
        this.backButton = backButton;
        this.controller = controller;
    }

    /**
     * 从桌面根容器里取返回钮再接线：找不到就跳过，不抛异常。
     *
     * @param activity   宿主桌面（取 density 与文案）
     * @param root       桌面根容器（按钮在它里面）
     * @param controller 导航动作出口；为 null 时按钮只画不响应
     * @return 宿主实例；参数不合法时返回 null
     */
    public static NavTouchHost attach(Activity activity, FrameLayout root,
                                      INavBarController controller) {
        if (activity == null || root == null) {
            return null;
        }
        BackButton button = root.findViewById(com.lykeke.launcher.R.id.view_back_button);
        NavTouchHost host = new NavTouchHost(activity, button, controller);
        host.wireBackButton();
        return host;
    }

    /** 返回钮视图；没接时为 null。 */
    public BackButton backButton() {
        return backButton;
    }

    // ---------------- 装配 ----------------

    private void wireBackButton() {
        if (backButton == null) {
            return;
        }
        int size = BackButton.sizePx(activity);
        int margin = Math.round(BUTTON_MARGIN_DP
                * activity.getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size,
                Gravity.TOP | Gravity.END);
        lp.setMargins(0, margin, margin, 0);
        backButton.setLayoutParams(lp);
        backButton.setOnNavAction(new BackButton.OnNavAction() {
            @Override
            public void onBack() {
                requestBack();
            }

            @Override
            public void onHome() {
                requestHome();
            }
        });
        // 首帧还没开任何层：常态隐藏
        backButton.setVisibility(View.GONE);
    }

    /**
     * 挂「有没有可收的层」的判据来源，并按此刻状态刷一次显隐。
     *
     * <p>接线顺序上必须由宿主在 {@code onCreate} 末尾调一次
     * {@link #syncVisibility()}——那时浮层状态才是确定的。
     *
     * @param probe 判据来源，可为 null（null 时按钮常显，便于单测 / 诊断场景）
     */
    public void setOverlayProbe(OverlayProbe probe) {
        this.overlayProbe = probe;
        syncVisibility();
    }

    /**
     * 按「此刻有没有可收的层」刷新返回钮显隐。
     *
     * <p>叠加层每次开关后都由宿主调一次。隐藏时同时把焦点交还出去
     * （{@link View#GONE} 的视图拿不到焦点，系统会自动找下一站，不需要手动 requestFocus）。
     */
    public void syncVisibility() {
        if (backButton == null) {
            return;
        }
        boolean show = overlayProbe == null || overlayProbe.hasOverlay();
        backButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ---------------- 动作出口 ----------------

    /**
     * 返回上一层：走 {@link INavBarController#goBack()}；没有可收的层时把焦点留给返回钮。
     *
     * <p>「没有可收的层」不该是「完全没反应」：用户在主屏点了返回，
     * 若一点反馈都没有会以为按钮坏了。这里补一次焦点归位——不切模式、不落盘。
     */
    private void requestBack() {
        if (controller == null) {
            return;
        }
        if (!controller.goBack() && backButton != null) {
            backButton.requestFocus();
        }
    }

    /** 回桌面主屏：一步到家。 */
    private void requestHome() {
        if (controller != null) {
            controller.goHome();
        }
    }

    /** 摘掉回调并恢复默认可见性（桌面 onDestroy 调用；视图随窗口一起销毁）。 */
    public void release() {
        if (backButton != null) {
            backButton.setOnNavAction(null);
        }
        overlayProbe = null;
    }

    /** 返回钮在根容器里的 gravity；没接时为 -1。装机核对用。 */
    public int backButtonGravity() {
        if (backButton == null || !(backButton.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return -1;
        }
        return ((FrameLayout.LayoutParams) backButton.getLayoutParams()).gravity;
    }

    /** 返回钮当前是否可见。装机核对用。 */
    public boolean backButtonShowing() {
        return backButton != null && backButton.getVisibility() == View.VISIBLE;
    }

    /** 返回钮所属容器；没接时为 null。单测与诊断用。 */
    public ViewGroup parentOfButton() {
        return backButton == null ? null : (ViewGroup) backButton.getParent();
    }
}
