package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.ViewGroup;

/**
 *
 * <hr>
 * <p><b>它管三件事</b>，三件都只在「进入 / 退出」那一刻发生：
 * <ol>
 *   <li><b>挂在哪</b>：桌面根容器的<b>最上层</b>（后声明的子视图画在上面），
 *       全屏铺满、盖住 Dock 与所有叠加层——屏保期间屏幕上只该有那行时间；</li>
 *   <li><b>谁开</b>：点大字时间（宿主的 {@code modeWallpaper.setOnClockClick}）；</li>
 *   <li><b>谁关</b>：<b>只有一个出口</b>——屏保层自己的任意键 / 触摸
 *       （{@link ScreensaverView#onKeyDown} / {@link ScreensaverView#onTouchEvent}）。
 *       宿主不另外接一遍按键，否则「任意键退出」会散在每页各写一份。</li>
 * </ol>
 *
 * <p><b>为什么单独一个类</b>：{@link LauncherActivity} 贴着 500 行门槛，
 * 而「建层 / 挂层 / 显隐 / 生命周期收尾」是完整可独立阅读的一件事。
 *
 * <p><b>切后台自动退</b>：{@link #onPause()} 由宿主在 {@code onPause} 里调，
 * 于是熄火、按 Home、切到导航时屏保一定先退掉——{@code KEEP_SCREEN_ON} 也就一起清了。
 *
 * <p><b>不动别的层</b>：本类<b>不</b>收起打开着的全屏页 / 抽屉。屏保是用户主动点的，
 * 点的时候屏幕上本来就只剩桌面；若真叠在别的层上，退出后那些层原样还在
 * （屏保层只是最上面那张纸，摘掉就露出下面）。
 */
final class ScreensaverHost {

    private final Activity activity;
    private final ScreensaverView view;

    /**
     * @param activity 宿主桌面（取根容器与生命周期）
     * @param root     桌面根容器；null 时本类全程静默
     */
    private ScreensaverHost(Activity activity, ViewGroup root) {
        this.activity = activity;
        this.view = activity == null ? null : new ScreensaverView(activity);
        if (view != null) {
            view.setOnExit(new Runnable() {
                @Override
                public void run() {
                    // 屏保自己已经 hide() 过了（它在 requestExit 里先收再回调），这里不再重复
                    syncFocusToDesktop();
                }
            });
        }
        if (root != null && view != null) {
            root.addView(view, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    /**
     * 装配到桌面根容器上（只建一次，随桌面存活）。
     *
     * @param activity 宿主桌面；null 时返回一个全程静默的实例
     * @param root     桌面根容器；null 时同上
     * @return 宿主持有的接线对象，永不为 null
     */
    static ScreensaverHost attach(Activity activity, ViewGroup root) {
        return new ScreensaverHost(activity, root);
    }

    /**
     * 进入屏保。
     *
     * <p>可重复调用（幂等）；没有视图（attach 时 root 缺席）时什么都不做，不抛。
     */
    void show() {
        if (view != null) {
            view.show();
        }
    }

    /**
     * 本层当前是不是正在显示。
     *
     * 的首道判据。参照 {@link ScreensaverView#isShowing()}，不另存一份状态。
     *
     * @return true 表示屏保在屏
     */
    boolean isShowing() {
        return view != null && view.isShowing();
    }

    /**
     *
     * <p>与 {@link ScreensaverView#onKeyDown} / {@link ScreensaverView#onTouchEvent}
     * 同一个出口 {@link ScreensaverView#requestExit()}：先收起本层、再回调宿主把焦点还回桌面。
     * 不在屏时是空操作。
     */
    void exit() {
        if (view != null && view.isShowing()) {
            view.requestExit();
        }
    }

    /**
     * 退出屏保（宿主 onPause / 销毁时调）。
     *
     * <p>可重复调用；退出时清掉 {@code KEEP_SCREEN_ON}，屏幕因此恢复自行熄灭。
     */
    void hide() {
        if (view != null) {
            view.hide();
        }
    }

    /** 宿主 {@code onPause}：切后台自动退（熄火 / 切导航都不该继续点着屏幕）。 */
    void onPause() {
        hide();
    }

    /** 宿主销毁：摘掉视图，避免它被根容器钉住。 */
    void release() {
        if (view == null) {
            return;
        }
        hide();
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent != null) {
            parent.removeView(view);
        }
    }

    /**
     * 退出之后把焦点还回桌面。
     *
     * <p><b>为什么必须还</b>：屏保层拿了焦点，摘掉之后焦点会落到根容器上，
     * 方向键于是「第一下没反应」。还给桌面根的第一个可获焦子视图最稳。
     */
    private void syncFocusToDesktop() {
        if (activity == null) {
            return;
        }
        ViewGroup root = (ViewGroup) activity.findViewById(
                com.lykeke.launcher.R.id.fl_launcher_root);
        if (root == null) {
            return;
        }
        for (int i = 0; i < root.getChildCount(); i++) {
            android.view.View child = root.getChildAt(i);
            if (child != view && child.isFocusable() && child.getVisibility() == android.view.View.VISIBLE
                    && child.requestFocus()) {
                return;
            }
        }
    }
}
