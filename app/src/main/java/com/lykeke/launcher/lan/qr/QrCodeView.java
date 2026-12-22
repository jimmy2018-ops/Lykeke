package com.lykeke.launcher.lan.qr;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

/**
 * 二维码绘制视图（UI 表现层）：把 {@link QrEncoder.QrCode} 画成一格一格的方块。
 *
 * <p><b>为什么用 Canvas 逐格画而不是出 Bitmap</b>：一次编码只有一个码，
 * 逐格 {@code drawRect} 在 33×33 这个量级上足够快（一千来个方块），
 * 且省掉一张位图的内存——老车机上内存比 CPU 金贵。真要缓存时再改成位图，
 * 接口不变（{@link #setCode} 传入即可）。
 *
 * <p><b>不缓存旧码</b>：地址变了就 {@link #setCode} 换一份、{@code invalidate} 重画，
 * 不留第二份矩阵。开关关掉时由调用方 {@code setVisibility(GONE)} 收起来。
 *
 * <p><b>静区</b>：二维码四周必须留白（规范要求至少 4 个模块宽），少了扫码器定位不到，
 * 所以本视图在内容外面内缩 {@value #QUIET_ZONE_MODULES} 个模块再画。
 */
public class QrCodeView extends View {

    /** 静区宽度（模块数）：规范要求 ≥4，取 4。 */
    private static final int QUIET_ZONE_MODULES = 4;

    private final Paint darkPaint = new Paint();
    private final Paint lightPaint = new Paint();
    private final Rect cell = new Rect();

    /** 当前要画的码；为 null 时不画（视图应当已被 GONE 收起）。 */
    private QrEncoder.QrCode code;

    public QrCodeView(Context context) {
        super(context);
        init();
    }

    /**
     * 布局 inflate 用的构造函数。
     *
     * <p><b>必须有</b>：{@code LayoutInflater} 从 XML 造自定义 View 时，找的是
     * {@code (Context, AttributeSet)} 这个签名；少了它，{@code page_lan_transfer.xml}
     * 这一点在单测里发现不了——JVM 单测不跑 inflate，只有真机点开页面才暴露。
     */
    public QrCodeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        darkPaint.setStyle(Paint.Style.FILL);
        // 深色模块用纯黑：二维码靠对比度扫，浅灰深色在车机低对比屏幕上会扫不出
        darkPaint.setColor(0xFF000000);
        lightPaint.setStyle(Paint.Style.FILL);
        lightPaint.setColor(0xFFFFFFFF);
        setWillNotDraw(false);
    }

    /**
     * 换一份码并重绘。
     *
     * @param code 新码；null 表示当前不该显示（视图会清空，但仍需调用方收起来）
     */
    public void setCode(QrEncoder.QrCode code) {
        if (this.code == code) {
            return;
        }
        this.code = code;
        invalidate();
    }

    /** 当前码的版本号；没有码时返回 0（单测用）。 */
    public int version() {
        return code == null ? 0 : code.version;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        QrEncoder.QrCode current = code;
        if (current == null) {
            return;
        }
        // 方码：宽高取同一值，能塞进给的空间即可
        int side = Math.min(getMeasuredWidth(), getMeasuredHeight());
        if (side > 0) {
            setMeasuredDimension(side, side);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        QrEncoder.QrCode current = code;
        if (current == null) {
            return;
        }
        int side = Math.min(getWidth(), getHeight());
        if (side <= 0) {
            return;
        }
        int totalModules = current.size + QUIET_ZONE_MODULES * 2;
        // 每格取整：格宽带小数会在模块之间留下半像素灰缝，某些扫码器会把它读成噪声
        int cellSize = Math.max(1, side / totalModules);
        int drawnSide = cellSize * totalModules;
        int left = (getWidth() - drawnSide) / 2;
        int top = (getHeight() - drawnSide) / 2;

        canvas.drawRect(left, top, left + drawnSide, top + drawnSide, lightPaint);
        int originX = left + cellSize * QUIET_ZONE_MODULES;
        int originY = top + cellSize * QUIET_ZONE_MODULES;
        for (int row = 0; row < current.size; row++) {
            for (int col = 0; col < current.size; col++) {
                if (!current.isDark(row, col)) {
                    continue;
                }
                int x = originX + col * cellSize;
                int y = originY + row * cellSize;
                cell.set(x, y, x + cellSize, y + cellSize);
                canvas.drawRect(cell, darkPaint);
            }
        }
    }
}
