package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.motion.PressFeedbackMotion;

/**
 * Dock 快捷按钮（ui 层，单槽位）。
 *
 * <p>只负责三件事：把一个动作 token 画成「自绘图标 + 文字」的按钮、画焦点与重排选中态、
 * 把点击与确认键翻译成 {@link OnActivate} 回调。本类<b>不持有控制器、不读存储</b>，
 * 槽位顺序与落盘全在 domain 层的 {@link NavBarController}。
 *
 * <p><b>图标全部 Canvas 自绘</b>：360 圆环箭头 / 房子 / 音符 / 九宫格 / 叠层方块 / 喇叭 / 齿轮。
 * 不引入任何图片资源：图标一律自绘，仓库里不带位图资产。
 *
 * <p><b>无触摸屏</b>：按钮自身可获焦，方向键在按钮间遍历，确认键触发动作。
 * 重排模式下的左右换位由容器 {@link DockBarView} 统一处理——按钮把未消费的方向键
 * 交还给父容器，这样「选中哪个槽位」只有一处真相，按钮不自己记下标。
 */
public class DockQuickButton extends View {

    /** 动作触发回调，由 Dock 容器实现。 */
    public interface OnActivate {

        /**
         * 点击 / 确认键：执行该按钮绑定的动作。
         *
         * @param action {@link INavBarController#ACTION_360} 等动作 token
         */
        void onActivate(String action);
    }

    /** 图标种类：360 圆环箭头。 */
    public static final int GLYPH_360 = DockGlyphs.GLYPH_360;

    /** 图标种类：房子（回家）。 */
    public static final int GLYPH_HOME = DockGlyphs.GLYPH_HOME;

    /** 图标种类：音符（音乐）。 */
    public static final int GLYPH_MEDIA = DockGlyphs.GLYPH_MEDIA;

    /** 图标种类：九宫格（应用列表）。 */
    public static final int GLYPH_APPS = DockGlyphs.GLYPH_APPS;

    /** 图标种类：叠层方块（最近应用）。 */
    public static final int GLYPH_RECENT = DockGlyphs.GLYPH_RECENT;

    /** 图标种类：喇叭（音量）。 */
    public static final int GLYPH_VOLUME = DockGlyphs.GLYPH_VOLUME;

    /** 图标种类：齿轮，同时作为未知 token 的兜底。 */
    public static final int GLYPH_SETTINGS = DockGlyphs.GLYPH_SETTINGS;

    /** 图标边长占按钮高度的比例。 */
    private static final float ICON_RATIO = 0.44f;

    /** 标签字号：§9.1 红线「文字 ≥ 16sp」，取 dimens 那一档，不在本类写数值。 */
    private float labelTextSize;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF box = new RectF();

    private String action;
    private String label = "";
    /**
     *
     * <p>那一档每个快捷槽只剩 29dp，14sp 的「全景」两个字就要 28dp，标签必然被截断。
     * 关掉后图标改为<b>纵向居中</b>——原来图标钉在 36% 高度是为了给下方文字让位，
     * 没有文字还钉在那个位置就会整体偏上，看着像没对齐。</p>
     */
    private boolean showLabel = true;
    /** 不走 token 判定时直接指定的图标；-1 表示按 {@link #action} 推导。 */
    private int fixedGlyph = -1;
    private boolean reorderSelected;
    private boolean reorderMode;
    private boolean buttonEnabled = true;
    private OnActivate listener;

    /** 颜色在构造时取一次：onDraw 每帧查资源在 IMX6 老车机上纯属浪费。 */
    private int colorIconPrimary;
    private int colorIconSecondary;
    private int colorTextTertiary;
    private int colorFocusBorder;
    private int colorAccent;
    private int colorSelectedBg;

    /**
     *
     * <p>非 柔和玻璃 外观走既有的老色档（{@code focus_border} 蓝），
     * 那是本工程既有的浅 / 深两档外观，<b>本轮不碰</b>——
     * 改了会让「不启用新外观」这条退路走样。
     */
    private boolean flyLook;

    /**
     *
     * <p>未切到 柔和玻璃 外观时是 -1（未判定），那时焦点环走既有的老色档。
     */
    private int flyMode = -1;
    /**
     * SmartBar 档的图标边长（px）；非正表示沿用「按格子比例算」的老口径。
     *
     * <p><b>为什么图标大小要能换</b>：柔和玻璃 的 SmartBar 图标比原底栏大一档
     * （{@code sg_smartbar_icon}），而「图标大小一致」是它的一致性原则。
     */
    private float flyIconSize;

    public DockQuickButton(Context context) {
        super(context);
        init();
    }

    public DockQuickButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DockQuickButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // 无屏车机全靠焦点框定位，按钮本身必须可获焦
        setFocusable(true);
        setFocusableInTouchMode(true);
        strokePaint.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        labelTextSize = getResources().getDimension(R.dimen.text_card_body);
        showLabel = getResources().getBoolean(R.bool.dock_show_labels);
        colorIconPrimary = ContextCompat.getColor(getContext(), R.color.dock_icon_primary);
        colorIconSecondary = ContextCompat.getColor(getContext(), R.color.dock_icon_secondary);
        colorTextTertiary = ContextCompat.getColor(getContext(), R.color.dock_text_tertiary);
        colorFocusBorder = ContextCompat.getColor(getContext(), R.color.focus_border);
        colorAccent = ContextCompat.getColor(getContext(), R.color.dock_accent);
        // 柔和玻璃 外观下由 setSoftGlassLook 按档刷成 sg_focus_halo_*（墨色系）；
        // 这一行只是「还没切外观」时的兜底，同样不该是蓝的。
        colorSelectedBg = DockCellChrome.selectedBgColor(getResources(), PageNightMode.mode());
        FocusBreathMotion.bind(this);
        PressFeedbackMotion.attach(this);
    }

    // ---------------- 绑定数据（只渲染，不落盘） ----------------

    /**
     * 绑定动作 token。
     *
     * @param action {@link INavBarController} 的动作常量；未知 token 画成齿轮兜底
     */
    public void bind(String action) {
        this.action = action;
        applyLabel(getContext().getString(labelResOf(action)));
    }

    /**
     * 直接指定图标与文案：给「更多」这类不对应槽位动作的按钮用，
     * 免得为了让标签显示成「更多」而去伪造一个假动作 token。
     *
     * @param glyph    图标种类，取值 {@link #GLYPH_360} ~ {@link #GLYPH_SETTINGS}
     * @param labelRes 文案资源 id
     */
    public void bind(int glyph, int labelRes) {
        this.action = null;
        this.fixedGlyph = glyph;
        applyLabel(getContext().getString(labelRes));
    }

    private void applyLabel(String text) {
        this.label = text;
        setContentDescription(text);
        invalidate();
    }
    public String getAction() {
        return action;
    }

    public void setOnActivate(OnActivate l) {
        this.listener = l;
    }

    /** 重排模式下的「当前选中」高亮；与焦点框是两个视觉层，可同时存在。 */
    public void setReorderSelected(boolean selected) {
        if (this.reorderSelected != selected) {
            this.reorderSelected = selected;
            invalidate();
        }
    }

    /** 重排模式开关：只影响视觉，换位由容器处理。 */
    public void setReorderMode(boolean mode) {
        if (this.reorderMode != mode) {
            this.reorderMode = mode;
            invalidate();
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.buttonEnabled = enabled;
        super.setEnabled(enabled);
        invalidate();
    }

    /**
     *
     * <p>SmartBar 的图标比原底栏大一档（{@code @dimen/sg_smartbar_icon}），
     * 且统一走「线性描边 + 主文字档」——柔和玻璃 的图标是<b>线性扁平</b>的，
     * 实心面图标（房子 / 音符 / 九宫格）与描边图标混排是既有底栏的老问题。
     *
     * @param primary  主图标色（柔和玻璃 主文字档）
     * @param muted    标签色（柔和玻璃 弱文字档）
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        this.flyLook = true;
        this.flyMode = mode;
        this.colorIconPrimary = primary;
        this.colorIconSecondary = muted;
        this.colorTextTertiary = muted;
        this.colorAccent = SoftGlassCardLook.accentColor(getResources(), mode);
        this.colorFocusBorder = SoftGlassCardLook.focusColor(getResources(), mode);
        // 改走 sg_focus_halo_*（环外反向底）——「当前项」的语义是墨色，不是蓝色。
        this.colorSelectedBg = DockCellChrome.selectedBgColor(getResources(), mode);
        FocusBreathMotion.setFocusColor(this, this.colorFocusBorder);
        this.flyIconSize = getResources().getDimension(R.dimen.sg_smartbar_icon);
        invalidate();
    }

    // ---------------- 静态口径（纯函数，可单测） ----------------

    /**
     * 动作 token → 图标种类。纯函数，可单测。
     *
     * <p>实现在 {@link DockGlyphs}：图标槽（{@link DockIconSlot}）要画同一套形状，
     * 形状只有一份源，两处不会各画各的。
     */
    public static int glyphOf(String token) {
        return DockGlyphs.glyphOf(token);
    }

    /** 动作 token → 文字资源 id。纯函数，可单测；文案只存在于 res 里。 */
    public static int labelResOf(String token) {
        switch (glyphOf(token)) {
            case GLYPH_360:
                return R.string.dock_quick_360;
            case GLYPH_HOME:
                return R.string.dock_quick_home;
            case GLYPH_MEDIA:
                return R.string.dock_quick_media;
            case GLYPH_APPS:
                return R.string.dock_quick_apps;
            case GLYPH_RECENT:
                return R.string.dock_quick_recent;
            case GLYPH_VOLUME:
                return R.string.dock_quick_volume;
            default:
                return R.string.dock_quick_settings;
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
        float inset = Math.min(w, h) * 0.06f;
        box.set(inset, inset, w - inset, h - inset);
        drawBackground(canvas);
        boolean drawLabel = showLabel && labelFits(box.width());
        drawGlyph(canvas, drawLabel);
        if (drawLabel) {
            drawLabel(canvas);
        }
    }

    /** 整条标签是否放得下：按实际字宽量，不按字数估算。 */
    private boolean labelFits(float available) {
        if (label == null || label.isEmpty() || available <= 0f) {
            return false;
        }
        float margin = getResources().getDimension(R.dimen.dock_cell_label_margin) * 2f;
        textPaint.setTextSize(labelTextSize);
        return textPaint.measureText(label) <= available - margin;
    }

    private void drawBackground(Canvas canvas) {
        float radius = DockCellChrome.cornerRadius(box.width(), box.height());
        // 非重排选中时这块底要「什么都不画」：Dock 壳已经是玻璃，子件再画一层底就成了两层玻璃
        fillPaint.setColor(reorderSelected ? colorSelectedBg : DockCellChrome.idleFillColor());
        canvas.drawRoundRect(box, radius, radius, fillPaint);
        boolean focused = isFocused();
        if (focused || reorderSelected) {
            // FocusBreathMotion 的呼吸环同一支令牌）——三档硬编码 px 已收口。
            DockCellChrome.applyFocusRing(strokePaint, getResources(),
                    reorderSelected ? colorAccent : colorFocusBorder);
            canvas.drawRoundRect(box, radius, radius, strokePaint);
        }
    }

    /** 当前按钮画的图标种类：显式指定优先，否则按动作 token 推导。 */
    private int currentGlyph() {
        return fixedGlyph >= 0 ? fixedGlyph : glyphOf(action);
    }

    /** 图标区：上半部分居中画一个几何图形，配色按本工程 Dock 色档区分主 / 次。 */
    private void drawGlyph(Canvas canvas, boolean withLabel) {
        float size = flyIconSize > 0f
                ? flyIconSize
                : Math.min(box.width(), box.height()) * ICON_RATIO;
        float cx = box.centerX();
        // 有标签时图标上移给文字让位（0.36）；无标签时纵向居中，否则整体偏上看着没对齐
        float cy = box.top + box.height() * (withLabel ? 0.36f : 0.5f);
        int glyph = currentGlyph();
        glyphPaint.setColor(buttonEnabled ? colorOf(glyph) : colorTextTertiary);
        glyphPaint.setStyle(Paint.Style.FILL);
        glyphPath.reset();
        DockGlyphs.build(glyphPath, cx, cy, size, glyph);
        if (DockGlyphs.isStrokeGlyph(glyph)) {
            glyphPaint.setStyle(Paint.Style.STROKE);
            glyphPaint.setStrokeWidth(Math.max(2f, size * 0.12f));
            glyphPaint.setStrokeJoin(Paint.Join.ROUND);
            glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        }
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /**
     * 图标种类 → 配色。
     *
     * <p>本工程 Dock 色档：默认槽位（360 / 主页 / 音乐 / 应用）一律主图标色 EBFFFFFF，
     * 强调色 4A9BFF 只留给「当前生效的入口」——这里用重排选中态表达，不涂在静态图标上，
     * 否则四个按钮全是蓝色等于没有强调。旧遗留 token 用次图标色压一档。
     */
    private int colorOf(int glyph) {
        if (glyph == GLYPH_RECENT || glyph == GLYPH_VOLUME || glyph == GLYPH_SETTINGS) {
            return colorIconSecondary;
        }
        return colorIconPrimary;
    }

    private void drawLabel(Canvas canvas) {
        textPaint.setColor(buttonEnabled ? colorTextTertiary : colorIconSecondary);
        textPaint.setTextSize(labelTextSize);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = box.bottom - box.height() * 0.04f - fm.descent;
        canvas.drawText(label, box.centerX(), baseline, textPaint);
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!buttonEnabled) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            dispatchActivate();
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!buttonEnabled) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            // 重排模式：确认键由容器统一解释为「保存并退出」，按钮不自行决定
            if (!reorderMode) {
                dispatchActivate();
            }
            return true;
        }
        // 方向键一律交还父容器：非重排时走系统焦点遍历，重排时由容器换位
        return super.onKeyDown(keyCode, event);
    }

    private void dispatchActivate() {
        if (listener != null) {
            listener.onActivate(action);
        }
    }
}
