package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.weather.Forecast;
import com.lykeke.launcher.weather.Weather;

import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 天气详情页（UI 表现层，D-6）。
 *
 * <p>四段纵向版面：城市名 → 当前详情（温度 / 天空 / 空气质量 / 位置）→
 * 「未来 7 天」列表 → 底部「返回」。版式照 {@link AboutPage} 的既有无触摸屏范式：
 * 滚动区里每一行都可聚焦，方向键逐行走，底部按钮可聚焦，确认键回调宿主关页。
 *
 * <p><b>纯本地绘制</b>：不发网络请求、不读 {@code PackageManager}、不 import {@code net/}。
 * 数据全部由宿主把已经拿到的 {@link Weather} 传进来——桌面那份天气对象只拉一次，
 * 详情页不重复拉，避免车机上开一次页面就多两次 HTTP。
 *
 * <p><b>文案口径</b>：天空继续用 {@link Weather#wmoSky(int)}（全工程唯一一份「码 → 中文」映射，
 * 本页不另写一套）；日期只显示 {@code M月D日}、不带星期。预报为空时只显示一行「暂无预报」，
 * 不铺空列表骨架。文案全部走 {@code strings.xml}，本类不内联中文。
 *
 * <p><b>只读</b>：没有任何可写入口，确认键落在预报行上不做事；本页零动效
 * （动效红线优先，见 {@code docs/动效层架构.md}）。
 */
public class WeatherDetailPage extends LinearLayout {

    /** 预报行内边距（dp），与全屏页各行的行内边距同档。 */
    private static final int ROW_PADDING_DP = 8;

    /** 一天毫秒数：把「无时区日序号」还原成 UTC 日历日。 */
    private static final long DAY_MS = 86_400_000L;

    private final Weather weather;

    private LinearLayout forecastBox;
    private View backButton;

    /**
     * @param host    宿主 Activity，用于取资源与装布局
     * @param weather 已拿到的天气对象；为 null 时按「什么都没有」渲染，不崩
     * @param onClose 底部「返回」的回调；为 null 时按钮隐藏，由返回键兜底
     */
    public WeatherDetailPage(Activity host, Weather weather, View.OnClickListener onClose) {
        super(host);
        this.weather = weather;
        setOrientation(VERTICAL);
        LayoutInflater.from(host).inflate(R.layout.page_weather_detail, this, true);
        forecastBox = (LinearLayout) findViewById(R.id.ll_weather_forecast);
        backButton = findViewById(R.id.btn_weather_page_back);
        renderCity();
        renderCurrent();
        renderForecast();
        applyDayNightChrome();
        bindClose(onClose);
        bindFocusChain();
    }

    private void applyDayNightChrome() {
        boolean night = PageNightMode.isNight();
        PageTextPalette.apply(this, night);
        LocalTextBackdrop.applyFrostedGlass(this, night, true, null);
    }

    // ---------------- 渲染 ----------------

    /** 标题行：城市名；读不到城市时退回页面标题，不显示空白标题。 */
    private void renderCity() {
        TextView city = (TextView) findViewById(R.id.tv_weather_page_city);
        if (city == null) {
            return;
        }
        String name = weather == null || weather.city == null ? "" : weather.city.trim();
        city.setText(name.isEmpty() ? getString(R.string.weather_detail_title) : name);
    }

    /** 当前详情四行：温度 / 天空 / 空气质量 / 位置，各分项独立降级。 */
    private void renderCurrent() {
        TextView current = (TextView) findViewById(R.id.tv_weather_page_current);
        if (current != null) {
            current.setText(currentText());
        }
    }

    /**
     * 三段兜底（车机 → 公网 → 缓存）各自的文案出口。
     *
     * 「悄悄说谎」的地方就是这里——凑不出的分项必须<b>整行让位</b>，绝不许画一个
     * {@code --} 或 {@code 0°} 冒充读数。抽出来之后七种输入可以在 JVM 上逐格验，
     * 不必起 Android 运行时。
     *
     * <p><b>降级口径</b>：
     * <ol>
     *   <li>{@code weather == null} → 整段「暂无天气数据」（不编造）；</li>
     *   <li>温度缺项 → 不出现温度行；天空为空 → 不出现天空行；
     *       AQI 不可用 → 不出现空气质量行（{@code 0} 是合法读数，只有哨兵才跳）；</li>
     *   <li>位置永远有兜底：没有城市名时用两位小数经纬度；</li>
     *   <li>四项全都凑不出 → 仍给「暂无天气数据」，不留空白面板。</li>
     * </ol>
     *
     * @param weather    天气对象，允许为 null
     * @param strings    文案出口（生产实现取 R.string；单测传替身）
     * @return 整段详情文案，永不为 null
     */
    static String currentText(Weather weather, TextSource strings) {
        if (weather == null) {
            return strings.empty();
        }
        StringBuilder sb = new StringBuilder();
        if (weather.tempC != null) {
            appendLine(sb, strings.temp(String.valueOf(Math.round(weather.tempC.doubleValue()))));
        }
        if (weather.sky != null && !weather.sky.isEmpty()) {
            appendLine(sb, strings.sky(weather.sky));
        }
        if (weather.hasAqi()) {
            appendLine(sb, strings.aqi(String.valueOf(weather.aqi), Weather.aqiText(weather.aqi)));
        }
        String location = locationText(weather);
        if (!location.isEmpty()) {
            appendLine(sb, strings.location(location));
        }
        return sb.length() == 0 ? strings.empty() : sb.toString();
    }

    /**
     * 位置行文案：有城市名就用城市名，否则用两位小数经纬度（够定位，也不留精确轨迹）。
     *
     * @param weather 天气对象，允许为 null
     * @return 位置文案；{@code null} 天气返回空串
     */
    static String locationText(Weather weather) {
        if (weather == null) {
            return "";
        }
        if (weather.city != null && !weather.city.trim().isEmpty()) {
            return weather.city.trim();
        }
        return String.format(Locale.US, "%.2f, %.2f", weather.latitude, weather.longitude);
    }

    /**
     * 预报清单：宿主可能传 null 天气或空列表，这里收成「一定非 null」。
     *
     * @param weather 天气对象，允许为 null
     * @return 预报清单，永不为 null
     */
    static List<Forecast> forecastRows(Weather weather) {
        if (weather == null || weather.daily == null) {
            return Collections.emptyList();
        }
        return weather.daily;
    }

    /**
     * 单天温度文案：{@code NaN} 显示占位符，<b>不显示 0°</b>。
     *
     * @param tempC 温度；{@code NaN} 表示缺项
     * @param placeholder 缺项时的占位文案
     * @return 文案，非 null
     */
    static String tempText(double tempC, String placeholder) {
        return Double.isNaN(tempC) ? placeholder : String.valueOf(Math.round(tempC));
    }

    /**
     * 单天预报行文案：{@code 日期 · 天空 · 最高° / 最低°}。
     *
     * <p>天气码未知时用「天气未知」，温度缺项时各自用占位符；
     * <b>日期那一格永远有值</b>（日期不可用的条目在解析阶段已被丢掉）。
     *
     * @param one       单天预报
     * @param strings   文案出口
     * @return 行文案，非 null
     */
    static String rowText(Forecast one, TextSource strings) {
        if (one == null) {
            return "";
        }
        String sky = one.skyCode == Forecast.SKY_UNKNOWN
                ? strings.noSky() : Weather.wmoSky(one.skyCode);
        return strings.row(dayText(one.epochDay, strings), sky,
                tempText(one.tempMaxC, strings.placeholder()),
                tempText(one.tempMinC, strings.placeholder()));
    }

    /**
     * 天数序号 → {@code M月D日}。
     *
     * <p>{@code epochDay} 是「无时区的日序号」，这里按 <b>UTC</b> 还原成同一日历日再取月与日，
     * 不用默认时区——否则 UTC+8 以西的车机会把日期推前一天。
     *
     * @param epochDay 无时区日序号
     * @param strings  文案出口
     * @return 日期文案，非 null
     */
    static String dayText(long epochDay, TextSource strings) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.CHINA);
        calendar.clear();
        calendar.setTimeInMillis(epochDay * DAY_MS);
        return strings.day(calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH));
    }

    /**
     * 文案出口：把 {@code R.string} 的取值收成一个可替换的最小面。
     *
     * <p><b>为什么要这一层</b>：本页所有文案都经 {@code Resources} 取值，
     * 而 {@code Resources} 在纯 JVM 上取不到——挡住这一层，上面四条判据就一条都测不了。
     * 生产实现 {@link ResourceTextSource} 只做 {@code context.getString(...)}，
     * 逻辑一行不在它里面。
     */
    interface TextSource {
        /** 缺项占位符（{@code card_row_placeholder}）。 */
        String placeholder();

        /** 「暂无天气数据」。 */
        String empty();

        /** 「天气未知」。 */
        String noSky();

        /** 温度行。 */
        String temp(String value);

        /** 天空行。 */
        String sky(String value);

        /** 空气质量行。 */
        String aqi(String value, String grade);

        /** 位置行。 */
        String location(String value);

        /** 单天预报行。 */
        String row(String day, String sky, String max, String min);

        /** 日期 「M月D日」。 */
        String day(int month, int day);
    }

    /** 生产实现：全部转给 {@code Context.getString}，不做任何判断。 */
    private static final class ResourceTextSource implements TextSource {
        private final Context context;

        ResourceTextSource(Context context) {
            this.context = context;
        }

        @Override
        public String placeholder() {
            return get(R.string.card_row_placeholder);
        }

        @Override
        public String empty() {
            return get(R.string.weather_detail_empty);
        }

        @Override
        public String noSky() {
            return get(R.string.weather_detail_no_sky);
        }

        @Override
        public String temp(String value) {
            return context == null ? "" : context.getString(R.string.weather_detail_temp, value);
        }

        @Override
        public String sky(String value) {
            return context == null ? "" : context.getString(R.string.weather_detail_sky, value);
        }

        @Override
        public String aqi(String value, String grade) {
            return context == null ? "" : context.getString(R.string.weather_detail_aqi, value, grade);
        }

        @Override
        public String location(String value) {
            return context == null ? "" : context.getString(R.string.weather_detail_location, value);
        }

        @Override
        public String row(String day, String sky, String max, String min) {
            return context == null ? ""
                    : context.getString(R.string.weather_detail_row, day, sky, max, min);
        }

        @Override
        public String day(int month, int day) {
            return context == null ? "" : context.getString(R.string.weather_detail_day, month, day);
        }

        private String get(int resId) {
            return context == null ? "" : context.getString(resId);
        }
    }

    /** 当前详情的整段文案；任何一项读不到就不显示该项，不编造数值。 */
    private String currentText() {
        return currentText(weather, new ResourceTextSource(getContext()));
    }

    /** 位置行：有城市名就显示城市，否则用经纬度（粗到 2 位小数，够定位也不留精确轨迹）。 */
    private String locationText() {
        return locationText(weather);
    }

    /** 「未来 7 天」列表：一条一行；空表时只留一行「暂无预报」，不铺空骨架。 */
    private void renderForecast() {
        if (forecastBox == null) {
            return;
        }
        forecastBox.removeAllViews();
        List<Forecast> daily = forecastRows();
        if (daily.isEmpty()) {
            forecastBox.addView(emptyRow());
        } else {
            for (Forecast one : daily) {
                forecastBox.addView(forecastRow(one));
            }
        }
        bindFocusChain();
    }

    /** 预报清单：宿主可能传 null 天气或空列表，这里收成「一定非 null」。 */
    private List<Forecast> forecastRows() {
        return forecastRows(weather);
    }

    /** 空态行：纯文本、可聚焦（保持方向键遍历连续），确认键不做事。 */
    private TextView emptyRow() {
        TextView row = new TextView(getContext());
        row.setText(R.string.weather_detail_no_forecast);
        row.setTextColor(getResources().getColor(R.color.muted_fg));
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setPadding(rowPaddingPx(), rowPaddingPx(), rowPaddingPx(), rowPaddingPx());
        return row;
    }

    /**
     * 单天预报行：{@code 日期 · 天空 · 最高° / 最低°}。
     *
     * <p>天气码与温度都可能未知，各自降级；日期不可用的条目在解析阶段已被丢弃。
     * 行可聚焦但确认键不做事——本页只读。
     */
    private TextView forecastRow(Forecast one) {
        TextView row = new TextView(getContext());
        row.setText(rowText(one));
        boolean night = PageNightMode.isNight();
        row.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setSingleLine(true);
        row.setBackgroundResource(night ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector);
        row.setFocusable(true);
        row.setPadding(rowPaddingPx(), rowPaddingPx(), rowPaddingPx(), rowPaddingPx());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.page_row_gap);
        row.setLayoutParams(lp);
        return row;
    }

    /** 行文案：日期固定显示，天空与温度各自可能缺项。 */
    private String rowText(Forecast one) {
        return rowText(one, new ResourceTextSource(getContext()));
    }

    /**
     * 天数序号 → {@code M月D日}。
     *
     * <p>{@code epochDay} 是「无时区的日序号」，这里按 UTC 还原成同一日历日再取月与日，
     * 不用默认时区——否则 UTC+8 以西的车机会把日期推前一天。
     */
    private String dayText(long epochDay) {
        return dayText(epochDay, new ResourceTextSource(getContext()));
    }

    /** 温度文案：NaN 显示占位符，不显示 0°。 */
    private String tempText(double tempC) {
        return tempText(tempC, getString(R.string.card_row_placeholder));
    }

    // ---------------- 交互 ----------------

    /** 底部「返回」：无回调时隐藏按钮，焦点仍留在预报行上。 */
    private void bindClose(View.OnClickListener onClose) {
        if (backButton == null) {
            return;
        }
        if (onClose == null) {
            backButton.setVisibility(GONE);
            return;
        }
        backButton.setOnClickListener(onClose);
    }

    /**
     * 进页把焦点放到首行，并把焦点关在本页之内：旋钮一进来就有落点。
     *
     * <p><b>必须等挂上去之后再请求</b>：本页是刚 {@code addView} 进 overlay 的，
     * 那一刻还没 attach、也没测量过，直接 {@code requestFocus()} 会返回 false，
     * 焦点留在被盖住的桌面上——无触摸屏车机上表现就是「开了页，旋钮按下去动的还是背后那张卡」。
     * 未 attach 时投递一次重试。
     */
    public void requestInitialFocus() {
        if (!isAttachedToWindow()) {
            post(new Runnable() {
                @Override
                public void run() {
                    requestInitialFocus();
                }
            });
            return;
        }
        // 本页根容器自己不抢焦点：先 setFocusable(true) + requestFocus() 会让根变成焦点黑洞，
        // 方向键冒泡到 overlay、本页的 focusSearch 不被调用，UP / DOWN 都再也动不了
        // 直接请求子行即可把焦点从背后的桌面收进本页，且不留吃按键的根节点
        // （与 ui/RecentTaskPage#focusRow 同一口径）。
        //
        // 落点可能是「返回」按钮（clickable + onClickListener），补 touchFocus 会把
        // 它变成点不动的可点条目（framework：View.onTouchEvent 的 focusTaken 分支）。
        // requestFocusFromTouch() 先退出 touch mode 再请求，正好消掉「touch mode 下
        // requestFocus 返回 false」这个前提。
        View target = firstFocusTarget();
        if (target == null) {
            return;
        }
        target.requestFocusFromTouch();
    }

    /**
     * 接方向键链条：预报第 0 行（顶，UP 自指封顶）→ … → 第 n 行 → 底部「返回」（底，DOWN 自指）。
     *
     * <p>中间是 {@code focusable=false} 的 {@link android.widget.ScrollView}，几何焦点搜索会先命中它，
     * 本页 {@link #focusSearch} 只做「页内绕行 + 拦住页外」，行序仍依赖几何搜索结果。
     * 这里把 {@code nextFocus*} 显式钉死，链序不再依赖几何。
     *
     * <p>每次重建预报行后都要重接一次：行是动态造出来的，新行默认没有 id，不重接就接不上。
     */
    private void bindFocusChain() {
        FocusChain.link(this, firstFocusTarget(), backButton);
    }

    /** 首个可聚焦落点：有预报就落第一行，否则落「返回」。null 表示两者都没建出来。 */
    private View firstFocusTarget() {
        if (forecastBox != null && forecastBox.getChildCount() > 0) {
            return forecastBox.getChildAt(0);
        }
        return backButton;
    }

    /**
     * 焦点边界：本页是盖在桌面上的只读页，方向键一律不许跑到背后的磁贴上。
     *
     * <p><b>为什么必须在 {@code focusSearch} 上拦</b>：桌面磁贴同样可聚焦，本页最末一行按 DOWN 时
     * 系统会顺着几何位置继续向外搜，直接搜到背后的 {@code card_weather_wallpaper}——
     * 实测就是这样「在详情页里按方向键，动的却是背后的桌面」。父容器（overlay）不能改
     * （音乐页共用它，改了音乐页行为就变），所以在页面自己这一层收口。
     *
     * <p><b>页内循环</b>：向外搜到页外时，向下绕回页内首行、向上绕回页内末行，
     * 于是 DOWN 一定走得到「返回」按钮，再按一次回到首行——旋钮不会卡死在某一行上，
     * 也不会把焦点漏给桌面。
     *
     * @param focused   当前焦点视图，可为 null
     * @param direction 搜索方向，取值见 {@link View#FOCUS_DOWN} 等
     * @return 页内目标；整页没有任何可聚焦行时返回当前焦点（不动）
     */
    @Override
    public View focusSearch(View focused, int direction) {
        View found = super.focusSearch(focused, direction);
        if (found != null && isInsidePage(found)) {
            return found;
        }
        View wrap = direction == FOCUS_UP ? lastFocusableRow() : firstFocusableRow();
        return wrap != null ? wrap : (focused == null ? this : focused);
    }

    /** 页内首个可聚焦行（预报为空时是「暂无预报」那一行）。 */
    private View firstFocusableRow() {
        if (forecastBox != null && forecastBox.getChildCount() > 0) {
            return forecastBox.getChildAt(0);
        }
        return backButton;
    }

    /** 页内末个可聚焦行：「返回」按钮；没有按钮时退回首行。 */
    private View lastFocusableRow() {
        if (backButton != null && backButton.getVisibility() == VISIBLE) {
            return backButton;
        }
        return firstFocusableRow();
    }

    /** 是否为本页之内的视图（含自身）。 */
    private boolean isInsidePage(View view) {
        View current = view;
        while (current != null) {
            if (current == this) {
                return true;
            }
            current = current.getParent() instanceof View ? (View) current.getParent() : null;
        }
        return false;
    }

    private int rowPaddingPx() {
        return Math.round(ROW_PADDING_DP * getResources().getDisplayMetrics().density);
    }

    private String getString(int resId) {
        Context context = getContext();
        return context == null ? "" : context.getString(resId);
    }

    private String getString(int resId, Object... args) {
        Context context = getContext();
        return context == null ? "" : context.getString(resId, args);
    }

    /** 追加一行；首行不加换行符。 */
    private static void appendLine(StringBuilder sb, String line) {
        if (line == null || line.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('\n');
        }
        sb.append(line);
    }
}
