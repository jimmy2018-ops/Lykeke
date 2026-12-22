package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>为什么自己排版而不用 {@code LinearLayout} + weight</b>：
 * 四只仪表必须是<b>正圆</b>，而「一格多宽、圆多大」这条关系用 weight 表达不出来——
 * 实测把仪表改成 {@code 0dp + weight=1} 之后，
 * LinearLayout 在竖直方向上把 {@code 0dp} 的那一份<b>整份给了权重、却没给高度</b>，
 * 仪表被量成 0 高（画面上四只圆直接消失，只剩四个轮位名）。
 * 权重分配的是<b>剩余空间</b>，不是「先量出高度再分配」。
 *
 * 原实现写死 2×2，按 1024×600 上「卡片 292dp 高」算账；但壁纸模式的上排大卡
 * 实测只有 <b>164dp</b> 高（1280×768 上 y=157~486）。2×2 在那个高度里
 * 每行只剩 111px，扣掉轮位名后圆只有 69px，再被提示行挤一挤就掉到 <b>25dp</b>
 * （实测四只圆 {@code [686,232][736,282]}，直径 50px）——读数根本看不清。
 *
 * <p>于是改成：<b>先试 2×2，圆放得下规格就 2×2；放不下就退成 1×4</b>。
 * 一行四只圆在矮卡片里反而更大（每只圆只受格宽与「卡高 − 轮位名」两个上限约束），
 * 而且四个轮位从左到右读，与车上的实际位置一一对应。
 *
 * <p><b>轮位名在环外</b>（§8.8「档位名：环外 16sp 弱文字档」），
 * 也就是每格是「上面一只圆 + 下面一行字」的竖排。
 */
public class TireGaugeGrid extends ViewGroup {

    /** 2×2 排法。 */
    private static final int COLUMNS_TWO_ROWS = 2;

    /**
     *
     * <p><b>实测修正</b>：先取 0.78，量到「左前」对比度只有 <b>2.91:1</b>
     * （区域 {@code [695,362]-[727,384]}，最亮字 120 vs 最暗底 74）——
     * 玻璃卡背后是花壁纸，半透明字压不住。
     * 改为<b>完全不透明</b>（1.0）：层级仍靠字号与位置表达（12sp 小字在圆环下方），
     * 不靠降低透明度。
     */
    private static final float NAME_ALPHA_RATIO = 1.0f;

    /** 1×4 排法（矮卡片用）。 */
    private static final int COLUMNS_ONE_ROW = 4;

    /** 格间距（dp）：与 §8.8 的 {@code sg_dialog_gap} 同值。 */
    private static final int GAP_DP = 8;

    /** 轮位名与圆之间的间距（dp）。 */
    private static final int NAME_GAP_DP = 2;

    /** 四只仪表（顺序：左前 / 右前 / 左后 / 右后）。 */
    private final TireGaugeView[] gauges = new TireGaugeView[4];
    /** 四个轮位名。 */
    private final TextView[] names = new TextView[4];
    /**
     * 高度是「精确」还是「不确定（wrap_content）」。
     *
     * <p>两种高度语义要分别算圆的直径：
     * <ul>
     *   <li><b>精确高度</b>（桌面胎压卡那种「塞满剩余高度」）：格子给多少就多少，
     *       先试 2×2，圆达不到规格就退成 1×4；</li>
     *   <li><b>wrap_content</b>（胎压设置页那种「按内容长」）：高度还没定，
     *       按 §8.8 的 2×2 与规格（{@code sg_gauge_size}）定圆，再由内容反推总高。</li>
     * </ul>
     */
    private int heightMode = MeasureSpec.EXACTLY;
    /** 本档实际用了几行（1 或 2）。 */
    private int rows = 2;
    /** 本档实际用了几列（4 或 2）。 */
    private int columns = COLUMNS_TWO_ROWS;
    /**
     * 量好的圆的直径（px）。
     *
     * <p><b>为什么存字段</b>：{@link #onMeasure} 与 {@link #onLayout} 必须用<b>同一个</b>直径。
     * 两处各算一遍会在「容器高度 ≠ 内容高度」时算出两个不同的圆，
     * 结果是上排的圆压住下排的轮位名（实测：两排圆叠在一起）。
     */
    private int diameter;
    /** 量好的格子宽度（px）。 */
    private int cellWidth;
    /** 量好的轮位名那一行的高度（px）。 */
    private int nameHeight;
    /** 量好的行高（px）。 */
    private int rowHeight;
    /** 轮位名与圆之间的间距（px）。 */
    private int nameGapPx;
    /** 格间距（px）。 */
    private int gapPx;

    public TireGaugeGrid(Context context) {
        super(context);
        build(context);
    }

    public TireGaugeGrid(Context context, AttributeSet attrs) {
        super(context, attrs);
        build(context);
    }

    /** 造四只仪表与四个轮位名。 */
    private void build(Context context) {
        int[] gaugeIds = {
                R.id.tire_gauge_fl, R.id.tire_gauge_fr, R.id.tire_gauge_rl, R.id.tire_gauge_rr,
        };
        int[] nameIds = {
                R.id.tv_tire_wheel_fl, R.id.tv_tire_wheel_fr,
                R.id.tv_tire_wheel_rl, R.id.tv_tire_wheel_rr,
        };
        CardTextSource text = CardTextSource.of(context.getResources());
        for (int i = 0; i < 4; i++) {
            TireGaugeView gauge = new TireGaugeView(context);
            gauge.setId(gaugeIds[i]);
            gauge.setWheelIndex(i);
            addView(gauge);
            gauges[i] = gauge;

            TextView name = new TextView(context);
            name.setId(nameIds[i]);
            name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    context.getResources().getDimension(R.dimen.text_card_body)
                            / context.getResources().getDisplayMetrics().scaledDensity);
            name.setSingleLine(true);
            name.setText(CardStateMapper.wheelName(text, i));
            // 轮位名是弱文字档（§8.8「环外 16sp 弱文字档」）。
            // 这里先给日间那一支；夜间那一支由宿主在切档时改
            // （TireCardView#applyWheelNameColor 走的是同一条链）。
            name.setTextColor(context.getResources().getColor(R.color.text_muted_light));
            addView(name);
            names[i] = name;
        }
    }

    /** 四只仪表（顺序：左前 / 右前 / 左后 / 右后）。 */
    public TireGaugeView gauge(int index) {
        return index >= 0 && index < gauges.length ? gauges[index] : null;
    }

    /** 四个轮位名。 */
    public TextView wheelName(int index) {
        return index >= 0 && index < names.length ? names[index] : null;
    }

    /**
     *
     * <p>轮位名是弱文字档（{@code ROLE_TEXT_MUTED}）：与卡片标题、徽章、单位
     * 走<b>同一套</b> {@link SoftGlassScheme} 令牌，因此桌面卡（柔和玻璃 外观）与
     * 胎压设置页（普通外观）两处看起来是同一套字色。
     *
     * @param mode 日夜档（0 日 / 1 夜）
     */
    public void setDayNightMode(int mode) {
        android.content.res.Resources res = getResources();
        // 原来用 ROLE_TEXT_MUTED（弱文字档），在普通卡片上没问题；
        // 但早期迭代卡片变成玻璃之后，卡片背后是花壁纸，
        // 「左前 / 右前 / 左后 / 右后」几乎读不出。
        // 改用主文字色再降到 78%：层级仍低于数值与标题（视觉上还是辅助信息），
        // 但在玻璃底上足够清楚。
        int nameColor = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int nameAlpha = Math.round(255f * NAME_ALPHA_RATIO);
        int tinted = (nameAlpha << 24) | (nameColor & 0x00FFFFFF);
        for (TextView name : names) {
            name.setTextColor(tinted);
        }
        for (TireGaugeView gauge : gauges) {
            gauge.setSoftGlassLook(mode);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        heightMode = MeasureSpec.getMode(heightMeasureSpec);
        int width = MeasureSpec.getSize(widthMeasureSpec)
                - getPaddingLeft() - getPaddingRight();
        int height = MeasureSpec.getSize(heightMeasureSpec)
                - getPaddingTop() - getPaddingBottom();
        repack(width, height);

        int gaugeSpec = MeasureSpec.makeMeasureSpec(diameter, MeasureSpec.EXACTLY);
        for (TireGaugeView gauge : gauges) {
            gauge.measure(gaugeSpec, gaugeSpec);
        }
        for (TextView name : names) {
            name.measure(MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(nameHeight, MeasureSpec.EXACTLY));
        }
        // 报出去的尺寸要把内边距加回来，否则父层按「内容宽」摆放会短一截。
        setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                MeasureSpec.getSize(heightMeasureSpec));
    }

    /**
     * 容器给了确定高度（桌面胎压卡那种「塞满剩余空间」）：挑一种塞得下规格的排法。
     *
     * <p>先试 2×2：每行 = （总高 − 行间距）÷ 2，圆 = 行高 − 轮位名 − 名字间距，
     * 再与格宽取小。圆能达到规格就 2×2；达不到就退 1×4——一行四只圆只受
     * 「格宽」与「总高 − 轮位名」两个上限约束，矮卡片里反而更大。
     *
     * §8.8「四个仪表 {@code sg_gauge_size} 88dp 正圆」是<b>规格上限</b>，
     * 不是下限。改前这条路径算出的直径**只受格宽与卡高约束、完全不看规格**，
     * 于是车辆模式那一条带走的是 1×4 排法，圆被放到
     * <b>141 px</b>（实测 {@code tire_gauge_fl} = {@code [32,432][173,573]}，
     * 现在两支排法算出的直径都先与规格取小：<b>放得下就按规格，不放得下就缩小</b>，
     * 但**绝不放大**。
     *
     * <p><b>为什么不直接改成 2×2</b>：车辆模式那一张卡是<b>横向</b>的一长条
     * （实测容器 {@code [32,403][620,626]}，宽 588 高 223），2×2 在那个高度里
     * 每行只剩 107px，扣掉轮位名与名字间距后圆只剩 88px 上下——刚好压着规格。
     * 排法是<b>版面决策</b>，本轮只把「圆不许超过规格」这一条收口，排法不动。
     */
    private void choosePackingForFixedHeight(int width, int height) {
        int spec = specDiameter();

        columns = COLUMNS_TWO_ROWS;
        rows = 2;
        cellWidth = (width - gapPx) / COLUMNS_TWO_ROWS;
        rowHeight = (height - gapPx) / 2;
        int twoRowDiameter = Math.min(cellWidth, rowHeight - nameHeight - nameGapPx);
        if (twoRowDiameter >= spec) {
            diameter = twoRowDiameter;
            return;
        }

        // 2×2 放不下规格：退成 1×4。四只圆并排，纵向只剩「一行圆 + 一行名」。
        columns = COLUMNS_ONE_ROW;
        rows = 1;
        cellWidth = (width - gapPx * (COLUMNS_ONE_ROW - 1)) / COLUMNS_ONE_ROW;
        rowHeight = height;
        int oneRowDiameter = Math.min(cellWidth, height - nameHeight - nameGapPx);
        // 两种都达不到规格时取大的那个，别把圆缩成点。
        if (oneRowDiameter >= twoRowDiameter) {
            diameter = Math.max(0, oneRowDiameter);
        } else {
            columns = COLUMNS_TWO_ROWS;
            rows = 2;
            cellWidth = (width - gapPx) / COLUMNS_TWO_ROWS;
            rowHeight = (height - gapPx) / 2;
            diameter = Math.max(0, twoRowDiameter);
        }
        // 格宽与卡高约束，格宽一宽就能把圆撑到 141px（超规格 60%）。
        // 规格是上限：装得下就按规格画，装不下就缩小到装得下，绝不放大。
        if (diameter > spec) {
            diameter = spec;
        }
    }

    /**
     * 高度由内容定（胎压设置页）：按 §8.8 的 2×2 与规格定圆，再由内容反推总高。
     *
     * <p>反过来做（先拿容器高度算圆、再把容器撑到内容）会量出 0 高：
     * 容器给的高度是「还没定」的（AT_MOST），拿它算圆就是拿 0 算。
     */
    private void choosePackingForContentHeight(int width, int height) {
        columns = COLUMNS_TWO_ROWS;
        rows = 2;
        cellWidth = (width - gapPx) / COLUMNS_TWO_ROWS;
        diameter = Math.min(specDiameter(), cellWidth);
        rowHeight = diameter + nameHeight + nameGapPx;
        int contentHeight = rowHeight * 2 + gapPx;
        if (heightMode == MeasureSpec.AT_MOST) {
            height = Math.min(height, contentHeight);
        } else {
            height = contentHeight;
        }
        // 内容高被容器压低时，圆跟着缩，保证两行都塞得进去。
        int fits = (height - gapPx) / 2 - nameHeight - nameGapPx;
        if (fits < diameter) {
            diameter = Math.max(0, Math.min(diameter, fits));
            rowHeight = diameter + nameHeight + nameGapPx;
        }
    }

    /** 量轮位名那一行的高度（取四个里最高的）。 */
    private int measureNameHeight(int nameCellWidth) {
        int max = 0;
        for (TextView name : names) {
            name.measure(MeasureSpec.makeMeasureSpec(nameCellWidth, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            max = Math.max(max, name.getMeasuredHeight());
        }
        return max;
    }

    /**
     * 规格给的那只圆的直径（{@code sg_gauge_size}）。
     *
     * <p>三档：88dp（宽屏基准档）/ 68.6dp（w700 档）/ 51dp（窄屏档）。
     */
    private int specDiameter() {
        return getResources().getDimensionPixelSize(R.dimen.sg_gauge_size);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        // **按「真正拿到的宽高」重算一次排法**。
        // 实测漏这一步的后果：父层（横向 weight 分配）先按一个更大的宽度量了本视图
        // （实测 specW=710），最终却只给了 658px 摆放——第四只圆按 710 算出来 154px，
        // 右边界落到 1240，被卡片右沿裁掉一半（实测 tire_gauge_rr 只剩 110px 宽）。
        // onMeasure 只是「猜」，onLayout 拿到的 r-l / b-t 才是事实。
        int contentWidth = (r - l) - getPaddingLeft() - getPaddingRight();
        int contentHeight = (b - t) - getPaddingTop() - getPaddingBottom();
        if (contentWidth > 0 && contentHeight > 0) {
            repack(contentWidth, contentHeight);
        }

        // 重算可能改小了直径，子视图要按新直径重新量一次，
        // 否则仪表按旧直径自绘、越出自己的边界。
        int gaugeSpec = MeasureSpec.makeMeasureSpec(diameter, MeasureSpec.EXACTLY);
        for (TireGaugeView gauge : gauges) {
            if (gauge.getMeasuredWidth() != diameter || gauge.getMeasuredHeight() != diameter) {
                gauge.measure(gaugeSpec, gaugeSpec);
            }
        }
        for (TextView name : names) {
            if (name.getMeasuredWidth() > cellWidth) {
                name.measure(MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(nameHeight, MeasureSpec.EXACTLY));
            }
        }

        // 起点加上本视图自己的内边距，圆才不会越到父层的 padding 区外。
        int originX = getPaddingLeft();
        int originY = getPaddingTop();
        for (int i = 0; i < 4; i++) {
            int row = i / columns;
            int col = i % columns;
            int cellLeft = originX + col * (cellWidth + gapPx);
            int cellTop = originY + row * (rowHeight + gapPx);
            // 圆在格子里居中。
            int gaugeLeft = cellLeft + (cellWidth - diameter) / 2;
            int gaugeTop = cellTop + (rowHeight - nameHeight - nameGapPx - diameter) / 2;
            gauges[i].layout(gaugeLeft, gaugeTop, gaugeLeft + diameter, gaugeTop + diameter);
            int nameLeft = cellLeft + (cellWidth - names[i].getMeasuredWidth()) / 2;
            int nameTop = cellTop + rowHeight - nameHeight;
            names[i].layout(nameLeft, nameTop, nameLeft + names[i].getMeasuredWidth(),
                    nameTop + nameHeight);
        }
    }

    /**
     * 按给定的内容宽高挑排法并算直径（onMeasure 与 onLayout 共用同一份规则）。
     *
     * <p>两处必须走<b>同一个</b>方法：各写一套会在「量到的宽 ≠ 摆放的宽」时
     * 算出两个直径，圆就会越出边界被裁。
     */
    private void repack(int contentWidth, int contentHeight) {
        gapPx = dp(GAP_DP);
        nameGapPx = dp(NAME_GAP_DP);
        nameHeight = measureNameHeight((contentWidth - gapPx) / COLUMNS_TWO_ROWS);
        if (heightMode == MeasureSpec.EXACTLY) {
            choosePackingForFixedHeight(contentWidth, contentHeight);
        } else {
            choosePackingForContentHeight(contentWidth, contentHeight);
        }
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
