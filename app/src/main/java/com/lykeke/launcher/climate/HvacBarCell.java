package com.lykeke.launcher.climate;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.theme.ThemeColors;

/**
 * 空调横向快控条里的一格（UI 表现层，自绘）。
 *
 * <p>一格 = 一个 96dp 见方的大图标 + 一个数值/标签。尺寸取 96dp 是硬要求：
 * 它同时满足「图标不小于 96dp 见方」与「热区不小于 48dp」，左右两半各 48dp，点哪半边都够大。
 * 图标与数值全部用 {@link Canvas} 几何路径自绘，<b>不引入任何图片资源</b>（C 类合规），
 * 顺带也就没有图标素材的授权问题。
 *
 * <p><b>职责边界</b>：本类只负责「画一格、把一次操作报出去」，<b>不自己算目标值、
 * 不碰 {@link IHvacController}</b>。点一下/方向键都折成 {@link HvacBarMath#OP_*}，
 * 交给 {@link HvacBarView} 去换算并调写入口——与面板里控件与 {@code ClimatePanelWiring}
 * 的分工一致，避免「界面自己算一份、业务再算一份」。
 *
 * <p><b>不可用就置灰，不假装能点</b>：{@link #render} 收到 {@code enabled=false} 时，
 * 格子画成暗底暗字，触摸与按键一律不上报（返回 false / 不回调），
 * 原因文案由 {@link HvacBarView} 写进 {@code contentDescription}，读屏与用户都能看见。
 *
 * <p><b>无触摸屏</b>：格子可获焦，上下键改值、确认键等同点一下；左右键交还父容器，
 * 由条的横向布局做焦点遍历。
 */
public final class HvacBarCell extends View {

    /** 格子操作回调。 */
    public interface Listener {

        /**
         * @param kind 格子种类，{@link HvacBarMath#KIND_*} 之一
         * @param op   操作，{@link HvacBarMath#OP_*} 之一
         */
        void onCellAction(int kind, int op);
    }

    /** 图标边长占格子的最大比例。 */
    private static final float ICON_RATIO = 0.32f;

    /** 图标顶边在芯片内盒里的留白比例。 */
    private static final float ICON_TOP_IN_CHIP_RATIO = 0.10f;

    /** 数值底边在芯片内盒里的留白比例。 */
    private static final float VALUE_BOTTOM_IN_CHIP_RATIO = 0.10f;

    /** 数值字号占芯片内盒高度的上限比例（确保与上方图标留足间距）。 */
    private static final float VALUE_MAX_HEIGHT_RATIO = 0.28f;

    /** 数值宽度占芯片内盒宽度的上限比例（防止 4 字标签贴边溢出）。 */
    private static final float VALUE_MAX_WIDTH_RATIO = 0.86f;

    /** 焦点描边粗细（px，随格子尺寸缩放）。 */
    private static final float FOCUS_STROKE_RATIO = 0.035f;

    private final int kind;

    private final Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF chipBox = new RectF();

    private ThemeColors colors = ThemeColors.nightColors();

    private Listener listener;
    private String valueText = "";
    private boolean enabled = true;
    /** 吹风格格子的当前模式，只影响图标绘制，不改任何状态。 */
    private int blowMode = ClimateState.BLOW_FACE;

    /**
     * @param context 宿主 Context
     * @param kind    {@link HvacBarMath#KIND_*} 之一
     */
    public HvacBarCell(Context context, int kind) {
        super(context);
        this.kind = kind;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        textPaint.setTextAlign(Paint.Align.CENTER);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        glyphPaint.setStrokeJoin(Paint.Join.ROUND);
        chipPaint.setStyle(Paint.Style.FILL);
    }

    /** 绑定操作回调；为 null 时格子只画不响应。 */
    public void bind(Listener listener) {
        this.listener = listener;
    }

    /**
     *
     * <p><b>「轻质感」是什么</b>：纯色底 + 1dp 细描边，<b>无阴影</b>（界面规范.md §7「质感分层」）。
     * 玻璃质感留给界面层级（桌面卡片 / 页面板），操作控件一律轻质感——
     * 一格一底的玻璃会让操作条糊成一片。
     *
     * <p><b>冷暖色温指示</b>：制冷开 → 雪花图标与温度值走冷色；制热开 → 走暖色；
     * 两档都关 → 中性档。这条让驾驶员<b>不用读数字就知道空调在往哪边打</b>。
     *
     * <b>功能指示色</b>，两档同值。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        this.flyLook = true;
        this.colorCold = SoftGlassCardLook.climateColor(getResources(), true);
        this.colorWarm = SoftGlassCardLook.climateColor(getResources(), false);
        this.colorNeutral = SoftGlassCardLook.accentColor(getResources(), mode);
        this.colorDisabled = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        this.colorSurface = GlassArea.fillOf(getResources(), GlassArea.MAIN, mode);
        this.colorDisabledSurface = CardGlassBackdrop.withAlpha(this.colorSurface, 0x10);
        this.colorEdge = GlassArea.edgeColor(getResources(), GlassArea.MAIN, mode);
        this.colorFocusRing = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_FOCUS_RING, mode);
        this.colorFocusHalo = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_FOCUS_HALO, mode);
        invalidate();
    }

    /** 按实测背景亮度更新本格自适应高对比墨色（日夜均保证 ≥4.5:1）。 */
    void setAdaptiveInks(int neutralInk, int disabledInk) {
        this.colorNeutral = neutralInk;
        this.colorDisabled = disabledInk;
        invalidate();
    }

    /**
     * 当前这一格显示的是「制冷 / 制热 / 中性」哪一档。
     *
     * <p>由 {@link HvacBarView} 按空调状态推给本格；本类只按这一档取色。
     *
     * @param mode {@link #TEMP_COLD} / {@link #TEMP_WARM} / {@link #TEMP_NEUTRAL}
     */
    public void setTemperatureMode(int mode) {
        if (this.temperatureMode == mode) {
            return;
        }
        this.temperatureMode = mode;
        invalidate();
    }

    /** 温度指示档：制冷（冷色）。 */
    public static final int TEMP_COLD = 0;
    /** 温度指示档：制热（暖色）。 */
    public static final int TEMP_WARM = 1;
    /** 温度指示档：中性（空调未开制冷 / 制热）。 */
    public static final int TEMP_NEUTRAL = 2;

    /** 温度指示档；默认中性。 */
    private int temperatureMode = TEMP_NEUTRAL;

    private boolean flyLook;

    /** 冷 / 暖 / 中性 / 不可用四档指示色。 */
    private int colorCold;
    private int colorWarm;
    private int colorNeutral;
    private int colorDisabled;

    /** 轻质感按钮的可用态 / 不可用态底色与描边色。 */
    private int colorSurface;
    private int colorDisabledSurface;
    private int colorEdge;

    private int colorFocusRing;
    private int colorFocusHalo;

    /** 温度档对应的指示色。 */
    private int temperatureColor() {
        switch (temperatureMode) {
            case TEMP_COLD:
                return colorCold;
            case TEMP_WARM:
                return colorWarm;
            default:
                return colorNeutral;
        }
    }

    /** 换主题色（日夜档）；界面不硬编码配色。 */
    public void setTheme(ThemeColors colors) {
        if (colors != null) {
            this.colors = colors;
            invalidate();
        }
    }

    /**
     * 刷一格的画面与可读性。
     *
     * @param valueText   格子上显示的数值 / 名称（如「22.5°」「3」「吹面」）
     * @param enabled     本机这一格能不能真下发；false 时置灰且不响应操作
     * @param description 无障碍朗读全文（含不可用原因）
     */
    public void render(String valueText, boolean enabled, String description) {
        this.valueText = valueText == null ? "" : valueText;
        this.enabled = enabled;
        if (description != null) {
            setContentDescription(description);
        }
        invalidate();
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!enabled) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            notifyAction(touchOp(event.getX()));
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!enabled) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            notifyAction(HvacBarMath.OP_UP);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            notifyAction(HvacBarMath.OP_DOWN);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            notifyAction(HvacBarMath.OP_TAP);
            return true;
        }
        // 左右键交还父容器：焦点在条内横向遍历，本格不自己算邻居
        return super.onKeyDown(keyCode, event);
    }

    /** 触摸落在左半还是右半；非温度格一律「点一下」。 */
    private int touchOp(float x) {
        if (kind == HvacBarMath.KIND_TEMP_LEFT || kind == HvacBarMath.KIND_TEMP_RIGHT) {
            return HvacBarMath.halfOf((int) x, getWidth());
        }
        return HvacBarMath.OP_TAP;
    }

    private void notifyAction(int op) {
        if (listener != null) {
            listener.onCellAction(kind, op);
        }
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float inset = Math.min(w, h) * 0.07f;
        chipBox.set(inset, inset, w - inset, h - inset);
        drawChip(canvas);
        drawGlyph(canvas, w, h);
        drawValue(canvas, w, h);
    }

    /** 格子底：可用取主题 surface，不可用取页根底色，一眼能分出能不能点。 */
    private void drawChip(Canvas canvas) {
        if (flyLook) {
            drawSoftGlassChip(canvas);
            return;
        }
        chipPaint.setColor(enabled ? colors.surface() : colors.background());
        canvas.drawRoundRect(chipBox, chipBox.width() * 0.24f, chipBox.height() * 0.24f, chipPaint);
        if (isFocused()) {
            glyphPaint.setStyle(Paint.Style.STROKE);
            glyphPaint.setStrokeWidth(Math.max(2f, Math.min(chipBox.width(), chipBox.height())
                    * FOCUS_STROKE_RATIO));
            glyphPaint.setColor(colors.accent());
            canvas.drawRoundRect(chipBox, chipBox.width() * 0.24f, chipBox.height() * 0.24f, glyphPaint);
        }
    }

    /**
     * 柔和玻璃 档的格子底：<b>轻质感</b>——纯色底 + 1dp 细描边，无阴影。
     *
     * <p><b>为什么不用玻璃</b>：玻璃是界面层级用的（桌面卡片 / 页面板）。操作控件
     * 一格一底地贴玻璃，整条空调快控栏就糊成一片，图标反而看不清。
     *
     * <p>不可用时压成页根底色 + 不画描边：一眼能分出「这格按不动」。
     */
    private void drawSoftGlassChip(Canvas canvas) {
        float radius = chipBox.width() * 0.24f;
        chipPaint.setStyle(Paint.Style.FILL);
        chipPaint.setColor(enabled ? colorSurface : colorDisabledSurface);
        canvas.drawRoundRect(chipBox, radius, radius, chipPaint);
        if (enabled) {
            edgePaint.setStyle(Paint.Style.STROKE);
            edgePaint.setStrokeWidth(Math.max(1f, Math.min(chipBox.width(), chipBox.height())
                    * FOCUS_STROKE_RATIO * 0.6f));
            edgePaint.setColor(colorEdge);
            canvas.drawRoundRect(chipBox, radius, radius, edgePaint);
        }
        if (isFocused()) {
            chipPaint.setStyle(Paint.Style.FILL);
            chipPaint.setColor(colorFocusHalo);
            canvas.drawRoundRect(chipBox, radius, radius, chipPaint);
            glyphPaint.setStyle(Paint.Style.STROKE);
            glyphPaint.setStrokeWidth(Math.max(2f, Math.min(chipBox.width(), chipBox.height())
                    * FOCUS_STROKE_RATIO));
            glyphPaint.setColor(colorFocusRing);
            canvas.drawRoundRect(chipBox, radius, radius, glyphPaint);
        }
    }

    /** 图标：按种类取几何路径，落在芯片内盒上半区，不与下方数字重叠。 */
    private void drawGlyph(Canvas canvas, float w, float h) {
        float size = Math.min(getResources().getDimension(R.dimen.sg_hvac_bar_icon),
                Math.min(w, h) * ICON_RATIO);
        float cx = w / 2f;
        float cy = chipBox.top + chipBox.height() * ICON_TOP_IN_CHIP_RATIO + size / 2f;
        int icon = iconCode();
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeWidth(Math.max(1.6f, size * 0.13f));
        // 柔和玻璃 档：温度格走冷 / 暖指示色，其余格走自适应墨色；不可用走自适应弱墨色。
        glyphPaint.setColor(!enabled
                ? (flyLook ? colorDisabled : colors.textSecondary())
                : (flyLook ? glyphColor() : colors.accent()));
        if (flyLook) {
            glyphPaint.setStrokeJoin(Paint.Join.ROUND);
            glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        }
        glyphPath.reset();
        buildGlyph(icon, cx, cy, size / 2f);
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /**
     * 柔和玻璃 档的图标色：<b>温度格</b>走冷 / 暖指示色，其余格走强调色。
     *
     * <p>只有温度格有冷暖语义（制冷 / 制热），AC / 风量 / 座椅 / 吹风没有——
     * 给它们也上冷暖色就是「颜色不表意」，反而干扰判断。
     */
    private int glyphColor() {
        if (kind == HvacBarMath.KIND_TEMP_LEFT || kind == HvacBarMath.KIND_TEMP_RIGHT) {
            return temperatureColor();
        }
        return colorNeutral;
    }

    /** 本格当前该画哪个图标；吹风格随模式变，其余按种类。 */
    private int iconCode() {
        if (kind == HvacBarMath.KIND_BLOW) {
            return HvacBarMath.blowIcon(blowMode);
        }
        return HvacBarMath.iconOf(kind);
    }

    /** 下发吹风格的当前模式（只影响图标，不改任何状态）。 */
    public void setBlowMode(int mode) {
        this.blowMode = mode;
        invalidate();
    }

    /** 按图标代号造几何。 */
    private void buildGlyph(int icon, float cx, float cy, float half) {
        switch (icon) {
            case HvacBarMath.ICON_SEAT:
                buildSeat(cx, cy, half);
                break;
            case HvacBarMath.ICON_AC:
                buildSnowflake(cx, cy, half);
                break;
            case HvacBarMath.ICON_FAN:
                buildFan(cx, cy, half);
                break;
            case HvacBarMath.ICON_BLOW_FACE:
                buildArrow(cx, cy, 1f, 0f, half);
                break;
            case HvacBarMath.ICON_BLOW_FACE_FEET:
                buildArrow(cx - half * 0.35f, cy, 1f, 0f, half * 0.72f);
                buildArrow(cx + half * 0.45f, cy, 0f, 1f, half * 0.72f);
                break;
            case HvacBarMath.ICON_BLOW_FEET:
                buildArrow(cx, cy, 0f, 1f, half);
                break;
            case HvacBarMath.ICON_BLOW_FEET_DEFROST:
                buildArrow(cx - half * 0.35f, cy, 0f, 1f, half * 0.72f);
                buildArrow(cx + half * 0.35f, cy, 0f, -1f, half * 0.72f);
                break;
            case HvacBarMath.ICON_BLOW_DEFROST:
                buildArrow(cx, cy, 0f, -1f, half);
                break;
            default:
                buildThermometer(cx, cy, half);
                break;
        }
    }

    /** 温度计：球泡 + 细管 + 两格刻度。 */
    private void buildThermometer(float cx, float cy, float half) {
        float bulb = half * 0.5f;
        float bottom = cy + half - bulb;
        glyphPath.addCircle(cx, bottom, bulb, Path.Direction.CW);
        glyphPath.moveTo(cx, cy - half);
        glyphPath.lineTo(cx, bottom);
        float tick = half * 0.5f;
        glyphPath.moveTo(cx + half * 0.36f, cy - half * 0.42f);
        glyphPath.lineTo(cx + half * 0.36f + tick, cy - half * 0.42f);
        glyphPath.moveTo(cx + half * 0.36f, cy - half * 0.06f);
        glyphPath.lineTo(cx + half * 0.36f + tick, cy - half * 0.06f);
    }

    /** 扇叶：三片绕心旋转的叶片。 */
    private void buildFan(float cx, float cy, float half) {
        for (int i = 0; i < 3; i++) {
            double angle = Math.PI * 2 * i / 3.0;
            float dx = (float) Math.cos(angle) * half * 0.55f;
            float dy = (float) Math.sin(angle) * half * 0.55f;
            glyphPath.addOval(new RectF(cx + dx - half * 0.34f, cy + dy - half * 0.34f,
                    cx + dx + half * 0.34f, cy + dy + half * 0.34f), Path.Direction.CW);
        }
    }

    /** AC：六向雪花。 */
    private void buildSnowflake(float cx, float cy, float half) {
        for (int i = 0; i < 3; i++) {
            double angle = Math.PI * i / 3.0;
            float dx = (float) Math.cos(angle);
            float dy = (float) Math.sin(angle);
            glyphPath.moveTo(cx - dx * half, cy - dy * half);
            glyphPath.lineTo(cx + dx * half, cy + dy * half);
            float tick = half * 0.26f;
            float px = -dy * tick;
            float py = dx * tick;
            glyphPath.moveTo(cx + dx * (half - tick), cy + dy * (half - tick));
            glyphPath.lineTo(cx + dx * (half - tick) + px, cy + dy * (half - tick) + py);
            glyphPath.moveTo(cx + dx * (half - tick), cy + dy * (half - tick));
            glyphPath.lineTo(cx + dx * (half - tick) - px, cy + dy * (half - tick) - py);
        }
    }

    /** 座椅：靠背 + 座面 + 两条腿。 */
    private void buildSeat(float cx, float cy, float half) {
        float back = half * 0.42f;
        float seat = half * 0.62f;
        float leg = half * 0.62f;
        glyphPath.moveTo(cx - back, cy - half * 0.72f);
        glyphPath.lineTo(cx - back, cy + half * 0.10f);
        glyphPath.lineTo(cx + seat, cy + half * 0.10f);
        glyphPath.lineTo(cx + seat, cy + leg);
        glyphPath.moveTo(cx - back, cy + half * 0.10f);
        glyphPath.lineTo(cx - back, cy + leg);
    }

    /** 方向箭头：围绕中心点的一根杆 + 三角箭头。 */
    private void buildArrow(float cx, float cy, float dx, float dy, float half) {
        float len = half * 1.10f;
        float head = half * 0.34f;
        float sx = cx - dx * len * 0.48f;
        float sy = cy - dy * len * 0.48f;
        float nx = cx + dx * len * 0.52f;
        float ny = cy + dy * len * 0.52f;
        glyphPath.moveTo(sx, sy);
        glyphPath.lineTo(nx, ny);
        double angle = Math.atan2(dy, dx);
        float px = (float) Math.cos(angle + Math.PI / 2f) * head;
        float py = (float) Math.sin(angle + Math.PI / 2f) * head;
        glyphPath.moveTo(nx, ny);
        glyphPath.lineTo(nx - dx * head + px, ny - dy * head + py);
        glyphPath.moveTo(nx, ny);
        glyphPath.lineTo(nx - dx * head - px, ny - dy * head - py);
    }

    /** 数值：落在芯片内盒下半区居中，与上方图标留足间隔且自动缩放到不越界。 */
    private void drawValue(Canvas canvas, float w, float h) {
        float textSize = getResources().getDimension(R.dimen.text_number_main);
        float maxH = chipBox.height() * VALUE_MAX_HEIGHT_RATIO;
        if (textSize > maxH) {
            textSize = maxH;
        }
        textPaint.setTextSize(textSize);
        float measured = textPaint.measureText(valueText);
        float maxW = chipBox.width() * VALUE_MAX_WIDTH_RATIO;
        if (measured > maxW && measured > 0f) {
            textPaint.setTextSize(textSize * (maxW / measured));
        }
        textPaint.setColor(!enabled
                ? (flyLook ? colorDisabled : colors.textSecondary())
                : (flyLook ? colorNeutral : colors.textPrimary()));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = chipBox.bottom - chipBox.height() * VALUE_BOTTOM_IN_CHIP_RATIO - fm.descent;
        canvas.drawText(valueText, w / 2f, baseline, textPaint);
    }
}
