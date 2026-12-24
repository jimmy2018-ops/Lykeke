package com.lykeke.launcher.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;

/**
 * 方向键焦点链条装配：把一片竖排的动态控件串成一条闭合的四向链，
 * 并与页面入口（顶部关闭按钮）、出口（底部主按钮）接上。
 *
 * <p><b>为什么需要</b>：ScrollView 是 {@code focusable=false} 的大矩形，
 * 几何焦点搜索会先命中它，导致从页面顶部按 DOWN 要么焦点丢失（LOST），
 * 要么跳过整片区域直接落到几何最远处。把相邻控件的 {@code nextFocus*} 显式钉死，
 * 链条闭合，就不再依赖几何搜索。
 *
 * <p><b>为什么收在一处</b>：这类页面有十几个，每页手写一遍 {@code nextFocus} 的边
 * 排序口径、闭合规则、空表兜底只写这一份，页面只负责在内容 {@code addView} 完说一句
 * 「把这些串起来」。
 *
 * <p><b>只动纵向</b>：LEFT / RIGHT 一律不碰，保持各页既有行为。
 *
 * <p><b>分层</b>：本类只 {@code android.view.*}，不 import {@code desktop} / {@code domain} /
 * {@code data}，不读任何业务数据。
 *
 * <p><b>为什么是 public</b>：需要接链的页面不止在 {@code ui} 包——应用更新页在
 * {@code desktop}、定时任务编辑器在 {@code task}。这与 {@code ui/PagePanelStyle} 同一口径：
 * 纯静态、无状态、不碰业务数据的工具允许跨包读，比在别的包里抄第二份更能守住单一真相。
 */
public final class FocusChain {

    /**
     * 把 container 子树里所有「可聚焦且可见」控件按几何顺序串链并闭合首尾。
     *
     * <p>必须在内容全部 {@code addView} 完成之后调用；可重复调用（幂等重建，
     * 内容变了再调一次即可）。
     *
     * <p>链的接法：{@code head → ordered[0] → … → ordered[n-1] → tail}，每一段 DOWN / UP
     * 双向对上；{@code head} 的 UP 自指（顶部不再往上跑），几何上的最后一项 DOWN 自指
     * （底部不再往下跑），两端都不会 LOST。
     *
     * <p><b>head / tail 落在 container 子树里时按几何位置走</b>：container 常常就是整页根布局，
     * 此时 head（返回按钮）本来就在链首、tail 也在链里。若为了「tail 必须最后」把它硬挪到队尾，
     * 底部同一排的 {@code [采集快照][对比最近两次]} 会被走成「先右后左」——实测过，是错的。
     * 因此 tail 只负责「页面出口」这一角色：它在链里就跟着几何顺序排，真正封底的是几何最后一项。
     *
     * <p>条数为 0 时 {@code head} 直接连 {@code tail}（无 tail 则自指），不留 LOST。
     *
     * <p>排序顺序依赖 {@code nextFocus*Id} 的 id：动态生成的列表行默认没有 id，所以接链前
     * 先给范围内每个可聚焦控件补一个（见 {@link #ensureIds}）。补 id 幂等，重复接链不换 id。
     *
     * @param container 结果容器（通常是 ScrollView 内那个 LinearLayout）
     * @param head      入口控件（页面顶部关闭 / 返回按钮），可为 null
     * @param tail      出口控件（页面底部主按钮），可为 null
     */
    public static void link(View container, View head, View tail) {
        List<View> ordered = collectOrdered(container);
        ensureIds(ordered);
        linkVertical(ordered);
        connectHead(head, ordered, tail);
        connectTail(tail, ordered);
        sealBottom(ordered, tail, head);
    }

    /** 收集 container 子树里「可聚焦且可见」的控件，按 bounds 上→下、同高则左→右排序。 */
    public static List<View> collectOrdered(View container) {
        List<View> found = new ArrayList<View>();
        collectChildren(container, found);
        if (found.isEmpty()) {
            return found;
        }
        int[][] bounds = new int[found.size()][];
        boolean measured = true;
        for (int i = 0; i < found.size(); i++) {
            bounds[i] = boundsOf(found.get(i));
            measured = measured && isMeasured(bounds[i]);
        }
        if (!measured) {
            // 有控件还没量过（刚 addView、尚未 layout），它的坐标是 0,0，按几何排会把它排到最前。
            // 这时退回「深度优先顺序」——竖排面板里它就是 addView 顺序，也正是视觉顺序。
            return found;
        }
        int[] order = orderOf(bounds);
        List<View> sorted = new ArrayList<View>(order.length);
        for (int index : order) {
            sorted.add(found.get(index));
        }
        return sorted;
    }

    /**
     * 纯函数：给 {@code [top,left,bottom,right]} 矩形数组排序，
     * 返回「上→下、同高左→右」的下标数组。
     *
     * <p>「同高」按行带判：竖向中心落在容差内就算同一行，于是同高并列的两项按 left 排；
     * 上下不重叠的两块即使 top 差几个像素，也按 top 先后分行。排序不依赖入参次序。
     *
     * <p>用插入排序而不是 {@code Arrays.sort}：后者对 {@code int[][]} 只能按引用排，
     * 要按行规则排就得再包一层比较器对象；插入排序在十几到几百条这个量级更直接，
     * 且天然稳定（同行同左的重复项保持入参相对次序）。
     *
     * <p>零 Android 依赖，供单测直接调用。
     *
     * @param bounds 矩形数组，每项 {@code [top,left,bottom,right]}；null 或空返回空数组
     * @return 排序后的下标数组，长度与入参一致
     */
    public static int[] orderOf(int[][] bounds) {
        if (bounds == null || bounds.length == 0) {
            return new int[0];
        }
        int[] order = new int[bounds.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        for (int i = 1; i < order.length; i++) {
            int current = order[i];
            int j = i - 1;
            while (j >= 0 && compareBounds(bounds[order[j]], bounds[current]) > 0) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = current;
        }
        return order;
    }

    // ---------------- 内部：排序口径 ----------------

    /**
     * 矩形比较：先按「行」再按 left。
     *
     * <p>行号用竖向中心判：两块的中心差不超过较矮那块高度的一半，就当同一行。
     * 这样「同高左右并列」与「上下不重叠的两块」都能判对，也不会因为 padding
     * 把两块本该同行的按钮排成一上一下。
     */
    private static int compareBounds(int[] left, int[] right) {
        if (!isSameRow(left, right)) {
            int byTop = compareInt(top(left), top(right));
            if (byTop != 0) {
                return byTop;
            }
        }
        int byLeft = compareInt(leftOf(left), leftOf(right));
        if (byLeft != 0) {
            return byLeft;
        }
        return compareInt(top(left), top(right));
    }

    /** 两块是否属于同一行带：竖向中心差不超过较矮那块高度的一半。 */
    private static boolean isSameRow(int[] left, int[] right) {
        int minHeight = Math.min(bottom(left) - top(left), bottom(right) - top(right));
        int tolerance = Math.max(minHeight, 0) / 2;
        return Math.abs(centerY(left) - centerY(right)) <= tolerance;
    }

    /** 量过没有：宽高至少一项非零。都没量过时坐标一律 0,0，几何排序不可用。 */
    private static boolean isMeasured(int[] rect) {
        return bottom(rect) > top(rect) || rightOf(rect) > leftOf(rect);
    }

    private static int compareInt(int left, int right) {
        if (left < right) {
            return -1;
        }
        return left == right ? 0 : 1;
    }

    private static int top(int[] rect) {
        return rect[0];
    }

    private static int leftOf(int[] rect) {
        return rect[1];
    }

    private static int bottom(int[] rect) {
        return rect[2];
    }

    private static int rightOf(int[] rect) {
        return rect[3];
    }

    private static int centerY(int[] rect) {
        return (top(rect) + bottom(rect)) / 2;
    }

    // ---------------- 内部：装配 ----------------

    /** 链内相邻两项双向对接。 */
    private static void linkVertical(List<View> ordered) {
        for (int i = 0; i + 1 < ordered.size(); i++) {
            View current = ordered.get(i);
            View next = ordered.get(i + 1);
            current.setNextFocusDownId(idOf(next));
            next.setNextFocusUpId(idOf(current));
        }
    }

    /** 入口：UP 自指封顶；不在链里时把 DOWN 接到链头（链空则直奔 tail）。 */
    private static void connectHead(View head, List<View> ordered, View tail) {
        if (head == null) {
            return;
        }
        head.setNextFocusUpId(idOf(head));
        if (ordered.contains(head)) {
            return;
        }
        if (ordered.isEmpty()) {
            head.setNextFocusDownId(idOf(tail == null ? head : tail));
            return;
        }
        head.setNextFocusDownId(idOf(ordered.get(0)));
        ordered.get(0).setNextFocusUpId(idOf(head));
    }

    /** 出口：不在链里时接在链尾之后；在链里则跟着几何顺序，由 {@link #sealBottom} 封底。 */
    private static void connectTail(View tail, List<View> ordered) {
        if (tail == null || ordered.contains(tail)) {
            return;
        }
        if (ordered.isEmpty()) {
            return;
        }
        View last = ordered.get(ordered.size() - 1);
        tail.setNextFocusUpId(idOf(last));
        last.setNextFocusDownId(idOf(tail));
    }

    /**
     * 底部封口，让链条真正闭合、方向键永远有下一站。
     *
     * <p>两种收法，按有没有出口控件分：
     * <ul>
     *   <li><b>没有 tail</b>（关于页这种「一列清单 + 顶部返回」的页）：最末一项 DOWN 回入口，
     *       形成闭环。不接的话 DOWN 会退回几何搜索，而末项之后既没有可聚焦控件、ScrollView
     *   <li><b>有 tail</b>（侦察页这种「底部一排动作按钮」的页）：几何最末一项 DOWN 自指。
     *       tail 自己也被封成自指，符合「页面底部按钮不再往下跑」。</li>
     * </ul>
     */
    private static void sealBottom(List<View> ordered, View tail, View head) {
        View bottom = ordered.isEmpty() ? tail : ordered.get(ordered.size() - 1);
        if (bottom == null) {
            return;
        }
        boolean loopToHead = tail == null && head != null;
        bottom.setNextFocusDownId(loopToHead ? idOf(head) : idOf(bottom));
    }

    /**
     * 给链表里每个控件补齐 id。
     *
     * <p>{@code nextFocus*Id} 只能传 id，传 {@link View#NO_ID} 等于把这条边掐断。
     * 动态生成的列表行、{@code Spinner}、{@code SeekBar} 这类控件默认都没有 id，
     * 不先补一遍就会出现「设了 nextFocusDownId，实际连不上」——链看着装好了，方向键照样丢焦点。
     * 补 id 幂等：已有 id 一律沿用，重复 {@code link} 不会把 id 换掉。
     */
    private static void ensureIds(List<View> views) {
        for (View view : views) {
            idOf(view);
        }
    }

    /**
     * 控件 id，没有就补一个。
     *
     * <p>用 {@link View#generateViewId()}：它的契约就是<b>不与 aapt 生成的 {@code R.id} 冲突</b>
     * （发号空间是低 24 位，而 aapt 的 id 落在 {@code 0x7f} 段、框架 id 落在 {@code 0x01} 段），
     * 所以不会出现「新补的 id 撞上布局里已有的 {@code R.id.*}、nextFocus 指错控件」。
     */
    private static int idOf(View view) {
        if (view.getId() == View.NO_ID) {
            view.setId(View.generateViewId());
        }
        return view.getId();
    }

    // ---------------- 内部：收集 ----------------

    /**
     * 深度优先收集「可聚焦且可见」的控件；container 自身不算（它不该接管方向键）。
     *
     * <p><b>为什么不能只看 isFocusable 就收下</b>：{@code ScrollView} 的构造器里就有
     * {@code setFocusable(true)}，所以它 {@code isFocusable()} 恒为 true。若把它当成一站收下，
     * 在 HUD 设置页被实测抓到的问题（链装好了，{@code channel_spp} 仍然不可达）。
     * 因此判据是：<b>子树里还有可聚焦控件就往下钻，没有了才把它自己当一站</b>。
     *
     * <p>这条判据同时照顾到另一类页面：背景模糊开关行、目标应用磁贴都是「整块可聚焦的容器」，
     * 里面只有标签文本，于是它们自己成为焦点落点，符合视觉直觉。
     *
     * <p>可见性只看 {@code VISIBILITY_MASK}，不用 {@code isShown()}：后者要求视图已 attach
     * 到窗口，而「内容 addView 完就接链」可能发生在首次 layout 之前，那时 {@code isShown()}
     * 恒为 false，链会退化成空链。GONE 子树在递归入口就被剪掉，语义一样。
     */
    private static void collectChildren(View view, List<View> out) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (hasFocusableChild(child)) {
                collectChildren(child, out);
                continue;
            }
            if (child.isFocusable() && !isScrollContainer(child)) {
                out.add(child);
            }
        }
    }

    /**
     * 是不是「会吞掉方向键」的滚动容器。
     *
     * <p>{@code ScrollView} / {@code ListView} 一类自己处理 DPAD_DOWN（滚内容），
     * {@code onKeyDown} 直接返回 true，根本走不到焦点搜索。把它们当链上的一站，
     * 从返回按钮按 DOWN 之后连按 16 次全部落在那个 {@code ScrollView} 上。
     * 内容为空的滚动容器也要一并跳过，它没有任何东西可供操作。
     */
    private static boolean isScrollContainer(View view) {
        return view instanceof ScrollView
                || view instanceof HorizontalScrollView
                || view instanceof AbsListView;
    }

    /** 子树里有没有可聚焦且可见的子孙（判断「该往下钻还是它自己就是一站」）。 */
    private static boolean hasFocusableChild(View view) {
        if (!(view instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (child.isFocusable() || hasFocusableChild(child)) {
                return true;
            }
        }
        return false;
    }

    /** 控件在窗口坐标系里的矩形；未 layout 时为 0,0,0,0，由调用方判退化。 */
    private static int[] boundsOf(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return new int[]{location[1], location[0],
                location[1] + view.getHeight(), location[0] + view.getWidth()};
    }

    /** 工具类不实例化。 */
    private FocusChain() {
    }
}
