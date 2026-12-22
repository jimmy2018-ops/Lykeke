package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.mileage.MileageSnapshot;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.weather.Weather;

import java.util.ArrayList;
import java.util.List;

/**
 * 组合卡视图（UI 表现层，差距表 #35）：一张卡里多段信息合一。
 *
 * <p><b>画什么</b>：时间 / 天气 / 里程三段横排在一张卡里，每段主读数 + 可选副读数。
 * 全部 {@link TextView}，<b>零图片素材</b>。
 *
 * <p><b>宽度怎么分</b>：交给 {@link FitStripView}——它按 {@link CombinedCardSegments#weightsOf}
 * 算出的权重分配像素，余数逐像素补齐（{@code LinearLayout} 的权重法会丢余数、
 * 也没法设下限，见 {@link FitStripLayout} 的类注释）。本类只负责「有哪几段、每段写什么」。
 *
 * <p><b>某段没数据就不建这一格</b>：一张卡上出现三个「--」比一个都没有更糟。
 * 缺的段不进视图，其余段按原权重重新归一，自动变宽。
 *
 * <p><b>方向键可达</b>：整张卡是一个焦点落点（三段合起来算一件事，不拆成三个焦点——
 * 拆开会让「从卡上按右键」在卡内部绕三圈才出去）。卡上不响应左右键，
 * 交给焦点系统去找下一块磁贴。
 *
 * {@link #updateClock} 来自 {@link WallpaperClock}（已格式化的时间，本类不再写第二份
 * {@code SimpleDateFormat}）、{@link #updateWeather} 来自天气刷新、
 * {@link #updateMileage} 来自 {@link MileageHost}（与里程小磁贴同一份快照）。
 * 三者在 {@link CombinedCardSource} 里翻成分段清单，本类只画。
 *
 * <p><b>显隐不在这里定</b>：本类只回答「够不够两段」（{@link #hasContent()}），
 * 什么时候显示由 {@link WallpaperModeView#applyVisibility()} 一处决定——
 *
 * <p><b>配色</b>：日夜两档走 {@link DayNightHelper}，颜色全部取既有令牌
 * （{@code text_primary_light} / {@code fg_night} 等），零新增色值。
 */
public class CombinedCardView extends LinearLayout implements AdaptiveGlassCard {

    /** 卡片内边距（dp）。 */
    private static final int PADDING_DP = 12;

    /** 段间距（dp）：三段之间留一条能看清分界的空隙。 */
    private static final int SEGMENT_GAP_DP = 10;

    /** 每段的最小可读宽度（dp）：再窄主读数就会被裁。 */
    private static final int SEGMENT_MIN_WIDTH_DP = 56;

    /** 比例适配条（宽度分配的唯一出口）。 */
    private final FitStripView strip;

    /** 每段的主读数与副读数视图，下标与 {@link #kinds} 一一对应。 */
    private final List<TextView> values = new ArrayList<TextView>();
    private final List<TextView> captions = new ArrayList<TextView>();
    private final List<String> kinds = new ArrayList<String>();

    /** 最近一次收到的三份数据：任一份变了就整卡重算一次分段。 */
    private String clockText = "";
    private Weather weather;
    private MileageSnapshot mileage;

    /** 当前是否日间档。 */
    private boolean day = true;

    private boolean flyLook;

    /** 内容变了要通知宿主重算显隐（可能从两段掉到一段、或反过来）；null 时只重画不重算。 */
    private Runnable onContentChanged;

    public CombinedCardView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        int pad = dp(PADDING_DP);
        setPadding(pad, pad, pad, pad);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundResource(R.drawable.bg_tile_light_selector);
        strip = new FitStripView(context);
        strip.configure(dp(SEGMENT_GAP_DP), dp(SEGMENT_MIN_WIDTH_DP));
        addView(strip, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /**
     * 内容变化通知（显隐判定在宿主，本类只报「我变了」）。
     *
     * @param listener 回调；null 表示不需要通知
     */
    public void setOnContentChanged(Runnable listener) {
        this.onContentChanged = listener;
    }

    // ---------------- 三段数据的三个入口（各一个既有出口推过来） ----------------

    /**
     * 时间段。
     *
     * @param time 已格式化的时间（如 {@code 08:24}）；null / 空表示这段没有
     */
    public void updateClock(String time) {
        String next = time == null ? "" : time;
        if (next.equals(clockText)) {
            return;
        }
        clockText = next;
        refresh();
    }

    /**
     * 天气段。
     *
     * <p><b>同一份对象直接返回</b>：{@link #bind} 是整块重建（段数会变），
     * 而天气刷新是分钟级的、传进来的常常还是同一个 {@link Weather} 实例。
     * 每次重建等于每分钟白建三组 TextView，在只有 1 GB 内存的老车机上就是可避免的 GC。
     *
     * @param weather 最近一次天气；null 表示没取到
     */
    public void updateWeather(Weather weather) {
        if (this.weather == weather) {
            return;
        }
        this.weather = weather;
        refresh();
    }

    /**
     * 里程段（与里程小磁贴同一份快照，占位符口径也一致）。
     *
     * <p><b>数值没变就不重建</b>：里程轮询是 5 秒一次，而总里程一分钟才动一两公里。
     * 不挡住的话每 5 秒重建一次三段视图，纯属白烧电。
     *
     * @param snapshot 仪表里程摘要；null 表示读不到
     */
    public void updateMileage(MileageSnapshot snapshot) {
        if (mileage == null ? snapshot == null : sameNumbers(mileage, snapshot)) {
            return;
        }
        this.mileage = snapshot;
        refresh();
    }

    /** 两份里程摘要的数值是否一致（只比本卡用到的两项）。 */
    private static boolean sameNumbers(MileageSnapshot left, MileageSnapshot right) {
        return left.totalMileage == right.totalMileage && left.tripMileage == right.tripMileage;
    }

    /** 按当前三份数据重算分段并重画（内容变化的唯一收口）。 */
    private void refresh() {
        bind(CombinedCardSource.of(clockText, weather, mileage,
                CardTextSource.of(getResources())));
        if (onContentChanged != null) {
            onContentChanged.run();
        }
    }

    /**
     * 灌一份分段数据。
     *
     * <p><b>整块重建</b>：段数会变（某段突然有数据了 / 没了），动态删加子视图比重用
     * 三个固定格子更省事，代价只在数据刷新那一刻——而数据刷新是分钟级的。
     *
     * <p><b>不设自己的显隐</b>：见类注释「显隐不在这里定」。
     *
     * @param segments 分段清单（顺序与权重由 {@link CombinedCardSegments} 决定）；null 视为空
     */
    public void bind(List<CombinedCardSegments.Segment> segments) {
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(segments);
        strip.removeAllViews();
        values.clear();
        captions.clear();
        kinds.clear();
        int[] weights = CombinedCardSegments.weightsOf(arranged);
        for (int i = 0; i < arranged.size(); i++) {
            CombinedCardSegments.Segment segment = arranged.get(i);
            View cell = buildCell(segment);
            FitStripView.SegmentParams params = new FitStripView.SegmentParams(weights[i]);
            strip.addView(cell, params);
            kinds.add(segment.kind());
        }
        setContentDescription(CombinedCardSegments.lineOf(arranged));
        applyMode();
    }

    /**
     * 当前够不够撑起一张组合卡（≥2 段）。
     *
     * <p>不到两段时它就是一张普通卡，宿主该整卡隐藏——「为什么这张卡空了一半」
     * 是用户看不懂的形态（判据在 {@link CombinedCardSegments#isCombined}）。
     */
    public boolean hasContent() {
        return values.size() >= 2;
    }

    /** 当前有几段（供宿主与单测核对）。 */
    public int segmentCount() {
        return values.size();
    }

    /** 第 index 段的主读数视图；越界返回 null。 */
    public View valueViewAt(int index) {
        return index >= 0 && index < values.size() ? values.get(index) : null;
    }

    /** 当前各段的种类，按显示顺序。 */
    public List<String> kinds() {
        List<String> copy = new ArrayList<String>(kinds.size());
        copy.addAll(kinds);
        return copy;
    }

    /** 日夜切换：主读数 / 副读数 / 卡底三处各换一档。 */
    public void setDayNightMode(int dayNightMode) {
        day = DayNightHelper.isDayMode(dayNightMode);
        if (flyLook) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        applyMode();
    }

    /**
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        flyLook = true;
        setBackgroundResource(SoftGlassScheme.cardGlassRes(mode));
        Resources res = getResources();
        int primary = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int secondary = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        for (TextView view : values) {
            view.setTextColor(primary);
        }
        for (TextView view : captions) {
            view.setTextColor(secondary);
        }
    }

    /**
     *
     * <p>组合卡的底就刷在它自己身上（没有内容根），因此返回 {@code this}。
     *
     * @return 卡片底所在的视图
     */
    public View glassSurface() {
        return this;
    }

    /**
     *
     * @return 第一段的主读数视图；一段都还没有时返回 null
     */
    public TextView primaryText() {
        return values.isEmpty() ? null : values.get(0);
    }

    private int backdropAlpha = CardBackdropOpacity.ALPHA_PLAIN;

    private Drawable blurredBase;

    @Override
    public boolean isSoftGlassLook() {
        return flyLook;
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (!flyLook) {
            return;   // 非 柔和玻璃 外观的底是既有浅 / 深选择器，本轮的自适应不碰它
        }
        if (this.backdropAlpha == alpha && java.util.Objects.equals(this.blurredBase, blurredBase)) {
            return;
        }
        this.backdropAlpha = alpha;
        this.blurredBase = blurredBase;
        setBackground(CardGlassBackdrop.build(getResources(), !day, alpha, blurredBase));
    }

    /** 把当前档落到所有文字与卡底上（唯一的着色入口）。 */
    private void applyMode() {
        int primary = getResources().getColor(
                day ? R.color.text_primary_light : R.color.fg_night);
        int secondary = getResources().getColor(
                day ? R.color.text_secondary_light : R.color.fg_secondary_night);
        for (TextView view : values) {
            view.setTextColor(primary);
        }
        for (TextView view : captions) {
            view.setTextColor(secondary);
        }
        setBackgroundResource(day
                ? R.drawable.bg_tile_light_selector : R.drawable.bg_tile_night_selector);
        // 玻璃只盖一层背景：开关关或本机不能模糊时零动作，回到上面那张日夜选择器
        PagePanelStyle.applyGlassBackground(this, !day);
    }

    /** 建一段：竖排主读数 + 副读数（副读数为空时不建）。 */
    private View buildCell(CombinedCardSegments.Segment segment) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER);
        TextView value = new TextView(getContext());
        value.setText(segment.value());
        value.setSingleLine(true);
        value.setGravity(Gravity.CENTER);
        value.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_title));
        cell.addView(value, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        values.add(value);
        if (segment.caption().length() > 0) {
            TextView caption = new TextView(getContext());
            caption.setText(segment.caption());
            caption.setSingleLine(true);
            caption.setGravity(Gravity.CENTER);
            caption.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_card_body));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            params.topMargin = dp(2);
            cell.addView(caption, params);
            captions.add(caption);
        }
        return cell;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
