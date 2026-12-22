package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 *
 * <hr>
 * <p><b>为什么要自绘</b>：现成的图标素材都是<b>别人的</b>位图——按 C 类红线，
 * 本工程一个字节都不能复制，也不能为此去引第三方图标库。
 * 本工程的磁贴是<b>编译期注册表里的固定几种</b>（音乐 / 天气 / 胎压 / 时钟 / 车辆 /
 * 里程 / 能量 / 第三方小部件 / 他 App 小窗 / 组合卡），所以只要按 token 画一套
 * <b>通用几何轮廓</b>就够了：一眼能分辨是哪一类，又不指向任何具体软件。
 *
 * <p><b>为什么用「图元表 + 一个循环」而不是十个 {@code drawXxx}</b>：一个 {@code switch}
 * 十来个 {@code case} 当场把圈复杂度顶到门槛以上（本工程 §2 门槛是 10）；十个 if 分支同理。
 * 现在每种图标是一张<b>纯数据</b>的图元表（{@link #GLYPHS}），绘制端只有一个循环 + 四种图元，
 * 加一种卡片只需要在表里加一行。
 *
 * <p><b>坐标口径</b>：所有图元都写在 40×40 的虚拟画布上，绘制时按实际边长等比缩放——
 * 与既有 {@code drawable/ic_toolbox_*.xml} 的 {@code viewportWidth/Height=40} 一致。
 *
 * <p><b>API 19</b>：只用 {@code RectF} 重载的 {@code drawRoundRect} / {@code drawOval} /
 * {@code drawArc} 与 {@code drawLine}，不用任何 API 21 的 float 四参重载。
 */
final class TileGlyphDrawable extends Drawable {

    /** 虚拟画布边长（与既有矢量图标的 viewport 一致）。 */
    private static final float VIEWPORT = 40f;

    /** 图元：椭圆。{@code {OVAL, left, top, right, bottom}}。 */
    private static final int OVAL = 1;

    /** 图元：圆角矩形。{@code {ROUND_RECT, left, top, right, bottom, radius}}。 */
    private static final int ROUND_RECT = 2;

    /** 图元：线段。{@code {LINE, x1, y1, x2, y2}}。 */
    private static final int LINE = 3;

    /** 图元：弧线。{@code {ARC, left, top, right, bottom, startAngle, sweepAngle}}。 */
    private static final int ARC = 4;

    /**
     * 每类磁贴的图标图元表。
     *
     * <p>顺序与 {@code IDesignerController.TILE_*} 的注册表顺序一致：
     * 音乐 / 天气 / 胎压 / 时钟 / 车辆 / 里程 / 能量 / 小部件 / 小窗 / 组合卡。
     * 表里没有的 token 走后备档（{@link #FALLBACK}）——新增卡片忘了登记时画一枚通用方块，
     * 不会画出一片空白。
     */
    private static final int[][][] GLYPHS = {
            // 0 音乐：符头 + 符干 + 符尾
            {{OVAL, 10, 24, 20, 34}, {LINE, 20, 8, 20, 29}, {LINE, 20, 8, 31, 11}},
            // 1 天气：太阳 + 云
            {{OVAL, 24, 7, 34, 17}, {ARC, 6, 16, 34, 34, 200, 140}, {LINE, 12, 34, 28, 34}},
            // 2 胎压：外胎 + 轮毂
            {{ROUND_RECT, 6, 8, 34, 32, 8}, {OVAL, 15, 14, 25, 26}},
            // 3 时钟：表盘 + 两根指针
            {{OVAL, 6, 6, 34, 34}, {LINE, 20, 20, 20, 12}, {LINE, 20, 20, 27, 23}},
            // 4 车辆：车顶弧 + 车身 + 两个轮子
            {{ARC, 8, 8, 32, 26, 200, 140}, {ROUND_RECT, 5, 18, 35, 28, 4},
                    {OVAL, 9, 26, 17, 34}, {OVAL, 23, 26, 31, 34}},
            // 5 里程：仪表盘 + 指针
            {{ARC, 6, 10, 34, 38, 180, 180}, {LINE, 20, 24, 28, 15}, {OVAL, 17, 21, 23, 27}},
            // 6 能量：电池壳 + 正极 + 电量条
            {{ROUND_RECT, 5, 12, 30, 28, 4}, {ROUND_RECT, 30, 17, 35, 23, 2},
                    {ROUND_RECT, 9, 16, 21, 24, 2}},
            // 7 第三方小部件：四个格子
            {{ROUND_RECT, 6, 6, 18, 18, 3}, {ROUND_RECT, 22, 6, 34, 18, 3},
                    {ROUND_RECT, 6, 22, 18, 34, 3}, {ROUND_RECT, 22, 22, 34, 34, 3}},
            // 8 他 App 小窗：外框 + 标题条
            {{ROUND_RECT, 5, 7, 35, 33, 4}, {LINE, 5, 15, 35, 15}, {LINE, 11, 22, 25, 22}},
            // 9 组合卡：三段并排
            {{ROUND_RECT, 5, 12, 13, 28, 2}, {ROUND_RECT, 16, 12, 24, 28, 2},
                    {ROUND_RECT, 27, 12, 35, 28, 2}},
    };

    /** 未登记 token 的后备图：一枚圆角方块，读起来像「一块卡片」。 */
    private static final int[][] FALLBACK = {{ROUND_RECT, 8, 8, 32, 32, 6}};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final int[][] glyph;

    /**
     * @param context 取配色
     * @param token   磁贴 token，取值见 {@code IDesignerController#TILE_*}
     */
    TileGlyphDrawable(Context context, String token) {
        this.glyph = glyphOf(token);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(ContextCompat.getColor(context, R.color.fg));
    }

    /** token → 图元表；顺序与注册表一致，未知 token 走后备档。 */
    private static int[][] glyphOf(String token) {
        int index = indexOf(token);
        return index >= 0 ? GLYPHS[index] : FALLBACK;
    }

    /** 注册表顺序的 token 表（本类只用来定位图元，不认识业务）。 */
    private static int indexOf(String token) {
        String[] order = {
                com.lykeke.launcher.designer.IDesignerController.TILE_MUSIC,
                com.lykeke.launcher.designer.IDesignerController.TILE_WEATHER,
                com.lykeke.launcher.designer.IDesignerController.TILE_TIRE,
                com.lykeke.launcher.designer.IDesignerController.TILE_CLOCK,
                com.lykeke.launcher.designer.IDesignerController.TILE_VEHICLE,
                com.lykeke.launcher.designer.IDesignerController.TILE_MILEAGE,
                com.lykeke.launcher.designer.IDesignerController.TILE_ENERGY,
                com.lykeke.launcher.designer.IDesignerController.TILE_WIDGET,
                com.lykeke.launcher.designer.IDesignerController.TILE_EMBED,
                com.lykeke.launcher.designer.IDesignerController.TILE_COMBINED,
        };
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(token)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        // 按边长等比缩放：虚拟 40×40 画布铺进实际 bounds，四周留 15% 呼吸位
        float side = Math.min(bounds.width(), bounds.height());
        float scale = side * 0.85f / VIEWPORT;
        float left = bounds.left + (bounds.width() - side * 0.85f) / 2f;
        float top = bounds.top + (bounds.height() - side * 0.85f) / 2f;
        paint.setStrokeWidth(Math.max(1.5f, side * 0.07f));
        for (int[] primitive : glyph) {
            drawPrimitive(canvas, primitive, left, top, scale);
        }
    }

    /** 画一个图元；坐标先按虚拟画布解到实际像素。 */
    private void drawPrimitive(Canvas canvas, int[] op, float left, float top, float scale) {
        if (op.length < 5) {
            return;
        }
        if (op[0] == LINE) {
            canvas.drawLine(left + op[1] * scale, top + op[2] * scale,
                    left + op[3] * scale, top + op[4] * scale, paint);
            return;
        }
        box.set(left + op[1] * scale, top + op[2] * scale,
                left + op[3] * scale, top + op[4] * scale);
        if (op[0] == OVAL) {
            canvas.drawOval(box, paint);
        } else if (op[0] == ROUND_RECT) {
            float radius = (op.length > 5 ? op[5] : 4) * scale;
            canvas.drawRoundRect(box, radius, radius, paint);
        } else if (op[0] == ARC && op.length >= 7) {
            canvas.drawArc(box, op[5], op[6], false, paint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
