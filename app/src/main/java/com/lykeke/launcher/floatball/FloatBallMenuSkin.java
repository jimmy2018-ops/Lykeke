package com.lykeke.launcher.floatball;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.ui.PageTextPalette;

/**
 *
 * <p><b>为什么单独成类</b>：菜单要按当前档换三样东西——
 * <b>面板底</b>（规范底 + 玻璃三层）、<b>每一行的焦点底</b>（日纯黑 / 夜纯白）、
 * <b>每一行的字色</b>（日深字 / 夜浅字）。
 * 三样必须在<b>同一次切档</b>里换完，否则就是半档状态（白底白字、黑底黑字）。
 *
 * <p>原先这三件事散在 {@code FloatBallService} 里（只有焦点底），
 * 补上另外两样之后那个类越过了单文件 500 行门槛（实测 506 行）。
 * 收成本类之后：<b>服务只管「什么时候换」</b>，<b>本类管「换成什么样」</b>，
 * 两边各归各的职责，将来菜单再加一行也不用碰服务。
 *
 * 改前面板底恒深（{@code bg_drawer_panel} 的 {@code drawer_bg} = {@code #F2131824}），
 * 菜单行的字色写死 {@code @color/fg}（近白）——近白字压深底读得清。
 * 底换成<b>按档的规范底</b>（日间纯白 / 夜间纯黑）之后，日间档就变成
 * <b>白字压白底</b>：实测菜单区最亮压底只有 <b>1.01:1</b>，字整个看不见。
 * 所以补上字色这一笔不是「顺手优化」，是换底之后<b>必须跟的一笔</b>。
 *
 * <p><b>为什么自己按档刷</b>：悬浮球是<b>独立浮窗</b>，
 * 不在 {@code desktop/LauncherTheme} 的换档链里（那条链只刷三模式卡片 + Dock），
 * 所以这里自己问 {@code ui/PageNightMode#isNight()}。
 *
 * <p><b>分层</b>：只 import {@code android.view.*} / {@code android.widget.TextView}
 * 与本包的 {@code R}、{@code ui} 包的取色工具；不 import {@code domain} / {@code data}，
 * 不读存储、不判系统版本、不持有 View。
 */
final class FloatBallMenuSkin {

    private FloatBallMenuSkin() {
    }

    /**
     * 把菜单按当前档刷一遍：面板底 + 每行焦点底 + 每行字色。
     *
     * <p><b>三样一起刷</b>，理由见类注释（半档状态 = 字看不见）。
     *
     * @param menu 菜单容器（{@code R.id.float_ball_menu}）；null 时什么都不做
     */
    static void apply(View menu) {
        if (menu == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        applyPanelGlass(menu, night);
        applyRowFocusBackground(menu, night);
        applyRowTextColor(menu, night);
    }

    /**
     *
     * <p><b>改前是什么</b>：布局里写死的 {@code @drawable/bg_drawer_panel}。
     * 那一块虽然叫「玻璃三层」，但<b>底色恒深</b>（{@code drawer_bg} = {@code #F2131824}，
     * alpha 95%）、<b>不分日夜档</b>，而且<b>没有模糊底、没有折射</b>
     * （只有一层纯色 + 顶高光 + 发丝边）——读作「一块贴在别人画面上的深色塑料板」，
     * 正是界面规范.md §12B.4 点名的「硬玻璃」。
     *
     * <p><b>现在是什么</b>：走 {@code ui/PagePanelStyle.applyOpaqueGlassPanel}——
     * <b>不透明规范底 + 玻璃三层</b>（边缘折射 / 高光 / 厚度）+ 1dp 发丝边，
     * 与 {@code desktop/QuickMenuView}、{@code desktop/DesignerPickerPanel}、
     * {@code floatball/OverlayDialog} 同一套落点（界面规范.md §12B.1「浮层 / 面板」那一档）。
     * 可读性由规范底保证，玻璃感由那三层承担。
     *
     * <p><b>为什么不用整页玻璃</b>：整页玻璃是近透明的（MAIN 区 ≤25.1%），
     * 挡不住悬浮球底下那张任意明暗的桌面画面；面板这一档要的就是「不透明白 / 不透明黑」的底。
     *
     * <p><b>为什么铺在菜单容器上</b>：布局里那块容器的底就是面板本体
     * （改前写死的 {@code bg_drawer_panel} 就在它身上），
     * 换成代码铺是<b>同一块地方</b>，不挪位置。
     *
     * @param menu  菜单容器
     * @param night true 表示夜间档
     */
    private static void applyPanelGlass(View menu, boolean night) {
        PagePanelStyle.applyOpaqueGlassPanel(menu, night);
    }

    /**
     *
     * <p>日间档 = {@code bg_item_selector}（焦点支：黑 20% 反向内侧底 + 纯黑 2dp 环）；
     * 夜间档 = {@code bg_item_selector_night}（黑 20% 反向内侧底 + 纯白 2dp 环）。
     *
     * <p><b>为什么按「可聚焦」筛</b>：菜单里只有那几行是可聚焦的，
     * 遍历一次把行底都换掉，将来加一行也自动覆盖。
     *
     * @param root  遍历的根（菜单容器）
     * @param night true 表示夜间档
     */
    private static void applyRowFocusBackground(View root, boolean night) {
        int res = night ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector;
        applyRowBackground(root, res);
    }

    /**
     *
     * <p>走 {@code ui/PageTextPalette#roleInk} 的主文字档
     * （与 {@code cluster/ClusterLyricPanel}、{@code ui/SettingsDirectPage} 同一套）——
     * <b>不写死色值</b>，也不自己算。
     *
     * @param root  遍历的根（菜单容器）
     * @param night true 表示夜间档
     */
    private static void applyRowTextColor(View root, boolean night) {
        int ink = PageTextPalette.roleInk(root.getContext(), PageTextPalette.ROLE_PRIMARY, night);
        applyRowTextColor(root, ink);
    }

    /** 递归刷行底：只碰可聚焦的行。 */
    private static void applyRowBackground(View view, int res) {
        if (view instanceof TextView && view.isFocusable()) {
            view.setBackgroundResource(res);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyRowBackground(group.getChildAt(i), res);
            }
        }
    }

    /** 递归刷行字色：只碰可聚焦的行（与刷行底同一遍遍历的判据）。 */
    private static void applyRowTextColor(View view, int ink) {
        if (view instanceof TextView && view.isFocusable()) {
            ((TextView) view).setTextColor(ink);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyRowTextColor(group.getChildAt(i), ink);
            }
        }
    }
}
