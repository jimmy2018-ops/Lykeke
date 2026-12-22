package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;
import android.view.Window;

/**
 * 系统栏隐藏的窗口实现（ui 层）。
 *
 * <p>整个工程只有这里写 {@code setSystemUiVisibility}：domain 层的
 * {@link DockBarController} 只负责过能力门与记状态，真正的窗口标志位落在本类。
 * 依赖方向 ui → domain，不反向穿透。
 *
 * <p>为什么只用旧标志位、不开 {@code WindowInsetsController} 分支：
 * <ul>
 *   <li>本工程 minSdk 19，{@code SYSTEM_UI_FLAG_*} 全部常量自 API 19 起可用，
 *       不存在低版本字段缺失的风险；</li>
 *   <li>{@code WindowInsetsController} 是 API 30 才有的类，用它就必须判
 *       {@code Build.VERSION.SDK_INT}，而架构红线禁止 UI 层做版本判断，
 *       能力门里也没有对应常量；</li>
 *   <li>旧标志位在 API 34 上仍然生效，且 {@code IMMERSIVE_STICKY} 已经是
 *       「用户从边缘划出系统栏后自动收回」的高档行为，功能上不缺。</li>
 * </ul>
 *
 * <p>标志位组合的意图：{@code LAYOUT_*} 三件套让内容铺到状态栏/导航栏底下（沉浸，
 * 而不是留黑边），{@code HIDE_NAVIGATION} + {@code FULLSCREEN} 把两条栏真正收起，
 * {@code IMMERSIVE_STICKY} 保证被划出后自动回缩、且不吞掉应用的首次点击。
 */
public final class DockBarWindowApplier implements DockBarController.WindowApplier {

    /** 沉浸式标志位组合；全档通用，不做版本分支。 */
    private static final int IMMERSIVE_FLAGS =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

    @Override
    public boolean hideSystemBars(Activity activity) {
        View decor = decorOf(activity);
        if (decor == null) {
            return false;
        }
        applyImmersiveTo(decor);
        return true;
    }

    /**
     * 把沉浸式标志位写进任意窗口的根视图。
     *
     * 悬浮球（{@code floatball/FloatBallService}）在自己的浮窗里也是<b>独立的一个窗口</b>：
     * 菜单展开时它要接管焦点走方向键，一旦它成为焦点窗口，系统就按<b>它</b>的标志位决定
     * 两条栏的可见性——它没有标志位，系统栏就在那一刻弹回来（真机实测：菜单一展开，
     * 状态栏与三键立刻出现）。要让浮窗也沉下去，只能把同一组标志位写给它。
     *
     * <p><b>仍然只有这一处实现</b>：{@code setSystemUiVisibility} 全工程只出现在本文件，
     * Activity 路径（{@link #hideSystemBars}）与浮窗路径（本方法）都调这里，
     * 「同一处实现」的约束没有破。
     *
     * @param view 目标窗口的根视图（Activity 的 decorView，或浮窗的根 View）；null 时忽略
     */
    public static void applyImmersiveTo(View view) {
        if (view == null) {
            return;
        }
        view.setSystemUiVisibility(IMMERSIVE_FLAGS);
    }

    /**
     * 把同一组标志位贴到<b>任意窗口</b>上（Dialog / 浮窗）。
     *
     * <p><b>为什么还要一个收 {@link Window} 的入口</b>：调用方手里往往只有一个窗口对象，
     * 拿不到它所属的主窗口——{@code ui/PageOverlay} 的 Dialog 就是<b>独立的一个窗口</b>，
     * 不是宿主 Activity 视图树的一部分；弹层获得焦点后，系统按<b>它</b>的标志位决定两条栏的
     *
     * <p><b>没有第二份实现</b>：本方法只替调用方取一次 {@code decorView}，标志位仍由
     * {@link #applyImmersiveTo(View)} 唯一写出。{@code setSystemUiVisibility} 全工程仍然只出现在本文件。
     *
     * @param window 目标窗口；null 时忽略（窗口尚未建好由调用方自行跳过）
     */
    public static void applyToWindow(Window window) {
        if (window == null) {
            return;
        }
        applyImmersiveTo(window.getDecorView());
    }

    @Override
    public void showSystemBars(Activity activity) {
        View decor = decorOf(activity);
        if (decor == null) {
            return;
        }
        // SYSTEM_UI_FLAG_VISIBLE 即 0：清空全部标志位，两条栏都回来
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    /** 拿目标窗口的根视图；Activity 已销毁或窗口尚未挂上时返回 null，由调用方跳过。 */
    private View decorOf(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return null;
        }
        Window window = activity.getWindow();
        return window == null ? null : window.getDecorView();
    }
}
