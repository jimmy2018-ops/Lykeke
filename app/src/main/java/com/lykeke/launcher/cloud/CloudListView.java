package com.lykeke.launcher.cloud;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.List;

/**
 * 云盘目录列表（UI 表现层，自绘，零新增颜色 / drawable 令牌）。
 *
 * <p><b>为什么不用 {@code ListView} / {@code RecyclerView}</b>：
 * <ol>
 *   <li>{@code RecyclerView} 要额外依赖，本工程只引了 core/appcompat/multidex；</li>
 *   <li>{@code ListView} 的焦点行为在车机 ROM 上不可预测（拿不到「方向键到行尾再按 →
 *       交给父容器切模式」这条链）；</li>
 *   <li>云盘目录上限 {@link CloudMediaKind#MAX_ENTRIES} 条，一次全建也不至于爆内存，
 *       但要**分批建**（每批 40 条）避免一次性 inflate 造成掉帧。</li>
 * </ol>
 *
 * <p><b>方向键全通路</b>（项目约定 §1：四类车机都有触摸屏，但方向键必须能走完）：
 * 每个条目 {@code setFocusable(true)} + {@code setFocusableInTouchMode(true)}，
 * 上下键在条目间移动（由 Android 焦点树自然完成），左右键交给宿主（本类不消费）。
 *
 * <p><b>零资源改动</b>：底与字色复用既有 {@code bg_chip_selected} / {@code bg_chip_normal}
 * 与 {@code fg} / {@code muted_fg}，不新增 drawable、不新增 color 条目（项目约定 §3 红线）。
 */
public final class CloudListView extends LinearLayout {

    /** 一次铺多少条（分批建视图，避免大目录一次性 inflate 掉帧）。 */
    private static final int BATCH_SIZE = 40;

    /** 行高（dp）：车规触控区 ≥44dp。 */
    private static final int ROW_HEIGHT_DP = 48;

    /** 行间距（dp）：8 的倍数（V1 栅格）。 */
    private static final int ROW_GAP_DP = 8;

    /** 左内边距（dp）：8 的倍数。 */
    private static final int PAD_DP = 16;

    /** 条目点击回调。 */
    public interface Listener {
        /**
         * @param entry 被选中的条目
         */
        void onEntryPicked(CloudEntry entry);

        /** 点了「返回上一级」（只在非根目录时出现）。 */
        void onUp();
    }

    private final LinearLayout container;
    private final TextView status;
    private final TextView upRow;
    private final android.widget.ScrollView scroller;
    private Listener listener;
    private List<CloudEntry> entries = java.util.Collections.emptyList();
    private String dir = "/";
    private int builtRows;
    private boolean loading;

    public CloudListView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(PAD_DP), 0, dp(PAD_DP), 0);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);

        upRow = buildRowText(context, R.string.music_cloud_up, true);
        upRow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onUp();
                }
            }
        });
        addView(upRow);

        status = new TextView(context);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        status.setTextColor(getResources().getColor(R.color.muted_fg));
        status.setPadding(0, dp(ROW_GAP_DP), 0, dp(ROW_GAP_DP));
        addView(status);

        // 条目放在内部 ScrollView 里：本列表在音乐页上是「抢剩余高度」的一格，
        // 640×384dp 档（1280×768 @320dpi）下头部「返回上一级 + 计数行」就吃掉大半，
        // 条目再往外溢就整行高度压成 0、一条都看不见。放进 ScrollView 后
        // 高度不够时上下滚动，而不是把行挤没了。
        container = new LinearLayout(context);
        container.setOrientation(VERTICAL);
        container.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        scroller = new android.widget.ScrollView(context);
        scroller.setFillViewport(true);
        scroller.addView(container,
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(scroller, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    /** 设置回调。 */
    public void setListener(Listener l) {
        this.listener = l;
    }

    /** 当前目录。 */
    public String dir() {
        return dir;
    }

    /**
     * 刷新内容。
     *
     * @param dir     当前目录（{@code "/"} 表示根，此时隐藏「返回上一级」）
     * @param entries 条目表；null 当空表
     * @param loading 是否仍在加载
     * @param message 失败提示；空串表示无错误
     */
    public void render(String dir, List<CloudEntry> entries, boolean loading, String message) {
        this.dir = dir == null ? "/" : dir;
        this.entries = entries == null ? java.util.Collections.<CloudEntry>emptyList() : entries;
        this.loading = loading;
        upRow.setVisibility(WebDavPath.isRoot(this.dir) ? GONE : VISIBLE);
        container.removeAllViews();
        builtRows = 0;
        renderStatus(message);
        renderNextBatch();
    }

    /**
     * 铺下一批。
     *
     * @return 是否还有剩余
     */
    public boolean renderNextBatch() {
        int total = entries.size();
        int end = Math.min(builtRows + BATCH_SIZE, total);
        for (int i = builtRows; i < end; i++) {
            container.addView(buildRow(entries.get(i)));
        }
        builtRows = end;
        return builtRows < total;
    }

    /**
     * 把焦点放到第一行可聚焦的条目上（进目录 / 刷新后调用）。
     *
     * 这些行是「可点条目」（{@link #buildRowText} 里 setClickable(true)，可播的行还挂了
     * setOnClickListener）。补 touchFocus 之后手指第一下只会抢焦点、performClick 被跳过
     * （framework：{@code View.onTouchEvent} 的 focusTaken 分支），点一个目录/音频进不去。
     * {@code requestFocusFromTouch()} 先退出 touch mode 再请求，既拿得到焦点又不污染属性。
     *
     * @return 是否拿到焦点
     */
    public boolean focusFirstRow() {
        View target = upRow.getVisibility() == VISIBLE ? upRow
                : (container.getChildCount() > 0 ? container.getChildAt(0) : null);
        if (target == null || target.getVisibility() != VISIBLE) {
            return false;
        }
        target.setFocusable(true);
        return target.requestFocusFromTouch();
    }
    /** 空表 / 加载中 / 出错三态的提示行。 */
    private void renderStatus(String message) {
        if (message != null && !message.isEmpty()) {
            status.setText(message);
            status.setVisibility(VISIBLE);
            return;
        }
        if (loading) {
            status.setText(R.string.music_cloud_loading);
            status.setVisibility(VISIBLE);
            return;
        }
        if (entries.isEmpty()) {
            status.setText(R.string.music_cloud_empty);
            status.setVisibility(VISIBLE);
            return;
        }
        status.setText(countText());
        status.setVisibility(VISIBLE);
    }

    /** 「N 个文件夹 · M 首」。 */
    private String countText() {
        int dirs = 0;
        int audios = 0;
        for (CloudEntry entry : entries) {
            if (entry.isDir()) {
                dirs++;
            } else if (entry.isAudio()) {
                audios++;
            }
        }
        return getContext().getString(R.string.music_cloud_dir_count, dirs, audios);
    }

    /** 一行条目。 */
    private View buildRow(final CloudEntry entry) {
        boolean playable = entry.isDir() || entry.isAudio();
        TextView row = buildRowText(getContext(), 0, playable);
        row.setText(entry.name + suffixOf(entry));
        if (!playable) {
            // 不可播的文件仍然列出来（用户要能看见自己目录里有什么），但置灰不可点
            row.setTextColor(getResources().getColor(R.color.muted_fg));
        } else {
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (listener != null) {
                        listener.onEntryPicked(entry);
                    }
                }
            });
        }
        return row;
    }

    /** 行尾附加信息：目录不显示，音频显示大小。 */
    private String suffixOf(CloudEntry entry) {
        if (entry.isAudio()) {
            return "    " + entry.sizeText();
        }
        return "";
    }

    /** 造一个可聚焦的行文本。 */
    private TextView buildRowText(Context context, int textRes, boolean focusable) {
        TextView row = new TextView(context);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP));
        lp.topMargin = dp(ROW_GAP_DP);
        row.setLayoutParams(lp);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(PAD_DP), 0, dp(PAD_DP), 0);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        row.setTextColor(getResources().getColor(R.color.fg));
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setBackgroundResource(focusable ? R.drawable.bg_chip_normal : 0);
        row.setClickable(focusable);
        row.setFocusable(focusable);
        //
        // 这里原来跟着 clickable 一起置 true，于是每一个「可播的目录 / 音频」行
        // 都同时是 clickable + focusableInTouchMode，且本类没有 onTouchEvent：
        // 手指点一行时 framework 先 requestFocus 抢走触摸态焦点、把 performClick
        // 跳过（View.onTouchEvent 的 focusTaken 分支），**云盘目录点不进去**。
        // 「touch mode 下要能把焦点落到首行」改用 focusFirstRow() 里的
        // View#requestFocusFromTouch()（先退出 touch mode 再请求），不靠这一位。
        if (textRes != 0) {
            row.setText(textRes);
        }
        return row;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
