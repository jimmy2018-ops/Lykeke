package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.NumberRollMotion;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardChrome;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.weather.Weather;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 车载天气与时钟卡片视图。
 * 黄金比例右下卡片，显示大号数字时钟、日期星期、天气图标、温度、城市与 AQI 状态胶囊。
 *
 *   <li><b>有读数</b>——正常显示天气，底部一行小字说明来源与新鲜度
 *       （「网络已更新」「车机提供」，缓存则写「上次的天气 · 3 小时前」）；</li>
 *   <li><b>无读数</b>——数值段收起、空态块露出（图标 + 一句中性提示），卡片仍是设计过的样子，不是空白；</li>
 *   <li><b>有读数但已过期</b>（超过 3 天）——照样显示字段，但整块压暗并把标注换成「数据已过期」，
 *       不让人把五天前的读数当成现在的天气。</li>
 * </ol>
 * 三态互斥由 {@link #updateWeather(Weather)} 一个出口决定，别处不再各判一套；
 * 「有没有」「多旧了」全部来自纯逻辑类（{@link WeatherCardText} / {@link WeatherAgeText}），
 * 本类只做「把字符串写进控件 + 按状态切显隐」。
 */
public class WeatherCardView extends LinearLayout implements AdaptiveGlassCard {

    /**
     * 点卡内「详情」按钮（或在卡上按确认键）时由宿主打开天气详情页，
     * 卡片不自己开页面，全屏页开关归 {@link LauncherPages}。
     */
    public interface OnOpenDetailListener {
        void onOpenDetail();
    }

    /**
     * 过期数据整块压暗的透明度：仍读得清字，但一眼看得出「这不是现在的天气」。
     * 不新增颜色资源，压 alpha 即可。
     *
     * 且只压读数段与城市胶囊、不压年龄标注，压暗后仍有 <b>4.98:1</b> 左右；
     * 编辑态幽灵磁贴曾用整块 35% alpha，把卡底与文字一起淡到 1.25~1.6:1，
     * 那种写法已被 {@link GhostTileStyle} 废止，不要再以此处为参照。
     */
    private static final float EXPIRED_ALPHA = 0.55f;

    /** 正常读数的不透明度。 */
    private static final float NORMAL_ALPHA = 1f;

    /** 底部说明行里「来源」与「时长」之间的分隔符；两侧都有内容时才出现。 */
    private static final String AGE_SEPARATOR = " · ";

    private TextView tvCity;
    private TextView tvWeatherSky;
    private TextView tvTemp;
    private TextView tvClock;
    private TextView tvDateWeek;
    private TextView tvAqi;
    /**
     *
     * <p>它是 {@code TextView}，但此前只按 {@link View} 拿着，因此拿不到
     * {@code setTextColor} —— 布局里写死的深字在夜间档成了「深字压深底」，
     * 实测 1.11:1。现在多留一份 {@link TextView} 引用专门刷它的字色。
     */
    private TextView btnWeatherDetailText;
    /**
     * 天空 / AQI 那道胶囊的外框：两个 TextView 都没有真数据时整段隐掉，
     */
    private View weatherStateBox;
    private ImageView ivWeatherIcon;
    /**
     * 480dpi 上 64dp = 192px，比整张矮卡还高，会把「联网后自动获取天气」那行字挤出卡外。
     * 必须与数值段的图标走同一套收敛。
     */
    private ImageView ivEmptyIcon;
    private View btnWeatherDetail;
    /** 数值段容器（图标 + 温度）：无读数时整段让位给空态块。 */
    private View valueRow;
    /**
     * 它与 {@link #valueRow} 权重相同、互斥显示，卡片纵向版式因此不会跳。
     */
    private View emptyBox;
    /** 空态提示文字：文案在 strings.xml，本类只负责显示。 */
    private TextView tvEmpty;
    private TextView tvAge;
    /**
     * 第一段（时钟 + 日期）的容器：磁贴形态下整段隐掉，不留一段空高度。
     *
     * <p>只把里面的两个 TextView 设 GONE 不够——那段是 {@code layout_weight=1}，
     * 孩子都隐了它依旧占着三分之一的纵向空间，结果卡里就只剩中间一行字、上下两大片空白。
     */
    private View clockSide;
    /** inflate 进来的根布局：卡片背景与选中描边设在它身上（焦点在它上，外层收不到焦点态）。 */
    private View contentRoot;
    private CardChrome chrome;
    /** 详情按钮回调；宿主不接时按钮点了不做事（不抛、不崩）。 */
    private OnOpenDetailListener openDetailListener;

    /** 最近一次收到的天气与其「现在」：过期后随时钟走动要能重算，因此留着。 */
    private Weather weather;
    /** 最近一次的日夜档，重算过期态时要用它重新上色。 */
    private int dayNightMode = DayNightHelper.MODE_DAY;
    /** 当前是否日间档，默认与桌面出厂浅色档一致；与 {@link #dayNightMode} 同一判定，用于同档短路。 */
    private boolean day = true;
    /**
     * 第一次 {@code setDayNightMode} 之前 {@link #day} 只是出厂默认值，不能当「已经上过色」用。
     *
     * <p>没有这个标记时，宿主首次推「日间档」会被同档短路吃掉——字色还停在布局里那套
     * 日间值上看不出问题，但<b>玻璃不会贴</b>（贴玻璃那句就在这条链上），
     * 于是一整屏卡片从开机起就没有背景模糊，且没有任何报错。这个标记只回答
     * 「这条链跑过没有」，不参与任何配色判断。</p>
     */
    private boolean paletteApplied;

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("M月d日 E", Locale.CHINA);

    public WeatherCardView(Context context) {
        super(context);
        init(context);
    }

    public WeatherCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_weather_card, this, true);
        contentRoot = getChildAt(0);
        chrome = CardChrome.of(contentRoot);      // 早期迭代：卡片底只缓存一份，切档不重建
        tvCity = findViewById(R.id.tv_city);
        tvWeatherSky = findViewById(R.id.tv_weather_sky);
        tvTemp = findViewById(R.id.tv_temp);
        tvClock = findViewById(R.id.tv_clock);
        tvDateWeek = findViewById(R.id.tv_date_week);
        clockSide = findViewById(R.id.ll_weather_clock_side);
        tvAqi = findViewById(R.id.tv_aqi);
        weatherStateBox = findViewById(R.id.ll_weather_state);
        ivWeatherIcon = findViewById(R.id.iv_weather_icon);
        valueRow = findViewById(R.id.ll_weather_value);
        emptyBox = findViewById(R.id.ll_weather_empty);
        tvEmpty = findViewById(R.id.tv_weather_empty);
        tvAge = findViewById(R.id.tv_weather_age);
        ivEmptyIcon = findViewById(R.id.iv_weather_empty_icon);
        btnWeatherDetail = findViewById(R.id.btn_weather_detail);
        wireDetailButton();
        // 布局里写死的 text_primary_light（深字）在夜间档是**深字压深底**，
        // 实测只有 1.11:1 —— 那不是「裁错位置」，是真缺陷。
        // 它不在 柔和玻璃 三档的刷色清单里（那一轮只刷了卡内八个 TextView），
        // 于是从换外观那一刻起就一直是日间那一支深字。
        btnWeatherDetailText = findViewById(R.id.btn_weather_detail);
        setFocusable(true);
        // （wireDetailButton 里整卡挂了 setOnClickListener，会自行置 clickable）。
        // 设了 touchFocus 之后手指第一下只抢焦点、performClick() 被跳过
        // （framework：View.onTouchEvent 的 focusTaken 分支），点整张天气卡不开详情页。
        // 方控不受影响：focusable=true 就足以进焦点遍历。
        refreshClock();
        // 卡片若保持「刚 inflate 的样子」就会留着一个太阳图标在宣称晴天。这里主动抹一遍，
        // 保证「还没数据」=「什么都没有」，而不是「布局里剩下的东西」。
        updateWeather(null);
        applyTextFit();
    }

    /**
     * （卡片自己是焦点落点，卡内按钮不在焦点遍历里），因此在卡上按确认键也开详情——
     * 与音乐卡「点封面/歌名进全屏页」同一套「卡片即入口」。布局缺件时按钮可空，卡片确认键仍有效。
     */
    private void wireDetailButton() {
        View detail = findViewById(R.id.btn_weather_detail);
        if (detail != null) {
            detail.setOnClickListener(v -> notifyOpenDetail());
        }
        //
        // 原来这里直接 setOnClickListener(v -> notifyOpenDetail())。设计器里长按卡片
        // 是「进入编辑态」的手势，松手时 View 仍会补一次 performClick——结果一长按
        // 就把天气详情页盖在桌面上（实测：长按左卡后整屏变成详情页，
        // 用户看到的是「卡片里的字全叠在左上角」，其实是详情页铺满了屏）。
        // 现在记下按下时刻，按住超过长按时长就吞掉这次点击。
        setOnClickListener(v -> {
            if (SystemClock.elapsedRealtime() - pressedAt < ViewConfiguration.getLongPressTimeout()) {
                notifyOpenDetail();
            }
        });
        // 否则卡片既丢按压反馈、又丢长按放行。
        CardPressFeedback.attach(this, (v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                pressedAt = SystemClock.elapsedRealtime();
            }
            return false;              // 不吃事件：长按、拖动、焦点都由上层照常处理
        });
    }

    /** 最近一次按下卡片的时刻（毫秒），用来区分「点」与「长按」。 */
    private long pressedAt;

    /** 唯一的开页出口：回调未接时不做事（不抛、不崩）。 */
    private void notifyOpenDetail() {
        if (openDetailListener != null) {
            openDetailListener.onOpenDetail();
        }
    }

    /** 设置「详情」回调（宿主接全屏页开关）；null 时点了不做事。 */
    public void setOnOpenDetailListener(OnOpenDetailListener listener) {
        this.openDetailListener = listener;
    }

    /**
     * 磁贴形态适配：用作壁纸模式磁贴时宿主自带大字时间，只隐藏卡内时钟避免双时钟（日期行留着）。
     * 时钟让位后温度就是卡里唯一的数字，同一个开关顺带切两套档位：
     * 磁贴形态温度走 {@code text_number_hero}、图标走 {@code ic_weather_hero}；整卡形态退回 28sp 与紧凑图标。
     *
     * {@code tv_wallpaper_date}（与卡内 {@code tv_date_week} 逐字相同），再留一份就是同一个信息
     * 在一屏上写两遍。因此磁贴形态下时钟与日期整段一起隐掉，卡内只留天气本身。
     */
    public void setShowClock(boolean show) {
        if (clockSide != null) {
            clockSide.setVisibility(show ? View.VISIBLE : View.GONE);
        } else {
            // 布局缺件时退回逐件控制，至少不让两份时间同时上屏
            if (tvClock != null) {
                tvClock.setVisibility(show ? View.VISIBLE : View.GONE);
            }
            if (tvDateWeek != null) {
                tvDateWeek.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        }
        applyValueStyle(!show);
    }

    /** 切换温度组的两套档位（hero=磁贴形态主视觉）。 */
    private void applyValueStyle(boolean hero) {
        currentIconDimen = hero ? R.dimen.ic_weather_hero : R.dimen.ic_weather_compact;
        if (tvTemp != null) {
            tvTemp.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(
                    hero ? R.dimen.text_number_hero : R.dimen.text_number_main));
        }
        applyIconSize(currentIconDimen);
    }

    /**
     *
     * <p><b>修的是用户实报的「天气卡文字显示不完整」</b>：卡片纵向按
     * {@code 1 : 1.4 : 1} 分三段，字号却是固定 sp。低密度屏上放得下，
     * 高密度屏上同样的 sp 换算成更多像素而卡片高度没变，整段文字就被裁掉——
     * 480dpi 实测「车载天气」那颗胶囊的 bounds 高度只剩 1px，卡里一团字都看不见。
     *
     * <p>判据全在 {@link WeatherCardFit}（纯算术，可单测）；本方法只做三件事：
     * 读内容区高度、逐段算字号、把结果写进控件。低密度屏上算出的是基准字号本身，
     * 与改动前逐像素一致。
     */
    /**
     * 卡片内容区高度变了：三段各自的字号 + 徽章胶囊的内边距一起收敛。
     *
     * 时长 + 详情」排一行，每个胶囊自带 4dp 上 4dp 下内边距——480dpi 上是 24px。
     * 那一段总共只有 55px 时，光内边距就吃掉将近一半，文本区被压到 1px：
     * {@code uiautomator dump} 实测「车载天气」的 bounds 是 {@code [78,307][246,308]}，
     * 高 1px。所以内边距也必须跟着这一段的实际高度缩。
     */
    /**
     * 卡片内容区高度变了：三段各自的字号、徽章胶囊的内边距、以及**哪些块能让位**一起收敛。
     *
     * <ol>
     *   <li><b>字号</b>是固定 sp，高密度屏上换算成更多像素，整段被裁——缩字号；</li>
     *   <li><b>图标</b>是固定 dp（64dp = 480dpi 下 192px），比整张卡还高，把布局撑破——缩尺寸，
     *       放不下就整张隐掉；</li>
     *   <li><b>徽章胶囊的 4dp 上下内边距</b>在这一段只有 32px 时吃掉四分之三，文本区压到 1px
     *       （实测「车载天气」的 bounds 是 {@code [78,307][246,308]}）——内边距跟着缩。</li>
     * </ol>
     *
     * <p>这三条都做完还剩一种情况：卡片矮到<b>三段放不下三段的东西</b>。那时按重要度让位——
     * 空态图标（装饰）先走，然后徽章行的「详情」（它在整张卡上可以用确认键触发，
     * 卡面上少一个按钮不等于不能用）。让位判据全在 {@link WeatherCardFit}，本方法只写结果。
     */
    private void applyTextFit() {
        if (contentRoot == null) {
            return;
        }
        int contentHeight = measuredContentHeight();
        applySectionTextSize(tvClock, WeatherCardFit.WEIGHT_CLOCK, contentHeight,
                R.dimen.text_number_main);
        applySectionTextSize(tvDateWeek, WeatherCardFit.WEIGHT_CLOCK, contentHeight,
                R.dimen.text_card_body);
        applySectionTextSize(tvWeatherSky, WeatherCardFit.WEIGHT_BADGE, contentHeight,
                R.dimen.text_card_body);
        applySectionTextSize(tvAqi, WeatherCardFit.WEIGHT_BADGE, contentHeight,
                R.dimen.text_card_body);
        applySectionTextSize(tvCity, WeatherCardFit.WEIGHT_BADGE, contentHeight,
                R.dimen.text_card_body);
        applySectionTextSize(tvAge, WeatherCardFit.WEIGHT_BADGE, contentHeight,
                R.dimen.text_card_body);
        applySectionTextSize(tvEmpty, WeatherCardFit.WEIGHT_VALUE, contentHeight,
                R.dimen.text_card_title);
        applyCapsulePadding(contentHeight);
        // 图标也跟着这一段收敛：64dp 的图标在 480dpi 上是 192px，比整张卡还高
        applyIconSize(currentIconDimen);
        applyBadgeDetail(contentHeight);
        applyEmptyBlock(contentHeight);
    }

    /**
     * 空态块：图标 + 一句「联网后自动获取天气」。
     *
     * 480dpi 的 1280×768 上数值段只有 45px，图标下限 24dp = 72px 根本放不下，
     * 于是图标先让位、把整段留给文字。判据与 {@link #applyIconBounds} 同源
     * （{@code iconFitsByGeometry}），这里只把图标显隐与文字排版收口一次。
     *
     * @param contentHeight 卡片内容区高度（px）
     */
    private void applyEmptyBlock(int contentHeight) {
        if (ivEmptyIcon != null) {
            ivEmptyIcon.setVisibility(iconFitsByGeometry ? View.VISIBLE : View.GONE);
        }
        if (tvEmpty == null) {
            return;
        }
        // 图标让位之后，它与文字之间那 8dp 的间距也必须一起让掉——图标都没了，
        // 还留着 24px（480dpi）的顶边距，那行字照样会被挤出这一段。
        ViewGroup.LayoutParams lp = tvEmpty.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) lp;
            int wanted = iconFitsByGeometry
                    ? Math.round(getResources().getDisplayMetrics().density * 12f) : 0;
            if (margins.leftMargin != wanted || margins.topMargin != 0) {
                margins.leftMargin = wanted;
                margins.topMargin = 0;
                tvEmpty.setLayoutParams(margins);
            }
        }
    }

    /**
     * 徽章行放不下时把「详情」按钮让位（整卡确认键仍能开详情，见 {@code wireDetailButton}）。
     *
     * <p>判据：这一段的可用高度小于「一行文字 + 最小徽章内边距」两倍时，
     * 这一行本身已经在挤，再加一个按钮只会两边都被裁。此时整张卡仍是焦点落点、
     * 按确认键照样进详情页——功能没丢，只是少了一个看得见的按钮。
     *
     * @param contentHeight 卡片内容区高度（px）
     */
    private void applyBadgeDetail(int contentHeight) {
        if (btnWeatherDetail == null) {
            return;
        }
        int section = WeatherCardFit.sectionHeight(contentHeight, WeatherCardFit.WEIGHT_BADGE);
        boolean room = WeatherCardFit.badgeRowFits(section,
                textLinePx(R.dimen.text_card_body));
        btnWeatherDetail.setVisibility(room ? View.VISIBLE : View.GONE);
    }

    /**
     * 两个徽章胶囊的上下内边距按徽章段高度收敛。
     *
     * <p>设计值 4dp（{@code view_weather_card.xml}）在正常高度下原样保留；
     * 只有当「这一段的可用高度」不够「一行文字 + 2×设计内边距」时才按余量压薄。
     *
     * {@code card_padding / 2}（≈4dp 的换算值），但那已经**包含**了文字本身——
     * 印在胶囊上的 4dp 是上下各 4dp，加起来才是 8dp 开销。改成显式传 4dp 的设计值，
     * 并让 {@link WeatherCardFit#verticalPaddingPx} 自己去和段高比。
     *
     * @param contentHeight 卡片内容区高度（px）
     */
    private void applyCapsulePadding(int contentHeight) {
        int section = WeatherCardFit.sectionHeight(contentHeight, WeatherCardFit.WEIGHT_BADGE);
        float designed = getResources().getDisplayMetrics().density * CAPSULE_PADDING_DP;
        int vertical = WeatherCardFit.verticalPaddingPx(section, designed,
                textLinePx(R.dimen.text_card_body));
        int horizontal = Math.round(getResources().getDimension(R.dimen.card_padding));
        applyCapsule(weatherStateBox, horizontal, vertical, section);
        applyCapsule(findViewById(R.id.ll_weather_city), horizontal, vertical, section);
    }

    /**
     * 一枚胶囊的内边距与最大高度。
     *
     * <p><b>为什么要夹 maxHeight</b>：父容器给这一行的空间是固定的（{@code weight=1}），
     * 而胶囊自己 {@code wrap_content} + 内边距 + 一行字，加起来可能比那段还高。
     * 超出时父容器不会替你缩，只会把这一行裁掉——实测 480dpi 上「车载天气」的
     * bounds 高度被压成 1px。夹住 {@code maxHeight} 之后，胶囊自己不会再要超出段高的位置。
     *
     * @param capsule  胶囊视图，可为 null
     * @param horizontal 左右内边距
     * @param vertical   上下内边距
     * @param section    徽章段高度（px）；≤0 表示还没量过（不夹）
     */
    private void applyCapsule(View capsule, int horizontal, int vertical, int section) {
        if (capsule == null) {
            return;
        }
        capsule.setPadding(horizontal, vertical, horizontal, vertical);
        int limit = WeatherCardFit.capsuleMaxHeightPx(section);
        if (capsule instanceof TextView) {
            ((TextView) capsule).setMaxHeight(limit > 0 ? limit : Integer.MAX_VALUE);
        } else {
            // 不把 wrap_content 胶囊强拉到 limit，仅当超过上限时才收缩，避免空胶囊撑出大竖框
            ViewGroup.LayoutParams lp = capsule.getLayoutParams();
            if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                capsule.setLayoutParams(lp);
            }
        }
    }

    /** 徽章胶囊 XML 里写的上下内边距（dp）：与 {@code view_weather_card.xml} 同一个数。 */
    private static final float CAPSULE_PADDING_DP = 4f;

    /** 设计基准字号换算成像素。 */
    private float textLinePx(int dimenRes) {
        return getResources().getDimension(dimenRes);
    }

    /** 给胶囊设内边距；视图缺席时静默跳过（布局缺件不崩）。 */
    private void applyPadding(View view, int horizontal, int vertical) {
        if (view == null) {
            return;
        }
        view.setPadding(horizontal, vertical, horizontal, vertical);
    }

    /** 当前该用的图标档位（{@link #setShowClock(boolean)} 切，缺省是整卡形态的紧凑档）。 */
    private int currentIconDimen = R.dimen.ic_weather_compact;

    /**
     *
     * <p>由 {@link #applyIconBounds} 在算完边长后写；显隐判据在
     * {@link #applyWeatherIcon} / {@link #applyEmptyState} 里与「有没有天空数据」合并使用。
     * 分开记是为了避免两处各写一遍 {@code setVisibility} 互相覆盖。
     */
    private boolean iconFitsByGeometry = true;

    /**
     * 一段里的某个控件按该段高度定字号。
     *
     * <p>温度（{@code tvTemp}）不在此列：它是磁贴形态的主视觉，走
     * {@link #applyValueStyle(boolean)} 的 hero / compact 两档，不跟这段的正文口径混。
     *
     * @param view          目标控件，可为 null
     * @param weight        该段在卡片纵向分配的权重
     * @param contentHeight 卡片内容区高度（px）
     * @param dimenRes      该控件的设计基准字号
     */
    private void applySectionTextSize(TextView view, float weight, int contentHeight, int dimenRes) {
        if (view == null) {
            return;
        }
        float base = getResources().getDimension(dimenRes);
        float floor = getResources().getDimension(R.dimen.text_min_readable);
        float px = WeatherCardFit.textPx(
                WeatherCardFit.sectionHeight(contentHeight, weight), base, floor);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        // 单行控件不许撑高：卡矮的时候「一个字的宽度都放不下」会整段消失，
        // 宁可让它按宽度截断（--:-- 也好过一片空白）
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // 任何一件宽度爆掉都会把同行其它件顶出卡外。统一给它们「可压缩」的度量口径：
        // 文本按自身宽度量（WRAP_CONTENT 时），但一旦放不下就按 ellipsize 收口，不撑破父容器。
        view.setTextScaleX(1f);
        view.setHorizontallyScrolling(false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyTextFit();
    }

    /**
     * 天气图标边长：设计档位与「这一段装得下的最大边长」取小。
     *
     * {@code @dimen/ic_weather_hero = 64dp}。在 480dpi 上 64dp = <b>192px</b>，
     * 而那时整张天气卡只有 110px 高——图标<b>比卡片本身还高</b>，它把数值段撑破，
     * 文字被挤到卡片外。{@code uiautomator dump} 实测该 ImageView 的 bounds 是
     * {@code [292,169][484,361]}，而卡片是 {@code [24,235][753,345]}，纵向直接越界 100+px。
     *
     * <p>现在边长还要被「这一段的高度减去一行文字」夹住，图标因此永远是卡里的一部分，
     * 不会反过来把卡撑破。低密度屏上设计档位本来就小于上限，结果与改动前逐像素一致。
     *
     * @param dimenRes 设计档位（{@code ic_weather_hero} / {@code ic_weather_compact}）
     */
    private void applyIconSize(int dimenRes) {
        applyIconBounds(ivWeatherIcon, dimenRes);
        applyIconBounds(ivEmptyIcon, dimenRes);
        // 尺寸改了之后「有没有天空」与「空态露不露」都要重判一次，
        // 否则极窄卡上新隐掉的图标会一直留着（或反过来）
        applyWeatherIcon(weather);
        applyEmptyState(weather);
    }

    /**
     * 给一个图标按「这一段装得下多大」定边长。
     *
     * <p><b>装不下就整张隐掉，不留一个几像素的点</b>：图标是装饰，文字才是读数。
     * 极窄的卡片（480dpi 的 1280×768 只有 426×256dp）里数值段总共 45px，
     * 一行字就要 40px，图标再占 4px 就成了「卡片里有个莫名其妙的黑点，字还是被切」。
     * 判据统一在这里：算出来的边长小于 {@link #MIN_ICON_DP} 换算值时返回 0，
     * 调用方据此改显隐——「宁可没有图标」比「留一个认不出的色块」诚实。
     *
     * @param icon     目标图标，可为 null
     * @param dimenRes 设计档位
     */
    private void applyIconBounds(ImageView icon, int dimenRes) {
        if (icon == null) {
            return;
        }
        int designed = getResources().getDimensionPixelSize(dimenRes);
        int size = designed;
        int section = WeatherCardFit.sectionHeight(measuredContentHeight(), WeatherCardFit.WEIGHT_VALUE);
        if (section > 0) {
            // 留出一行文字的位置：图标 + 文字在这一段里并排 / 上下都要放得下
            int room = section - Math.round(WeatherCardFit.lineHeightPx(
                    getResources().getDimension(R.dimen.text_min_readable)));
            size = Math.max(0, Math.min(designed, room));
        }
        int minIconPx = getResources().getDimensionPixelSize(R.dimen.ic_weather_min);
        if (size < minIconPx) {
            size = 0;
        }
        ViewGroup.LayoutParams lp = icon.getLayoutParams();
        if (lp.width != size || lp.height != size) {
            lp.width = size;
            lp.height = size;
            icon.setLayoutParams(lp);
        }
        // 只记「几何上放不放得下」，显隐由 applyWeatherIcon / applyEmptyState 统一决定：
        // 两处都各写一遍 setVisibility 必然有一处把另一处的结论盖掉
        iconFitsByGeometry = size > 0;
        icon.setVisibility(iconFitsByGeometry ? View.VISIBLE : View.GONE);
    }

    /** 卡片内容区高度（px，已扣内边距）；还没量过时为 0。 */
    private int measuredContentHeight() {
        return getHeight() - getPaddingTop() - getPaddingBottom();
    }

    /**
     *
     * <p>逐字段「有没有」的判定仍统一走 {@link WeatherCardText}（纯 Java，可单测）；
     * 本方法只做「取值 → 写控件 → 按状态切显隐」。{@code weather} 为 null 或一条读数都没有时
     * 整卡落到空态：数值段收起、空态块露出、年龄标注藏起来——<b>不留任何像读数的东西</b>。
     *
     * @param weather 最新天气（可能是刚拉到的，也可能是缓存里读回来的）；null 表示什么都没有
     */
    public void updateWeather(Weather weather) {
        this.weather = weather;
        applyCity(weather);
        applySkyLine(weather);
        applyTemperature(weather);
        applyAqiLine(weather);
        applyWeatherIcon(weather);
        applyEmptyState(weather);
        applyAge(weather);
    }

    /**
     * 立即按当前时钟重算「多旧了」。
     *
     * <p>宿主每分钟的时钟 tick 会调一次：数据从「3 小时前」走到「4 小时前」、或跨过 3 天变成过期，
     * 都必须自己跟上，不能等下一次天气刷新——断网时下一次刷新可能永远不会来。
     * 本方法不重建控件、不发请求，只改一句话与一层透明度。
     */
    public void refreshAge() {
        applyAge(weather);
    }

    /** 城市名：拿不到就保持原样（标签位留「车载天气」这类中性文案，不写编造的地名）。 */
    private void applyCity(Weather weather) {
        if (tvCity != null && weather != null && weather.city != null && !weather.city.isEmpty()) {
            tvCity.setText(weather.city);
        }
    }

    /** 天空 + AQI 分级；整段为空时把胶囊藏掉，不留空壳。 */
    private void applySkyLine(Weather weather) {
        if (tvWeatherSky == null) {
            return;
        }
        String line = WeatherCardText.skyLine(weather);
        tvWeatherSky.setText(line);
        applyVisibility(weatherStateBox, !line.isEmpty());
    }

    /** 温度：有读数才滚字，没有就写空串把布局里的旧值清干净。 */
    private void applyTemperature(Weather weather) {
        if (tvTemp == null) {
            return;
        }
        NumberRollMotion.setValue(tvTemp, WeatherCardText.temperature(weather));
    }

    /** AQI 数值：无读数就藏掉，绝不显示 0 冒充读数。 */
    private void applyAqiLine(Weather weather) {
        if (tvAqi == null) {
            return;
        }
        String line = WeatherCardText.aqiLine(weather);
        tvAqi.setText(line);
        tvAqi.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /**
     * 天气图标：<b>知道天空是什么才画</b>。
     *
     * <p>卡里那张 {@code ic_weather_sun} 是太阳，本工程没有「按 WMO 码换图标」的实现
     * 判据用 {@link WeatherCardText#hasSky(Weather)}：没有天空描述就整张图标隐掉，
     * 有才露出来。不新增 drawable，也不做码到图标的映射（那是另一件事）。
     */
    private void applyWeatherIcon(Weather weather) {
        if (ivWeatherIcon == null) {
            return;
        }
        ivWeatherIcon.setVisibility(
                WeatherCardText.hasSky(weather) && iconFitsByGeometry ? View.VISIBLE : View.GONE);
    }

    /**
     *
     * <p>「有没有读数」问 {@link Weather#hasReading()}——与缓存落盘用的是同一句判据，
     * 因此不会出现「缓存认为有、卡片认为没有」的半截状态。空态块缺件时不动（布局缺件不崩）。
     */
    private void applyEmptyState(Weather weather) {
        boolean hasData = weather != null && weather.hasReading();
        applyVisibility(emptyBox, !hasData);
        applyVisibility(valueRow, hasData);
        if (tvEmpty != null && !hasData) {
            tvEmpty.setText(R.string.weather_card_empty);
        }
        if (ivEmptyIcon != null) {
            ivEmptyIcon.setVisibility(iconFitsByGeometry ? View.VISIBLE : View.GONE);
        }
    }

    /**
     *
     * <ul>
     *   <li>刚拿到的（车机 / 公网）→ 只写「车机提供」「网络已更新」，不写时长；</li>
     *   <li>缓存读回的 → <b>永远</b>写「上次的天气」，后面再接时长（「上次的天气 · 3 小时前」），
     *       见不得把旧读数当实时数据摆着；</li>
     *   <li>超过 3 天 → 换成「数据已过期」，同时整块压暗 {@value #EXPIRED_ALPHA}。</li>
     * </ul>
     * 来源与年龄两句话都来自纯逻辑类（{@link WeatherSourceText} / {@link WeatherAgeText}）。
     */
    private void applyAge(Weather weather) {
        if (tvAge == null) {
            return;
        }
        long fetchedAt = weather == null ? 0L : weather.fetchedAtMs;
        long now = System.currentTimeMillis();
        boolean expired = WeatherSourceText.isExpired(weather, now);
        String text = ageLine(weather, now, expired);
        tvAge.setText(text);
        tvAge.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        tvAge.setTextColor(getResources().getColor(expired
                ? (DayNightHelper.isDayMode(dayNightMode) ? R.color.warn_day : R.color.warn)
                : (DayNightHelper.isDayMode(dayNightMode)
                        ? R.color.text_muted_light : R.color.fg_secondary_night)));
        applyExpiredDim(expired);
    }

    /**
     * 组装底部那一行说明：来源 + 时长。
     *
     * <p>没有读数时整行留空——空态块里已经有一句话了，这里再说一遍是废话。
     * 缓存来源必须带上「上次的天气」，这是本轮对「旧数据必须看得出来」的落实点。
     *
     * @param weather 天气对象，可为 null
     * @param nowMs   当前时刻
     * @param expired 是否已过期（调用方算好，避免同一句判据算两遍）
     * @return 该行文案；空态返回空串
     */
    private static String ageLine(Weather weather, long nowMs, boolean expired) {
        WeatherSourceText.Status status = WeatherSourceText.statusOf(weather);
        if (status == WeatherSourceText.Status.EMPTY) {
            return "";
        }
        if (expired) {
            return WeatherAgeText.EXPIRED;
        }
        String source = WeatherSourceText.of(status);
        if (status != WeatherSourceText.Status.CACHE) {
            return source;
        }
        String age = WeatherAgeText.of(weather.fetchedAtMs, nowMs);
        return age.isEmpty() ? source : source + AGE_SEPARATOR + age;
    }

    /**
     * 过期态压暗：只压「数据」那一层，不压年龄标注。
     *
     * <p>实现上分别压数值段、城市胶囊里的城市名与状态胶囊——它们各自是读数；
     * 年龄标注是说明，保持全亮，否则整卡灰成一片时连「为什么灰」都读不到。
     */
    private void applyExpiredDim(boolean expired) {
        float alpha = expired ? EXPIRED_ALPHA : NORMAL_ALPHA;
        setAlpha(valueRow, alpha);
        setAlpha(tvCity, alpha);
        setAlpha(weatherStateBox, alpha);
    }

    /** 空视图跳过；入参 null 时不动作（布局缺件不该让整次刷新失败）。 */
    private static void setAlpha(View view, float alpha) {
        if (view != null) {
            view.setAlpha(alpha);
        }
    }

    /** 空视图跳过；入参 null 时不动作（布局缺件不该让整次刷新失败）。 */
    private void applyVisibility(View view, boolean visible) {
        if (view != null) {
            view.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 卡内时钟写一次。
     *
     * 默认时区缓进自己的 {@code Calendar}，用户改系统时区之后它不会自己跟上——卡内时钟
     * 会一直停在旧时区，与大字时钟差好几个小时。
     */
    public void refreshClock() {
        long nowMs = System.currentTimeMillis();
        if (tvClock != null) {
            tvClock.setText(ClockFormat.format(timeFormat, nowMs));
        }
        if (tvDateWeek != null) {
            tvDateWeek.setText(ClockFormat.format(dateFormat, nowMs));
        }
    }

    /**
     * 日夜主题切换：日间档为浅色档（默认），夜间档保持深色。
     *
     * 版式重排、磁贴重建都会推同一档；每次都重设一遍背景与十处字色，等于把
     * {@code setBackground} 的重建代价与整棵树的重绘白白付好几遍。</p>
     */
    public void setDayNightMode(int dayNightMode) {
        this.dayNightMode = dayNightMode;
        boolean day = DayNightHelper.isDayMode(dayNightMode);
        if (paletteApplied && day == this.day) {
            return;                    // 档没变：整条上色链一次都不走
        }
        this.day = day;
        // 本卡的上色只在这一次进来时发生（init 里不预刷文字色，全靠布局的静态值），
        // 所以玻璃也必须在这里贴——paletteApplied 保证第一次一定走完整条链。
        paletteApplied = true;
        if (chrome != null && chrome.isSoftGlassLook()) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        if (chrome != null) {
            chrome.setNight(!day);                // 只换引用，不重建 drawable
        }
        PagePanelStyle.applyGlassBackground(contentRoot, !day);   // 玻璃只盖一层背景，开关关时零动作
        applyColor(tvClock, day ? R.color.text_primary_light : R.color.fg_night);
        applyColor(tvDateWeek, day ? R.color.text_secondary_light : R.color.fg_secondary_night);
        applyColor(tvTemp, day ? R.color.text_primary_light : R.color.fg_night);
        applyColor(tvCity, day ? R.color.text_primary_light : R.color.fg_night);
        // 天气描述：夜间档用强调绿；日间档必须换深一档的 accent_day——
        applyColor(tvWeatherSky, day ? R.color.accent_day : R.color.accent);
        applyColor(tvAqi, day ? R.color.text_muted_light : R.color.muted_fg_night);
        // 空态提示压在玻璃底 + 用户自选壁纸上，弱化色（#8A8A8A）实测几乎读不出来，
        // 因此它与城市标签同一档（主文字色）。它是空态里的唯一一句话，看得清比「低调」重要
        applyColor(tvEmpty, day ? R.color.text_primary_light : R.color.fg_night);
        // 布局里写死的深字在夜间档是深字压深底（实测 1.11:1）。
        applyColor(btnWeatherDetailText, day ? R.color.text_primary_light : R.color.fg_night);
        // 年龄标注的颜色跟着「是否过期」走，过期档是警示色而不是弱化色，因此重算一次
        applyAge(weather);
    }

    /** 空视图跳过，避免布局缺件时空指针。 */
    private void applyColor(TextView view, int colorRes) {
        if (view == null) return;
        view.setTextColor(getResources().getColor(colorRes));
        if (view == tvEmpty) syncEmptyIconInk();
    }

    /**
     *
     * @return 卡片底所在的视图；布局缺件时返回 null
     */
    public View glassSurface() {
        return contentRoot;
    }

    /**
     *
     * @return 温度视图（卡内最大的一处读数）；布局缺件时返回 null
     */
    public TextView primaryText() {
        return tvTemp;
    }

    /**
     *
     * <p><b>为什么不能只兜底「最大的一处」</b>：实测里最先读不清的恰恰不是大数字，
     * 而是那些小一号的——「联网后自动获取天气」（空态提示）、「车载天气」（城市）、
     * 「详情」（按钮字）、「离线」（徽章）。它们与温度是同一档主文字色，
     * 兜底漏掉哪一处，那一处就还是黑字压深卡面（实测 2.05:1）。
     *
     * @return 主文字视图列表（可能为空列表；布局缺件的那些自动跳过）
     */
    public List<TextView> primaryTexts() {
        List<TextView> out = new ArrayList<TextView>();
        addIfPresent(out, tvTemp);
        addIfPresent(out, tvEmpty);
        addIfPresent(out, tvCity);
        addIfPresent(out, tvClock);
        addIfPresent(out, btnWeatherDetailText);
        addIfPresent(out, tvWeatherSky);
        return out;
    }

    /** 往列表里加一个非空的视图（布局缺件时跳过，不塞 null 进去）。 */
    private static void addIfPresent(List<TextView> out, TextView view) {
        if (view != null) {
            out.add(view);
        }
    }

    /**
     * 空态提示（主文字档）：它是空态里的唯一一句话，看得清比「低调」重要。
     *
     * <p>实拍里它是最容易读不清的一处——空态时卡里没有别的内容，
     * 它就压在壁纸最花的那一块上。登记给 {@link CardBackdropHost} 一起兜底。
     *
     * @return 空态提示视图；布局缺件时返回 null
     */
    public TextView emptyText() {
        return tvEmpty;
    }

    /**
     *
     * <p>弱文字档（{@code sg_text_muted_*}）是按白底调的；照片壁纸上卡片底是中灰，
     * 那一档压上去低于次文字的 3.0 门槛（实测 2.61:1）。
     * 登记给 {@link CardBackdropHost}，由宿主按可读性底线兜底。
     *
     * @return 弱文字视图；布局缺件时返回 null
     */
    public TextView secondaryText() {
        return tvAqi;
    }

    @Override
    public boolean isSoftGlassLook() {
        return chrome != null && chrome.isSoftGlassLook();
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (chrome != null) chrome.setBackdrop(alpha, blurredBase);
        if (ivEmptyIcon != null) post(this::syncEmptyIconInk);
    }

    private void syncEmptyIconInk() {
        if (ivEmptyIcon != null && tvEmpty != null) ivEmptyIcon.setColorFilter(tvEmpty.getCurrentTextColor());
    }

    /**
     *
     * <p>布局缺件时静默跳过——徽章是装饰性的，缺一枚不该让整张卡崩。
     *
     * @param viewId   胶囊的视图 id
     * @param drawable 底 drawable 资源 id（按档）
     */
    private void applySoftGlassBadge(int viewId, int drawable) {
        View badge = findViewById(viewId);
        if (badge != null) {
            badge.setBackgroundResource(drawable);
        }
    }


    /**
     * 切到 柔和玻璃 外观：近透明玻璃底 + 柔和玻璃 三档文字（按档）。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        SoftGlassCardLook.applySoftGlassLook(contentRoot, chrome, mode);
        Resources res = getResources();
        // 旧底 bg_badge_capsule 的填充是 badge_bg_normal（蓝 15% #2638BDF8），
        // 实拍量到徽章底 (223,244,254) 明显偏蓝 —— 那是「蓝强调」体系的残留，
        // 与「主题面纯黑白」冲突（派单 §2.4）。
        int badge = SoftGlassScheme.badgeCapsuleRes(mode);
        applySoftGlassBadge(R.id.ll_weather_city, badge);
        applySoftGlassBadge(R.id.ll_weather_state, badge);
        SoftGlassCardLook.applyText(tvClock, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvTemp, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvCity, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvDateWeek, res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        SoftGlassCardLook.applyText(tvWeatherSky, res, SoftGlassScheme.ROLE_ACCENT, mode);
        SoftGlassCardLook.applyText(tvAqi, res, SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        // 空态提示是空态里的唯一一句话，看得清比「低调」重要：走主文字档。
        SoftGlassCardLook.applyText(tvEmpty, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        syncEmptyIconInk();
        // 夜间档成了深字压深底，实测 1.11:1）。
        SoftGlassCardLook.applyText(btnWeatherDetailText, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        // 年龄标注的颜色跟着「是否过期」走，过期档是警示色而不是弱化色，因此重算一次
        applyAge(weather);
    }
}
