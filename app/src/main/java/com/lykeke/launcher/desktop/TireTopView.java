package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * 胎压车模俯视图（纯 Canvas 绘制）。
 *
 * <p>车身轮廓居中，四个轮位框贴在视图四角、整体落在车身外侧，压力文字与轮位名
 * 都写在轮位框内，绝不压到车身上。几何全部由 {@link TireLayout} 算，
 * 阈值与单位换算来自 {@link CardStateMapper}，本类只负责画。
 *
 * （上窄下宽的走向由 {@link TireBodyShape} 给归一化点），里面叠一块座舱块，
 * 四个轮位框各有两条轮轴线连到车身上。原先那个「有填充 + 有描边」的空圆角矩形
 * 实拍就是一个空蓝盒子，像加载失败，已彻底替换。
 *
 * <p><b>无读数时框内写灰 {@code --}</b>：卡片底部 {@code tv_tire_hint} 已经说了「传感器离线」，
 * 框内不再重复表态，只给一个灰位占位，让四个轮位始终同宽同高、看得出「位置在这儿、只是没数据」。
 */
public class TireTopView extends View {

    /** 轮位索引常量 */
    private static final int WHEEL_LF = 0;
    private static final int WHEEL_RF = 1;
    private static final int WHEEL_LR = 2;
    private static final int WHEEL_RR = 3;

    /** 轮位名文字色（日间档）：浅玻璃上的弱化深灰。 */
    private static final int WHEEL_NAME_RES_DAY = R.color.tire_wheel_name_day;

    /**
     * 轮位名文字色（夜间档）：深玻璃上的弱化浅灰。
     *
     * <p><b>为什么两档必须分开</b>：玻璃降到 55% 不透明后，卡片内亮度跟着背后壁纸走。
     * 夜间档卡内实测亮度约 117，而旧的共用色 #9AA0B4 亮度也是 117——文字和卡底同亮度，
     * 直接看不见。日间档反过来：浅玻璃亮，深灰才看得清。
     */
    private static final int WHEEL_NAME_RES_NIGHT = R.color.tire_wheel_name_night;

    /** 轮位框内边距（dp）：文字不贴边框。 */
    private static final float WHEEL_PADDING_DP = 6f;

    /**
     *
     * <p>车辆模式改成可调大小后，胎压卡最窄会只占一条带的 1/4。那时四个轮位框已占掉
     * 两侧全部宽度，中间剩下的缝只有十几个像素——硬画出来就是一条竖线，
     * 比不画更难看。窄到这个程度就只留四个轮位读数（信息一项不少），车身省掉。
     */
    private static final float BODY_MIN_WIDTH_RATIO = 0.25f;

    /** 当前是否夜间档；默认日间（与 {@code DayNightHelper} 的冷启动默认一致）。 */
    private boolean night;

    private boolean flyLook;

    /** 轮位名文字色，随日夜档变；init 里按日间档解出真值。 */
    private int wheelNameColor;

    private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cabinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wheelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint namePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final TireLayout.Box bodyBox = new TireLayout.Box();
    private final TireLayout.Box wheelBox = new TireLayout.Box();
    private final RectF bodyRect = new RectF();
    private final RectF cabinRect = new RectF();
    private final RectF wheelRect = new RectF();
    private final Path bodyPath = new Path();
    /** 车身轮廓归一化顶点（0~1），onDraw 里乘上 bodyRect 得到像素点，不每帧 new。 */
    private final float[] outlinePoints = new float[TireBodyShape.OUTLINE_POINTS * 2];
    /** 座舱块归一化范围（left, top, right, bottom）。 */
    private final float[] cabinBox = new float[4];

    /** 车身三层的颜色在构造时取一次：onDraw 每帧查资源在老车机上是浪费。 */
    private int colorBodyFill;
    private int colorBodyStroke;
    private int colorCabin;

    private float[] pressuresBar = new float[CardStateMapper.TIRE_WHEEL_COUNT];
    private int[] statuses = new int[CardStateMapper.TIRE_WHEEL_COUNT];
    private int unit = CardStateMapper.UNIT_BAR;

    public TireTopView(Context context) {
        super(context);
        init();
    }

    public TireTopView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        for (int i = 0; i < statuses.length; i++) {
            statuses[i] = CardStateMapper.TIRE_OFFLINE;
        }
        colorBodyFill = getResources().getColor(R.color.tire_body_fill);
        colorBodyStroke = getResources().getColor(R.color.tire_body_stroke);
        colorCabin = getResources().getColor(R.color.tire_body_cabin);
        bodyFillPaint.setStyle(Paint.Style.FILL);
        bodyStrokePaint.setStyle(Paint.Style.STROKE);
        bodyStrokePaint.setStrokeWidth(getResources().getDimension(R.dimen.tire_body_stroke_width));
        cabinPaint.setStyle(Paint.Style.FILL);
        cabinPaint.setColor(colorCabin);
        axlePaint.setStyle(Paint.Style.STROKE);
        axlePaint.setStrokeWidth(getResources().getDimension(R.dimen.tire_axle_width));
        axlePaint.setColor(colorBodyStroke);
        wheelPaint.setStyle(Paint.Style.STROKE);
        wheelPaint.setStrokeWidth(getResources().getDimension(R.dimen.tire_wheel_stroke_width));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sp(R.dimen.text_number_main));
        namePaint.setTextAlign(Paint.Align.CENTER);
        namePaint.setTextSize(sp(R.dimen.text_card_body));
        wheelNameColor = getResources().getColor(WHEEL_NAME_RES_DAY);
        namePaint.setColor(wheelNameColor);
        TireBodyShape.outline(outlinePoints);
        TireBodyShape.cabin(cabinBox);
    }

    /**
     * 刷新四轮读数。数组为 null 或长度不足时按离线处理。
     *
     * @param pressuresBar 四轮压力（bar），顺序 左前 / 右前 / 左后 / 右后
     * @param levels       四轮分级快照（来自 {@code tire/TireModel}）；null 时按默认阈值现场分级
     * @param unit         展示单位，见 {@link CardStateMapper#UNIT_BAR} 等
     */
    /**
     * 切换日夜档：只换轮位名与离线读数的文字色，不重建视图、不动几何。
     *
     * <p>卡片底色由 {@code PagePanelStyle.applyGlassBackground} 按档贴玻璃，
     * 本视图只负责自己画的那几个字——两者取档来源一致（{@code DayNightHelper}）。
     *
     * @param dayNightMode {@code 0} 日间 / {@code 1} 夜间，其余按日间
     */
    public void setDayNightMode(int dayNightMode) {
        boolean night = dayNightMode == 1;
        if (night == this.night) {
            return;              // 同一档重复调用：不白刷一帧
        }
        this.night = night;
        if (flyLook) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        wheelNameColor = getResources().getColor(
                night ? WHEEL_NAME_RES_NIGHT : WHEEL_NAME_RES_DAY);
        if (namePaint != null) {
            namePaint.setColor(wheelNameColor);
        }
        invalidate();
    }

    /**
     *
     * <p><b>为什么单独一个入口而不是复用 {@link #setDayNightMode(int)}</b>：
     * 「切外观」与「切日夜」是两件事，分成两个入口，每个只管自己那一件事。
     *
     * 夜间取夜间那一支的弱文字。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        this.flyLook = true;
        this.night = SoftGlassScheme.night(mode);
        wheelNameColor = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        if (namePaint != null) {
            namePaint.setColor(wheelNameColor);
        }
        invalidate();
    }

    public void setTireData(float[] pressuresBar, int[] levels, int unit) {
        this.unit = CardStateMapper.isValidUnit(unit) ? unit : CardStateMapper.UNIT_BAR;
        this.statuses = levels != null && levels.length == CardStateMapper.TIRE_WHEEL_COUNT
                ? levels.clone() : CardStateMapper.classifyTires(pressuresBar);
        this.pressuresBar = new float[CardStateMapper.TIRE_WHEEL_COUNT];
        for (int i = 0; i < this.pressuresBar.length; i++) {
            float value = (pressuresBar == null || i >= pressuresBar.length) ? 0f : pressuresBar[i];
            this.pressuresBar[i] = value;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        // 在线 / 离线都画同一套车身与轮位框：离线时框线走灰档、框内不写读数，
        // 「传感器离线」这句话只由卡片底部那一行说一次。
        float[] size = TireLayout.wheelSize(width, height, minWheelWidth(), minWheelHeight());
        drawBody(canvas, width, height, size[0], size[1]);
        drawAxle(canvas, size[0], size[1], WHEEL_LF);
        drawAxle(canvas, size[0], size[1], WHEEL_RF);
        drawAxle(canvas, size[0], size[1], WHEEL_LR);
        drawAxle(canvas, size[0], size[1], WHEEL_RR);
        drawWheel(canvas, width, height, size[0], size[1], WHEEL_LF);
        drawWheel(canvas, width, height, size[0], size[1], WHEEL_RF);
        drawWheel(canvas, width, height, size[0], size[1], WHEEL_LR);
        drawWheel(canvas, width, height, size[0], size[1], WHEEL_RR);
    }

    /** 轮位框最小宽：最长的「轮位名 + 压力」一行放得下，再加两侧内边距。 */
    private float minWheelWidth() {
        float longestName = 0f;
        for (int i = 0; i < CardStateMapper.TIRE_WHEEL_COUNT; i++) {
            longestName = Math.max(longestName, namePaint.measureText(CardStateMapper.wheelName(textSource(), i)));
        }
        float samplePressure = textPaint.measureText(CardStateMapper.formatPressure(2.5f, unit));
        float content = longestName + dp(WHEEL_PADDING_DP) * 2f + samplePressure;
        return content + dp(WHEEL_PADDING_DP) * 2f;
    }

    /** 轮位框最小高：一行文字的高度加两侧内边距。 */
    private float minWheelHeight() {
        float lineHeight = Math.max(-textPaint.ascent() + textPaint.descent(),
                -namePaint.ascent() + namePaint.descent());
        return lineHeight + dp(WHEEL_PADDING_DP) * 2f;
    }

    /**
     * 画车身：简化俯视轮廓（车头在上、车尾在下，与四轮的前后关系一致）+ 座舱块。
     *
     * <p>轮廓顶点来自 {@link TireBodyShape}（归一化 0~1），这里乘上 {@link TireLayout#body}
     * 算出的车身矩形。先铺填充、再描边，最后压一块半透明座舱——
     * 三层叠出来是一个「有内容的车」，不是一个空描边盒子。
     */
    private void drawBody(Canvas canvas, int width, int height, float boxW, float boxH) {
        TireLayout.body(width, height, boxW, boxH, bodyBox);
        if (bodyBox.width() <= 0f || bodyBox.height() <= 0f) {
            return;                      // 视图太小：宁可不画车身，也不让它压住轮子
        }
        if (bodyBox.width() < width * BODY_MIN_WIDTH_RATIO) {
            return;                      // 窄到只剩一条缝：车身省掉，四个轮位读数照画
        }
        bodyRect.set(bodyBox.left, bodyBox.top, bodyBox.right, bodyBox.bottom);
        buildBodyPath();
        bodyFillPaint.setColor(colorBodyFill);
        canvas.drawPath(bodyPath, bodyFillPaint);
        bodyStrokePaint.setColor(colorBodyStroke);
        canvas.drawPath(bodyPath, bodyStrokePaint);
        drawCabin(canvas);
    }

    /** 归一化轮廓点 → 真实像素路径；点数组常驻，每帧只重算坐标不重建数组。 */
    private void buildBodyPath() {
        bodyPath.reset();
        for (int i = 0; i < outlinePoints.length; i += 2) {
            float x = bodyRect.left + outlinePoints[i] * bodyRect.width();
            float y = bodyRect.top + outlinePoints[i + 1] * bodyRect.height();
            if (i == 0) {
                bodyPath.moveTo(x, y);
            } else {
                bodyPath.lineTo(x, y);
            }
        }
        bodyPath.close();
    }

    /** 座舱块：车身里那块圆角矩形，低透明度，与车身轮廓分工，不再是一圈空描边。 */
    private void drawCabin(Canvas canvas) {
        cabinRect.set(bodyRect.left + cabinBox[0] * bodyRect.width(),
                bodyRect.top + cabinBox[1] * bodyRect.height(),
                bodyRect.left + cabinBox[2] * bodyRect.width(),
                bodyRect.top + cabinBox[3] * bodyRect.height());
        float radius = getResources().getDimension(R.dimen.tire_wheel_radius);
        canvas.drawRoundRect(cabinRect, radius, radius, cabinPaint);
    }

    /**
     * 轮轴线：从每个轮位框的内侧边中点水平拉到车身侧边，把「轮子属于这台车」这件事画出来。
     *
     * <p>四个轮位贴在视图四角（左右两列），车身在中间一条竖带里，
     * 所以连线一律是横线：左列拉到车身左沿，右列拉到车身右沿。
     * 线只落在轮位框与车身之间那段缝里（{@link TireLayout#BODY_GAP}），不压框里的文字；
     * 车身还没算出来（视图太小）时整段跳过。
     */
    private void drawAxle(Canvas canvas, float boxW, float boxH, int wheel) {
        if (bodyBox.width() <= 0f || bodyBox.height() <= 0f) {
            return;
        }
        TireLayout.wheel(getWidth(), getHeight(), boxW, boxH, wheel, wheelBox);
        boolean right = wheel == WHEEL_RF || wheel == WHEEL_RR;
        float fromX = right ? wheelBox.left : wheelBox.right;
        float toX = right ? bodyBox.right : bodyBox.left;
        float y = wheelBox.centerY();
        canvas.drawLine(fromX, y, toX, y, axlePaint);
    }

    /**
     * 轮位框贴视图四角（车身外侧），框内写「轮位名 压力」。
     *
     * <p>离线轮位不消失、也不拒绝写字：{@link CardStateMapper#formatPressure} 对无读数返回
     * {@code "--"}，这里用同一个占位号把框撑成和在线时一样的大小，只把字色降到弱化灰。
     * 「离线」这句话的正式表述由卡片底部提示行统一负责。
     */
    private void drawWheel(Canvas canvas, int width, int height, float boxW, float boxH, int wheel) {
        TireLayout.wheel(width, height, boxW, boxH, wheel, wheelBox);
        int status = statuses[wheel];
        int color = getResources().getColor(CardStateMapper.tireStatusColorRes(status));

        wheelRect.set(wheelBox.left, wheelBox.top, wheelBox.right, wheelBox.bottom);
        wheelPaint.setColor(color);
        float radius = getResources().getDimension(R.dimen.tire_wheel_radius);
        canvas.drawRoundRect(wheelRect, radius, radius, wheelPaint);

        boolean offline = status == CardStateMapper.TIRE_OFFLINE;
        textPaint.setColor(offline ? wheelNameColor : color);
        String line = CardStateMapper.wheelName(textSource(), wheel) + " "
                + CardStateMapper.formatPressure(pressuresBar[wheel], unit);
        float baseline = wheelBox.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f;
        canvas.drawText(line, wheelBox.centerX(), baseline, textPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    /** 字号一律取 dimens 里的字号档，本类不再自己写 sp 数值。 */
    private float sp(int dimenRes) {
        return getResources().getDimension(dimenRes);
    }

    /** 卡片文案来源：包一层本视图的资源表，映射类因此不依赖 Android 框架。 */
    private CardTextSource textSource() {
        return CardTextSource.of(getResources());
    }

}
