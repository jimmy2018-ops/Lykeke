package com.lykeke.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.domain.HsvColor;

/**
 *
 * <hr>
 * <p><b>它补的是差距表 #118</b>：需要一块「色相条 + SV 面板 +
 * 预览块 + {@code setColor}」的取色面板，本工程在此之前只有两条独立的滑动条
 * （{@link HsvPickerView}，一次只能改一个分量），没有「一块面板上同时看得到色相、饱和度、
 * 明度与结果」的形态。本类补的正是这一块：
 * <ol>
 *   <li><b>三滑块</b>：色相条 H(0~360)、饱和度条 S(0~100)、明度条 V(0~100)，各占一行；</li>
 *   <li><b>预览区</b>：当前 HSV 对应的 RGB 色块 + 十六进制读数；</li>
 *   <li><b>事件</b>：{@link Listener#onColorChanged(float, float, float)} 每次变化回调一次。</li>
 * </ol>
 *
 * <p><b>硬要求：不用 {@code Color.colorToHSV}</b>。那两个方法在 JVM 单测里是空壳
 * （{@code returnDefaultValues} 让它们返回 0），一旦调用，取色逻辑就只剩「在真机上试」
 * 这一种验证方式。本类的每一处换算都走 {@link HsvColor} 的纯函数，
 * 因此 {@code HsvColorTest} 能在 JVM 上把往返、边界、坐标映射穷举掉。
 *
 * <p><b>触摸与方向键同一套改值路径</b>：拖动与滑杆滚动最终都落到
 * {@link #apply(float, float, float)}，没有第二条改颜色的路。无触摸屏车机上
 * 左右键调当前行、上下键换行、确认键什么都不做（滑块没有「确认」语义）。
 *
 * <p><b>两种输入模式</b>：{@link #MODE_SLIDER} 只认拖动当前行（触摸车机），
 * {@link #MODE_DIAL} 让上下键换行（旋钮车机）——两者共用绘制与换算。
 *
 * <p><b>draw 里不 new 对象</b>：{@link Paint} / {@link RectF} 与渐变都在构造期或
 * 「尺寸 / 形态变化时」建好。老车机（IMX6）上每帧造一个 {@code LinearGradient}
 * 会让拖动发涩。
 */
public class HsvColorPickerView extends View {

    /** 模式：触摸拖动为主（点哪行改哪行）。 */
    public static final int MODE_SLIDER = 0;

    /** 模式：旋钮 / 方向键为主（上下键换行，左右键改值）。 */
    public static final int MODE_DIAL = 1;

    /** 行号：色相。 */
    public static final int ROW_HUE = 0;

    /** 行号：饱和度。 */
    public static final int ROW_SATURATION = 1;

    /** 行号：明度。 */
    public static final int ROW_VALUE = 2;

    /** 行数。 */
    public static final int ROW_COUNT = 3;

    /** 方向键一次调多少色相（度）。 */
    private static final float KEY_STEP_HUE = 6f;

    /** 方向键一次调多少饱和度 / 明度（0~1）。 */
    private static final float KEY_STEP_UNIT = 0.05f;

    /** 色相条七个停靠点（红→黄→绿→青→蓝→品红→红）；七点已足够平滑，361 级太费。 */
    private static final int[] HUE_STOPS = {
            0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
            0xFF0000FF, 0xFFFF00FF, 0xFFFF0000,
    };

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rowRect = new RectF();
    private final RectF previewRect = new RectF();
    private final RectF pillRect = new RectF();

    private int mode = MODE_SLIDER;
    private int selectedRow = ROW_HUE;
    private float hue = 0f;
    private float saturation = 1f;
    private float value = 1f;

    /** 是否夜间档（决定读数字色）；默认日间，与 {@code PageNightMode} 的兜底一致。 */
    private boolean night;
    private boolean localTextBackdrop;

    /** 渐变缓存：只在尺寸 / 形态 / 色相 / 明度变化时重建。 */
    private Shader shader;

    /** 建 shader 时的输入快照，用来判「要不要重建」。 */
    private float shaderHue = Float.NaN;
    private float shaderValue = Float.NaN;
    private int shaderRow = -1;
    private int shaderWidth = -1;

    private Listener listener;

    /** 拖动 / 按键导致颜色变化时的回调。 */
    public interface Listener {

        /**
         * @param hue        色相（0~360）
         * @param saturation 饱和度（0~1）
         * @param value      明度（0~1）
         */
        void onColorChanged(float hue, float saturation, float value);
    }

    public HsvColorPickerView(Context context) {
        this(context, MODE_SLIDER);
    }

    /**
     * @param context 宿主 Context
     * @param mode    {@link #MODE_SLIDER} 或 {@link #MODE_DIAL}
     */
    public HsvColorPickerView(Context context, int mode) {
        super(context);
        this.mode = mode;
        float density = getResources().getDisplayMetrics().density;
        barPaint.setStyle(Paint.Style.FILL);
        cursorPaint.setStyle(Paint.Style.STROKE);
        cursorPaint.setStrokeWidth(Math.max(3f, 3f * density));
        cursorPaint.setColor(0xFFFFFFFF);
        focusPaint.setStyle(Paint.Style.STROKE);
        focusPaint.setStrokeWidth(Math.max(2f, 2f * density));
        focusPaint.setColor(getResources().getColor(com.lykeke.launcher.R.color.focus_border));
        previewPaint.setStyle(Paint.Style.FILL);
        previewBorderPaint.setStyle(Paint.Style.STROKE);
        previewBorderPaint.setStrokeWidth(Math.max(1f, density));
        previewBorderPaint.setColor(getResources().getColor(com.lykeke.launcher.R.color.divider));
        textPaint.setTextSize(14f * getResources().getDisplayMetrics().scaledDensity);
        textPaint.setAntiAlias(true);
        applyReadoutColor();
        // 方向键可达：不可获焦的取色器在无触摸屏车机上等于不存在
        setFocusable(true);
        setFocusableInTouchMode(false);
    }

    // ---------------- 读数字色 ----------------

    /**
     * 读数的字色跟日夜档走。
     *
     * <p><b>为什么必须有这一步</b>：预览块右侧那三行读数画在<b>视图自己的底</b>上，
     * 而 {@code PageTextPalette} 只翻 {@code TextView} 的字色——自绘文字它够不到。
     * 日间档下面板是浅玻璃，写死 {@code @color/fg}（近白）等于三行字全白，
     * 实测截图里就是这样（{@code #2A6FDB / H217° / S81% V86%} 在浅底上看不见）。
     *
     * <p>色值只取既有令牌：日间用 {@code fg_secondary_day}（深灰，压浅玻璃 8:1 以上），
     * 夜间用 {@code fg}（近白）。不新增色值、不改 {@code colors.xml}。
     */
    private void applyReadoutColor() {
        if (localTextBackdrop) {
            backdropFillPaint.setColor(LocalTextBackdrop.backdropColor(getContext()));
            backdropStrokePaint.setColor(LocalTextBackdrop.backdropEdgeColor(getResources()));
            textPaint.setColor(LocalTextBackdrop.primaryInk(getContext()));
            return;
        }
        textPaint.setColor(getResources().getColor(night ? com.lykeke.launcher.R.color.fg : com.lykeke.launcher.R.color.fg_secondary_day));
    }

    /** 按所压模糊壁纸亮度在主线程直接指定读数墨色。 */
    public void setReadoutColor(int color) { textPaint.setColor(color); invalidate(); }

    /** 启用/关闭日档半透玻璃上的局部文字暗底胶囊。 */
    public void setLocalTextBackdrop(boolean enabled) {
        if (this.localTextBackdrop == enabled) {
            return;
        }
        this.localTextBackdrop = enabled;
        applyReadoutColor();
        invalidate();
    }

    /**
     * 设定日夜档（只影响读数与游标的字色 / 描边色）。
     *
     * <p>宿主在 {@code show()} 里灌一次；档位变了再灌一次。本方法不主动查全局状态——
     * 自绘视图去问进程单例会让它在 JVM 单测里也要一个 Context。
     *
     * @param night true 表示夜间档
     */
    public void setNight(boolean night) {
        if (this.night == night) {
            return;
        }
        this.night = night;
        applyReadoutColor();
        invalidate();
    }

    /** 当前是否夜间档。 */
    public boolean isNight() {
        return night;
    }

    // ---------------- 配置 ----------------

    /** 当前模式。 */
    public int mode() {
        return mode;
    }

    /**
     * 换模式（{@link #MODE_SLIDER} / {@link #MODE_DIAL}）。
     *
     * @param mode 新模式；未知值按 {@link #MODE_SLIDER}
     */
    public void setMode(int mode) {
        int next = mode == MODE_DIAL ? MODE_DIAL : MODE_SLIDER;
        if (this.mode == next) {
            return;
        }
        this.mode = next;
        invalidate();
    }

    /**
     * 灌入当前颜色（不触发回调）。
     *
     * @param hue        色相（任意实数，自动归一）
     * @param saturation 饱和度（越界夹取）
     * @param value      明度（越界夹取）
     */
    public void setColor(float hue, float saturation, float value) {
        this.hue = HsvColor.normalizeHue(hue);
        this.saturation = HsvColor.clamp01(saturation);
        this.value = HsvColor.clamp01(value);
        invalidate();
    }

    /**
     * 用一支 ARGB 直接设定（内部走 {@link HsvColor#fromArgb(int)}，不碰平台方法）。
     *
     * @param argb 颜色；alpha 忽略
     */
    public void setArgb(int argb) {
        float[] hsv = HsvColor.fromArgb(argb);
        setColor(hsv[0], hsv[1], hsv[2]);
    }

    /** 当前色相（0~360）。 */
    public float hue() {
        return hue;
    }

    /** 当前饱和度（0~1）。 */
    public float saturation() {
        return saturation;
    }

    /** 当前明度（0~1）。 */
    public float value() {
        return value;
    }

    /** 当前颜色的 ARGB（走 {@link HsvColor#toArgb(float, float, float)}）。 */
    public int argb() {
        return HsvColor.toArgb(hue, saturation, value);
    }

    /** 旋钮模式下的当前行（触摸模式恒为最后点过的那行）。 */
    public int selectedRow() {
        return selectedRow;
    }

    /** 挂颜色变化回调；null 表示不通知。 */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    // ---------------- 版面计算（纯算术，单测可验） ----------------

    /**
     * 第 {@code row} 行的纵向范围。
     *
     * @param row       行号 0~2
     * @param height    视图高
     * @param preview   预览区占的高度（底部）
     * @return {@code [top, bottom]}；尺寸非法时返回 {@code [0, 0]}
     */
    static int[] rowBounds(int row, int height, int preview) {
        int usable = height - preview;
        if (usable <= 0 || row < 0 || row >= ROW_COUNT) {
            return new int[]{0, 0};
        }
        int rowHeight = usable / ROW_COUNT;
        int top = row * rowHeight;
        return new int[]{top, row == ROW_COUNT - 1 ? usable : top + rowHeight};
    }

    /**
     * 一行内的一次触摸 / 点击 → 0~1 的比例。
     *
     * @param x     触点 x
     * @param width 行宽；≤0 时返回 0
     * @return 0~1
     */
    static float ratioAt(int x, int width) {
        if (width <= 0) {
            return 0f;
        }
        return HsvColor.clamp01((float) x / (float) width);
    }

    /**
     * 某个 y 落在第几行。
     *
     * @param y         触点 y
     * @param height    视图高
     * @param preview   预览区高度
     * @return 行号；落在预览区或尺寸非法时返回 -1
     */
    static int rowAt(int y, int height, int preview) {
        int usable = height - preview;
        if (usable <= 0 || y < 0 || y >= usable) {
            return -1;
        }
        int row = y * ROW_COUNT / usable;
        return row < 0 ? -1 : (row >= ROW_COUNT ? ROW_COUNT - 1 : row);
    }

    /** 预览区高度（视图高度的 1/4，且不超过 96px 与 1/3 之间的小者）。 */
    private int previewHeight() {
        int h = getHeight();
        if (h <= 0) {
            return 0;
        }
        int quarter = h / 4;
        int cap = (int) (96f * getResources().getDisplayMetrics().density);
        return Math.max(0, Math.min(quarter, Math.min(cap, h / 3)));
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
        int preview = previewHeight();
        for (int row = 0; row < ROW_COUNT; row++) {
            drawRow(canvas, row, w, h, preview);
        }
        drawPreview(canvas, w, h, preview);
    }

    /** 画一行滑块：渐变底 + 游标 + 选中 / 焦点框。 */
    private void drawRow(Canvas canvas, int row, int w, int h, int preview) {
        int[] bounds = rowBounds(row, h, preview);
        int top = bounds[0];
        int bottom = bounds[1];
        if (bottom <= top) {
            return;
        }
        // 行内上下各留一点空给游标与焦点框
        float inset = rowInset();
        rowRect.set(inset, top + inset, w - inset, bottom - inset);
        ensureShader(row, w);
        if (shader != null) {
            barPaint.setShader(shader);
        } else {
            barPaint.setShader(null);
            barPaint.setColor(colorOf(row));
        }
        float radius = Math.max(1f, rowRect.height() / 3f);
        canvas.drawRoundRect(rowRect, radius, radius, barPaint);
        drawCursor(canvas, row, w, bottom);
        if (isFocused() && (mode == MODE_SLIDER || row == selectedRow)) {
            canvas.drawRoundRect(rowRect, radius, radius, focusPaint);
        }
    }

    /** 行内缩进（游标粗细的一半，避免游标被裁）。 */
    private float rowInset() {
        return cursorPaint.getStrokeWidth() / 2f;
    }

    /** 画当前值的位置游标（一条竖线）。 */
    private void drawCursor(Canvas canvas, int row, int w, int bottom) {
        float inset = rowInset();
        float ratio = ratioOf(row);
        float lineWidth = w - inset * 2f;
        float x = inset + Math.max(0f, Math.min(ratio, 1f)) * lineWidth;
        int[] bounds = rowBounds(row, getHeight(), previewHeight());
        canvas.drawLine(x, bounds[0], x, bottom, cursorPaint);
    }

    /** 某行当前值在行上的比例（0~1）。 */
    private float ratioOf(int row) {
        if (row == ROW_HUE) {
            return HsvColor.normalizeHue(hue) / HsvColor.HUE_MAX;
        }
        return row == ROW_SATURATION ? saturation : value;
    }

    /**
     * 某行当前值对应的颜色（无 shader 时的兜底色）。
     *
     * <p>三行取同一个值：它表达的是「你现在选中的这支色」，不是「这一行代表哪一维」。
     * 渐变画不出来时（极窄屏、旧版 Canvas）至少还看得到一支真实的色。
     *
     * @param row 行号（保留入参，便于将来按行区分兜底色）
     * @return ARGB
     */
    private int colorOf(int row) {
        return HsvColor.toArgb(hue, saturation, value);
    }

    /**
     * 按行与当前色重建渐变；输入没变就直接复用。
     *
     * @param row   行号
     * @param width 当前宽度
     */
    private void ensureShader(int row, int width) {
        if (shader != null && shaderRow == row && shaderWidth == width
                && Float.compare(shaderHue, hue) == 0
                && Float.compare(shaderValue, value) == 0) {
            return;
        }
        shaderRow = row;
        shaderWidth = width;
        shaderHue = hue;
        shaderValue = value;
        float right = Math.max(width, 1);
        if (row == ROW_HUE) {
            shader = new LinearGradient(0f, 0f, right, 0f, HUE_STOPS, null, Shader.TileMode.CLAMP);
            return;
        }
        if (row == ROW_SATURATION) {
            // 左灰右纯色：饱和度 0 → 1，明度沿用当前值
            shader = new LinearGradient(0f, 0f, right, 0f,
                    new int[]{HsvColor.toArgb(hue, 0f, value), HsvColor.toArgb(hue, 1f, value)},
                    null, Shader.TileMode.CLAMP);
            return;
        }
        // 明度：黑 → 该色相与饱和度下的全亮
        shader = new LinearGradient(0f, 0f, right, 0f,
                new int[]{HsvColor.toArgb(hue, saturation, 0f), HsvColor.toArgb(hue, saturation, 1f)},
                null, Shader.TileMode.CLAMP);
    }

    /** 底部预览区：当前色的实心块 + 一圈边框 + 十六进制读数。 */
    private void drawPreview(Canvas canvas, int w, int h, int preview) {
        if (preview <= 0) {
            return;
        }
        float inset = rowInset();
        int top = h - preview;
        // 色块占左侧 2/3，右边写读数
        float split = w * 2f / 3f;
        previewRect.set(inset, top + inset, split - inset, h - inset);
        if (previewRect.height() <= 0f || previewRect.width() <= 0f) {
            return;
        }
        previewPaint.setShader(null);
        previewPaint.setColor(argb());
        float radius = Math.max(1f, previewRect.height() / 4f);
        canvas.drawRoundRect(previewRect, radius, radius, previewPaint);
        canvas.drawRoundRect(previewRect, radius, radius, previewBorderPaint);
        drawPreviewText(canvas, split, top, w, h);
    }

    /** 预览区右半边的三段读数：十六进制、H、S/V。 */
    private void drawPreviewText(Canvas canvas, float left, int top, int w, int h) {
        float x = left + rowInset() * 2f;
        if (x >= w) {
            return;                         // 极窄屏：读数放不下就不画，不留半截字
        }
        float lineHeight = textPaint.getTextSize() * 1.35f;
        float centerY = (top + h) / 2f;
        float first = centerY - lineHeight;
        String hex = hexOf(argb());
        String hueStr = "H " + Math.round(hue) + "°";
        String svStr = "S " + Math.round(saturation * 100f)
                + "%  V " + Math.round(value * 100f) + "%";
        if (localTextBackdrop) {
            drawReadoutBackdrop(canvas, x, first, lineHeight, hex, hueStr, svStr, w);
        }
        canvas.drawText(hex, x, first, textPaint);
        canvas.drawText(hueStr, x, first + lineHeight, textPaint);
        canvas.drawText(svStr, x, first + lineHeight * 2f, textPaint);
    }

    private void drawReadoutBackdrop(Canvas canvas, float x, float first, float lineHeight,
                                     String hex, String hueStr, String svStr, int w) {
        float textW = Math.max(textPaint.measureText(hex),
                Math.max(textPaint.measureText(hueStr), textPaint.measureText(svStr)));
        float pad = Math.max(4f, rowInset() * 0.8f);
        float topY = first - textPaint.getTextSize() - pad * 0.4f;
        float bottomY = first + lineHeight * 2f + pad * 0.8f;
        pillRect.set(Math.max(0f, x - pad), Math.max(0f, topY),
                Math.min(w, x + textW + pad), bottomY);
        float density = getResources().getDisplayMetrics().density;
        LocalTextBackdrop.drawCanvasPill(canvas, pillRect, pad, Math.max(1f, density),
                backdropFillPaint, backdropStrokePaint);
    }

    // ---------------- 触摸 ----------------

    @Override
    @SuppressWarnings("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null || getWidth() <= 0 || getHeight() <= 0) {
            return false;
        }
        int action = event.getAction();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE
                && action != MotionEvent.ACTION_UP) {
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN && !isFocused()) {
            requestFocus();
        }
        int preview = previewHeight();
        int row = rowAt((int) event.getY(), getHeight(), preview);
        if (row < 0) {
            return action != MotionEvent.ACTION_DOWN;   // 点在预览区：不吃按下，免得焦点卡住
        }
        selectedRow = row;
        applyRatio(row, ratioAt((int) event.getX(), getWidth()));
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
                return stepRow(-1);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return stepRow(1);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // 滑块没有「确认」语义：吃掉按键免得焦点跑掉，但不改颜色
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    /**
     * 上下键：旋钮模式换行；触摸模式下饱和度 / 明度行也能直接调值（与
     * {@link HsvPickerView} 的既有手感一致）。
     *
     * @param delta -1 上一行 / +1 下一行
     * @return true 表示本类消费了按键
     */
    private boolean stepRow(int delta) {
        if (mode == MODE_SLIDER && selectedRow != ROW_HUE) {
            nudge(delta);
            return true;
        }
        int next = selectedRow + delta;
        if (next < 0 || next >= ROW_COUNT) {
            return false;                   // 到头了：让焦点走出去，不把用户困在取色器里
        }
        selectedRow = next;
        invalidate();
        return true;
    }

    /** 左右键：色相行走度，饱和度 / 明度行走比例。 */
    private void nudge(int direction) {
        if (selectedRow == ROW_HUE) {
            apply(hue + direction * KEY_STEP_HUE, saturation, value);
            return;
        }
        float step = direction * KEY_STEP_UNIT;
        if (selectedRow == ROW_SATURATION) {
            apply(hue, saturation + step, value);
            return;
        }
        apply(hue, saturation, value + step);
    }

    // ---------------- 改值（唯一入口） ----------------

    /**
     * 按行上的比例改值（触摸与按键共用）。
     *
     * @param row   行号
     * @param ratio 0~1
     */
    private void applyRatio(int row, float ratio) {
        float clamped = HsvColor.clamp01(ratio);
        if (row == ROW_HUE) {
            apply(clamped * HsvColor.HUE_MAX, saturation, value);
        } else if (row == ROW_SATURATION) {
            apply(hue, clamped, value);
        } else {
            apply(hue, saturation, clamped);
        }
    }

    /**
     * 唯一改颜色的入口：夹取 → 变了才失效重绘 → 通知。
     *
     * @param nextHue        新色相
     * @param nextSaturation 新饱和度
     * @param nextValue      新明度
     */
    private void apply(float nextHue, float nextSaturation, float nextValue) {
        float h = HsvColor.normalizeHue(nextHue);
        float s = HsvColor.clamp01(nextSaturation);
        float v = HsvColor.clamp01(nextValue);
        if (Float.compare(h, hue) == 0 && Float.compare(s, saturation) == 0
                && Float.compare(v, value) == 0) {
            return;
        }
        hue = h;
        saturation = s;
        value = v;
        invalidate();
        if (listener != null) {
            listener.onColorChanged(h, s, v);
        }
    }

    // ---------------- 纯函数 ----------------

    /**
     * ARGB → {@code #RRGGBB}（只给人看）。
     *
     * @param argb 颜色
     * @return 七字符十六进制
     */
    static String hexOf(int argb) {
        return String.format(java.util.Locale.US, "#%06X", argb & 0xFFFFFF);
    }
}
