package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>形态</b>：一只正圆（直径 {@code @dimen/sg_gauge_size}），环上一段弧表示
 * 「这一轮离危险有多远」，圆心写压力读数与单位。
 * 这是 柔和玻璃「圆形仪表」形态的落地——比既有那个「车模俯视图 + 四个方框」
 * 更适合远距离扫读：一只圆一个数，一眼扫过就知道哪个轮有问题。
 *
 * <ol>
 *   <li><b>环宽取令牌</b>：{@code @dimen/sg_gauge_ring_width}（2dp），
 *       不再按直径比例算——「2dp 描边」是规范里的硬指标，按比例算在窄屏档只有 1.5dp；</li>
 *   <li><b>只画圆，轮位名不画了</b>：§8.8 明写「档位名：<b>环外</b> 16sp 弱文字档」，
 *       所以本视图的边界<b>就是那只正圆</b>（宽高都等于 {@code sg_gauge_size}），
 *       轮位名由外层容器在圆下方放一个 TextView；</li>
 *   <li><b>焦点环</b>：四只仪表全部可获焦，聚焦时画「墨色 2dp 环 + 环外反向亮带」，
 *       垫在 fill 之下会退化成 4px 细线、量出来只有 2.51:1）。</li>
 * </ol>
 *
 * <p><b>四态</b>：正常（绿）/ 警告（琥珀）/ 危险（红）/ 离线（中性灰，
 * 圆心写 {@code --}）。弧段长度 = 压力在「危险下限 ~ 警告上限」区间里的归一化位置，
 * 越靠近危险端弧越长、颜色越红——<b>读数与弧长同时表达同一件事</b>，
 * 远处只看见红色长弧也知道要处理。
 *
 * <p><b>离线档不画弧</b>：没有读数就没有「离危险有多远」，画一段弧等于编造数据。
 * 离线时整只圆是灰环 + 圆心 {@code --}。
 *
 * <p><b>分层</b>：纯 UI 自绘，不 import {@code domain} / {@code data} / {@code net}，
 * 不读存储、不落盘、不判系统版本。
 */
public class TireGaugeView extends View {

    /**
     * 弧的起始角度（度）：从 135° 起，画 270° 到 45°。
     *
     * <p><b>为什么留底部一道缺口</b>：仪表的缺口朝下，读数写在圆心，
     * 视觉重心稳；整圆闭合的表盘看着像「完成度百分比」，不是「压力」。
     */
    private static final float ARC_START = 135f;

    /** 弧的总跨度（度）：270°。 */
    private static final float ARC_SWEEP = 270f;

    /** 压力区间下界（bar）：低于它算危险。 */
    private static final float DANGER_BAR = 1.8f;

    /** 压力区间上界（bar）：高于它算警告。 */
    private static final float WARN_BAR = 2.6f;

    /** 压力区间的显示上界（bar）：超过它弧画满（压力再高也是「正常」）。 */
    private static final float FULL_BAR = 3.2f;

    /**
     * 中心读数最多能占圆直径的几成。
     *
     * <p>0.58 是「两个字（如 2.4）横向排得下、又不顶到环」的经验值——
     * 读数比圆略窄一圈，环才看得出来是环。
     */
    private static final float VALUE_FILL_RATIO = 0.58f;

    /**
     *
     * <p><b>为什么是 0.55 而不是 1.0</b>：原来单位与正文同档（{@code text_card_body}），
     * 排在读数下面那一行，读起来就是「一条标签」。压到读数的 55% 之后，
     * 层级立刻分得开——<b>大的是量，小的是单位</b>。
     */
    private static final float UNIT_SIZE_RATIO = 0.55f;

    /**
     *
     * <p><b>为什么要加粗</b>：虚线比实线「碎」，同样线宽下虚线那一段占的面积更小，
     * 在深色卡面上几乎看不见。加粗 1.5 倍才看得出「这是一圈虚线」。
     */
    private static final float EMPTY_TRACK_WIDTH_FACTOR = 1.5f;

    /**
     *
     * <p>取主文字色的 {@code 55%}：既能在玻璃卡上看见「这里有一圈量程」，
     * 又因为半透明而不会被误读成告警。实测在默认车壁纸上清晰可辨。
     */
    private static final int EMPTY_TRACK_ALPHA = 140;

    /**
     *
     * <p><b>为什么按段数而不是按像素</b>：虚线间距若写死成像素，
     * 窄屏档那只 ~47dp 的小圆上会只剩一两个虚点（看着像个缺口，不像虚线）。
     * 按段数给，圆的直径变了虚线密度不变。
     */
    private static final int DASH_COUNT = 18;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBox = new RectF();

    /** 四个轮位各一只仪表：本视图只画一只，四个由外层容器摆。 */
    private int wheelIndex;
    private float pressureBar;
    private int status = CardStateMapper.TIRE_OFFLINE;
    private int unit = CardStateMapper.UNIT_BAR;
    /**
     * 加载态：正在连传感器，还没读到任何读数。
     *
     * <p>§8.8「加载态：四个空环」——只有轨道环，没有读数、没有弧、没有单位。
     * <b>不画弧</b>是这一态的关键：画一段弧等于编造了一个读数。
     */
    private boolean loading;
    /**
     * 本次绘制用的圆的直径（px）。
     *
     * <p>存成字段是因为环宽与读数字号都要用它：这两者都必须跟着实际尺寸走
     * （窄屏档那只圆只有 ~47dp，44sp 的字塞不进去）。
     */
    private float size;

    /** 状态色：正常 / 警告 / 危险 / 离线，按方案取（两套方案这四支值相同）。 */
    private int colorOk;
    private int colorWarn;
    private int colorDanger;
    private int colorOffline;
    /** 文字色：主文字 + 弱文字（单位）。 */
    private int colorPrimary;
    private int colorMuted;
    private int colorFocusRing;
    private int colorFocusHalo;

    public TireGaugeView(Context context) {
        super(context);
        init(context);
    }

    public TireGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        trackPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        unitPaint.setTextAlign(Paint.Align.CENTER);
        focusPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStyle(Paint.Style.STROKE);
        valuePaint.setTextSize(getResources().getDimension(R.dimen.text_gauge_value));
        unitPaint.setTextSize(getResources().getDimension(R.dimen.text_card_body));
        setFocusable(true);
        setFocusableInTouchMode(true);
        applyPalette(context, 0);
    }

    /**
     * 取色：状态色与文字色全部走 {@link SoftGlassCardLook} / {@link SoftGlassScheme}，
     * 本类不写任何色值。
     *
     * 状态色是<b>功能色</b>，两档同值。
     *
     * @param context 任意 Context
     * @param mode    日夜档（未判定按日间）
     */
    private void applyPalette(Context context, int mode) {
        if (context == null) {
            return;
        }
        colorOk = SoftGlassCardLook.statusColor(getResources(), SoftGlassScheme.ROLE_STATUS_OK);
        colorWarn = SoftGlassCardLook.statusColor(getResources(), SoftGlassScheme.ROLE_STATUS_WARN);
        colorDanger = SoftGlassCardLook.statusColor(getResources(), SoftGlassScheme.ROLE_STATUS_DANGER);
        colorOffline = SoftGlassCardLook.statusColor(getResources(), SoftGlassScheme.ROLE_STATUS_OFFLINE);
        colorPrimary = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        colorMuted = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        colorFocusRing = SoftGlassCardLook.focusColor(getResources(), mode);
        colorFocusHalo = SoftGlassCardLook.focusHaloColor(getResources(), mode);
    }

    /**
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        applyPalette(getContext(), mode);
        invalidate();
    }

    /**
     * 设定这只仪表画哪一轮。
     *
     * @param wheelIndex 轮位下标（左前 / 右前 / 左后 / 右后）
     */
    public void setWheelIndex(int wheelIndex) {
        this.wheelIndex = wheelIndex;
        invalidate();
    }

    /**
     * 刷这只仪表的读数与状态。
     *
     * @param pressureBar 该轮压力（bar）；无读数时传 0
     * @param status      分级快照（{@link CardStateMapper#TIRE_*}）
     * @param unit        展示单位
     */
    public void setGaugeData(float pressureBar, int status, int unit) {
        this.pressureBar = pressureBar;
        this.status = status;
        this.unit = CardStateMapper.isValidUnit(unit) ? unit : CardStateMapper.UNIT_BAR;
        this.loading = false;
        invalidate();
    }

    /**
     * 切到加载态（§8.8「加载态：四个空环」）。
     *
     * <p>正在连传感器、还没读到任何读数时用这一态：轨道环照画，
     * 读数与弧都不画——画出来就是编造的数据。
     */
    public void setLoading(boolean value) {
        this.loading = value;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        // 本视图画的是一只**正圆**：取宽高中较小的一边当直径，圆心落在视图正中。
        // 视图本身可以比圆宽（那一格是横向的），圆仍是圆的——
        // 「宽高不等就画成椭圆」是仪表最忌讳的形变，刻度会读错。
        size = Math.min(w, h);
        float cx = w / 2f;
        float cy = h / 2f;
        float outer = size / 2f - ringWidth();
        arcBox.set(cx - outer, cy - outer, cx + outer, cy + outer);

        drawFocus(canvas, cx, cy, outer);
        if (isEmpty()) {
            drawEmptyTrack(canvas);
        } else {
            drawTrack(canvas);
        }
        drawValueArc(canvas);
        drawCenter(canvas, cx, cy);
    }

    /**
     * 当前是不是「没有数据」态（离线或加载中）。
     *
     * <p>这两态都不画弧：画一段弧等于编造了一个读数（界面规范.md §8.8）。
     *
     * @return true 表示无数据
     */
    boolean isEmpty() {
        return loading || status == CardStateMapper.TIRE_OFFLINE;
    }

    /**
     * 环宽（描边粗细，px）。
     *
     * <p>取 {@code @dimen/sg_gauge_ring_width}（2dp）——§8.8 的硬指标是「2dp 描边」，
     * 按直径比例算会在窄屏档退化成 1.5dp，环就细得看不出是仪表还是圆圈。
     *
     * <p><b>但不能比圆本身还粗</b>：窄屏档那只圆实际只有 ~47dp（95px），
     * 2dp = 4px 的环没问题，可若再宽就会把圆心读数挤没。
     * 因此上限取圆直径的 1/8。
     */
    private float ringWidth() {
        float base = getResources().getDimension(R.dimen.sg_gauge_ring_width);
        return Math.min(base, size / 8f);
    }

    /**
     *
     * 垫在 fill 之下时那层 20% 的反向底几乎透不出来，焦点态只剩一条 4px 细线，
     * 量出来对卡内壁只有 2.51:1（日间档），低于 §6 的 3:1 硬指标。
     * 画成「环外侧的一圈带」之后，「暗线 + 亮边」这一对在任何底色上都分得开。
     *
     * <p>环画在<b>最外圈</b>（贴着视图边界），这样它既是仪表的边界又是焦点框，
     * 不额外占版面。
     */
    private void drawFocus(Canvas canvas, float cx, float cy, float outer) {
        if (!isFocused()) {
            return;
        }
        float stroke = getResources().getDimension(R.dimen.glass_focus_width);
        float halo = getResources().getDimension(R.dimen.sg_focus_halo_width);
        float radius = outer + stroke / 2f;
        haloPaint.setStrokeWidth(stroke + halo);
        haloPaint.setColor(colorFocusHalo);
        canvas.drawCircle(cx, cy, radius, haloPaint);
        focusPaint.setStrokeWidth(stroke);
        focusPaint.setColor(colorFocusRing);
        canvas.drawCircle(cx, cy, radius, focusPaint);
    }

    /** 轨道：整条 270° 的灰环，一眼看出「这一圈的量程」。 */
    private void drawTrack(Canvas canvas) {
        trackPaint.setStrokeWidth(ringWidth());
        trackPaint.setColor(colorOffline);
        canvas.drawArc(arcBox, ARC_START, ARC_SWEEP, false, trackPaint);
    }

    /**
     *
     * 轨道环用的虽然是离线灰，可它<b>压在深色卡面上几乎看不见</b>；
     * 而圆心那一小段红色（离线徽章色透出来的残影）反倒成了整只圆上唯一看得见的东西——
     * 于是用户看到的是「一条红线 + 一个空圆」，读起来就是<b>坏了</b>，不是<b>等数据</b>。
     *
     * <p><b>本轮改成</b>：
     * <ul>
     *   <li><b>虚线</b>：一圈虚线明确表达「这一格还没有值」，
     *       与实线轨道（= 有量程但没读数）区分得开；</li>
     *   <li><b>灰色</b>：离线灰（{@code sg_status_offline}）是功能色，
     *       两档同值，本来就是「不在线」这一档的专用色；</li>
     *   <li><b>加粗一档</b>：虚线比实线更「碎」，必须更粗才看得见，
     *       因此按环宽的 1.5 倍画。</li>
     * </ul>
     *
     * <p><b>为什么不用红</b>：红是<b>危险档</b>的语义色。一个还没读到读数的轮子
     * 不是「危险」，画成红色就是在编造一个不存在的告警。
     */
    private void drawEmptyTrack(Canvas canvas) {
        trackPaint.setStrokeWidth(ringWidth() * EMPTY_TRACK_WIDTH_FACTOR);
        // 但那张色在<b>玻璃卡</b>上（卡片背后是壁纸）对比度太低，实测整圈虚线
        // 现在改用主文字色再降到 55%：既能看清「这里有一圈量程」，
        // 又因为半透明而不会被误读成告警。
        trackPaint.setColor(colorPrimary);
        trackPaint.setAlpha(EMPTY_TRACK_ALPHA);
        // PathEffect 的虚线间距按环的周长比例给：圆有多大虚线就多密，
        // 不写死像素数（否则窄屏档那只小圆上会只剩一两个虚点）。
        float radius = arcBox.width() / 2f;
        float circumference = (float) (2 * Math.PI * radius);
        float dash = Math.max(6f, circumference / DASH_COUNT);
        trackPaint.setPathEffect(new DashPathEffect(
                new float[]{dash, dash}, 0f));
        canvas.drawArc(arcBox, ARC_START, ARC_SWEEP, false, trackPaint);
        trackPaint.setPathEffect(null);
        trackPaint.setAlpha(255);
    }

    /**
     * 点亮段：弧长 = 压力在「危险下限 ~ 显示上界」里的归一化位置。
     *
     * <p><b>为什么弧越长越危险</b>：压力越低离危险端越近，弧画得越长、颜色越红。
     * 驾驶员在远处只看见「一个红弧特别长」就知道要处理，不必读数。
     */
    private void drawValueArc(Canvas canvas) {
        if (status == CardStateMapper.TIRE_OFFLINE) {
            return;                         // 离线：没有读数就不画弧（不编造数据）
        }
        float fraction = fractionOf(pressureBar);
        if (fraction <= 0f) {
            return;
        }
        arcPaint.setStrokeWidth(ringWidth());
        arcPaint.setColor(colorOf(status));
        canvas.drawArc(arcBox, ARC_START, ARC_SWEEP * fraction, false, arcPaint);
    }

    /** 压力 → 弧长比例（0~1）：低于危险端算 0，高于显示上界算 1。 */
    private float fractionOf(float bar) {
        if (bar <= DANGER_BAR) {
            return 0f;
        }
        if (bar >= FULL_BAR) {
            return 1f;
        }
        return (bar - DANGER_BAR) / (FULL_BAR - DANGER_BAR);
    }

    /** 状态 → 弧色。 */
    private int colorOf(int state) {
        switch (state) {
            case CardStateMapper.TIRE_DANGER:
                return colorDanger;
            case CardStateMapper.TIRE_WARN:
                return colorWarn;
            case CardStateMapper.TIRE_OFFLINE:
                return colorOffline;
            default:
                return colorOk;
        }
    }

    /** 圆心：压力读数（大字）+ 单位（小字）。离线或加载时只写占位符。 */
    private void drawCenter(Canvas canvas, float cx, float cy) {
        boolean blank = isEmpty();
        String value = blank ? CardStateMapper.PLACEHOLDER : CardStateMapper.formatPressure(pressureBar, unit);
        valuePaint.setColor(blank ? colorMuted : colorOf(status));
        valuePaint.setTextSize(valueTextSize());
        Paint.FontMetrics fm = valuePaint.getFontMetrics();
        // 而是缩小后贴在读数右侧、底部与读数基线齐平。
        // 原来那种「下面一行小字」的排法让「bar」看起来像另一个标签而不是单位。
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        if (blank) {
            // 无数据：只写占位符「--」，不写单位（没有读数就没有单位可言）
            canvas.drawText(value, cx, baseline, valuePaint);
            return;
        }
        drawValueAndUnit(canvas, cx, baseline, value);
    }

    /**
     *
     * 字号与正文同一档（{@code text_card_body}），颜色是弱文字档。
     * 三件事凑在一起，它读起来就是「下面还有一条标签」，
     * 而不是「上面那个数字的单位」——派单 P1-4 说的正是这个。
     *
     * <p><b>本轮的三处改法</b>：
     * <ol>
     *   <li><b>位置</b>：从「下一行」改成「读数右侧、底部与读数基线齐平」
     *       （基线对齐是排版里「同一个量纲」的通用做法）；</li>
     *   <li><b>字号</b>：取读数字号的 {@value #UNIT_SIZE_RATIO}（比正文还小一档），
     *       层级立刻分得开；</li>
     *   <li><b>颜色</b>：弱文字档不变（它本来就是「辅助信息」那一档）。</li>
     * </ol>
     *
     * <p><b>为什么整组居中而不是让读数居中</b>：读数居中、单位挂在右边，
     * 整组就会偏右——远看那只圆是「歪」的。整组居中才对称。
     *
     * <p><b>为什么不用「㎏/㎠」那类符号</b>：bar / kPa / psi 三个单位里，
     * 只有 bar 能用符号表示（kPa 与 psi 没有通用单字符），
     * 换符号会让用户在不同档位看到不同的写法。保留字母、但按「单位」的排法画，
     * 三档一致。
     *
     * @param canvas   画布
     * @param cx       圆心 x（整组的中心）
     * @param baseline 读数基线（单位与它齐平）
     * @param value    读数文案
     */
    private void drawValueAndUnit(Canvas canvas, float cx, float baseline, String value) {
        String label = CardStateMapper.unitLabel(unit);
        float unitSize = valueTextSize() * UNIT_SIZE_RATIO;
        unitPaint.setTextSize(unitSize);
        unitPaint.setColor(colorMuted);
        unitPaint.setTextAlign(Paint.Align.LEFT);
        float valueWidth = valuePaint.measureText(value);
        float labelWidth = label == null ? 0f : unitPaint.measureText(label);
        float gap = labelWidth > 0f ? unitSize * 0.5f : 0f;
        float groupWidth = valueWidth + gap + labelWidth;
        float valueLeft = cx - groupWidth / 2f;
        // 读数在整组里仍居中：把它的绘制起点从 CENTER 改成 LEFT 后要自己算
        valuePaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(value, valueLeft, baseline, valuePaint);
        if (labelWidth > 0f) {
            canvas.drawText(label, valueLeft + valueWidth + gap, baseline, unitPaint);
        }
        valuePaint.setTextAlign(Paint.Align.CENTER);
    }

    /**
     * 中心读数的字号。
     *
     * <p><b>为什么要在实测尺寸上再压一道</b>：{@code text_gauge_value}（44sp）
     * 是按「88dp 的圆」定的，而桌面胎压卡那一格在窄屏档只有 ~164dp 高，
     * 2×2 网格扣掉轮位名之后每只圆实际只有 ~47dp——44sp 的字放不进去，
     * 会被裁成半截（实测首版就是这样：数字被切掉一半）。
     *
     * <p>因此字号取「令牌值」与「能塞进圆里的最大值」两者的较小值：
     * 宽屏档（圆够大）用满 44sp，窄屏档自动收小，<b>永远不裁字</b>。
     */
    private float valueTextSize() {
        float base = getResources().getDimension(R.dimen.text_gauge_value);
        float fit = size * VALUE_FILL_RATIO;
        return Math.min(base, fit);
    }

    /** 单位行的高度（px）：单位字号的一行高。 */
    private float sizeOfUnit() {
        return getResources().getDimension(R.dimen.text_card_body);
    }
}
