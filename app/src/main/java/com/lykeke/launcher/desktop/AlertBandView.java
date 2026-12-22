package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;

/**
 *
 * <p><b>它画什么</b>（{@code docs/HMI-SmartBar与小窗-两个方向.md} §4A.10「带 · 告警」那一行）：
 * <pre>
 *   ╭──────────────────────────────────────────────────────────╮
 *   │ ● 1.7 bar │ 左前轮 · 胎压 警告                   [ 查看 ] │
 *   ╰──────────────────────────────────────────────────────────╯
 *     状态点  大数字  分隔线  一句人话            动作片
 * </pre>
 *
 * <p><b>每一项的取值只认令牌</b>（{@code 界面规范.md}），本类<b>一个色值都不写</b>：
 * <table border="1">
 *   <caption>视觉项 → 令牌 / 唯一入口</caption>
 *   <tr><th>项</th><th>令牌 / 入口</th><th>规范条款</th></tr>
 *   <tr><td>玻璃底</td><td>{@code GlassArea.fillColor(MAIN)}</td>
 *       <td>§7.1「卡片与主体」区（带是桌面之上的一块面，与卡片同一档）</td></tr>
 *   <tr><td>发丝边</td><td>{@code GlassArea.edgeColor(MAIN)}，宽 {@code glass_edge_width}</td>
 *       <td>§7 近透明表面三层结构的第三层</td></tr>
 *   <tr><td>圆角</td><td>高 ÷ 2</td><td>§4「胶囊 = 高度/2」；§4A.3 第 4 行 32dp = 64 ÷ 2</td></tr>
 *   <tr><td>大数字</td><td>{@code text_number_main}</td><td>§2 三档字阶·大数字</td></tr>
 *   <tr><td>一句人话</td><td>{@code text_card_body}</td><td>§2 三档字阶·正文</td></tr>
 *   <tr><td>状态点</td><td>{@code status_dot_size} + {@code sg_status_warn/danger}</td>
 *       <td>§8.14.9「4dp 状态点」；§1.4 状态四色</td></tr>
 *   <tr><td>分隔线</td><td>{@code glass_edge_width} + {@code sg_divider_*}</td>
 *       <td>§8.4「分隔 1dp sg_divider_*」</td></tr>
 *   <tr><td>元素间距</td><td>{@code sg_dialog_gap}</td><td>§3 间距档（8dp 基准）</td></tr>
 *   <tr><td>动作片底 / 字</td><td>{@code sg_accent_soft_*} / {@code sg_accent_*}</td>
 *       <td>§7.1 胶囊徽章档；§1.2 强调底</td></tr>
 *   <tr><td>焦点框</td><td>{@code sg_focus_ring_*}，宽 {@code glass_focus_width}</td>
 *       <td>§6「焦点框 2dp 描边」</td></tr>
 *   <tr><td>字色</td><td>{@code BackdropLuminance.inkOnGlass}</td>
 *       <td>§8.4「字色按实测面亮度挑」，与 Dock 同一条链</td></tr>
 * </table>
 *
 * <p><b>为什么自绘</b>：三段内容的横向分配要跟着读数长度走（"1.7 bar" 与 "12 V" 不同宽），
 * 而带的总宽必须与 Dock 等宽。用布局拼要三层 measure，还在三档屏上各调一次 padding；
 * 自绘一次算完，胶囊圆角与内边距也钉在同一处。
 *
 * <p><b>不可见时一笔不画</b>：§4A.9「带永不出现」、§4A.10「不是空态，是根本没有带」——
 * 宿主置 {@code GONE}（{@link AlertBandTouch#applyTo}），本类从不画半条带、
 * 不画 {@code 0.0 bar}、不画灰色告警。
 */
public class AlertBandView extends View {

    /** 动作片宽度占带宽的比例（人话拿剩下的宽度）。 */
    private static final float ACTION_WIDTH_RATIO = 0.18f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final RectF chipBox = new RectF();

    /** 当前画着的那一条；{@link AlertState#none()} 表示没有内容。 */
    private AlertState state = AlertState.none();

    /** 当前日夜档（0 日 / 1 夜）。 */
    private int mode;

    /**
     * 焦点是否停在「查看」上。
     *
     * <p><b>为什么不靠 {@code isFocused()}</b>：§4A.8 要求带<b>不进主焦点链</b>——
     * 只要它 {@code focusable=true}，系统的几何焦点搜索就可能从 Dock 任意一格按 UP
     * 直接落上去，而 §4A.8.2 明写「非最后一站的 UP 不跳到带」。因此本视图全程不可获焦，
     * 「焦点在查看上」由 {@code AlertBandHost} 持一个布尔，经本方法推过来，
     * 焦点环也由本方法控制。这样「唯一入口 = Dock 最后一站 UP」在框架层面成立。
     */
    private boolean chipSelected;

    /** 「查看」出口（打开告警详情页）。 */
    private Runnable openDetail;

    /** 带被激活的出口（点带任意处 / ENTER，§4A.8.3 两条路等价）。 */
    private Runnable onActivate;

    public AlertBandView(Context context) {
        super(context);
        init();
    }

    private void init() {
        // 带默认不进主焦点链（§4A.8）：只有「查看」是可选的第 9 站，所以 fousable 由
        // AlertBandTouch 按「动作在不在」开合，这里先关上。
        setFocusable(false);
        setClickable(false);
        valuePaint.setTextSize(getResources().getDimension(R.dimen.text_number_main));
        detailPaint.setTextSize(getResources().getDimension(R.dimen.text_card_body));
        chipTextPaint.setTextSize(getResources().getDimension(R.dimen.text_card_body));
        chipTextPaint.setTextAlign(Paint.Align.CENTER);
        edgePaint.setStyle(Paint.Style.STROKE);
        focusPaint.setStyle(Paint.Style.STROKE);
        applyPalette();
    }

    // ---------------- 数据 ----------------

    /**
     * 换一条内容。
     *
     * <p>同一告警的<b>值变化</b>在这里就是一次原地更新：本类不持任何计时器，
     * 也不触发「重新计时」——§4A.7 那条由 {@link AlertBandSchedule} 管。
     *
     * @param next 目标告警；null 视为没有内容
     */
    public void bind(AlertState next) {
        AlertState target = next == null ? AlertState.none() : next;
        if (target.equals(state)) {
            return;         // 内容没变不重绘：老车机上一条 64dp 的整块重绘也要省
        }
        boolean levelChanged = state.level() != target.level();
        state = target;
        if (levelChanged) {
            applyPalette();     // 状态点按等级取色（§4A.6 判据 3）
        }
        invalidate();
    }

    /** 当前画着的那一条。 */
    public AlertState boundState() {
        return state;
    }

    /**
     * 切日夜档。
     *
     * @param dayNightMode 0 日间 / 1 夜间
     */
    public void applyDayNightMode(int dayNightMode) {
        if (mode == dayNightMode) {
            return;
        }
        mode = dayNightMode;
        applyPalette();
        invalidate();
    }

    /**
     * 「查看」的出口。
     *
     * @param action 动作；null 时动作片不可点
     */
    public void setOpenDetail(Runnable action) {
        this.openDetail = action;
    }

    /**
     * 带被激活的出口。
     *
     * @param action 动作；null 时带不可点
     */
    public void setOnActivate(Runnable action) {
        this.onActivate = action;
    }

    /** 带上此刻有没有可获焦的「查看」（§4A.8.1：有动作 → 9 站，无动作 → 8 站）。 */
    public boolean actionAvailable() {
        return state.isAlarm() && state.action() != null;
    }

    /**
     * 焦点在不在「查看」上（焦点环只在 true 时叠，§6）。
     *
     * @param selected true 表示焦点停在动作片上
     */
    public void setChipSelected(boolean selected) {
        if (chipSelected == selected) {
            return;
        }
        chipSelected = selected;
        invalidate();
    }

    /** 焦点此刻是否停在「查看」上（诊断与单测读）。 */
    public boolean chipSelected() {
        return chipSelected;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (!state.isAlarm()) {
            return;             // 没有内容就一笔不画（§4A.9）
        }
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        float radius = AlertBandGeometry.radiusOf(height);
        box.set(0f, 0f, width, height);
        canvas.drawRoundRect(box, radius, radius, fillPaint);
        edgePaint.setStrokeWidth(dimen(R.dimen.glass_edge_width));
        canvas.drawRoundRect(box, radius, radius, edgePaint);
        paintContent(canvas, width, height);
        paintChip(canvas, width, height);
    }

    /** 状态点 + 大数字 + 分隔线 + 一句人话。 */
    private void paintContent(Canvas canvas, int width, int height) {
        float gap = dimen(R.dimen.sg_dialog_gap);
        float centerY = height / 2f;
        float dotRadius = dimen(R.dimen.status_dot_size) / 2f;
        float left = gap + dotRadius;
        canvas.drawCircle(left, centerY, dotRadius, dotPaint);
        left += dotRadius + gap;

        String value = state.title();
        String detail = state.detail();
        if (value.length() > 0) {
            canvas.drawText(value, left, baselineOf(valuePaint, centerY), valuePaint);
            left += valuePaint.measureText(value) + gap;
        }
        if (value.length() > 0 && detail.length() > 0) {
            paintDivider(canvas, Math.round(left), centerY, height, gap);
            left += gap;
        }
        paintDetail(canvas, detail, left, detailRightOf(width, height), height, centerY);
    }

    /** 1dp 分隔线，纵向按 {@code gap} 内缩（高度由带高与间距算，不另立新值）。 */
    private void paintDivider(Canvas canvas, int x, float centerY, int height, float gap) {
        dividerPaint.setStrokeWidth(dimen(R.dimen.glass_edge_width));
        float half = Math.max(0f, height / 2f - gap);
        canvas.drawLine(x, centerY - half, x, centerY + half, dividerPaint);
    }

    /** 一句人话：超出可用宽就左右各留 {@code gap} 裁掉（不换行、不缩字）。 */
    private void paintDetail(Canvas canvas, String detail, float left, float right,
                             int height, float centerY) {
        if (detail.length() == 0 || right <= left) {
            return;
        }
        canvas.save();
        canvas.clipRect(left, 0f, right, height);
        canvas.drawText(detail, left, baselineOf(detailPaint, centerY), detailPaint);
        canvas.restore();
    }

    /**
     * 「查看」动作片。
     *
     * <p>§4A.10 要求带的内容里有它（所以<b>常画</b>）；焦点环只在真获焦时叠（§6）。
     */
    private void paintChip(Canvas canvas, int width, int height) {
        if (!actionAvailable()) {
            return;
        }
        float gap = dimen(R.dimen.sg_dialog_gap);
        float centerY = height / 2f;
        float chipWidth = chipWidthOf(width, height);
        float chipHeight = Math.max(dimen(R.dimen.float_ball_touch_size), height - gap * 2f);
        float right = width - gap;
        chipBox.set(right - chipWidth, centerY - chipHeight / 2f, right,
                centerY + chipHeight / 2f);
        float radius = chipHeight / 2f;
        canvas.drawRoundRect(chipBox, radius, radius, chipFillPaint);
        canvas.drawText(getResources().getString(R.string.alert_band_action),
                chipBox.centerX(), baselineOf(chipTextPaint, centerY), chipTextPaint);
        if (chipSelected) {
            focusPaint.setStrokeWidth(dimen(R.dimen.glass_focus_width));
            canvas.drawRoundRect(chipBox, radius, radius, focusPaint);
        }
    }

    private float chipWidthOf(int width, int height) {
        float text = chipTextPaint.measureText(
                getResources().getString(R.string.alert_band_action));
        // 触摸热区下限走 float_ball_touch_size（48dp，§5「控件最小尺寸」那一档）。
        float minimum = dimen(R.dimen.float_ball_touch_size) + text;
        return Math.max(minimum, width * ACTION_WIDTH_RATIO);
    }

    /** 人话可用宽的右边界（动作片在时让开它）。 */
    private float detailRightOf(int width, int height) {
        float gap = dimen(R.dimen.sg_dialog_gap);
        if (!state.isAlarm()) {
            return width - gap;
        }
        return width - gap - (actionAvailable() ? chipWidthOf(width, height) + gap : 0f);
    }

    /** 文字基线：按字体度量在 {@code centerY} 上垂直居中。 */
    private static float baselineOf(Paint paint, float centerY) {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        return centerY - (metrics.ascent + metrics.descent) / 2f;
    }

    private float dimen(int resId) {
        return getResources().getDimension(resId);
    }

    // ---------------- 触摸与按键 ----------------

    /**
     * 点带的任意处 = ENTER（§4A.8.3 第一行）。
     *
     * <p><b>不设长按</b>：§4A.8.3 最后一行——没有可配置项，画出来按了没反应是本工程
     * 反复禁止的坑。
     */
    @Override
    public boolean performClick() {
        super.performClick();
        if (onActivate != null) {
            onActivate.run();
        }
        return true;
    }

    /**
     * 确认键 = 打开详情（与触摸同一条出口；带内没有第二个可点元素）。
     *
     * <p><b>本方法在框架层实际不可达，保留它是一处防御</b>：§4A.8 要求带<b>不进主焦点链</b>，
     * 带视图全程 {@code focusable=false}，系统不会把按键派发到它身上——BACK / 方向键 / ENTER
     * 都由 {@link AlertBandHost} 在宿主层按 §4A.8.2 那张表判。这里仍写成显式出口：万一日后
     * 带改为可获焦，确认键会自然落到「打开详情」这条既有语义，而不会静默漏掉。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (openDetail != null) {
                openDetail.run();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------- 上色 ----------------

    /**
     * 按档取色，<b>全部经既有取色入口</b>（{@link GlassArea} / {@link SoftGlassCardLook}）。
     *
     * <p>写一个 {@code 0xAARRGGBB} 或一个 {@code R.color.*} 直取，就等于在两条取值链之外
     * 开了第三条——本类不这么干。
     */
    private void applyPalette() {
        Resources res = getResources();
        boolean night = SoftGlassScheme.night(mode);
        fillPaint.setColor(GlassArea.fillColor(res, GlassArea.MAIN, mode,
                GlassArea.fillAlpha(GlassArea.MAIN, mode)));
        edgePaint.setColor(GlassArea.edgeColor(res, GlassArea.MAIN, mode));
        dividerPaint.setColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_DIVIDER, mode));

        int dark = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 0);
        int light = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 1);
        valuePaint.setColor(BackdropLuminance.inkOnGlass(this, night, dark, light, GlassArea.MAIN));
        int mutedDark = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, 0);
        int mutedLight = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, 1);
        detailPaint.setColor(BackdropLuminance.mutedInkOnGlass(this, night, mutedDark, mutedLight,
                dark, light, GlassArea.MAIN));

        chipFillPaint.setColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_ACCENT_SOFT, mode));
        chipTextPaint.setColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_ACCENT, mode));
        focusPaint.setColor(SoftGlassCardLook.focusColor(res, mode));
        // 状态点：warn / danger 两支功能色（两档同值，§1.4）。
        dotPaint.setColor(SoftGlassCardLook.statusColor(res, state.level() == AlertState.DANGER
                ? SoftGlassScheme.ROLE_STATUS_DANGER : SoftGlassScheme.ROLE_STATUS_WARN));
    }
}
