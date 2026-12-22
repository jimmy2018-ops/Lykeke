package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 地图模式自绘底图（独立自绘街区路网，不使用任何外部地图图片资源）。
 *
 * <p>底图是一张风格化的城市街区图：浅色底 + 不规则街区块面 + 分等级路网
 * （主干道宽、支路细）+ 一条河，看起来就是「地图」，不是等距灰格子占位。
 * 街区几何全部由固定种子的伪随机算出来，每次绘制一致，不抖动。
 *
 * <p><b>两种裁剪形态</b>（差距表 #12）：
 * <ul>
 *   <li>{@link RoundMapGeometry#SHAPE_ROUND_RECT}（出厂档）：按桌面卡片同一个圆角半径裁切
 *       （半径取 {@link PagePanelStyle#panelCornerRadiusPx}，不在本类写数字）；</li>
 *   <li>{@link RoundMapGeometry#SHAPE_CIRCLE}：按<b>正圆</b>裁切，直径取短边、居中——
 *       圆形雷达式的地图观感。车机地图区域是横长矩形，正圆会切掉不少画面，
 *       所以它是<b>可切换的第二形态</b>而不是出厂形态，由菜单键在两种形态间来回。</li>
 * </ul>
 * 两种形态裁掉的部分都由 {@link #gatherTransparentRegion} 报成透明区，于是透出
 * 底下的桌面底色／壁纸，而不是一圈黑角。裁切用 clipPath（本视图没有硬件图层，
 * clipPath 走软件路径），不用 clipRect 圆角接口——那条接口是 API 21 才有的。
 *
 * <p>真正的地图引擎接入在后续轮次，本视图届时整体替换。
 */
public class MapBackdropView extends View {

    /**
     * 底图配色槽位：每个槽位一对日夜值。
     *
     * <p><b>为什么按槽位而不是按常量直接用</b>：色值搬进 {@code colors.xml} 后，常量
     * 持有的是资源 id，绘制路径上每帧 {@code getResources().getColor()} 在老车机上是白扔的开销。
     * 按槽位在 {@link #init()} 里解一次，{@link #onDraw} 只做数组取值。
     */
    private static final int SLOT_BG = 0;
    private static final int SLOT_BLOCK = 1;
    private static final int SLOT_BLOCK_EDGE = 2;
    private static final int SLOT_ROAD_MINOR = 3;
    private static final int SLOT_ROAD_MAJOR = 4;
    private static final int SLOT_ROAD_STROKE = 5;
    private static final int SLOT_WATER = 6;
    private static final int SLOT_PARK = 7;
    private static final int SLOT_COUNT = 8;

    /** 日间底图配色（浅色地图底，与车机白天档一致）；槽位下标见 SLOT_*。 */
    private static final int[] DAY_RES = {
            R.color.map_bg_day,          // SLOT_BG
            R.color.map_block_day,       // SLOT_BLOCK
            R.color.map_block_edge_day,  // SLOT_BLOCK_EDGE
            R.color.map_road_minor_day,  // SLOT_ROAD_MINOR
            R.color.map_road_major_day,  // SLOT_ROAD_MAJOR
            R.color.map_road_stroke_day, // SLOT_ROAD_STROKE
            R.color.map_water_day,       // SLOT_WATER
            R.color.map_park_day,        // SLOT_PARK
    };

    /** 夜间底图配色（深色路网，护眼）。 */
    private static final int[] NIGHT_RES = {
            R.color.map_bg_night,
            R.color.map_block_night,
            R.color.map_block_edge_night,
            R.color.map_road_minor_night,
            R.color.map_road_major_night,
            R.color.map_road_stroke_night,
            R.color.map_water_night,
            R.color.map_park_night,
    };

    /** 解好的 ARGB 两档；{@link #init()} 里填一次，onDraw 只读。 */
    private final int[] dayColors = new int[SLOT_COUNT];
    private final int[] nightColors = new int[SLOT_COUNT];

    /** 街区格数：横 6 竖 4，格宽高不等，避免「等距格子」的观感。 */
    private static final int COLS = 6;
    private static final int ROWS = 4;

    /** 街区块面相对格子的内缩比例（留出街道宽度）。 */
    private static final float BLOCK_INSET = 0.14f;

    /** 主干道宽度（dp）：横向 2 条、纵向 2 条，宽度按等级递减。 */
    private static final float ROAD_MAJOR_DP = 14f;
    private static final float ROAD_MINOR_DP = 7f;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint roadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint roadStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint parkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    /** 裁切的裁剪路径（圆角矩形或正圆，随形态与尺寸重算）。 */
    private final Path clipPath = new Path();

    /** 裁剪用的矩形（像素，随视图尺寸与圆角半径重算）。 */
    private final RectF clipBounds = new RectF();

    /** 非裁剪那块（像素，给透明区上报用）；复用同一对象，不在测量回调里 new。 */
    private final Rect squareBounds = new Rect();

    /** 圆角半径（px），来自 {@code PagePanelStyle}；随视图尺寸变化时重算。 */
    private int cornerRadiusPx;

    /** 当前裁剪形态，取值见 {@link RoundMapGeometry#SHAPE_ROUND_RECT} 等（差距表 #12）。 */
    private int shape = RoundMapGeometry.SHAPE_ROUND_RECT;

    /** 每列的横向边界（视图宽的比例）：列宽不等，路网自然疏密不均。 */
    private static final float[] COL_EDGES = {0f, 0.19f, 0.33f, 0.52f, 0.68f, 0.85f, 1f};

    /** 每行的纵向边界（视图高的比例）：行高不等，避免横平竖直的等距网格。 */
    private static final float[] ROW_EDGES = {0f, 0.31f, 0.57f, 0.79f, 1f};

    private boolean dayMode = true;

    public MapBackdropView(Context context) {
        super(context);
        init();
    }

    public MapBackdropView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        for (int i = 0; i < SLOT_COUNT; i++) {
            dayColors[i] = getResources().getColor(DAY_RES[i]);
            nightColors[i] = getResources().getColor(NIGHT_RES[i]);
        }
        blockPaint.setStyle(Paint.Style.FILL);
        blockEdgePaint.setStyle(Paint.Style.STROKE);
        blockEdgePaint.setStrokeWidth(dp(1f));
        roadPaint.setStyle(Paint.Style.STROKE);
        roadPaint.setStrokeCap(Paint.Cap.ROUND);
        roadStrokePaint.setStyle(Paint.Style.STROKE);
        roadStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        waterPaint.setStyle(Paint.Style.FILL);
        parkPaint.setStyle(Paint.Style.FILL);
        // 构造时先解一次：onSizeChanged 只在尺寸真变化时回调，首帧之前先有个正确值
        cornerRadiusPx = PagePanelStyle.panelCornerRadiusPx(getResources());
    }

    /** 取当前档某个槽位的颜色。 */
    private int color(int slot) {
        return dayMode ? dayColors[slot] : nightColors[slot];
    }

    /** 日夜切换：换一套底图配色并重绘。 */
    public void setDayNightMode(int dayNightMode) {
        boolean day = DayNightHelper.isDayMode(dayNightMode);
        if (day != dayMode) {
            dayMode = day;
            invalidate();
        }
    }

    /**
     * 设置裁剪形态（差距表 #12）。
     *
     * <p>非法值收敛到圆角矩形（{@link RoundMapGeometry#normalizeShape}），不抛异常：
     * 形态号只来自本类两个常量或 {@link #toggleShape()}，走到这里还被判非法，
     * 只可能是调用方写错，静默回出厂档比崩掉稳。
     *
     * @param newShape 形态号
     */
    public void setShape(int newShape) {
        int safe = RoundMapGeometry.normalizeShape(newShape);
        if (safe == shape) {
            return;
        }
        shape = safe;
        invalidate();
    }

    /** 当前裁剪形态，取值见 {@link RoundMapGeometry#SHAPE_ROUND_RECT} 等。 */
    public int shape() {
        return shape;
    }

    /**
     * 在「圆角矩形」与「正圆」之间切换（菜单键入口）。
     *
     * <p>无触摸屏时这是本视图唯一的形态入口：本轮不给它加箭头高亮或按钮，
     * 菜单键本就在这台车机的方控上，按一下换一档、再按回来。
     */
    public void toggleShape() {
        setShape(RoundMapGeometry.toggleShape(shape));
    }

    /**
     * 菜单键切形态；其余按键交回系统（本视图不抢方向键——焦点归导航卡）。
     *
     * <p>{@code onKeyDown} 而不是 {@code dispatchKeyEvent}：本视图没有子视图，
     * 拿不到焦点时按键根本不会到它这里，两种情况行为一致，不必多覆写一层。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            toggleShape();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        // 整张底图裁进当前形态：裁掉的部分不落任何像素，透过来的就是底下的桌面
        canvas.save();
        canvas.clipPath(clipOf(w, h));
        bgPaint.setColor(color(SLOT_BG));
        canvas.drawRect(0, 0, w, h, bgPaint);
        drawBlocks(canvas, w, h);
        drawWater(canvas, w, h);
        drawRoads(canvas, w, h);
        canvas.restore();
    }

    /**
     * 把裁掉的那块报成透明区。
     *
     * <p><b>为什么必须报</b>：不报的话合成器认为本视图整块矩形都不透明，裁掉的部分会按
     * {@code windowBackground} 刷成一片死黑——看着像「圆形外面贴了个黑框」。
     * 报成透明区后，那一圈不参与本层合成，露出底下桌面自己的底色／壁纸。
     *
     * <p>用「整块矩形减裁剪路径」得到被裁掉的那块，不足一个像素的退化情况直接跳过。
     */
    @Override
    public boolean gatherTransparentRegion(Region region) {
        int w = getWidth();
        int h = getHeight();
        if (region == null || w <= 0 || h <= 0) {
            return super.gatherTransparentRegion(region);
        }
        if (shape == RoundMapGeometry.SHAPE_ROUND_RECT && cornerRadiusPx <= 0) {
            return super.gatherTransparentRegion(region);
        }
        // 视图自己的透明区照旧报一遍（alpha == 0 时整块都算透明）
        super.gatherTransparentRegion(region);
        squareBounds.set(0, 0, w, h);
        Region whole = new Region(squareBounds);
        Region kept = new Region();
        kept.setPath(clipOf(w, h), whole);
        whole.op(kept, Region.Op.DIFFERENCE);
        region.op(whole, Region.Op.UNION);
        return true;
    }

    /**
     * 生成当前尺寸与形态的裁剪路径。
     *
     * <p>圆角矩形先按短边一半钳半径：视图比圆角还矮时（布局刚开始量、或极窄屏），
     * 半径大过短边一半会让圆角路径自己交叉，画出来是个缺口。正圆的尺寸与位置
     * 全部由 {@link RoundMapGeometry#circleBounds} 算，本类不另写一份几何。
     */
    private Path clipOf(int w, int h) {
        clipPath.reset();
        if (shape == RoundMapGeometry.SHAPE_CIRCLE) {
            int[] circle = RoundMapGeometry.circleBounds(w, h);
            clipPath.addCircle((circle[0] + circle[2]) / 2f, (circle[1] + circle[3]) / 2f,
                    RoundMapGeometry.circleRadius(w, h), Path.Direction.CW);
            return clipPath;
        }
        float radius = RoundMapGeometry.roundRectRadius(w, h, cornerRadiusPx);
        clipBounds.set(0f, 0f, w, h);
        clipPath.addRoundRect(clipBounds, radius, radius, Path.Direction.CW);
        return clipPath;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // 只在尺寸变化时重解一次：onDraw 每帧 getDimensionPixelSize 是老车机上的白扔开销
        cornerRadiusPx = PagePanelStyle.panelCornerRadiusPx(getResources());
    }

    /**
     * 街区块面：每格按固定种子取内缩与偏移，大小不一、错落分布。
     *
     * <p>列宽与行高都不等（见 {@link #COL_EDGES} / {@link #ROW_EDGES}），
     * 再用「格号哈希」决定内缩量：同一块屏每次重绘的街区完全一致，
     * 滚动 / 日夜切换时不会跳，但不会看起来像等距灰格子。
     */
    private void drawBlocks(Canvas canvas, int w, int h) {
        blockPaint.setColor(color(SLOT_BLOCK));
        blockEdgePaint.setColor(color(SLOT_BLOCK_EDGE));
        parkPaint.setColor(color(SLOT_PARK));
        for (int col = 0; col < COLS; col++) {
            for (int row = 0; row < ROWS; row++) {
                int seed = col * 31 + row * 17;
                float cellLeft = w * COL_EDGES[col];
                float cellRight = w * COL_EDGES[col + 1];
                float cellTop = h * ROW_EDGES[row];
                float cellBottom = h * ROW_EDGES[row + 1];
                float cellW = cellRight - cellLeft;
                float cellH = cellBottom - cellTop;
                // 每格内缩量按种子浮动，街区边界因此不对齐
                float insetX = cellW * (BLOCK_INSET + (seed % 4) * 0.02f);
                float insetY = cellH * (BLOCK_INSET + (seed % 3) * 0.03f);
                float left = cellLeft + insetX;
                float top = cellTop + insetY;
                float right = cellRight - insetX;
                float bottom = cellBottom - insetY;
                if (right <= left || bottom <= top) {
                    continue;
                }
                canvas.drawRect(left, top, right, bottom, blockPaint);
                canvas.drawRect(left, top, right, bottom, blockEdgePaint);
                // 每 7 格挑一格当绿地：城市地图里得有公园，不然全是水泥
                if (seed % 7 == 0) {
                    canvas.drawRect(left, top, right, bottom, parkPaint);
                }
            }
        }
    }

    /**
     * 路网：支路沿不等宽街区的边界走，主干道另有两条横两条纵（含一条斜穿）。
     *
     * <p>先画比路面宽 2dp 的路基色再画路面，做出「有路基的路」，与等距细线完全不同。
     */
    private void drawRoads(Canvas canvas, int w, int h) {
        int minorColor = color(SLOT_ROAD_MINOR);
        int majorColor = color(SLOT_ROAD_MAJOR);
        int strokeColor = color(SLOT_ROAD_STROKE);

        drawMinorRoads(canvas, w, h, minorColor, strokeColor);
        drawMajorRoads(canvas, w, h, majorColor, strokeColor);
    }

    /** 支路：沿不等宽街区的每条边界走一条，宽度细一档。 */
    private void drawMinorRoads(Canvas canvas, int w, int h, int roadColor, int strokeColor) {
        float width = dp(ROAD_MINOR_DP);
        for (int col = 1; col < COLS; col++) {
            float x = w * COL_EDGES[col];
            drawRoadLine(canvas, x, 0, x, h, width, roadColor, strokeColor);
        }
        for (int row = 1; row < ROWS; row++) {
            float y = h * ROW_EDGES[row];
            drawRoadLine(canvas, 0, y, w, y, width, roadColor, strokeColor);
        }
    }

    /** 主干道：一横一纵偏置交叉（不在正中，避免十字准星的观感）+ 一条斜穿快速路。 */
    private void drawMajorRoads(Canvas canvas, int w, int h, int roadColor, int strokeColor) {
        float width = dp(ROAD_MAJOR_DP);
        drawRoadLine(canvas, 0, h * 0.44f, w, h * 0.44f, width, roadColor, strokeColor);
        drawRoadLine(canvas, w * 0.61f, 0, w * 0.61f, h, width, roadColor, strokeColor);
        // 一条斜穿的城市快速路，让路网不再只有横竖两向
        drawRoadLine(canvas, w * 0.05f, h, w * 0.78f, 0, width, roadColor, strokeColor);
    }

    /** 一条路：先画比路面宽 2dp 的路基色，再画路面。 */
    private void drawRoadLine(Canvas canvas, float x1, float y1, float x2, float y2,
                              float width, int roadColor, int strokeColor) {
        roadStrokePaint.setStrokeWidth(width + dp(2f));
        roadStrokePaint.setColor(strokeColor);
        canvas.drawLine(x1, y1, x2, y2, roadStrokePaint);
        roadPaint.setStrokeWidth(width);
        roadPaint.setColor(roadColor);
        canvas.drawLine(x1, y1, x2, y2, roadPaint);
    }

    /** 河流：从左下角斜穿到右侧，给底图一条明确的非路网地物。 */
    private void drawWater(Canvas canvas, int w, int h) {
        waterPaint.setColor(color(SLOT_WATER));
        path.reset();
        path.moveTo(0, h * 0.86f);
        path.cubicTo(w * 0.26f, h * 0.74f, w * 0.52f, h * 0.98f, w, h * 0.78f);
        path.lineTo(w, h);
        path.lineTo(0, h);
        path.close();
        canvas.drawPath(path, waterPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
