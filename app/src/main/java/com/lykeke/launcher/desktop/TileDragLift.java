package com.lykeke.launcher.desktop;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>只做两件事</b>：
 * <ol>
 *   <li>给被拿起的卡片加放大与位移（{@link #SCALE}、{@link #moveBy(float, float)}）；</li>
 *   <li>让这条父链<b>不裁剪</b>——卡片放大 1.1 倍会超出卡片带边界，父容器默认
 *       {@code clipChildren=true} 会把上下各 5% 切掉，圆角被削平，看着像坏了。</li>
 * </ol>
 *
 * <p><b>为什么不用 elevation / translationZ</b>：那是 API 21 起的属性，本项目下限是 API 19
 * （见 {@code 项目约定.md} §1），老车机上设了也没效果。投影因此画在覆盖层里
 * （{@link DesignerOverlayPainter#drawLiftShadow}），本类只负责几何。
 *
 * <p><b>为什么不新增色值 / drawable</b>：拿起态不贴任何底图，只改两个 View 属性
 * （{@code setScaleX/Y}、{@code setTranslationX/Y}，都是 API 11 起）与父容器的
 * {@code setClipChildren}；影子是覆盖层画的一圈环，颜色复用既有阴影令牌。
 *
 * <p><b>裁剪开关按原值还原</b>：父链上原本就 {@code clipChildren=false} 的容器，
 * 放下时不能一律改成 {@code true}——那会连带改变别人的溢出行为。本类逐层记下原值。
 *
 * <p><b>几何是纯函数</b>（{@link #scaledBounds}）：放大后的矩形只由「原矩形 + 缩放比 + 位移」
 * 决定，与 View 当前矩阵无关，因此能在 JVM 单测里逐条验，不靠在真机上量像素。
 */
final class TileDragLift {

    /**
     * 拿起后的放大倍数。
     *
     * <p><b>这个数由派单给定</b>（「卡片放大 1.1x」），不是本类自己挑的：
     * 视觉取值归界面规范，实现只照做，不另立一套。
     */
    static final float SCALE = 1.1f;

    /** 被拿起的卡片；null 表示当前没拿着。 */
    private View lifted;

    /** 为了不裁剪而临时改过的父容器，以及它<b>原来</b>的 {@code clipChildren} 值。 */
    private final List<ViewGroup> unclipped = new ArrayList<ViewGroup>();
    private final List<Boolean> originalClip = new ArrayList<Boolean>();

    /** 卡片拿起时在覆盖层坐标系里的原始矩形（画影子的基准）；没拿着时为空。 */
    private final Rect base = new Rect();

    /** 当前位移（像素），由手指位移直接赋值，不做动画。 */
    private float translationX;
    private float translationY;

    /** 当前是否拿着某张卡。 */
    boolean isLifted() {
        return lifted != null;
    }

    /** 当前位移 x（像素）。 */
    float translationX() {
        return translationX;
    }

    /** 当前位移 y（像素）。 */
    float translationY() {
        return translationY;
    }

    /**
     * 拿起一张卡片：放大，并让父链不裁剪。
     *
     * 而「子视图下标 = 槽位下标」是本工程布局的既定映射，打乱之后落点会算错。
     * 悬浮感由放大 + 覆盖层那圈影子给出，足够。
     *
     * @param child    要拿起的卡片视图；null 时什么都不做
     * @param clipStop 裁剪链的终点（通常是磁贴容器）；为 null 时处理到最顶一层 ViewGroup
     * @return true 表示确实拿起了
     */
    boolean lift(View child, ViewGroup clipStop) {
        return lift(child, clipStop, null);
    }

    /**
     * 拿起一张卡片（带几何基准）。
     *
     * @param child    要拿起的卡片视图；null 时什么都不做
     * @param clipStop 裁剪链的终点（通常是磁贴容器）；为 null 时处理到最顶一层 ViewGroup
     * @param baseNow  卡片此刻在覆盖层坐标系里的矩形；null 或空矩形时不画影子
     * @return true 表示确实拿起了
     */
    boolean lift(View child, ViewGroup clipStop, Rect baseNow) {
        clear();
        if (child == null) {
            return false;
        }
        lifted = child;
        translationX = 0f;
        translationY = 0f;
        if (baseNow == null || baseNow.isEmpty()) {
            base.setEmpty();
        } else {
            base.set(baseNow);
        }
        child.setScaleX(SCALE);
        child.setScaleY(SCALE);
        child.setTranslationX(0f);
        child.setTranslationY(0f);
        unclipChain(child, clipStop);
        return true;
    }

    /**
     * 拿起中的卡片矩形（放大 + 跟随位移之后）。
     *
     * @param out 结果矩形
     * @return true 表示当前确实拿着且有几何可画
     */
    boolean boundsInto(Rect out) {
        if (lifted == null || base.isEmpty() || out == null) {
            return false;
        }
        scaledBounds(base, SCALE, translationX, translationY, out);
        return true;
    }

    /**
     * 卡片<b>拿起前</b>的原始矩形（覆盖层坐标）。
     *
     * <p><b>为什么落点判定必须用它</b>：卡片被拿起后我们会给 View 设
     * {@code translationX/Y} 与 {@code setScaleX/Y}，而 {@code getLocationInWindow}
     * 会把这两个变换算进返回值。若落点判定仍按「磁贴此刻的窗口位置」取几何，
     * 被拖的那块卡永远罩着手指——目标行／行内位置就永远算回它自己原来的地方，
     * 表现为「怎么拖都掉回原位」。
     *
     * @param out 结果矩形
     * @return true 表示当前拿着某张卡且拿到了它的原位
     */
    boolean baseInto(Rect out) {
        if (lifted == null || base.isEmpty() || out == null) {
            return false;
        }
        out.set(base);
        return true;
    }

    /**
     * 跟手位移：直接赋值，不是动画。
     *
     * @param x 相对按下点的横向位移（像素）
     * @param y 相对按下点的纵向位移（像素）
     */
    void moveBy(float x, float y) {
        translationX = x;
        translationY = y;
        if (lifted != null) {
            lifted.setTranslationX(x);
            lifted.setTranslationY(y);
        }
    }

    /**
     * 放下：缩放与位移归零，父链的裁剪开关按原值还回去。
     *
     * <p>必须在<b>改清单之前</b>调：一旦控制器换了顺序，模式视图会重建卡片带，
     * 手里这个 View 可能已经不在树上了——那时再改它的属性，新卡片会是「放大的」。
     */
    void clear() {
        if (lifted != null) {
            lifted.setScaleX(1f);
            lifted.setScaleY(1f);
            lifted.setTranslationX(0f);
            lifted.setTranslationY(0f);
            lifted = null;
        }
        for (int i = unclipped.size() - 1; i >= 0; i--) {
            unclipped.get(i).setClipChildren(originalClip.get(i));
        }
        unclipped.clear();
        originalClip.clear();
        base.setEmpty();
        translationX = 0f;
        translationY = 0f;
    }

    /** 从卡片往上逐层关掉裁剪，直到 {@code clipStop}（含）为止。 */
    private void unclipChain(View child, ViewGroup clipStop) {
        ViewParent parent = child.getParent();
        while (parent instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) parent;
            unclipped.add(group);
            originalClip.add(group.getClipChildren());
            group.setClipChildren(false);
            if (group == clipStop) {
                return;                      // 容器本身也放行：卡片可以探出带外一小截
            }
            parent = group.getParent();
        }
    }

    /**
     * 放大后的矩形（纯算术，可 JVM 单测）。
     *
     * <p>缩放以卡片中心为轴（与 {@code View.setScaleX} 的默认 pivot 一致），
     * 再由位移整体平移。两者都是我们自己设的值，因此不需要读 View 的矩阵。
     *
     * <p><b>为什么入参出参都是裸坐标而不是 {@link Rect}</b>：{@code android.graphics.Rect}
     * 在 JVM 单测的空壳 android.jar 里所有取值方法都返回 0（{@code returnDefaultValues=true}），
     * 拿它当算术入口就一个字都验不了。本方法只认四个整数 + 两个浮点，{@link #scaledBounds}
     * 才是 Rect 的适配层——算术只有这一份，两条入口不可能算出两个答案。
     *
     * @param left   原矩形左边
     * @param top    原矩形上边
     * @param right  原矩形右边
     * @param bottom 原矩形下边
     * @param scale  缩放比；非正数按 1 处理
     * @param dx     横向位移
     * @param dy     纵向位移
     * @param out    结果矩形（长度 4：left / top / right / bottom），不得为 null
     */
    static void scaledEdges(int left, int top, int right, int bottom,
                            float scale, float dx, float dy, int[] out) {
        float ratio = scale > 0f ? scale : 1f;
        float width = right - left;
        float height = bottom - top;
        float centerX = left + width / 2f + dx;
        float centerY = top + height / 2f + dy;
        float halfWidth = width * ratio / 2f;
        float halfHeight = height * ratio / 2f;
        out[0] = Math.round(centerX - halfWidth);
        out[1] = Math.round(centerY - halfHeight);
        out[2] = Math.round(centerX + halfWidth);
        out[3] = Math.round(centerY + halfHeight);
    }

    /**
     * {@link #scaledEdges} 的 {@link Rect} 适配层（真实绘制走这里）。
     *
     * @param source 原矩形（覆盖层坐标），不得为 null
     * @param scale  缩放比；非正数按 1 处理
     * @param dx     横向位移
     * @param dy     纵向位移
     * @param out    结果矩形，不得为 null
     */
    static void scaledBounds(Rect source, float scale, float dx, float dy, Rect out) {
        int[] edges = EDGES.get();
        scaledEdges(source.left, source.top, source.right, source.bottom, scale, dx, dy, edges);
        out.set(edges[0], edges[1], edges[2], edges[3]);
    }

    /** 逐线程复用四个整数，{@code onDraw} 那条路上不 new 数组。 */
    private static final ThreadLocal<int[]> EDGES = new ThreadLocal<int[]>() {
        @Override
        protected int[] initialValue() {
            return new int[4];
        }
    };
}
