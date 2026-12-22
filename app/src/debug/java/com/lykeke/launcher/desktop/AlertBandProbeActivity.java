package com.lykeke.launcher.desktop;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.HvacController;
import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.tire.TireAlertSource;
import com.lykeke.launcher.tire.TireModel;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.WallpaperBlur;
import com.lykeke.launcher.wallpaper.WallpaperBitmaps;

/**
 * 告警浮层带的取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>为什么要有这一页</b>：告警带此前只有几何单测（{@code AlertBandGeometryTest} 等），
 * <b>零像素证据</b>——「这条带在车机上到底长什么样、有多宽多高、状态点几号字」从来没被拍过。
 * 这一页把真实的那条带摆出来，让项目经理在 API 22 / API 28 上各拍日夜四态并量像素。
 *
 * <p><b>走的是真实数据链路，不伪造</b>：
 * <pre>
 *   TireModel.applyReadings(真实压力读数)      ← 真实读数
 *        └─ CardStateMapper.classifyTire       ← 唯一的阈值判定（取证页不写阈值）
 *   TireAlertSource.sample(nowMs)             ← 判 warn / danger / 不浮
 *   AlertAggregator.refresh(nowMs)            ← 唯一的仲裁点（优先级 / 滞回 / 最短显示）
 *   AlertBandView.bind(state)                 ← 真实渲染（AlertBandView 是生产类本身）
 * </pre>
 * 取证页<b>没有一行</b>自己判级、自己拼文案、自己 setText——
 * 文案由 {@link TireAlertTexts}（生产类）从 {@code strings.xml} 取，
 * 等级由 {@code CardStateMapper} 判，仲裁由 {@link AlertAggregator} 做。
 * 「没有告警」与「离线」两态取的是聚合器<b>真的</b>返回 {@link AlertState#none()}，
 * 于是 {@link AlertBandTouch} 把带置 GONE——这正是 §4A.9「带永不出现」的实现形态。
 *
 * <p><b>页面构成</b>：页根底（纯色页根底 / 可选真壁纸）+ 顶部状态说明 + <b>真 Dock</b>
 * + <b>真告警带</b>。带的位置用 {@link AlertBandGeometry} 按 Dock 的<b>实测矩形</b>算
 * （与生产 {@code AlertBandHost#layoutUnder} 同一份几何、同一份公式），
 * 因此「同宽 / 贴住 / 同高 / 间隙 0dp」这四条在图上就是可量的。
 *
 * <p><b>为什么默认不铺壁纸</b>：量的那几张要「看清带在哪」，
 * 纯色页根底上带的白玻璃底（白 10%）与白底同色、只有 1dp 发丝边与状态点看得出来——
 * 而状态点（{@code sg_status_warn} / {@code sg_status_danger}）是<b>全站仅有的两支彩色</b>，
 * 在纯色底上是唯一能精确定位的像素。铺壁纸的那几张（{@code --ez wallpaper true}）
 * 拍的是观感（带压在照片上的真实样子），两者分工明确。
 *
 * <p><b>启动</b>：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.desktop.AlertBandProbeActivity \
 *     --es state danger --ez night false
 * adb shell am start -n com.lykeke.launcher/.desktop.AlertBandProbeActivity \
 *     --es state warn --ez night true
 * adb shell am start -n com.lykeke.launcher/.desktop.AlertBandProbeActivity \
 *     --es state danger --ez night false --ez wallpaper true
 * </pre>
 * 参数：{@code --es state} 取 {@code danger} / {@code warn} / {@code none} / {@code offline}；
 * {@code --ez night} 切夜间档；{@code --ez wallpaper true} 把真壁纸铺在底下。
 */
public class AlertBandProbeActivity extends ImmersiveActivity {

    /** 日夜档开关。 */
    private static final String EXTRA_NIGHT = "night";

    /** 状态选择：danger / warn / none / offline。 */
    private static final String EXTRA_STATE = "state";

    /** 是否把真壁纸铺在底下（观感对照用；默认纯色页根底，量像素用）。 */
    private static final String EXTRA_WALLPAPER = "wallpaper";

    /** 期望宽（px）的命令行键。 */
    private static final String EXTRA_EXPECT_W = "expectW";

    /** 期望高（px）的命令行键。 */
    private static final String EXTRA_EXPECT_H = "expectH";

    /** 日志标签（实拍脚本按它抓几何真值）。 */
    private static final String TAG = "R224Band";

    /** 状态名：危险（胎压 1.5 bar，低于危险下限 1.8）。 */
    private static final String STATE_DANGER = "danger";

    /** 状态名：警告（胎压 2.9 bar，高于正常上限 2.8）。 */
    private static final String STATE_WARN = "warn";

    /** 状态名：无告警（四轮都在正常区）。 */
    private static final String STATE_NONE = "none";

    /** 状态名：离线（四轮都没有读数）。 */
    private static final String STATE_OFFLINE = "offline";

    /** 取证窗口应有的宽（px）：默认 1280。 */
    private static final int EXPECTED_WIDTH = 1280;

    /** 取证窗口应有的高（px）：默认 768。 */
    private static final int EXPECTED_HEIGHT = 768;

    /**
     * 期望宽（px）；可由 {@code --es expectW} 覆盖。
     *
     * <p><b>为什么加这一条</b>：本轮要把模拟器精确调到目标车机的三档屏
     * （1024×600 / 1080×600 / 1280×720 @160dpi）各拍一轮。尺寸自检条原来把
     * 1280×768 写死，于是三档里两档都会顶一条「本张图不作验收依据」的红字——
     * 那条红字本身是<b>假的</b>（窗口是对的，错的是这份页面的默认值）。
     * 改成可由命令行覆盖，默认值不变，别的轮次照旧。
     *
     * <p><b>传的是整数 extras，所以命令行键是 {@code --ei} 不是 {@code --es}</b>——
     * 写成 {@code --es} 会被系统当成字符串塞进来，
     * {@code getInt} 读不到就退回默认值（第一版就踩了这个坑，三档全顶了红字）。
     */
    private int expectedWidth = EXPECTED_WIDTH;

    /**
     * 期望高（px）；可由 {@code --es expectH} 覆盖（口径同 {@link #expectedWidth}）。
     */
    private int expectedHeight = EXPECTED_HEIGHT;

    /** 取证窗口应有的密度（dpi）：目标车机是 160dpi（1dp = 1px）。 */
    private static final int EXPECTED_DENSITY = 160;

    /**
     * 四态的真实压力读数（bar，顺序 左前 / 右前 / 左后 / 右后）。
     *
     * <p>每组只让<b>右后</b>一轮异常，其余三轮在正常区（2.4 bar），
     * 于是 {@code summaryLevel()} 汇总出来正好是对应那一档。
     * 阈值不在这里写——{@code CardStateMapper.classifyTire} 用的是出厂阈值
     * （危险 &lt;1.8 / 警告 &lt;2.0 / 正常 ≤2.8 / 警告 ≤3.0）。
     */
    private static final float[] READINGS_DANGER = {2.4f, 2.4f, 2.4f, 1.5f};
    private static final float[] READINGS_WARN = {2.4f, 2.4f, 2.4f, 2.9f};
    private static final float[] READINGS_NORMAL = {2.4f, 2.4f, 2.4f, 2.4f};
    private static final float[] READINGS_OFFLINE = {
            Float.NaN, Float.NaN, Float.NaN, Float.NaN};

    /** 当前是不是夜间档。 */
    private boolean night;

    /** 请求的状态名（日志与截图标注用；判定不靠它）。 */
    private String requested = STATE_DANGER;

    /** 根容器（桌面浮层的等价物：带与 Dock 都是它的子视图）。 */
    private FrameLayout root;

    /** 真 Dock（生产类本身，量「带与 Dock 的间距」要靠它）。 */
    private DockBarView dock;

    /** 真告警带（生产类本身）。 */
    private AlertBandView band;

    /** 聚合器给出的那一条（{@link AlertState#none()} 表示带不存在）。 */
    private AlertState state = AlertState.none();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle extras = getIntent() == null ? null : getIntent().getExtras();
        night = extras != null && extras.getBoolean(EXTRA_NIGHT, false);
        requested = extras == null ? STATE_DANGER : extras.getString(EXTRA_STATE, STATE_DANGER);
        boolean wallpaper = extras != null && extras.getBoolean(EXTRA_WALLPAPER, false);
        if (extras != null) {
            expectedWidth = extras.getInt(EXTRA_EXPECT_W, EXPECTED_WIDTH);
            expectedHeight = extras.getInt(EXTRA_EXPECT_H, EXPECTED_HEIGHT);
        }

        state = buildState(requested);

        root = new FrameLayout(this);
        root.setBackgroundColor(getResources().getColor(
                night ? R.color.sg_page_bg_night : R.color.sg_page_bg_day));
        if (wallpaper) {
            addWallpaper(root);
        } else {
            // 不铺壁纸时把模糊位图清掉：字色那条链靠它取样，采不到才走「按档兜底」。
            // 取证页这一页没有壁纸视图，不清的话会拿到别处留下的旧模糊底，字色就不可预期了。
            WallpaperBlur.clear();
        }
        root.addView(buildHeader(), headerParams());

        dock = new DockBarView(this);
        root.addView(dock, dockParams());
        dock.setSoftGlassLook(night ? 1 : 0);
        dock.setQuickActions(NavBarController.getInstance(this));
        dock.bindClimate(ClimateModel.getInstance(this), HvacController.getInstance(this));
        dock.bindMedia(null);

        band = new AlertBandView(this);
        band.applyDayNightMode(night ? 1 : 0);
        band.bind(state);
        AlertBandTouch.applyTo(band, state.isAlarm());
        root.addView(band, bandParams());

        root.addView(buildSizeBanner(), bannerParams());
        setContentView(root);
        root.post(new Runnable() {
            @Override
            public void run() {
                layoutBandUnderDock();
                logGeometry();
            }
        });
    }

    // ---------------- 数据链路 ----------------

    /**
     * 走真实链路拿那一条告警。
     *
     * @param name 状态名（danger / warn / none / offline）
     * @return 聚合器给出的状态；无告警时是 {@link AlertState#none()}
     */
    private AlertState buildState(String name) {
        TireModel model = new TireModel();
        model.applyReadings(readingsOf(name), System.currentTimeMillis());
        TireAlertTexts texts = new TireAlertTexts(CardTextSource.of(getResources()),
                CardStateMapper.UNIT_BAR);
        // 独立的聚合器实例：取证页不碰进程内那个单例，免得污染桌面那条链。
        // **类与判据完全相同**——register / refresh / current 走的都是生产代码路径。
        AlertAggregator aggregator = new AlertAggregator();
        aggregator.register(new TireAlertSource(model, texts));
        aggregator.refresh(System.currentTimeMillis());
        return aggregator.current();
    }

    /** 状态名 → 那组真实压力读数。 */
    private static float[] readingsOf(String name) {
        if (STATE_DANGER.equals(name)) {
            return READINGS_DANGER;
        }
        if (STATE_WARN.equals(name)) {
            return READINGS_WARN;
        }
        if (STATE_OFFLINE.equals(name)) {
            return READINGS_OFFLINE;
        }
        return READINGS_NORMAL;
    }

    // ---------------- 视图 ----------------

    /** 顶部说明：状态名 + 读数 + 链路 + 聚合结果（截图对账时一眼能认出来）。 */
    private View buildHeader() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText(stateName(requested) + " · " + (night ? "夜间档" : "日间档"));
        title.setTextSize(16f);
        title.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY,
                night ? 1 : 0));
        column.addView(title);

        TextView detail = new TextView(this);
        detail.setTextSize(12f);
        detail.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED,
                night ? 1 : 0));
        detail.setText("读数 " + readingsText(requested)
                + "\n链路 TireModel.applyReadings → TireAlertSource.sample → "
                + "AlertAggregator.refresh → AlertBandView.bind"
                + "\n聚合结果 level=" + state.level() + " title=\"" + state.title()
                + "\" detail=\"" + state.detail() + "\" action=" + state.action()
                + "\n带 " + (state.isAlarm()
                ? "出现（AlertBandTouch.applyTo(true)）"
                : "不出现（AlertBandTouch.applyTo(false) → GONE，§4A.9 不画 0.0 bar、不画灰告警）"));
        column.addView(detail);
        return column;
    }

    /** 那一组读数的人话（截图里能对上「哪一轮、几个 bar」）。 */
    private static String readingsText(String name) {
        if (STATE_DANGER.equals(name)) {
            return "左前 2.4 / 右前 2.4 / 左后 2.4 / 右后 1.5 bar";
        }
        if (STATE_WARN.equals(name)) {
            return "左前 2.4 / 右前 2.4 / 左后 2.4 / 右后 2.9 bar";
        }
        if (STATE_OFFLINE.equals(name)) {
            return "四轮全部无读数（NaN → 离线）";
        }
        return "左前 2.4 / 右前 2.4 / 左后 2.4 / 右后 2.4 bar";
    }

    /** 状态名的中文标注。 */
    private static String stateName(String name) {
        if (STATE_DANGER.equals(name)) {
            return "DANGER 危险";
        }
        if (STATE_WARN.equals(name)) {
            return "WARN 警告";
        }
        if (STATE_OFFLINE.equals(name)) {
            return "OFFLINE 离线";
        }
        return "NONE 无告警";
    }

    /** 真壁纸铺底（走生产同一条解码与预模糊链路）。 */
    private void addWallpaper(FrameLayout container) {
        Bitmap bitmap = WallpaperBitmaps.decode(this, 0, dp(EXPECTED_WIDTH), dp(EXPECTED_HEIGHT));
        if (bitmap == null) {
            return;
        }
        WallpaperBlur.prepare(bitmap);
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        container.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 顶部说明的位置：左上角，离屏底那条带远远的，不干扰量像素。 */
    private FrameLayout.LayoutParams headerParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        params.leftMargin = dp(12);
        params.topMargin = dp(8);
        return params;
    }

    /** Dock 的位置：与 {@code activity_launcher.xml} 里那一行同参（12dp 留白 + 底距 + 8dp 内边距）。 */
    private FrameLayout.LayoutParams dockParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                getResources().getDimensionPixelSize(R.dimen.nav_bar_height),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.leftMargin = dp(12);
        params.rightMargin = dp(12);
        params.bottomMargin = getResources().getDimensionPixelSize(R.dimen.nav_bar_margin);
        return params;
    }

    /** 带的初始参数（位置在布局跑完后按 Dock 实测矩形改）。 */
    private FrameLayout.LayoutParams bandParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                getResources().getDimensionPixelSize(R.dimen.nav_bar_height),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.leftMargin = dp(12);
        params.rightMargin = dp(12);
        return params;
    }

    /** 尺寸自检条的位置。 */
    private FrameLayout.LayoutParams bannerParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        return params;
    }

    /**
     * 把带贴到 Dock 上沿。
     *
     * <p><b>与生产同一份几何</b>：{@link AlertBandGeometry#rectOf} 拿 Dock 的<b>实测矩形</b>
     * 算带的矩形（左缘 / 右缘 / 下沿 = Dock 上沿 / 高 = Dock 高），
     * 与 {@code AlertBandHost#layoutUnder} 的四行逐字同口径（间隙取
     * {@link AlertBandGeometry#GAP_DP} = 0dp，§4A.3 第 7 行）。
     */
    private void layoutBandUnderDock() {
        if (dock == null || band == null) {
            return;
        }
        ViewGroup.LayoutParams raw = band.getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams) || root.getWidth() <= 0) {
            return;
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) raw;
        int[] rect = AlertBandGeometry.rectOf(dock.getLeft(), dock.getRight(),
                dock.getTop(), dock.getHeight());
        params.leftMargin = rect[0];
        params.rightMargin = Math.max(0, root.getWidth() - rect[2]);
        params.height = AlertBandGeometry.heightOf(rect);
        params.bottomMargin = Math.max(0, root.getHeight() - rect[3]
                - AlertBandGeometry.GAP_DP);
        band.setLayoutParams(params);
    }

    /** 把几何真值打进 logcat：实拍脚本据此与截图逐像素对账（不靠 dp 推算）。 */
    private void logGeometry() {
        int[] rect = AlertBandGeometry.rectOf(dock.getLeft(), dock.getRight(),
                dock.getTop(), dock.getHeight());
        Log.i(TAG, "R224BAND state=" + stateName(requested) + " visible=" + state.isAlarm()
                + " level=" + state.level() + " title=\"" + state.title()
                + "\" detail=\"" + state.detail() + "\""
                + " band=" + rect[0] + "," + rect[1] + "," + rect[2] + "," + rect[3]
                + " dock=" + dock.getLeft() + "," + dock.getTop() + ","
                + dock.getRight() + "," + dock.getBottom()
                + " dockH=" + dock.getHeight() + " radius=" + AlertBandGeometry.radiusOf(dock.getHeight())
                + " density=" + getResources().getDisplayMetrics().densityDpi);
        // **本屏实际取到的尺寸令牌**（不靠 dimens.xml 推算——推算会算错屏宽档）：
        // 实拍量到的字面高要与这里的 px 对账，差值才有意义。
        Log.i(TAG, "R224DIM text_number_main=" + px(R.dimen.text_number_main)
                + "px text_card_body=" + px(R.dimen.text_card_body)
                + "px status_dot_size=" + px(R.dimen.status_dot_size)
                + "px sg_dialog_gap=" + px(R.dimen.sg_dialog_gap)
                + "px glass_edge_width=" + px(R.dimen.glass_edge_width)
                + "px float_ball_touch_size=" + px(R.dimen.float_ball_touch_size)
                + "px nav_bar_height=" + px(R.dimen.nav_bar_height)
                + "px nav_bar_margin=" + px(R.dimen.nav_bar_margin)
                + " screenW=" + getResources().getDisplayMetrics().widthPixels
                + " screenH=" + getResources().getDisplayMetrics().heightPixels
                + " smallestWidth=" + getResources().getConfiguration().smallestScreenWidthDp
                + " screenWidthDp=" + getResources().getConfiguration().screenWidthDp
                + " screenHeightDp=" + getResources().getConfiguration().screenHeightDp
                + " decorW=" + decorWidth() + " decorH=" + decorHeight());
    }

    /** DecorView 的实际宽（px）；拿不到返回 0。 */
    private int decorWidth() {
        View decor = getWindow() == null ? null : getWindow().getDecorView();
        return decor == null ? 0 : decor.getWidth();
    }

    /** DecorView 的实际高（px）；拿不到返回 0。 */
    private int decorHeight() {
        View decor = getWindow() == null ? null : getWindow().getDecorView();
        return decor == null ? 0 : decor.getHeight();
    }

    /** 尺寸令牌 → px（取证页只做这一个换算，不散落各处）。 */
    private int px(int resId) {
        return Math.round(getResources().getDimension(resId));
    }

    /**
     * 尺寸自检条。
     *
     * <p>窗口对了就一条像素都不画；不对就顶一条红字说明「本张图不作验收依据」。
     * 量的是 DecorView 的实际尺寸——取证页的内容被系统栏压掉一截时，
     * DisplayMetrics 那个整屏数会骗人。
     */
    private View buildSizeBanner() {
        final TextView banner = new TextView(this);
        banner.setTextSize(12f);
        banner.setPadding(dp(8), dp(4), dp(8), dp(4));
        banner.setGravity(Gravity.CENTER);
        banner.setVisibility(View.GONE);
        banner.post(new Runnable() {
            @Override
            public void run() {
                View decor = getWindow() == null ? null : getWindow().getDecorView();
                int width = decor == null ? 0 : decor.getWidth();
                int height = decor == null ? 0 : decor.getHeight();
                int density = getResources().getDisplayMetrics().densityDpi;
                boolean ok = width == expectedWidth && height == expectedHeight
                        && density == EXPECTED_DENSITY;
                if (ok) {
                    banner.setVisibility(View.GONE);
                    return;
                }
                banner.setText("取证窗口尺寸不符（" + width + "×" + height + " @ " + density
                        + "dpi，应为 " + expectedWidth + "×" + expectedHeight + " @ "
                        + EXPECTED_DENSITY + "dpi），本张图不作验收依据");
                banner.setTextColor(0xFFFFFFFF);
                banner.setBackgroundColor(0xFFC00000);
                banner.setVisibility(View.VISIBLE);
            }
        });
        return banner;
    }

    /** dp → px（实拍固定 160dpi，1dp = 1px）。 */
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
