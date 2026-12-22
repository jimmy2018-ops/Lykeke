package com.lykeke.launcher.desktop;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import com.lykeke.launcher.designer.CardGrid;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;

import java.util.List;

/**
 *
 * 用户要「想什么大小就什么大小」，本类的 {@link #nextSpan(int, int)} 每次只走一格，
 * 因此连续双击就能把一张卡从 1/6 宽调到整行宽。
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 有近 500 行、顶在门槛上，
 * 放不下「循环 + 文案 + 落标」这套表。抽出来还有个好处：{@link #nextSpan(int, int)} 与
 * {@link #labelOf(int)} 零 Android 依赖，能在 JVM 上直接单测。
 *
 * <p><b>循环口径</b>：1 → 2 → 3 → 4 → 5 → 6 → 1。非法格数一律<b>回落 1 格</b>，
 * 先让用户看见一块最小卡，再双击放大，比一上来就铺满整行更容易纠正。
 *
 * <p><b>不分层</b>：只读 {@code designer} 包的值对象与接口，自己无字段、无单例，
 * 与 {@code ui/PagePanelStyle} 同一口径。
 */
public final class DesignerSizeBadge {

    /** 徽标离磁贴右下角的留白（dp）。 */
    private static final float INSET_DP = 3f;

    /**
     * 下一个格数；非法值回落 {@value IDesignerController#SPAN_MIN} 格，
     * 到 {@value CardGrid#CELLS} 格之后回到 {@value IDesignerController#SPAN_MIN}。
     *
     * @param current 当前格数；{@link IDesignerController#SPAN_AUTO} 或越界值按最小格数处理
     * @return {@value IDesignerController#SPAN_MIN}~{@value CardGrid#CELLS}
     */
    public static int nextSpan(int current) {
        if (current < IDesignerController.SPAN_MIN || current >= CardGrid.CELLS) {
            return IDesignerController.SPAN_MIN;
        }
        return current + 1;
    }

    /**
     * 格数 → 徽标文本（如「占 4 格」）。
     *
     * <p>用「格」而不是「几×几」：网格是本轮用户唯一需要理解的概念，
     * 说「占几格」他一看就知道宽度会变多少。
     *
     * @param span 格数；非法值按 1 格显示，与 {@link #nextSpan(int)} 的回落一致
     */
    public static String labelOf(int span) {
        int cells = span < IDesignerController.SPAN_MIN ? IDesignerController.SPAN_MIN
                : Math.min(span, CardGrid.CELLS);
        return "占 " + cells + " 格";
    }

    /**
     * 把当前选中的磁贴换到下一档格数。
     *
     * @param controller 设计器；为 null、未选中或下标越界时静默返回 false
     * @return true 表示确实提交了一次换档
     */
    public static boolean cycle(IDesignerController controller) {
        if (controller == null) {
            return false;
        }
        int index = controller.selectedIndex();
        List<TileConfig> tiles = controller.tiles();
        if (index < 0 || index >= tiles.size()) {
            return false;
        }
        int current = tiles.get(index).spanOf();
        controller.setSpan(index, nextSpan(current));
        return true;
    }

    /**
     *
     * <p><b>为什么方向键改「移一格」而不是「换顺序」</b>：位置由用户直接定，
     * 一格一格推正是「微调」该有的手感。位置已经是自动排的，就从它现在实际所在的那一格
     * 起步——否则第一下按键会让卡片莫名其妙跳回最左边。
     *
     * @param controller 设计器；为 null、未选中或下标越界时静默返回 false
     * @param direction  正数右移、负数左移
     * @return true 表示确实提交了一次移动
     */
    public static boolean stepCol(IDesignerController controller, int direction) {
        if (controller == null || direction == 0) {
            return false;
        }
        int index = controller.selectedIndex();
        List<TileConfig> tiles = controller.tiles();
        if (index < 0 || index >= tiles.size()) {
            return false;
        }
        int from = resolvedColOf(tiles, index);
        // 按这张卡自己的宽度钳：占 4 格的卡最右只能到第 3 格，否则右边缘出网格、整带缩水
        int target = CardGrid.clampColForSpan(from + direction, tiles.get(index).spanOf());
        // 已在该格且本来就显式摆在那儿：控制器自己会静默返回，按键照旧被吃掉
        controller.setCol(index, target);
        return true;
    }

    /**
     * 这张磁贴现在实际占哪一格（把自动排解成具体格号）。
     *
     * <p><b>结果一定落在网格内</b>：{@link CardGrid#resolveCols} 在总宽超过
     * {@value CardGrid#CELLS} 格时会把卡片往后推（碰撞让位），推出网格之后
     * （车辆模式四块卡合计 24 格，选到后两块时徽标画出 13/6、19/6）。
     * 网格只有 6 格，格号必须夹回 {@code 0 ~ CELLS-1}；卡片实际被压缩到多宽由
     * {@link VehicleCardBand} 的等比压缩负责，不是格号该表达的事。
     *
     * @param tiles 清单
     * @param index 下标
     * @return 起始格号，恒在 0~{@value CardGrid#CELLS}-1；越界入参返回 0
     */
    static int resolvedColOf(List<TileConfig> tiles, int index) {
        if (tiles == null || index < 0 || index >= tiles.size()) {
            return 0;
        }
        int[] cols = new int[tiles.size()];
        int[] spans = new int[tiles.size()];
        for (int i = 0; i < tiles.size(); i++) {
            cols[i] = tiles.get(i).col();
            spans[i] = tiles.get(i).spanOf();
        }
        int[] resolved = CardGrid.resolveCols(cols, spans);
        return Math.min(resolved[index], CardGrid.CELLS - 1);
    }

    /**
     * 在磁贴右下角画尺寸徽标。
     *
     * <p>为什么贴右下角：左上角常被「名称 · 显隐态」占着，只有右下角是空的。
     *
     * @param canvas 画布
     * @param paint  已配好颜色与字号的画笔（由调用方复用）
     * @param bounds 磁贴矩形
     * @param span   占几格
     * @param inset  右下角留白像素
     */
    public static void draw(Canvas canvas, Paint paint, Rect bounds, int span, float inset) {
        String text = labelOf(span);
        canvas.drawText(text, bounds.right - inset - paint.measureText(text),
                bounds.bottom - inset, paint);
    }

    /** 徽标右下留白像素。 */
    public static float insetPx(float density) {
        return INSET_DP * density;
    }

    /** 工具类不实例化。 */
    private DesignerSizeBadge() {
    }
}
