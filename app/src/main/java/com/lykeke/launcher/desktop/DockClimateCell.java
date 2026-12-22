package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.HvacBarManager;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.Locale;

/**
 * 底栏的「空调组合格」（ui 层，单格）：一格只表达<b>一个值</b>，点它是入口。
 *
 * <p>格子里画「自绘图标 + 当前数值」两件东西：温度格画温度计 + {@code 22.5°}，
 * 风量格画扇叶 + 档位数字。点一下（或确认键）打开空调横向快控条
 * {@link HvacBarManager#toggle(Context)}，六格大图标里直接改值——
 * 底栏不再弹整屏面板，座椅 / 循环 / 除霜等细分项仍留在整屏「详细设置」里。
 *
 * <p><b>不再自己改状态</b>：本类不写 {@link IClimateModel}，只读快照显示。
 * 写入口统一走 {@link IHvacController}：快控条与整屏面板调的是同一批方法，
 * 不会出现「底栏改一份、面板改另一份」的两条写路径。
 *
 * <p><b>没有数据源时不编数值</b>：{@link #bind} 之前或模型缺失时显示 {@code --} 并压暗，
 * 不写「0.0°」这种看着像真读数的东西；此时格子仍可点开面板（面板自己有不可用提示）。
 *
 * <p><b>无触摸屏</b>：本格可获焦，方向键在底栏里逐格走，确认键等同点击。
 * 格宽由 {@link DockRowLayout.Lp} 指定（组合格两格宽），触摸目标不小于一格宽。
 *
 * <p><b>图标全为 Canvas 自绘</b>：温度计 / 扇叶都是几何路径，不引入任何图片资源（C 类合规）。
 */
public class DockClimateCell extends View {

    /** 组合格内容：主驾温度。 */
    public static final int KIND_TEMP_DRIVER = 0;

    /** 组合格内容：风量档位。 */
    public static final int KIND_FAN = 1;

    /**
     * 图标边长占格高的比例。
     *
     * 保证「22.5°」整条画得下（见 {@link #TEXT_LEFT_RATIO}）。
     */
    private static final float ICON_RATIO = 0.36f;

    /** 图标中心距左边缘的比例（右侧留给数值）。 */
    private static final float ICON_LEFT_RATIO = 0.24f;

    /**
     * 数值区左边界距左边缘的比例。
     *
     * 「22.5°」放不下就被裁成「22....」（实拍 {@code .gbtmp/z1.png}），
     * 车外温度这个核心信息直接变成乱码。图标右边缘在
     * {@code ICON_LEFT_RATIO + ICON_RATIO / 2 = 0.45}，这里收到 {@code 0.42}
     * 会与图标轻微重叠——所以同时把 {@link #ICON_RATIO} 收到 {@code 0.36}，
     * 图标右边缘降到 {@code 0.42}，与数值区正好接上，不重叠。
     */
    private static final float TEXT_LEFT_RATIO = 0.42f;

    /** 无数据时的占位数值。 */
    private static final String PLACEHOLDER = "--";

    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF box = new RectF();

    private final int kind;

    /** 数值字号：§9.1 的「数字主读数」档，不在本类写 px。 */
    private final float valueTextSize;

    /**
     * 四支颜色不是 final：SmartBar 外观要换一套（柔和玻璃 的主 / 弱 / 强调 / 焦点四档）。
     *
     * <p><b>为什么留两套色档</b>：既有 Dock 色档（{@code dock_icon_primary} 等）是给
     * 「深色胶囊底」配的；柔和玻璃 SmartBar 的底是磨砂玻璃（深底但更透），
     * 两套色的亮度档不同，走错一套就有一档读不出来。
     */
    private int colorPrimary;
    private int colorMuted;
    private int colorAccent;
    private int colorFocusBorder;

    private IClimateModel model;
    private IHvacController controller;

    /** 当前显示的数值文本（不含单位换算等业务判断，一律由 {@link #valueText} 生成）。 */
    private String valueText = PLACEHOLDER;

    /** 是否可用（模型与能力出口都在，且能力门不是「不支持」）。 */
    private boolean usable;

    /**
     * @param context 宿主 Context
     * @param kind    {@link #KIND_TEMP_DRIVER} 或 {@link #KIND_FAN}
     */
    public DockClimateCell(Context context, int kind) {
        super(context);
        this.kind = kind;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        textPaint.setTextAlign(Paint.Align.LEFT);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        glyphPaint.setStrokeJoin(Paint.Join.ROUND);
        valueTextSize = getResources().getDimension(R.dimen.text_number_main);
        colorPrimary = ContextCompat.getColor(context, R.color.dock_icon_primary);
        colorMuted = ContextCompat.getColor(context, R.color.dock_text_tertiary);
        colorAccent = ContextCompat.getColor(context, R.color.dock_accent);
        colorFocusBorder = ContextCompat.getColor(context, R.color.focus_border);
        FocusBreathMotion.bind(this);
        setContentDescription(readableName(context, kind));
    }

    // ---------------- 绑定（只读快照，不写模型） ----------------

    /**
     *
     * @param primary  主文字色
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        this.colorPrimary = primary;
        this.colorMuted = muted;
        this.colorAccent = SoftGlassCardLook.accentColor(getResources(), mode);
        this.colorFocusBorder = SoftGlassCardLook.focusColor(getResources(), mode);
        FocusBreathMotion.setFocusColor(this, this.colorFocusBorder);
        this.glyphPaint.setStrokeJoin(Paint.Join.ROUND);
        this.glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        invalidate();
    }

    /**
     * 绑定数据源与能力出口。可重复调用；传入 null 表示没有数据源（显示占位并压暗）。
     *
     * @param model      空调状态机，只读快照
     * @param controller 空调同步框架，只用于问能力分档；为 null 视为不可用
     */
    public void bind(IClimateModel model, IHvacController controller) {
        this.model = model;
        this.controller = controller;
        this.usable = model != null && controller != null
                && controller.getTier() != IHvacController.TIER_UNSUPPORTED;
        render(model == null ? null : model.getState());
    }

    /** 模型变更后刷新数值；也可由宿主主动调用。 */
    public void refresh() {
        render(model == null ? null : model.getState());
    }

    /** 当前显示的数值文本（无数据时为 {@code --}）；单测与宿主核对用。 */
    public String valueText() {
        return valueText;
    }

    // ---------------- 静态口径（纯函数，可单测） ----------------

    /** 组合格种类的可读名：无障碍朗读与提示都用它，界面不另立文案。 */
    public static int labelResOf(int kind) {
        return kind == KIND_FAN ? R.string.dock_cell_fan : R.string.dock_cell_temp_driver;
    }

    /**
     * 数值文本。纯函数，可单测；快照为 null 时返回占位。
     *
     * @param kind  组合格种类
     * @param state 空调快照，可为 null
     */
    public static String valueText(int kind, ClimateState state) {
        if (state == null) {
            return PLACEHOLDER;
        }
        if (kind == KIND_FAN) {
            return String.valueOf(state.fanLevel);
        }
        // 温度保留一位小数（0.5 ℃ 步进），不显示单位后缀，格宽留给数字
        return String.format(Locale.US, "%.1f°", state.driverTemp);
    }

    /**
     * 无障碍朗读用的完整说明（界面只画数值，读屏要读全）。
     *
     * @param kind  组合格种类
     * @param state 空调快照，可为 null
     */
    public static String spokenText(Context context, int kind, ClimateState state) {
        String name = context.getString(labelResOf(kind));
        if (state == null) {
            return name;
        }
        return kind == KIND_FAN
                ? context.getString(R.string.dock_cell_fan_spoken, state.fanLevel)
                : context.getString(R.string.dock_cell_temp_spoken, valueText(kind, state));
    }

    private static String readableName(Context context, int kind) {
        return context.getString(labelResOf(kind));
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
        float inset = Math.min(w, h) * 0.06f;
        box.set(inset, inset, w - inset, h - inset);
        drawFocusRing(canvas);
        drawGlyph(canvas);
        drawValue(canvas);
    }

    /** 焦点描边：叠在格子上，与其它格子同一档（呼吸环由 motion 层再叠一层）。 */
    private void drawFocusRing(Canvas canvas) {
        if (!isFocused()) {
            return;
        }
        float radius = DockCellChrome.cornerRadius(box.width(), box.height());
        Paint paint = glyphPaint;
        float stroke = paint.getStrokeWidth();
        // FocusBreathMotion 的呼吸环同一支令牌）——2.5px 硬编码已收口。
        DockCellChrome.applyFocusRing(paint, getResources(), colorFocusBorder);
        canvas.drawRoundRect(box, radius, radius, paint);
        paint.setStrokeWidth(stroke);
    }

    private void drawGlyph(Canvas canvas) {
        float size = Math.min(box.width(), box.height()) * ICON_RATIO;
        float cx = box.left + box.width() * ICON_LEFT_RATIO;
        float cy = box.centerY();
        glyphPaint.setColor(usable ? colorAccent : colorMuted);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeWidth(Math.max(1.6f, size * 0.12f));
        glyphPath.reset();
        if (kind == KIND_FAN) {
            buildFan(cx, cy, size / 2f);
        } else {
            buildThermometer(cx, cy, size / 2f);
        }
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /** 温度计：球泡 + 细管 + 两格刻度。 */
    private void buildThermometer(float cx, float cy, float half) {
        float bulb = half * 0.5f;
        float top = cy - half;
        float bottom = cy + half - bulb;
        glyphPath.addCircle(cx, cy + half - bulb, bulb, Path.Direction.CW);
        glyphPath.moveTo(cx, top);
        glyphPath.lineTo(cx, bottom);
        float tick = half * 0.5f;
        glyphPath.moveTo(cx + half * 0.34f, cy - half * 0.42f);
        glyphPath.lineTo(cx + half * 0.34f + tick, cy - half * 0.42f);
        glyphPath.moveTo(cx + half * 0.34f, cy - half * 0.08f);
        glyphPath.lineTo(cx + half * 0.34f + tick, cy - half * 0.08f);
    }

    private void buildFan(float cx, float cy, float half) {
        DockGlyphs.buildFanBlades(glyphPath, cx, cy, half);
    }

    /** 数值：单行、垂直居中；格太窄时**缩字号**，不截断。 */
    private void drawValue(Canvas canvas) {
        textPaint.setColor(usable ? colorPrimary : colorMuted);
        textPaint.setTextSize(valueTextSize);
        float left = box.left + box.width() * TEXT_LEFT_RATIO;
        float avail = box.right - left;
        if (avail <= 0f) {
            return;
        }
        // （实拍 .gbtmp/temp.png）。温度是**定长短文本**（「22.5°」最多 5 个字符），
        // 缩一点字号完全读得清；截断反而变成乱码。这里先按原字号量，超宽就按比例缩，
        // 最多缩到原字号的 70%（再小就不像读数了），仍放不下才退回原来的裁法兜底。
        String text = valueText;
        float need = textPaint.measureText(text);
        if (need > avail) {
            float scaled = valueTextSize * (avail / need);
            float floor = valueTextSize * MIN_VALUE_SCALE;
            textPaint.setTextSize(Math.max(scaled, floor));
            if (textPaint.measureText(text) > avail) {
                text = fit(text, avail);
            }
        }
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = box.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, left, baseline, textPaint);
    }

    /** 数值字号允许缩到的最小比例（再小就不像读数了）。 */
    private static final float MIN_VALUE_SCALE = 0.7f;

    /** 按可用宽度裁数值；整条放得下就原样返回。 */
    private String fit(String text, float maxWidth) {
        if (textPaint.measureText(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        float budget = maxWidth - textPaint.measureText(ellipsis);
        if (budget <= 0f) {
            return "";
        }
        int keep = text.length();
        while (keep > 0 && textPaint.measureText(text, 0, keep) > budget) {
            keep--;
        }
        return keep == 0 ? "" : text.substring(0, keep) + ellipsis;
    }

    // ---------------- 渲染 ----------------

    /** 单帧渲染：数值文本 + 可读说明一起刷，界面不缓存业务状态。 */
    private void render(ClimateState state) {
        String next = usable ? valueText(kind, state) : PLACEHOLDER;
        setContentDescription(usable
                ? spokenText(getContext(), kind, state)
                : getContext().getString(labelResOf(kind)));
        if (next.equals(valueText)) {
            return;
        }
        valueText = next;
        invalidate();
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            openPanel();
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            openPanel();
            return true;
        }
        // 方向键交还父容器：底栏的焦点遍历由系统做，本格不自己算邻居
        return super.onKeyDown(keyCode, event);
    }

    /** 打开空调横向快控条：改档位、开关都在那一排大图标里，本格只做入口。 */
    private void openPanel() {
        if (getContext() != null) {
            HvacBarManager.toggle(getContext());
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        invalidate();
    }
}
