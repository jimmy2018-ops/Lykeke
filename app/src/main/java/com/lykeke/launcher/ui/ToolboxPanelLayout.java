package com.lykeke.launcher.ui;

import android.view.View;
import android.view.ViewGroup;

/**
 *
 * 屏两侧各留 179px 一条灰边（实拍 {@code 内部实拍留档），
 * 面板宽只剩 922px，1280 档只能排 3 列、28 块磁贴要滚 <b>5 屏</b>。
 * 这一页是<b>整页磁贴</b>（界面层级），不是弹在别人之上的小面板——
 * 满屏才是它该有的形态，屏宽也用满，列数因此能从 3 升到 4。
 *
 * <p><b>满屏的两条</b>（XML 写不出来的那两件）：
 *
 * <ul>
 *   <li><b>宽度</b>：{@link #WIDTH_RATIO} = 1.0f（<b>铺满屏宽</b>）。
 *       {@code dimens.xml} 只能写绝对值，硬写 dp 会在另一种屏宽上不对，
 *       所以比例仍是<b>唯一一处</b>数字，由 {@link #panelWidthPx} 算成 px；</li>
 *   <li><b>玻璃底</b>要按日夜档换两支，XML 只能给静态兜底一份，
 *       所以走 {@link #applyPanelGlass}。</li>
 * </ul>
 *
 * <p><b>零新增色值与尺寸</b>：宽度比例是本类唯一的数字（{@link #WIDTH_RATIO}），
 * 玻璃底与发丝边走既有令牌（§7 MAIN 区）。
 *
 * <p><b>分层</b>：只 import {@code android.view.*} 与本包的类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public final class ToolboxPanelLayout {

    /**
     *
     * <p>改前是 {@code 0.72f}（§8.6 旧稿「居中弹层，宽屏宽 72%」），
     * 「工具箱怎么不是满屏的设计？」。满屏之后列数从 3 升到 4，
     * 28 块磁贴从「滚 5 屏」收成「滚 2 屏」。
     *
     * <p>这个数<b>只此一处</b>：布局 XML 写不了比例（{@code dimens.xml} 只能写绝对值），
     * 页面代码里也不该另写一份。
     */
    public static final float WIDTH_RATIO = 1.0f;

    private ToolboxPanelLayout() {
    }

    /**
     * 按屏宽算面板宽（px）。满屏档即屏宽本身。
     *
     * @param screenWidthPx 屏宽（px）；非正数时返回 0
     * @return 面板宽（px）
     */
    public static int panelWidthPx(int screenWidthPx) {
        if (screenWidthPx <= 0) {
            return 0;
        }
        return Math.round(screenWidthPx * WIDTH_RATIO);
    }

    /**
     * 给面板定宽（满屏档 = 屏宽本身；居中由容器的 {@code layout_gravity} 承担，
     * 满屏时它不起作用）。
     *
     * @param panel         面板（那个 ScrollView）；为 null 时什么都不做
     * @param screenWidthPx 屏宽（px）
     */
    public static void applyPanelWidth(View panel, int screenWidthPx) {
        if (panel == null) {
            return;
        }
        int width = panelWidthPx(screenWidthPx);
        if (width <= 0) {
            return;
        }
        ViewGroup.LayoutParams lp = panel.getLayoutParams();
        if (lp == null) {
            return;
        }
        lp.width = width;
        panel.setLayoutParams(lp);
    }

    /**
     * 给面板铺玻璃底（MAIN 区，按档）。
     *
     * <p>工具箱是<b>界面层级</b>（整页磁贴），走玻璃质感——与桌面卡片、
     * Dock 胶囊同一套材质（§7）。玻璃值只经 {@link PagePanelStyle} 取，
     * 本类不引用任何 {@code sg_*_glass_*} 令牌（{@code 仓库校验闸门} 守着这一条）。
     *
     * <p><b>为什么底上还要垫一层规范页底</b>：工具箱这一页的磁贴格里装着
     * <b>运行期上色的内容</b>（天气读数、探测明细、HUD 预览），那些字色里含
     * 在线绿 / 失败橙 / 告警红，且它们压在磁贴底上。若面板底下直接透出
     * 面板底就是那辆橙色车，状态行「释放内存：✓ 可用」那几行直接压在车身上，
     * 读不出来（同一族的字色对比度不够）。
     *
     * <p>所以这里在玻璃底<b>下面</b>再垫一层<b>规范页底</b>
     * （{@code sg_page_bg_day} / {@code sg_page_bg_night}，纯白 / 纯黑）——
     * 与 §1.2 / §1.3 的页根底同一支令牌，不新增色值。
     * 玻璃仍然存在（面板边缘那圈发丝边与顶高光看得见），但底下的内容不再与壁纸混。
     *
     * ——圆角 {@code card_radius} 是「一块浮在别的东西之上的卡片」的形状，
     * 满屏页没有「外面的底」，画上圆角四角就会露出后面那一层。
     *
     * @param panel 面板；为 null 时什么都不做
     * @param night true 表示夜间档
     */
    /**
     * 再 {@link #applyTextBackdrops} 逐行铺局部文字暗底。两件事永远同档同面板，
     * 合成一个入口免得调用方漏一半（漏托底就是日档对比度回退）。
     *
     * @param panel 面板根；为 null 时忽略
     * @param night true 表示夜间档
     */
    public static void applyFullGlass(View panel, boolean night) {
        applyPanelGlass(panel, night);
        applyTextBackdrops(panel, night);
    }

    /**
     *
     * <p>满屏方角玻璃底已由 {@link #applyPanelGlass} 铺好，本方法只补「文字那一小块暗底」：
     * 夜档纯黑规范底（浅字数学上恒 ≥4.5:1）仅做还原；日档为每处无不透明底的文字铺紧凑暗底，
     * 保证逐行对比度 ≥4.5:1。磁贴格自带不透明底，遍历遇到就跳出，不会重复上色。
     *
     * @param panel 面板根（工具箱 ScrollView）；为 null 时忽略
     * @param night true 表示夜间档
     */
    public static void applyTextBackdrops(View panel, boolean night) {
        if (panel != null && panel.getWidth() > 0 && panel.getHeight() > 0) {
            BlurGlassPanel.applyFrostedInk(panel, night);
        }
    }

    public static void applyPanelGlass(View panel, boolean night) {
        if (panel == null) {
            return;
        }
        // 靠玻璃局部按需变厚保住亮色灯柱/霓虹区磁贴文字 ≥4.5:1。
        LocalTextBackdrop.applyFrostedGlass(panel, night, true, null);
    }
}
