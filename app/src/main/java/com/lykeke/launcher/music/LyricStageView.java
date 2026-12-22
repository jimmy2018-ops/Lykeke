package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;

import java.util.List;

/**
 *
 * <p>壁纸模式上点音乐卡的歌词行，把这层<b>叠在壁纸上</b>铺满整屏：中间是当前行
 * （擦除高亮、字号最大），上下各两行邻行按距离递减字号与亮度。要的就是
 * 「居中、压在壁纸上」的歌词场景，尺寸按本工程 600dp 高的车机屏自定，不抄任何像素。
 *
 * <p><b>只画</b>：不取词、不联网、不起线程、不读盘。五行文本与当前行进度由
 * {@link DesktopLyricController} 经 {@link LyricWindowListener} 推下来，
 * 本类只负责摆放与上色。没有歌词时显示居中占位（复用既有
 * {@code R.string.dock_lyric_placeholder}「暂无歌词」，不新增占位字符串）。
 *
 * <p><b>程序化构建、零 XML</b>：本类整体在构造里建出来，不 inflate 任何布局——
 * 这层是壁纸模式根容器上的叠加层，布局里没有它的位置。
 *
 * <p><b>无触摸屏</b>：整层可获焦也可点，方向键走到它、确认键与点按走同一条
 * {@link #setOnStageClickListener(OnClickListener)} 回调。
 *
 * <p><b>老车机</b>：五个 {@link LyricWipeTextView} 常驻复用，切行只改文字与进度，
 * 不重建视图、不做动画；{@link #onDetachedFromWindow()} 把文字与回调一起摘干净，
 * Shader 的释放由 {@link LyricWipeTextView} 自己负责。
 */
public class LyricStageView extends FrameLayout implements LyricWindowListener {

    /** 窗口行数：恒等于 {@code DesktopLyricController.WINDOW_RADIUS*2+1}。 */
    private static final int ROWS = DesktopLyricController.WINDOW_RADIUS * 2 + 1;

    /**
     * 每档字号（sp），下标 = 与当前行的距离（0 = 当前行，2 = 最外两行）。
     *
     * <p>600dp 高的车机上五档是 34 / 24 / 19sp，最外层仍 ≥ 16sp（正文下限），
     * 远距离扫读看得清；当前行与次行 10sp 的落差保证一眼分清哪句在唱。
     */
    private static final float[] SIZE_SP = {34f, 24f, 19f};

    /**
     * 每档已唱色，下标 = 与当前行的距离；日间 / 夜间各一套。
     *
     * <p>全部是既有色值：日间 {@code text_primary_light} → {@code text_secondary_light}
     * → {@code text_muted_light}，夜间 {@code fg_night} → {@code fg_secondary_night}
     * → {@code muted_fg_night}。<b>零新增颜色</b>。
     */
    private static final int[] LIT_DAY = {
            R.color.text_primary_light, R.color.text_secondary_light, R.color.text_muted_light};
    private static final int[] LIT_NIGHT = {
            R.color.fg_night, R.color.fg_secondary_night, R.color.muted_fg_night};

    /** 未唱部分：各档统一取「比已唱再暗一档」的既有色。 */
    private static final int DIM_DAY = R.color.text_muted_light;
    private static final int DIM_NIGHT = R.color.muted_fg_night;

    /** 行间距（dp）。 */
    private static final float ROW_GAP_DP = 6f;

    /** 占位文案「暂无歌词」：复用既有字符串，不新增占位资源。 */
    private static final int PLACEHOLDER = R.string.dock_lyric_placeholder;

    /** 半透明深色底：复用既有遮罩色，不新增颜色。 */
    private static final int SCRIM = R.color.overlay_scrim;

    /** 当前行高亮色 / 日间占位色 / 夜间占位色，全部既有。 */
    private static final int DAY_TEXT = R.color.text_secondary_light;
    private static final int NIGHT_TEXT = R.color.fg_secondary_night;

    private final LyricWipeTextView[] rows = new LyricWipeTextView[ROWS];
    private final LinearLayout column;
    private final TextView placeholder;

    private final TextView hint;

    /** 形态切换回调；null 表示本页不提供形态切换（提示条也不显示）。 */
    private OnClickListener modeToggle;

    /** 当前是否紧凑态（由宿主按落盘值推下来，舞台自己不读盘）。 */
    private boolean compact;

    /** 当前日夜档，默认日间（与 {@code ThemeApplier}「未收到通知前按日间」同一口径）。 */
    private int dayNightMode = DayNightHelper.MODE_DAY;

    /**
     * @param context 宿主 Context
     */
    public LyricStageView(Context context) {
        super(context);
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        for (int i = 0; i < ROWS; i++) {
            rows[i] = buildRow(context, distanceOf(i));
            column.addView(rows[i]);
        }
        placeholder = buildPlaceholder(context);
        addView(placeholder, new LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        hint = buildHint(context);
        addView(hint, new LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.BOTTOM));
        setFocusable(true);
        // 设了它则第一次点只会把触摸态焦点抢过来、不触发 performClick，
        // 用户要点两次才收得起来。理由见 MusicLibraryNavRail。
        setClickable(true);
        setVisibility(GONE);
        applyDayNightMode();
        showPlaceholder(true);
        updateHint();
    }

    // ---------------- 对外 API ----------------

    /**
     * 吃下一份邻行窗口并刷新画面。全部在主线程调用。
     *
     * <p>本方法同时就是 {@link LyricWindowListener} 的实现——舞台是这份窗口唯一的消费者，
     * 再套一层转发类只是多一个空方法。经 {@code setWindowListener(stage)} 直接挂到
     * {@link DesktopLyricController} 上即可。
     *
     * @param lines    以当前行为中心的窗口（含当前行），可为 null 或空
     * @param current  当前行在 lines 中的下标；-1 表示没有当前行
     * @param progress 当前行擦除进度，越界由 {@link LyricWipeTextView} 自己钳到 [0,1]
     * @param hasLyric 是否取到歌词
     */
    @Override
    public void onLyricWindow(List<String> lines, int current, float progress, boolean hasLyric) {
        applyWindow(lines, current, progress, hasLyric);
    }

    /**
     * 吃下一份邻行窗口并刷新画面。全部在主线程调用。
     *
     * @param lines    以当前行为中心的窗口（含当前行），可为 null 或空
     * @param current  当前行在 lines 中的下标；-1 表示没有当前行
     * @param progress 当前行擦除进度，越界由 {@link LyricWipeTextView} 自己钳到 [0,1]
     * @param hasLyric 是否取到歌词
     */
    public void applyWindow(List<String> lines, int current, float progress, boolean hasLyric) {
        if (!usable(lines, current, hasLyric)) {
            showPlaceholder(true);
            clearRows();
            return;
        }
        showPlaceholder(false);
        for (int i = 0; i < ROWS; i++) {
            // 判定用「本行承载的那一档距离是否在可见带内」，与取窗口的半径是同一份数据。
            boolean inBand = rowVisible(i, lines.size());
            rows[i].setText(inBand && i < lines.size() ? safeText(lines.get(i)) : "");
            rows[i].setVisibility(inBand ? VISIBLE : GONE);
            applyRowStyle(i, lines.size());
            // 只有当前行的进度有意义；邻行一进来就是完整的一句，给 1 才不会留半截暗字
            rows[i].setProgress(i == current ? progress : 1f);
        }
    }

    /**
     * 紧凑 / 展开由「窗口行数」推导，不另外存一个标志位。
     *
     * <p><b>为什么由行数推导</b>：窗口是控制器按半径切好的 3 行或 5 行，舞台本来就是
     * 「拿到几行画几行」。两个真值（半径 + 标志位）迟早不一致，表现为「半径是 1、
     * 界面还画 5 行」。所以这里只认 {@code lines.size()} 这一个事实。
     *
     * @param rowIndex 第几行（0 起）
     * @param size     本次窗口实际给了几行
     * @return 该行是否在可见带内
     */
    private static boolean rowVisible(int rowIndex, int size) {
        return rowIndex < size && rowIndex < ROWS;
    }

    /**
     * 给一行按「离当前行的距离」重设字号与粗细。
     *
     * <p>紧凑态只有 3 行，若仍按「行号 2 是中央」算距离，字号档会整体错位：
     * 当前行会变成中间档、外两行变成最大档。所以距离按<b>本次窗口的实际中央</b>算。
     *
     * @param rowIndex 行号（0 起）
     * @param size     本次窗口实际给了几行
     */
    private void applyRowStyle(int rowIndex, int size) {
        int center = Math.max(0, size - 1) / 2;
        int distance = Math.abs(rowIndex - center);
        LyricWipeTextView row = rows[rowIndex];
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeOf(distance));
        row.setTypeface(distance == 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    /**
     * 切日夜档：重设五档文字色与占位色，不动文本与进度。
     *
     * @param dayNightMode {@link DayNightHelper#MODE_DAY} 或 {@link DayNightHelper#MODE_NIGHT}
     */
    public void setDayNightMode(int dayNightMode) {
        this.dayNightMode = dayNightMode;
        applyDayNightMode();
    }

    /**
     * 整层被点 / 确认键激活时的回调（宿主据此收起舞台）。
     *
     * @param listener 回调；null 表示不响应
     */
    public void setOnStageClickListener(OnClickListener listener) {
        super.setOnClickListener(listener);
    }


    /**
     * 形态切换请求的回调（宿主据此切换形态并落盘）。
     *
     * @param listener 回调；null 表示不响应
     */
    public void setOnModeToggleListener(OnClickListener listener) {
        this.modeToggle = listener;
        updateHint();
    }

    /**
     * 切到指定形态：只改行数与字号档，不动文本与进度。
     *
     * <p><b>为什么不动文本</b>：文本与当前行由 {@code DesktopLyricController} 在换完半径后
     * 立刻重发一次的窗口决定。本方法自己去截文本，就会出现「舞台按自己的规则截一份、
     * 控制器按半径截一份」两套真值，一改半径必有一边先错。
     *
     * @param compact true 表示紧凑（只显示当前行 ± 1）
     */
    public void setCompact(boolean compact) {
        this.compact = compact;
        updateHint();
    }

    /** 当前是否紧凑态。 */
    public boolean isCompact() {
        return compact;
    }

    /**
     * 形态切换是否可用（回调挂上了才算）。
     */
    public boolean isModeToggleAvailable() {
        return modeToggle != null;
    }

    /**
     * 方向键切形态：舞台显示期间，左右键改为切换紧凑 / 展开。
     *
     * <p><b>为什么是左右键</b>：无触摸屏车机上可用的就那几组键。上下键在本页没有别的用途，
     * 但工程里「上下 = 在列表里走」的肌肉记忆太强，用在形态切换上容易误触；
     * 左右键在舞台这种「整层只有一件事」的界面上不与其他语义冲突，且
     * {@code LauncherActivity.blocksModeKey()} 已经在舞台可见时拦掉「左右键切模式」，
     * 两条语义不会打架。
     *
     * @return true 表示这次方向键由舞台消费
     */
    public boolean handleModeKey() {
        OnClickListener toggle = modeToggle;
        if (toggle == null || !isStageShowing()) {
            return false;
        }
        toggle.onClick(this);
        return true;
    }

    /**
     * 舞台左下角的形态提示文字（「当前：展开 · 左右键切换」）。
     *
     * <p>用既有的舞台色彩体系（{@link #colorOf}）与既有字号档，<b>零新增颜色</b>。
     * 不新增字符串资源以外的任何东西：文案走 {@code strings.xml}。
     */
    private void updateHint() {
        if (hint == null) {
            return;
        }
        boolean available = modeToggle != null;
        hint.setVisibility(available ? VISIBLE : GONE);
        if (available) {
            hint.setText(compact ? R.string.lyric_stage_mode_hint_compact
                    : R.string.lyric_stage_mode_hint_expanded);
            hint.setTextColor(colorOf(DAY_TEXT, NIGHT_TEXT));
        }
    }

    // ---------------- 挂载与显隐（容器机制收在舞台自己身上） ----------------

    /**
     * 把 {@code incoming} 挂成 {@code parent} 的最后一层（默认 GONE），返回宿主该持有的舞台。
     *
     * <p><b>为什么是静态的</b>：宿主要换挂一个舞台实例时，得先把旧的从容器里摘掉；
     * 摘挂与「换进来的是不是舞台」这两件事属舞台自己的机制，放在宿主那边就是每个宿主
     * 各写一遍。一次调用把「摘旧、挂新、默认收起」全做完，宿主只留一个赋值。
     *
     * <p>挂成最后一层＝盖住既有子视图（「歌词压在壁纸上」的层级语义）。
     *
     * @param parent   宿主的根容器
     * @param current  宿主当前持有的舞台，可为 null
     * @param incoming 新舞台；null 或非 {@link LyricStageView} 表示摘掉
     * @return 宿主应当持有的舞台；摘掉时为 null
     */
    public static LyricStageView attachTo(ViewGroup parent, LyricStageView current, View incoming) {
        if (current != null && current.getParent() == parent) {
            parent.removeView(current);
        }
        if (parent == null || !(incoming instanceof LyricStageView)) {
            return null;
        }
        LyricStageView stage = (LyricStageView) incoming;
        if (stage.getParent() instanceof ViewGroup) {
            ((ViewGroup) stage.getParent()).removeView(stage);
        }
        parent.addView(stage, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.hideStage();
        return stage;
    }

    /** 显示舞台：置 VISIBLE、置顶并 requestFocus（无触摸屏时确认键要落到舞台上）。 */
    public void showStage() {
        setVisibility(VISIBLE);
        bringToFront();
        requestFocus();
    }

    /** 收起舞台：置 GONE。 */
    public void hideStage() {
        setVisibility(GONE);
    }

    /** 舞台是否正在显示。 */
    public boolean isStageShowing() {
        return getVisibility() == VISIBLE;
    }

    /** 窗口行数，恒等于 {@code DesktopLyricController.WINDOW_RADIUS*2+1}。 */
    public static int rowCount() {
        return ROWS;
    }

    // ---------------- 构建 ----------------

    /** 有歌词且当前行落在窗口内才算可用。 */
    private static boolean usable(List<String> lines, int current, boolean hasLyric) {
        return hasLyric && lines != null && !lines.isEmpty()
                && current >= 0 && current < lines.size();
    }

    /** 与当前行的距离：0 是当前行，最大 {@code ROWS/2}。 */
    private static int distanceOf(int rowIndex) {
        return Math.abs(rowIndex - ROWS / 2);
    }

    private LyricWipeTextView buildRow(Context context, int distance) {
        LyricWipeTextView row = new LyricWipeTextView(context);
        row.setGravity(Gravity.CENTER);
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeOf(distance));
        row.setTypeface(distance == 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(ROW_GAP_DP * getResources().getDisplayMetrics().density);
        row.setLayoutParams(lp);
        row.setText("");
        return row;
    }

    private static float sizeOf(int distance) {
        return SIZE_SP[Math.min(distance, SIZE_SP.length - 1)];
    }

    private TextView buildPlaceholder(Context context) {
        TextView view = new TextView(context);
        view.setText(PLACEHOLDER);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, SIZE_SP[1]);
        // colorOf 已返回 ARGB 值，不能再套 getColor（那是拿资源 id 查表，会 Resources$NotFoundException）
        view.setTextColor(colorOf(DAY_TEXT, NIGHT_TEXT));
        return view;
    }

    /**
     *
     * <p>字号取最小一档 {@link #SIZE_SP}[2]（19sp，仍是正文字号），颜色取既有弱文字令牌，
     * <b>零新增颜色</b>；文案在 {@code strings.xml}，{@code aapt} 静态检查能查到。
     */
    private TextView buildHint(Context context) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, SIZE_SP[SIZE_SP.length - 1]);
        view.setPadding(Math.round(ROW_GAP_DP * 3f * getResources().getDisplayMetrics().density),
                0, 0, Math.round(ROW_GAP_DP * 2f * getResources().getDisplayMetrics().density));
        view.setVisibility(GONE);
        view.setTextColor(colorOf(DAY_TEXT, NIGHT_TEXT));
        return view;
    }

    // ---------------- 内部 ----------------

    /**
     * 按当前档在日间 / 夜间色之间选一个。
     *
     * <p><b>入参是资源 id</b>（{@code R.color.*}），<b>返回值是已解好的 ARGB 颜色值</b>
     * ——{@link android.content.res.Resources#getColor(int)} 已在方法内部调用完毕。
     * 调用方直接用返回值（{@code setTextColor} / {@code setBackgroundColor} /
     * {@code setWipeColors} 等吃颜色值的 API），<b>不要再把它传给
     * {@code Resources.getColor()}</b>：颜色值不是资源 id，查表必抛
     * {@code Resources$NotFoundException: Resource ID #0xff......}。
     */
    private int colorOf(int dayRes, int nightRes) {
        return getResources().getColor(isDay() ? dayRes : nightRes);
    }

    private boolean isDay() {
        return DayNightHelper.isDayMode(dayNightMode);
    }

    /** 无歌词：收起整列歌词，露出居中占位。 */
    private void showPlaceholder(boolean empty) {
        column.setVisibility(empty ? GONE : VISIBLE);
        placeholder.setVisibility(empty ? VISIBLE : GONE);
    }

    private void clearRows() {
        for (LyricWipeTextView row : rows) {
            row.setText("");
            row.setProgress(1f);
            row.setVisibility(VISIBLE);
        }
    }

    /** 静默上色：半透明深色底 + 五档文字色 + 占位色，一次刷完。 */
    private void applyDayNightMode() {
        setBackgroundColor(getResources().getColor(SCRIM));
        // 未唱部分：colorOf 已解成颜色值，后面直接交给 setWipeColors，不再当资源 id 用
        int dim = colorOf(DIM_DAY, DIM_NIGHT);
        int[] lit = isDay() ? LIT_DAY : LIT_NIGHT;
        for (int i = 0; i < rows.length; i++) {
            LyricWipeTextView row = rows[i];
            if (row == null) {
                continue;      // 构造期尚未建出这一行
            }
            int litRes = lit[Math.min(distanceOf(i), lit.length - 1)];
            row.setWipeColors(colorOf(litRes, litRes), dim);
        }
        if (placeholder != null) {
            placeholder.setTextColor(colorOf(DAY_TEXT, NIGHT_TEXT));
        }
        updateHint();
    }

    /** 空行给空串：歌词文件里偶有空行，界面不需要再判 null。 */
    private static String safeText(String text) {
        return text == null ? "" : text;
    }

    /**
     * 摘挂时清干净：文本清零、点击回调摘掉，避免舞台被缓存复用时还挂着宿主的回调。
     *
     * <p>Shader 由 {@link LyricWipeTextView} 自己在 {@code onDetachedFromWindow} 里摘，
     * 本类不重复做一遍；没有其它静态或长生命周期引用。
     */
    @Override
    protected void onDetachedFromWindow() {
        clearRows();
        super.setOnClickListener(null);
        super.onDetachedFromWindow();
    }
}
