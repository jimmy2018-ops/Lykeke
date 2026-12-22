package com.lykeke.launcher.music;

import android.content.Context;
import android.content.res.Resources;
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
 * <p><b>为什么从 {@link MusicLibraryPageView} 里搬出来</b>：页面已经贴着 500 行门槛，
 * 而「一行长什么样」与「页面现在是什么形态」是两条互不相干的事。
 * 搬出来之后页面只剩「摆哪一行、按下去做什么」两句。
 *
 * <p><b>零新增色值</b>：行底用 {@code bg_music_library_row_day / _night}（近透明三层 +
 * 焦点框），文字三档走 {@link SoftGlassScheme} 的主 / 弱 / 强调角色，按日夜档取。
 *
 * <p><b>行高 48dp</b>（界面规范.md §5「可聚焦行 ≥48dp」）：车机上没有触摸屏，
 * 方向键要一行一行走得过去，热区不能比那更小。
 */
final class MusicLibraryRows {

    /** 行高（dp）：车规可聚焦行 ≥48dp。 */
    private static final int ROW_HEIGHT_DP = 48;

    /** 曲名字号（sp）：正文下限之上，与弱文字拉开一档。 */
    private static final float TITLE_SP = 16f;

    /** 副信息字号（sp）：歌手–专辑那一段。 */
    private static final float META_SP = 14f;

    private static final float ACTION_SP = 14f;

    /** 曲名与副信息的宽度配比（2 : 2），时长自己占剩下的。 */
    private static final float TITLE_WEIGHT = 2f;
    private static final float META_WEIGHT = 2f;

    private MusicLibraryRows() {
    }

    /**
     *
     * <p><b>为什么必须 ≥16dp</b>：行底是 {@code card_radius} 圆角的近透明三层，
     * 圆角把行卡左边框吃掉一截——文字离边框只有 2~5px 时，
     * 「客厅」的「客」字左半边正好落在被吃掉的那一段里，读起来就是**缺了一笔**。
     * 160dpi 下 16dp = 16px，圆角之外还留得下一条笔画的距离。
     *
     * <p><b>为什么是常量而不是 {@code dimens} 令牌</b>：它是「行内留白」这一条规则的
     * 唯一值、只服务行渲染；进 {@code dimens} 会让人以为可以按屏改小，
     * 而那正是本轮要修掉的毛病。16 = 4×4，落在 4dp 栅格上。
     */
    static final int ROW_INSET_DP = 16;

    /**
     * 一行组：「组名 + 曲目数」。
     *
     * @param context   上下文
     * @param group     组
     * @param background 行底 drawable（按档取）
     * @param night     当前是否夜间档
     * @param action    点这一行做什么（进组）
     * @return 已配好的行
     */
    static View groupRow(Context context, final LocalGrouping.Group group, int background,
                         boolean night, final OnRowAction action) {
        LinearLayout row = baseRow(context, background);
        int mode = SoftGlassScheme.night(night ? 1 : 0) ? 1 : 0;
        TextView name = text(context, group.name, TITLE_SP,
                SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        name.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(name);

        TextView count = text(context, context.getString(R.string.music_library_group_count,
                group.size()), TITLE_SP,
                SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        row.addView(count);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (action != null) {
                    action.run(group);
                }
            }
        });
        return row;
    }

    /**
     * 一行曲目：曲名 / 歌手–专辑 / 时长。
     *
     * @param context    上下文
     * @param song       曲目
     * @param playing    是否是当前曲目（队列态高亮）
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param action     点这一行做什么（起播）
     * @return 已配好的行
     */
    /**
     *
     * 上下键走「正文 → 下一行正文」，左右键在同一行内从正文走到动作片。
     *
     * @param context    上下文
     * @param song       曲目
     * @param playing    是否是当前曲目（队列态高亮）
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param actionText 行尾动作片的文案；为空串时不画动作片
     * @param onClick    点正文做什么（起播）
     * @param onAction   点动作片做什么（收藏 / 加入歌单）；为 null 时不画动作片
     * @return 已配好的行
     */
    static View songRow(Context context, final LocalSong song, boolean playing, int background,
                        boolean night, String actionText, final OnSongAction onClick,
                        final View.OnClickListener onAction) {
        return songRow(context, song, playing, background, night, actionText, onClick, onAction,
                null, null, null, null);
    }

    /**
     * 一行曲目（带**三枚**行尾动作片：收藏 + 加入歌单 + 改标签）。
     *
     * 远端歌没有本机文件可写，画出来按了必然静默 no-op（与 §8.14.4 同一纪律）。
     *
     * @param context      上下文
     * @param song         曲目
     * @param playing      是否是当前曲目（队列态高亮）
     * @param background   行底 drawable（按档取）
     * @param night        当前是否夜间档
     * @param actionText   第一枚动作片的文案；为空串时不画
     * @param onClick      点正文做什么（起播）
     * @param onAction     点第一枚动作片做什么；为 null 时不画
     * @param action2Text  第二枚动作片的文案；为空串时不画
     * @param onAction2    点第二枚动作片做什么；为 null 时不画
     * @param action3Text  第三枚动作片的文案；为空串时不画
     * @param onAction3    点第三枚动作片做什么；为 null 时不画
     * @return 已配好的行
     */
    static View songRow(Context context, final LocalSong song, boolean playing, int background,
                        boolean night, String actionText, final OnSongAction onClick,
                        final View.OnClickListener onAction, String action2Text,
                        final View.OnClickListener onAction2, String action3Text,
                        final View.OnClickListener onAction3) {
        LinearLayout row = baseRow(context, background);
        int mode = night ? 1 : 0;
        Resources colors = context.getResources();

        // 正文那一格：曲名 / 副信息 / 时长，也是这一行的焦点站。
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        body.setClickable(true);
        body.setFocusable(true);

        // 当前曲目用强调色（sg_accent_*，日间墨色 / 夜间白）——这是「当前项」信号，
        // 与状态功能色不是一回事，不占用四态色。
        TextView title = text(context, song.title, TITLE_SP,
                SoftGlassScheme.color(colors, playing ? SoftGlassScheme.ROLE_ACCENT
                        : SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, TITLE_WEIGHT));
        body.addView(title);

        TextView meta = text(context, metaOf(song), META_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        meta.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, META_WEIGHT));
        body.addView(meta);

        TextView duration = text(context, song.durationText(), TITLE_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        body.addView(duration);
        row.addView(body);

        if (actionText != null && !actionText.isEmpty() && onAction != null) {
            row.addView(actionChip(context, actionText, background, mode, onAction));
        }
        if (action2Text != null && !action2Text.isEmpty() && onAction2 != null) {
            row.addView(actionChip(context, action2Text, background, mode, onAction2));
        }
        if (action3Text != null && !action3Text.isEmpty() && onAction3 != null) {
            row.addView(actionChip(context, action3Text, background, mode, onAction3));
        }

        body.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClick != null) {
                    onClick.run(song);
                }
            }
        });
        return row;
    }

    /**
     * 一枚动作片（收藏 / 加入歌单 / 取消收藏 / 移出歌单 / 移除）。
     *
     * @param context    上下文
     * @param label      文案
     * @param background 行底 drawable（按档取，与行同一族）
     * @param mode       日夜档
     * @param onClick    点它做什么
     * @return 已配好的动作片
     */
    static View actionChip(Context context, String label, int background, int mode,
                           View.OnClickListener onClick) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, ACTION_SP);
        chip.setTextColor(SoftGlassScheme.color(context.getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setBackgroundResource(background);
        // 顺序同 baseRow：{@code setBackgroundResource} 会把 padding 重置成 drawable 的
        // （行底 drawable 的 padding = 0），所以文字内缩必须写在它**之后**，
        // 否则「收藏」「加入歌单」四个字也贴在自己的圆角边框上。
        chip.setPadding(dp(context, 12), 0, dp(context, 12), 0);
        chip.setClickable(true);
        chip.setFocusable(true);
        if (onClick != null) {
            chip.setOnClickListener(onClick);
        }
        return chip;
    }

    /**
     * 一行的公共骨架：横向、垂直居中、行高 48dp、可获焦可点。
     *
     * <p><b>本页所有行（歌曲 / 专辑 / 艺人 / 文件夹 / 组 / 远端）都从这里出去</b>，
     * 所以「文字离行卡边框 ≥16dp」只在这里设一次——每个子类各设一遍迟早走样。
     *
     * <p><b>顺序是硬要求：先 {@code setBackgroundResource}、后 {@code setPadding}</b>。
     * {@code View.setBackground(Drawable)} 的语义里有一句
     * 「把该视图自己的 padding 换成新 drawable 的 padding」，
     * 而本项目的行底 drawable 都没声明 padding（=0）——
     * 先设 padding 再铺底，那 16dp 会在**运行时**被清零，
     */
    private static LinearLayout baseRow(Context context, int background) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, ROW_HEIGHT_DP)));
        row.setBackgroundResource(background);
        // ← 必须在 setBackgroundResource **之后**（见本方法注释里那条顺序）。
        int inset = dp(context, ROW_INSET_DP);
        row.setPadding(inset, 0, inset, 0);
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    /** 造一个单行文本（统一字号、单行、省略号）。 */
    private static TextView text(Context context, String value, float sp, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /** 「歌手 – 专辑」那一段。 */
    private static String metaOf(LocalSong song) {
        String artist = song.artist == null ? "" : song.artist;
        String album = song.album == null ? "" : song.album;
        if (album.isEmpty()) {
            return artist;
        }
        if (artist.isEmpty()) {
            return album;
        }
        return artist + " – " + album;
    }

    /** dp → px。 */
    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 点一个组的动作。 */
    interface OnRowAction {
        /** 用户点了这个组。 */
        void run(LocalGrouping.Group group);
    }

    /** 点一首曲目的动作。 */
    interface OnSongAction {
        /** 用户点了这一首。 */
        void run(LocalSong song);
    }
}
