package com.lykeke.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.domain.HsvColor;

/**
 *
 * <hr>
 * <p><b>为什么不用 {@code SeekBar}</b>：色相条要画的是「一整条彩虹」，
 * {@code SeekBar} 的 progressDrawable 是九个色块拼不出连续渐变；SV 条要画
 * 「左灰右纯色」的渐变，同样拼不出来。自绘 {@code Canvas} + {@code LinearGradient} 一步到位，
 * 且<b>零图片素材</b>（红线：不许引入外部资源）。
 *
 * <p><b>两种形态同一套代码</b>：{@link #KIND_HUE} 只画色相，
 * {@link #KIND_SATURATION} / {@link #KIND_VALUE} 画「当前色相下的饱和度/明度」。
 * 形态之间只差一个 {@code shader}，绘制逻辑、焦点框、按键处理完全共用。
 *
 * <p><b>方向键可达（派单硬要求）</b>：本类覆写 {@link #onKeyDown}，
 * 左右（色相 / 饱和度）与上下（明度）都能调，{@code DPAD_CENTER} 什么都不做
 * （滑动条没有「确认」这个语义）。因此<b>没有触摸屏也能调出一支颜色</b>。
 *
 * <p><b>draw 里不 new 对象</b>：{@link Paint} / {@link RectF} 都在构造期备好；
 * 渐变只在<b>尺寸或色相变化时</b>重建（{@link #buildShader()} 里判一次），
 * 不是每帧重建——老车机（IMX6）上每帧造一个 {@code LinearGradient} 会让滑动发涩。
 *
 * <p><b>纯算术在 domain</b>：坐标 ↔ 色相/饱和度/明度的换算全部走
 * {@link HsvColor}（零 Android import、可 JVM 单测），本类只负责画与收事件。
 */
public class HsvPickerView extends View {

    /** 形态：色相条。 */
    public static final int KIND_HUE = 0;

    /** 形态：饱和度条（横向 = 饱和度，纵向渐变表示明度）。 */
    public static final int KIND_SATURATION = 1;

    /** 形态：明度条（横向 = 明度）。 */
    public static final int KIND_VALUE = 2;

    /** 方向键一次调多少（色相：度；饱和度 / 明度：0~1 的比例）。 */
    private static final float KEY_STEP_HUE = 6f;

    /** 方向键一次调多少饱和度 / 明度。 */
    private static final float KEY_STEP_UNIT = 0.04f;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private int kind = KIND_HUE;
    private float hue = 0f;
    private float saturation = 1f;
    private float value = 1f;

    /** 渐变缓存：只有尺寸 / 色相 / 形态变了才重建。 */
    private Shader shader;

    /** 上一次建 shader 时用的色相，用来判断要不要重建。 */
    private float shaderHue = Float.NaN;

    private Listener listener;

    /** 拖动 / 按键导致颜色变化时的回调。 */
    public interface Listener {

        /**
         * @param view  发生变化的这个条
         * @param hue   当前色相（0~360）
         * @param sat   当前饱和度（0~1）
         * @param value 当前明度（0~1）
         */
        void onColorChanged(View view, float hue, float sat, float value);
    }

    public HsvPickerView(Context context) {
        this(context, null);
    }

    public HsvPickerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        barPaint.setStyle(Paint.Style.FILL);
        cursorPaint.setStyle(Paint.Style.STROKE);
        cursorPaint.setStrokeWidth(3f * getResources().getDisplayMetrics().density);
        cursorPaint.setColor(0xFFFFFFFF);
        focusPaint.setStyle(Paint.Style.STROKE);
        focusPaint.setStrokeWidth(2f * getResources().getDisplayMetrics().density);
        focusPaint.setColor(getResources().getColor(com.lykeke.launcher.R.color.focus_border));
        // 方向键可达：不可获焦的滑动条在无触摸屏车机上等于不存在
        setFocusable(true);
        setFocusableInTouchMode(false);
    }

    // ---------------- 配置 ----------------

    /**
     * 设置形态。
     *
     * @param kind {@link #KIND_HUE} / {@link #KIND_SATURATION} / {@link #KIND_VALUE}
     */
    public void setKind(int kind) {
        if (this.kind == kind) {
            return;
        }
        this.kind = kind;
        shader = null;                  // 形态变了，渐变必须重建
        invalidate();
    }

    /** 当前形态。 */
    public int kind() {
        return kind;
    }

    /**
     * 灌入当前颜色（不改回调，不反向通知）。
     *
     * @param hue        色相
     * @param saturation 饱和度
     * @param value      明度
     */
    public void setColor(float hue, float saturation, float value) {
        this.hue = HsvColor.normalizeHue(hue);
        this.saturation = HsvColor.clamp01(saturation);
        this.value = HsvColor.clamp01(value);
        if (kind != KIND_HUE && Float.compare(this.hue, shaderHue) != 0) {
            shader = null;              // 色相条纹的背景依赖色相：变了就得重建
        }
        invalidate();
    }

    /** 当前色相。 */
    public float hue() {
        return hue;
    }

    /** 当前饱和度。 */
    public float saturation() {
        return saturation;
    }

    /** 当前明度。 */
    public float value() {
        return value;
    }

    /**
     * 挂颜色变化回调。
     *
     * @param listener 回调；null 表示不通知
     */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float pad = cursorPaint.getStrokeWidth() / 2f;
        barRect.set(pad, pad, w - pad, h - pad);
        ensureShader(w);
        if (shader != null) {
            barPaint.setShader(shader);
        } else {
            barPaint.setShader(null);
            barPaint.setColor(HsvColor.toArgb(hue, saturation, value));
        }
        float radius = h / 4f;
        canvas.drawRoundRect(barRect, radius, radius, barPaint);
        drawCursor(canvas, w, h);
        if (isFocused()) {
            canvas.drawRoundRect(barRect, radius, radius, focusPaint);
        }
    }

    /** 画当前值的位置游标（一条竖线，色相 / 饱和度 / 明度三形态通用）。 */
    private void drawCursor(Canvas canvas, int w, int h) {
        float ratio = ratioOfCurrent();
        float x = Math.max(cursorPaint.getStrokeWidth(), Math.min(ratio * w, w - cursorPaint.getStrokeWidth()));
        canvas.drawLine(x, 0f, x, h, cursorPaint);
    }

    /** 当前值在条上的比例（0~1）。 */
    private float ratioOfCurrent() {
        if (kind == KIND_HUE) {
            return HsvColor.normalizeHue(hue) / HsvColor.HUE_MAX;
        }
        if (kind == KIND_SATURATION) {
            return saturation;
        }
        return value;
    }

    /**
     * 按形态与当前色重建渐变（只在尺寸 / 形态 / 色相变化时走一次）。
     *
     * @param width 当前宽度（像素）
     */
    private void ensureShader(int width) {
        if (shader != null && Float.compare(shaderHue, hue) == 0) {
            return;
        }
        shaderHue = hue;
        float right = Math.max(width, 1);
        if (kind == KIND_HUE) {
            shader = new LinearGradient(0f, 0f, right, 0f, HUE_STOPS, null, Shader.TileMode.CLAMP);
            return;
        }
        if (kind == KIND_SATURATION) {
            // 左灰右纯色：饱和度从 0 到 1
            shader = new LinearGradient(0f, 0f, right, 0f,
                    new int[]{HsvColor.toArgb(hue, 0f, value), HsvColor.toArgb(hue, 1f, value)},
                    null, Shader.TileMode.CLAMP);
            return;
        }
        // 明度：黑 → 该色相下的全亮
        shader = new LinearGradient(0f, 0f, right, 0f,
                new int[]{HsvColor.toArgb(hue, saturation, 0f), HsvColor.toArgb(hue, saturation, 1f)},
                null, Shader.TileMode.CLAMP);
    }

    /** 色相条的七个停靠点（红→黄→绿→青→蓝→品红→红），展开成 361 级太费，七点足够平滑。 */
    private static final int[] HUE_STOPS = {
            0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
            0xFF0000FF, 0xFFFF00FF, 0xFFFF0000,
    };

    // ---------------- 触摸 ----------------

    @Override
    @SuppressWarnings("ClickableViewAccessibility")
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if (event == null || getWidth() <= 0) {
            return false;
        }
        if (event.getAction() != android.view.MotionEvent.ACTION_DOWN
                && event.getAction() != android.view.MotionEvent.ACTION_MOVE
                && event.getAction() != android.view.MotionEvent.ACTION_UP) {
            return false;
        }
        if (event.getAction() == android.view.MotionEvent.ACTION_DOWN && !isFocused()) {
            requestFocus();
        }
        applyRatio(HsvColor.clamp01(event.getX() / getWidth()));
        return true;
    }

    // ---------------- 方向键 ----------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                nudge(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                nudge(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                // 上 = 变亮 / 饱和度更高；与「纵向向上更亮」的直觉一致
                if (kind == KIND_VALUE || kind == KIND_SATURATION) {
                    nudgeUnit(1);
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (kind == KIND_VALUE || kind == KIND_SATURATION) {
                    nudgeUnit(-1);
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // 滑动条没有「确认」语义：吃掉按键免得焦点跑到别处，但不改颜色
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    /** 左右键：色相条走度，饱和度 / 明度条走比例。 */
    private void nudge(int direction) {
        if (kind == KIND_HUE) {
            applyHue(hue + direction * KEY_STEP_HUE);
            return;
        }
        applyRatio(ratioOfCurrent() + direction * KEY_STEP_UNIT * 5f);
    }

    /** 上下键：只对饱和度 / 明度条有效。 */
    private void nudgeUnit(int direction) {
        applyRatio(ratioOfCurrent() + direction * KEY_STEP_UNIT * 5f);
    }

    // ---------------- 内部改值 ----------------

    /** 设色相并通知。 */
    private void applyHue(float nextHue) {
        float normalized = HsvColor.normalizeHue(nextHue);
        if (Float.compare(normalized, hue) == 0) {
            return;
        }
        hue = normalized;
        shader = null;
        invalidate();
        notifyListener();
    }

    /**
     * 按条上的比例改值（三种形态共用）。
     *
     * @param ratio 0~1；越界会被夹取
     */
    private void applyRatio(float ratio) {
        float clamped = HsvColor.clamp01(ratio);
        if (kind == KIND_HUE) {
            applyHue(clamped * HsvColor.HUE_MAX);
            return;
        }
        if (kind == KIND_SATURATION) {
            if (Float.compare(clamped, saturation) == 0) {
                return;
            }
            saturation = clamped;
        } else {
            if (Float.compare(clamped, value) == 0) {
                return;
            }
            value = clamped;
        }
        shader = null;                  // 明度变化会改饱和度条的渐变端点
        invalidate();
        notifyListener();
    }

    /** 通知回调（回调可能改别的条的颜色，所以放在最后一步）。 */
    private void notifyListener() {
        if (listener != null) {
            listener.onColorChanged(this, hue, saturation, value);
        }
    }
}
