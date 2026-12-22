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
 * <p><b>为什么三个页面共用一份行渲染</b>：三页的行都是「左标题 / 中副信息 / 右读数
 * + 行尾动作片」这一个骨架，差别只在副信息与读数写什么、动作片有几枚。
 * 写成三份就是三套焦点与配色逻辑，改一次行高要改三处——而三处迟早会走样。
 *
 * <p><b>一行的结构（焦点站就是这两个）</b>：
 * <pre>
 *   ┌───────────────────────────────────────────────┐
 *   │ [ 曲名 | 歌手–专辑 | 3:05 ]        [ 取消收藏 ] │  ← body（可获焦）  action（可获焦）
 *   └───────────────────────────────────────────────┘
 * </pre>
 * - <b>body</b>：整行内容，可获焦；确定键 = 起播。
 * - <b>action</b>：行尾那枚动作片，可获焦；左右键在 body 与 action 之间走，
 *   确定键 = 执行动作（取消收藏 / 移出歌单 / 移除）。
 * 动作**不画在 body 里**是因为两件事要分开：起播与取消收藏是两种意图，
 * 挤在一行里用同一个确定键，用户永远说不清按下去会发生什么。
 *
 * <p><b>零新增色值</b>：行底用 {@code bg_music_library_row_day / _night}（近透明三层
 * + 焦点框，与曲库页同一族），文字走 {@link SoftGlassScheme} 的主 / 弱 / 强调角色，
 * 按日夜档取。
 *
 * <p><b>行高 48dp</b>（界面规范.md §5「可聚焦行 ≥48dp」）：车机上方向键要一行一行
 * 走得过去，热区不能比那更小。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，不 import
 * {@code domain} / {@code data} / {@code net}。
 */
final class MusicCollectionRows {

    /** 行高（dp）：车规可聚焦行 ≥48dp。 */
    static final int ROW_HEIGHT_DP = 48;

    /**
     * 行内文字距左右边框的留白（dp）：与曲库页 {@link MusicLibraryRows#ROW_INSET_DP} 同值。
     *
     * <p>160dpi 下 16dp = 16px；{@code card_radius} 圆角把行卡边框吃掉一截，
     * 留白小于这个数第一笔就落在被吃掉的那段里。16 = 4×4，在 4dp 栅格上。
     */
    private static final int ROW_INSET_DP = MusicLibraryRows.ROW_INSET_DP;

    /** 行尾动作片的内缩（dp）。 */
    private static final int CHIP_INSET_DP = 12;

    /** 曲名 / 歌单名字号（sp）：正文下限之上。 */
    static final float TITLE_SP = 16f;

    /** 副信息字号（sp）：歌手–专辑 / 曲目数那一段。 */
    static final float META_SP = 14f;

    /** 动作片字号（sp）：行尾那枚小动作按钮。 */
    static final float ACTION_SP = 16f;

    /** 标记片字号（sp）：「内置」/「正在放」那种只读的说明片，比动作片小一号。 */
    static final float TAG_SP = 14f;

    /**
     * 行尾动作片高（dp）：规范 §8.12.2。
     *
     * <p>行是 48dp，动作片在行内；片自己 40dp，留 4dp 给行的垂直居中。
     */
    static final int ROW_ACTION_HEIGHT_DP = 40;

    /**
     * 动作条片高（dp）：规范 §8.12.2。
     *
     * <p>动作条是页面级的一排按钮，不是行内件——热区给足 44dp
     * （车机上 44dp 是能稳稳按中的最小尺寸）。
     */
    static final int BAR_ACTION_HEIGHT_DP = 44;

    /** 曲名与副信息的宽度配比（2 : 2），时长自己占剩下的。 */
    private static final float TITLE_WEIGHT = 2f;
    private static final float META_WEIGHT = 2f;

    private MusicCollectionRows() {
    }

    /**
     * 一行曲目：曲名 / 歌手–专辑 / 时长 + 行尾动作片。
     *
     * @param context    上下文
     * @param song       曲目；为 null 时只画占位行
     * @param playing    是否是当前曲目（当前曲高亮）
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param actionText 行尾动作片的文案；为空串时不画动作片
     * @param onClick    点 body 做什么（起播）
     * @param onAction   点 action 做什么（取消收藏 / 移出歌单）；为 null 时不画动作片
     * @return 已配好的行
     */
    static View trackRow(Context context, final LocalSong song, boolean playing, int background,
                         boolean night, String actionText, final OnSongAction onClick,
                         final View.OnClickListener onAction) {
        LinearLayout row = baseRow(context, background);
        int mode = night ? 1 : 0;
        Resources colors = context.getResources();

        // 当前曲目用强调色（sg_accent_*，日间墨色 / 夜间白）——这是「当前项」信号，
        // 与状态功能色不是一回事，不占用四态色。
        LinearLayout body = bodyOf(context, background);
        body.addView(weighted(text(context, song == null ? "" : song.title, TITLE_SP,
                SoftGlassScheme.color(colors, playing ? SoftGlassScheme.ROLE_ACCENT
                        : SoftGlassScheme.ROLE_TEXT_PRIMARY, mode)), TITLE_WEIGHT));
        body.addView(weighted(text(context, song == null ? "" : metaOf(song), META_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode)), META_WEIGHT));
        body.addView(text(context, song == null ? "--:--" : song.durationText(), TITLE_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode)));
        row.addView(body);

        if (actionText != null && !actionText.isEmpty() && onAction != null) {
            row.addView(actionChip(context, actionText, background, mode, ROW_ACTION_HEIGHT_DP, onAction));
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
     * 一行歌单：名称 / 曲目数（内置「喜欢」另带一个标记）。
     *
     * @param context    上下文
     * @param playlist   歌单
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param onClick    点这一行做什么（进入歌单）
     * @return 已配好的行
     */
    static View playlistRow(Context context, final Playlist playlist, int background,
                            boolean night, final OnPlaylistAction onClick) {
        LinearLayout row = baseRow(context, background);
        int mode = night ? 1 : 0;
        Resources colors = context.getResources();

        LinearLayout body = bodyOf(context, background);
        body.addView(weighted(text(context, playlist == null ? "" : playlist.name, TITLE_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode)), 2f));
        // 内置「喜欢」带一个「内置」标记：用户一眼知道这条不能改名不能删。
        if (playlist != null && playlist.systemLiked) {
            body.addView(tagChip(context,
                    context.getString(R.string.music_playlist_system_tag), mode, colors));
        }
        body.addView(text(context, context.getString(R.string.music_playlist_track_count,
                playlist == null ? 0 : playlist.size()), META_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode)));
        row.addView(body);

        body.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClick != null) {
                    onClick.run(playlist);
                }
            }
        });
        return row;
    }

    /**
     * 一行队列项：曲名 / 歌手–专辑 / 时长，当前曲高亮。
     *
     * @param context    上下文
     * @param song       曲目元数据；查不到时为 null（那一行仍显示文件名）
     * @param path       曲目路径；元数据缺失时用它兜底显示
     * @param current    是否是当前曲
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param actionText 行尾动作片的文案（移除）；为空串时不画
     * @param onClick    点 body 做什么（跳到这一首）
     * @param onAction   点 action 做什么（移除这一首）
     * @return 已配好的行
     */
    static View queueRow(Context context, final LocalSong song, String path, boolean current,
                         int background, boolean night, String actionText,
                         final OnSongAction onClick, final View.OnClickListener onAction) {
        LinearLayout row = baseRow(context, background);
        int mode = night ? 1 : 0;
        Resources colors = context.getResources();

        LinearLayout body = bodyOf(context, background);
        body.addView(weighted(text(context, titleOf(song, path), TITLE_SP,
                SoftGlassScheme.color(colors, current ? SoftGlassScheme.ROLE_ACCENT
                        : SoftGlassScheme.ROLE_TEXT_PRIMARY, mode)), TITLE_WEIGHT));
        body.addView(weighted(text(context, song == null ? "" : metaOf(song), META_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode)), META_WEIGHT));
        if (current) {
            // 当前曲标记：位置固定（在时长之前），用户扫一眼就知道播到哪一首。
            body.addView(tagChip(context, context.getString(R.string.music_queue_current),
                    mode, colors));
        }
        body.addView(text(context, song == null ? "--:--" : song.durationText(), TITLE_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_MUTED, mode)));
        row.addView(body);

        if (actionText != null && !actionText.isEmpty() && onAction != null) {
            row.addView(actionChip(context, actionText, background, mode, ROW_ACTION_HEIGHT_DP, onAction));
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
     * 一行动作片（取消收藏 / 移出歌单 / 移除）。
     *
     * <p>动作片是**行内**的焦点站，不另起一行：车机横屏只有 600px 高，
     * 另起一行摆动作条会把曲目列表挤到只剩两三行。
     *
     * 只有 19dp 左右（那是 14sp 文字的高度），不是可按的高度。
     * 规范 §8.12.2：行尾动作片 **40dp**、动作条片 **44dp**，热区不得更小。
     *
     * @param context    上下文
     * @param label      文案
     * @param background 行底 drawable（按档取，与行同一族）
     * @param mode       日夜档
     * @param heightDp   片高（dp）
     * @param onClick    点它做什么
     * @return 已配好的动作片
     */
    static TextView actionChip(Context context, String label, int background, int mode,
                               int heightDp, View.OnClickListener onClick) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, ACTION_SP);
        chip.setTextColor(SoftGlassScheme.color(context.getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setBackgroundResource(background);
        chip.setPadding(dp(context, CHIP_INSET_DP), 0, dp(context, CHIP_INSET_DP), 0);
        // 片间 8dp（规范 §8.12.2）：动作条里的片挨太近会看成一坨，
        // 方向键一走一按容易按错那一片。
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, heightDp));
        lp.setMargins(dp(context, 4), 0, dp(context, 4), 0);
        chip.setLayoutParams(lp);
        chip.setClickable(true);
        chip.setFocusable(true);
        if (onClick != null) {
            chip.setOnClickListener(onClick);
        }
        return chip;
    }
    /** 一个只读的标记片（「内置」/「正在放」）。不可点、不获焦。 */
    private static TextView tagChip(Context context, String label, int mode, Resources colors) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, TAG_SP);
        chip.setTextColor(SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(context, 8), 0, dp(context, 8), 0);
        // 标记片不获焦：它只是说明，不是操作位。
        chip.setFocusable(false);
        chip.setClickable(false);
        return chip;
    }

    /**
     * 一行的公共骨架：横向、垂直居中、行高 48dp。
     *
     * {@code card_radius} 圆角的近透明三层，圆角把边框吃掉一截；
     * 文字离边框太近时第一笔正好落在被吃掉的那一段里，读起来是缺了一笔。
     * 留白由**整行**承担（body 与动作片都在这段留白以内），
     * 与曲库页 {@link MusicLibraryRows#ROW_INSET_DP} 同一口径。
     *
     * <p><b>顺序是硬要求：先铺底、后设 padding</b>——
     * {@code setBackgroundResource} 会把 padding 重置成 drawable 的（本项目的行底 = 0）。
     */
    private static LinearLayout baseRow(Context context, int background) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, ROW_HEIGHT_DP)));
        row.setBackgroundResource(background);
        int inset = dp(context, ROW_INSET_DP);
        row.setPadding(inset, 0, inset, 0);
        return row;
    }

    /**
     * 行的 body：装着标题 / 副信息 / 读数的那一格。
     *
     * <p>body 自己就是这一行的<b>焦点站</b>（可获焦可点），行尾动作片是第二个焦点站。
     *
     * 原先这里写着 {@code setPadding(12, 0, 8, 0)}，但紧接着的
     * {@code setBackgroundResource} 会把 padding 重置成 drawable 的（=0）——
     * 那 12dp **从来没生效过**，文字一直贴着行卡边框，被圆角切掉一截
     * （实拍：「喜欢」的「喜」字）。现在留白统一由 {@link #baseRow} 给
     * （{@link #ROW_INSET_DP}dp，与曲库页同值），body 只负责自己的焦点底。
     *
     * <p><b>body 自己也要有焦点框</b>：焦点框是「用户现在按下去会发生什么」的指示，
     * 焦点停在哪个控件上，那个控件就得看得见焦点框。
     * 只给整行挂焦点底的话，焦点落在 body 上时框画在行上（body 是行的一部分，
     * 框画在行上等于没指示到具体那一站）。
     * 于是 body 与动作片各挂一份焦点底。
     *
     * @param background 常态底（drawable res）
     */
    private static LinearLayout bodyOf(Context context, int background) {
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setBackgroundResource(background);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        body.setClickable(true);
        body.setFocusable(true);
        return body;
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

    /** 给一个文本加上「按权重占宽」的布局参数。 */
    private static View weighted(View view, float weight) {
        view.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, weight));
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

    /** 曲名兜底：元数据缺失时用文件名（路径最后一段），仍缺就空串。 */
    private static String titleOf(LocalSong song, String path) {
        if (song != null && song.title != null && !song.title.isEmpty()) {
            return song.title;
        }
        if (path == null || path.isEmpty()) {
            return "";
        }
        int slash = path.lastIndexOf('/');
        return slash >= 0 && slash + 1 < path.length() ? path.substring(slash + 1) : path;
    }

    /** dp → px。 */
    static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 点一首曲目的动作。 */
    interface OnSongAction {
        /** 用户点了这一首。 */
        void run(LocalSong song);
    }

    /** 点一条歌单的动作。 */
    interface OnPlaylistAction {
        /** 用户点了这一条歌单。 */
        void run(Playlist playlist);
    }
}
