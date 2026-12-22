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

/**
 *
 * <p><b>复用既有图标体系</b>：七个形状全部来自 {@link DockGlyphs}——与快捷按钮
 * {@link DockQuickButton} 是同一份几何路径，改一处两处一起变。本类不新增任何位图资源。
 *
 * <p><b>两种形态</b>：载荷是一个动作 token 时可点（点 / 确认键触发 {@link OnActivate}）；
 * 载荷为空串时是纯装饰，<b>不可点、但可获焦</b>——重排模式要用方向键选中它换位，
 * 装饰位也不例外。装饰态的可读名说「装饰图标」，不冒充可点。
 *
 * <p><b>无触摸屏</b>：方向键把它当普通槽位遍历，确认键在可点态触发动作、装饰态不做事。
 *
 * <p>本类只依赖 {@code R} 与 {@code android.*}；不 import domain / data / net，
 * 不持有控制器、不读存储。
 */
public class DockIconSlot extends View {

    /** 动作触发回调，由 Dock 容器实现；装饰态永不触发。 */
    interface OnActivate {
        void onActivate(String action);
    }

    /** 图标边长占槽高的比例（与快捷按钮的 {@code ICON_RATIO} 同档）。 */
    private static final float ICON_RATIO = 0.44f;

    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF box = new RectF();

    private int colorPrimary;
    private int colorAccent;
    private int colorFocusBorder;
    private int colorSelectedBg;

    /**
     * SmartBar 档的图标边长（px）；非正表示沿用「按格子比例算」的老口径。
     *
     * <p><b>为什么图标大小要能换</b>：柔和玻璃 的 SmartBar 图标比原底栏大一档
     * （{@code sg_smartbar_icon}），而「图标大小一致」是它的一致性原则。
     */
    private float iconSize;

    /** 绑定的动作 token；空串表示纯装饰。 */
    private String action = "";
    private OnActivate listener;
    private boolean reorderSelected;
    private boolean reorderMode;

    public DockIconSlot(Context context) {
        this(context, null);
    }

    public DockIconSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(true);
        setFocusableInTouchMode(true);
        glyphPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        colorPrimary = ContextCompat.getColor(context, R.color.dock_icon_primary);
        colorAccent = ContextCompat.getColor(context, R.color.dock_accent);
        colorFocusBorder = ContextCompat.getColor(context, R.color.focus_border);
        colorSelectedBg = ContextCompat.getColor(context, R.color.badge_bg_normal);
        applyEnabled();
    }

    // ---------------- 绑定 ----------------

    /**
     * 绑定动作 token。可重复调用。
     *
     * @param action 动作 token；null 或空串表示纯装饰位
     */
    void bind(String action) {
        this.action = action == null ? "" : action;
        applyEnabled();
        invalidate();
    }

    /** 当前绑定的动作；装饰位返回空串。 */
    String action() {
        return action;
    }

    /** 是否可点（装饰位不可点）。 */
    boolean actionable() {
        return action.length() > 0;
    }

    void setOnActivate(OnActivate l) {
        this.listener = l;
    }

    /** 重排模式下的「当前选中」高亮；与焦点框是两个视觉层，可同时存在。 */
    void setReorderSelected(boolean selected) {
        if (reorderSelected != selected) {
            reorderSelected = selected;
            invalidate();
        }
    }

    /** 重排模式开关：只影响视觉，换位由容器处理。 */
    void setReorderMode(boolean mode) {
        if (reorderMode != mode) {
            reorderMode = mode;
            invalidate();
        }
    }

    // ---------------- 绘制 ----------------

    /**
     *
     * @param primary  主图标色（柔和玻璃 主文字档）
     * @param muted    次图标色（柔和玻璃 弱文字档）
     * @param mode     日夜档（未判定按日间）
     */
    void setSoftGlassLook(int primary, int muted, int mode) {
        this.colorPrimary = primary;
        this.colorAccent = SoftGlassCardLook.accentColor(getResources(), mode);
        this.colorFocusBorder = SoftGlassCardLook.focusColor(getResources(), mode);
        // 不再用遗留的蓝（旧强调蓝 15%）——「当前项」的语义是墨色，不是蓝色。
        this.colorSelectedBg = DockCellChrome.selectedBgColor(getResources(), mode);
        this.iconSize = getResources().getDimension(R.dimen.sg_smartbar_icon);
        invalidate();
    }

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
        float size = iconSize > 0f
                ? iconSize : Math.min(box.width(), box.height()) * ICON_RATIO;
        int glyph = DockGlyphs.glyphOf(action);
        glyphPaint.setColor(actionable() ? colorPrimary : colorAccent);
        glyphPaint.setStyle(Paint.Style.FILL);
        glyphPath.reset();
        DockGlyphs.build(glyphPath, box.centerX(), box.centerY(), size, glyph);
        if (DockGlyphs.isStrokeGlyph(glyph)) {
            glyphPaint.setStyle(Paint.Style.STROKE);
            glyphPaint.setStrokeWidth(Math.max(2f, size * 0.12f));
            glyphPaint.setStrokeJoin(Paint.Join.ROUND);
            glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        }
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /** 底色与描边：选中画实底 + 强调描边，获焦画焦点描边，其余什么都不画。 */
    private void drawBackground(Canvas canvas) {
        float radius = DockCellChrome.cornerRadius(box.width(), box.height());
        // 两态都不亮时这块底要「什么都不画」：Dock 壳已经是玻璃，子件再画一层底就成了两层玻璃
        glyphPaint.setColor(reorderSelected ? colorSelectedBg : DockCellChrome.idleFillColor());
        canvas.drawRoundRect(box, radius, radius, glyphPaint);
        boolean focused = isFocused();
        if (!focused && !reorderSelected) {
            return;
        }
        // FocusBreathMotion 的呼吸环同一支令牌）——三档硬编码 px 已收口。
        DockCellChrome.applyFocusRing(strokePaint, getResources(),
                reorderSelected ? colorAccent : colorFocusBorder);
        canvas.drawRoundRect(box, radius, radius, strokePaint);
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!actionable()) {
            return false;           // 装饰位不吃触摸：让事件穿给底栏本身
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            dispatchActivate();
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            // 重排模式：确认键由容器统一解释为「保存并退出」，本槽不自行决定
            if (!reorderMode) {
                dispatchActivate();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void dispatchActivate() {
        if (actionable() && listener != null) {
            listener.onActivate(action);
        }
    }

    /** 按是否可点刷可读名与触摸属性：装饰位不许显示成「按下去有反应」。 */
    private void applyEnabled() {
        setClickable(actionable());
        setContentDescription(actionable()
                ? getContext().getString(DockQuickButton.labelResOf(action))
                : getContext().getString(R.string.dock_slot_icon_spoken));
    }
}
