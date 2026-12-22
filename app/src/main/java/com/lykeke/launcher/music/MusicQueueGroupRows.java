package com.lykeke.launcher.music;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link MusicQueuePageView} 已经 222 行纯代码，
 * 把「组头长什么样」再塞进去就两头都挤；而组头的排版与队列的语义无关，
 * 它只需要「叫什么名字 + 几首」两样东西。
 *
 * <p><b>组头不是焦点站</b>：它是一句说明（「这张专辑 · 3 首」），不可点、不可获焦——
 * 方向键落在它上面按确定什么都发生不了，正是本工程反复禁止的「画出来按了没反应」。
 * 焦点链因此是「组头被跳过、组内行逐个连」。
 *
 * <p><b>左右留白与行同值</b>：组头文字必须与组内曲名<b>左对齐</b>，
 * 否则一眼看不出这几行属于上面那个头。留白一律取
 * {@link MusicLibraryRows#ROW_INSET_DP}（16dp），与曲目行同一口径——
 * 各写一个数就迟早错开一格。
 *
 * <p><b>字号与配色不新增</b>：组名 16sp 主文字档、曲目数 14sp 弱文字档，
 * 全部是 §8.12.2 已有的两档；底色走 {@code sg_page_bg_*} 透出页面玻璃，
 * 不铺行底（组头不是一行数据，铺了会看成一个可点的行）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicQueueGroupRows {

    /** 组头高（dp）：比曲目行矮一档，读起来是「小节标题」而不是「一行数据」。 */
    static final int HEADER_HEIGHT_DP = 36;

    /** 组名与曲目数之间的间距（dp）。 */
    private static final int HEADER_GAP_DP = 12;

    /** 组名的字号（sp）：与曲名同档（16sp），靠字重与色差区分层级。 */
    private static final float HEADER_TITLE_SP = 16f;

    /** 曲目数的字号（sp）：§8.12.2 的副信息档。 */
    private static final float HEADER_COUNT_SP = 14f;

    /** 组头左右留白（dp）：与曲目行 {@code ROW_INSET_DP} 同值，左右对齐。 */
    private static final int HEADER_INSET_DP = MusicLibraryRows.ROW_INSET_DP;

    private MusicQueueGroupRows() {
    }

    /**
     * 造一条组头：组名 + 「N 首」。
     *
     * <p><b>不可点、不可获焦</b>（见类注释）。
     *
     * @param context 上下文
     * @param name    组名（已由 {@code QueueGrouping} + 页面翻译好，例如「叶惠美」）
     * @param count   这一组几首（恒 &gt; 0）
     * @param night   当前是否夜间档
     * @return 已配好的组头
     */
    static View header(final Context context, String name, int count, boolean night) {
        int mode = night ? 1 : 0;
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, HEADER_HEIGHT_DP)));
        int inset = dp(context, HEADER_INSET_DP);
        row.setPadding(inset, 0, inset, 0);
        row.setFocusable(false);
        row.setClickable(false);

        TextView title = text(context, name == null ? "" : name, HEADER_TITLE_SP,
                SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(title);

        TextView tally = text(context,
                context.getString(R.string.music_queue_group_count, count), HEADER_COUNT_SP,
                SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        LinearLayout.LayoutParams tallyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tallyLp.leftMargin = dp(context, HEADER_GAP_DP);
        tally.setLayoutParams(tallyLp);
        row.addView(tally);
        return row;
    }

    /**
     * 组名文案：把 {@link QueueGroup} 翻成给用户看的四个字（或专辑 / 歌手 / 文件夹名本身）。
     *
     * <p><b>翻译只在这里做一处</b>：组头文字是界面口径，改一次文案不该动数据层。
     *
     * @param context 上下文（取字符串资源）
     * @param group   这一段的批；{@code null} 返回「未分组」
     * @return 组头第一段文字
     */
    static String labelOf(Context context, QueueGroup group) {
        if (group == null) {
            return context.getString(R.string.music_queue_group_ungrouped);
        }
        switch (group.kind()) {
            case QueueGroup.KIND_LIBRARY:
                return context.getString(R.string.music_queue_group_library);
            case QueueGroup.KIND_ALBUM:
                return context.getString(R.string.music_queue_group_album, group.name());
            case QueueGroup.KIND_ARTIST:
                return context.getString(R.string.music_queue_group_artist, group.name());
            case QueueGroup.KIND_FOLDER:
                return context.getString(R.string.music_queue_group_folder, group.name());
            default:
                return context.getString(R.string.music_queue_group_ungrouped);
        }
    }

    /** 造一个单行文本。 */
    private static TextView text(Context context, String value, float sp, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        view.setSingleLine(true);
        return view;
    }

    /** dp → px。 */
    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}
