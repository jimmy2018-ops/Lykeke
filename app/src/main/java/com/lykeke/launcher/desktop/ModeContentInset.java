package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.Map;
import java.util.WeakHashMap;

/**
 *
 * <p><b>修的是一个真 bug，也是两处假玻璃之一「怎么修都还是假」的根因</b>：
 * {@code fl_mode_container} 补了一段上内边距。可那个容器里装的不只是内容——
 * <b>壁纸底座（{@code wp_backdrop}）也是它的子视图</b>。给容器加内边距，
 * 壁纸就跟着整体往下挪，于是屏幕顶部那一条露出来的是<b>主题根背景</b>
 * （日间 {@code #FFF2F3F5}、夜间 {@code #FF0A0D14}），不是壁纸。
 *
 * <p>后果很具体：提示条换成 10% 的透明玻璃之后，它底下压着的<b>不是壁纸而是一块纯色</b>，
 * 实拍量到横幅内部一整片 {@code (243,244,246)}——玻璃做了，却看起来仍是块白板。
 * 把横幅的玻璃调厚也救不回来：<b>底下真的没有东西可透。</b>
 *
 * <p><b>正确做法</b>：让位量下发给<b>内容层</b>而不是容器。三个模式视图的结构是同一条：
 * 根是 {@code FrameLayout}，<b>第 0 个子视图是铺满全屏的壁纸 / 底图，其余是内容</b>
 * （壁纸 / 车辆模式外面还套了一层同构的 {@code FrameLayout} 布局根）。
 * 顺着这条结构往下走到「有 ≥2 个子视图的那一层」，只给第 1 个及其后的子视图补内边距——
 * 壁纸原地满铺，内容整体下移，两件事各归各的。
 *
 * <p><b>为什么要记住原始内边距</b>：内容层自己带着
 * {@code @dimen/mode_content_padding_top}（12dp）。直接 {@code setPadding} 会把它顶掉，
 * 而「撤掉让位」时又无从还原。因此本类在第一次改动前把原值记进一张
 * <b>弱引用表</b>（键是 View，视图回收即自动出表，不反向钉住任何视图），
 * 与 {@code ui/GlassBaseLedger} 记账「被我们覆盖掉的那块底」同一手法。
 *
 * <p><b>分层</b>：只读子视图下标与 padding，不改子视图的类型或背景，
 * 不 import {@code domain} / {@code data}，不判系统版本。
 */
public final class ModeContentInset {

    /**
     * 内容层被覆写前的原始上内边距。
     *
     * <p><b>为什么需要这张表</b>：见类注释「为什么要记住原始内边距」。
     * 键是弱引用，视图被回收即自动出表——只在 UI 表现层内部流转，
     * 不读业务数据，与 {@code ui/GlassBaseLedger} 的弱引用账本同一形态。
     */
    private static final Map<View, Integer> ORIGINAL_TOP = new WeakHashMap<View, Integer>();

    /**
     *
     * <p><b>为什么要另开一张表</b>：上内边距与下内边距是<b>两个独立的量</b>——
     * 顶部横幅改的是「上」，底部提示条改的是「下」。
     * 共用一张表的话，两个方向会互相覆盖（顶部横幅一改就把底部那次的让位量冲掉）。
     */
    private static final Map<View, Integer> ORIGINAL_BOTTOM = new WeakHashMap<View, Integer>();

    /**
     *
     * <p><b>为什么不能只记一个数</b>：改前 {@code apply(container, top)} 走的是
     * {@code apply(container, top, 0)}，{@code applyBottom(container, bottom)} 走的是
     * {@code apply(container, 0, bottom)}——「没传的那一轴」被当成 <b>0（撤掉）</b>。
     * 于是两条横幅同时在屏上时，后写的那一次把先写的那一轴清零：
     * 安全模式横条（顶部让位 44px）先把时钟推到 y=56，
     * 首启提示条（底部让位）随后把顶部让位改回 0，时钟回到 y=12，
     *
     * <p>现在两个轴各自记：{@code apply} 只改上、{@code applyBottom} 只改下，
     * 另一轴保持上一次的值。键是弱引用，视图被回收即自动出表。
     */
    private static final Map<View, int[]> APPLIED_INSETS = new WeakHashMap<View, int[]>();

    private ModeContentInset() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 给模式容器里的<b>内容层</b>补上 / 撤掉顶部让位量。
     *
     *
     * @param container 模式容器（{@code fl_mode_container}）；null 时什么都不做
     * @param topPx     顶部让位量（px）；≤0 表示撤掉上轴让位、还原原始上内边距
     * @return true 表示真的改到了某个内容层
     */
    public static boolean apply(ViewGroup container, int topPx) {
        return applyAxes(container, Math.max(0, topPx), null);
    }

    /**
     *
     * <p><b>为什么要这一条</b>：桌面首启那条一次性提示条是<b>贴底</b>的
     * （{@code desktop/FirstRunHintHost#placeAboveDock}），
     * 它压在<b>小卡行</b>上面——而小卡行末尾那一格正是
     * 「桌面还没有快捷方式 / 按这里添加」的空态格。
     *
     * <p><b>实测（API 19 模拟器，1280×768）</b>：
     * 提示条落在 {@code [0,636][1280,680]}，
     * 空态格落在 {@code [24,590][140,666]}——
     * <b>两者在 y 636~666 重叠 30px</b>，
     * 空态格那两行字（y 625~663）<b>被提示条整个盖住</b>。
     * 实拍那张图上就只剩「桌面还没有快捷方…」的半截。
     *
     * <p><b>为什么用「让内容上移」而不是「把提示条往上挪」</b>：
     * 提示条往上挪要占掉小卡行那 76dp 的位置——
     * 大卡行会被压扁（卡片高度是权重算出来的）。
     * 让内容上移则只是把大卡行<b>等量缩小</b>，版面比例不变。
     * 这与顶部横幅那条路径是<b>同一套机制</b>（同一个类、同一种表），
     * 只是方向相反。
     *
     *
     * @param container 模式容器（{@code fl_mode_container}）；null 时什么都不做
     * @param bottomPx  底部让位量（px）；≤0 表示撤掉下轴让位、还原原始下内边距
     * @return true 表示真的改到了某个内容层
     */
    public static boolean applyBottom(ViewGroup container, int bottomPx) {
        return applyAxes(container, null, Math.max(0, bottomPx));
    }

    /**
     * 给模式容器里的<b>内容层</b>补上 / 撤掉让位量（两个轴一起给）。
     *
     * <p>要<b>只改一个轴</b>用 {@link #apply(ViewGroup, int)} /
     * {@link #applyBottom(ViewGroup, int)}；本重载会把两轴都写成给定值。
     *
     * @param container 模式容器（{@code fl_mode_container}）；null 时什么都不做
     * @param topPx     顶部让位量（px）；≤0 表示撤掉上轴让位、还原原始上内边距
     * @param bottomPx  底部让位量（px）；≤0 表示撤掉下轴让位、还原原始下内边距
     * @return true 表示真的改到了某个内容层
     */
    public static boolean apply(ViewGroup container, int topPx, int bottomPx) {
        return applyAxes(container, Math.max(0, topPx), Math.max(0, bottomPx));
    }

    /**
     * 让位量的<b>唯一落点</b>：两个轴各传「要写的新值」，{@code null} 表示<b>这一轴不动</b>。
     *
     * <p><b>为什么要有 {@code null} 这个语义</b>：见 {@link #APPLIED_INSETS} 的注释——
     * 「没传的那一轴」必须是「保持原值」，不能是「清零」。
     * 两条横幅各管自己那一轴，谁也不该把对方那次让位冲掉。
     *
     * @param container 模式容器；null 时什么都不做
     * @param topPx     上轴的新值；{@code null} 表示保持现状
     * @param bottomPx  下轴的新值；{@code null} 表示保持现状
     * @return true 表示真的改到了某个内容层
     */
    private static boolean applyAxes(ViewGroup container, Integer topPx, Integer bottomPx) {
        if (container == null) {
            return false;
        }
        boolean touched = false;
        // **本层不是「底 + 内容」的分界**：模式容器里并排摆着三个模式视图
        // （壁纸 / 车辆 / 地图），第 0 个不是底图而是**壁纸模式本身**。
        // 因此这里逐个往下钻，由 {@link #applyToTree} 在真正那一层判断。
        for (int i = 0; i < container.getChildCount(); i++) {
            if (applyToTree(container.getChildAt(i), topPx, bottomPx)) {
                touched = true;
            }
        }
        return touched;
    }

    /**
     * 沿「第 0 个是底、其余是内容」这条结构往下走，直到找到能下发给内容的那一层。
     *
     * <p><b>怎么认出那一层</b>：它的第 0 个子视图是<b>铺满自身的底</b>
     * （壁纸底座 / 底图），其余是内容。判据用两条——
     * ① 子视图数 ≥ 2；② 第 0 个子视图的宽高都是 {@code MATCH_PARENT}
     * 且它的类是 {@code WallpaperBackdropView} / 自绘底图这一类「底」。
     * 只看「唯一子视图就往下钻」会把「模式视图 → 布局根 → 底 + 内容」走对，
     * 但走错了也不会崩（最坏是没让开），因此这里再补一条类型判据。
     *
     * @param node     当前节点（模式视图或它的布局根）
     * @param topPx    上轴让位量（px）；{@code null} 表示保持现状
     * @param bottomPx 下轴让位量（px）；{@code null} 表示保持现状
     * @return true 表示这一支下面改到了内容层
     */
    private static boolean applyToTree(View node, Integer topPx, Integer bottomPx) {
        if (!(node instanceof FrameLayout)) {
            return false;
        }
        FrameLayout frame = (FrameLayout) node;
        int count = frame.getChildCount();
        if (count == 0) {
            return false;
        }
        if (count == 1) {
            // 只有一层布局根：它是「同构的下一层」，继续往下找
            return applyToTree(frame.getChildAt(0), topPx, bottomPx);
        }
        if (isBackdrop(frame.getChildAt(0))) {
            // 这一层就是「底 + 内容」的分界：跳过第 0 个（壁纸 / 底图），其余是内容
            for (int i = 1; i < count; i++) {
                setInsets(frame.getChildAt(i), topPx, bottomPx);
            }
            return true;
        }
        // 第 0 个不是底（例如壁纸模式视图自己那两个子视图是
        // 「布局根 + 别的东西」）：继续往布局根里找，别在这一层乱改。
        return count > 0 && applyToTree(frame.getChildAt(0), topPx, bottomPx);
    }

    /**
     * 这个子视图是不是「铺满自身的那层底」。
     *
     * <p>判据是<b>类型</b>而不是下标：壁纸 / 车辆模式里第 0 个是
     * {@code WallpaperBackdropView}，地图模式里是 {@code MapBackdropView}。
     * 只按「第 0 个」认会在「模式视图自己有两个子视图」那一层误判——
     * 实测 {@code WallpaperModeView} 有 2 个子视图，第 1 个是布局根不是内容，
     * 照「跳过第 0 个、其余全改」处理会把内边距打到布局根上（等于整块下移），
     * 真正的内容一层都没让开。
     *
     * @param child 第 0 个子视图
     * @return true 表示这一层就是「底 + 内容」的分界
     */
    private static boolean isBackdrop(View child) {
        if (child == null) {
            return false;
        }
        String name = child.getClass().getSimpleName();
        return name.contains("Backdrop") || name.contains("BackdropView");
    }

    /** 只改上、下内边距，其余三边原样保留；第一次改之前记下原值。 */
    private static void setInsets(View view, Integer topPx, Integer bottomPx) {
        if (view == null) {
            return;
        }
        Integer rememberedTop = ORIGINAL_TOP.get(view);
        if (rememberedTop == null) {
            rememberedTop = view.getPaddingTop();
            ORIGINAL_TOP.put(view, rememberedTop);
        }
        Integer rememberedBottom = ORIGINAL_BOTTOM.get(view);
        if (rememberedBottom == null) {
            rememberedBottom = view.getPaddingBottom();
            ORIGINAL_BOTTOM.put(view, rememberedBottom);
        }
        int[] applied = APPLIED_INSETS.get(view);
        if (applied == null) {
            applied = new int[]{0, 0};
            APPLIED_INSETS.put(view, applied);
        }
        if (topPx != null) {
            applied[0] = Math.max(0, topPx);
        }
        if (bottomPx != null) {
            applied[1] = Math.max(0, bottomPx);
        }
        int top = rememberedTop + applied[0];
        int low = rememberedBottom + applied[1];
        if (view.getPaddingTop() != top || view.getPaddingBottom() != low) {
            view.setPadding(view.getPaddingLeft(), top,
                    view.getPaddingRight(), low);
        }
    }
}
