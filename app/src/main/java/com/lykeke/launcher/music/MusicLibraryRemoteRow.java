package com.lykeke.launcher.music;

import android.content.Context;
import android.content.res.Resources;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.source.MergedSong;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>它与本机行的差别只有一处：行尾多一枚来源标记片</b>。
 * 标记片写服务器名，底走强调底、字走弱文字档，
 * <b>不获焦、不可点</b>（§8.12.2 的标记片口径：它只是说明，不是操作位）。
 *
 * <p><b>为什么用「多一枚标记」而不是「把远端整行降成弱文字档」</b>：
 * 12 首本机歌里混 3 首灰行，那 3 行读起来就是「这三首坏了 / 加载不出来」——
 * 正是派单担心的「看起来坏了」。用<b>多一条说明</b>而不是<b>变淡</b>，
 * 信号是「这一行多了一条说明」，不是「这一行有问题」。
 *
 * <p><b>为什么远端行不画「收藏」「加入歌单」</b>（§8.14.4）：
 * 那两枚片按<b>本机文件路径</b>存，远端行没有那个路径 →
 * 画出来按了必然静默 no-op，正是本工程反复禁止的坑
 * （与 {@link MusicLibrarySongRow#buildPlain} 同源）。
 *
 * <p><b>行版式与本机行逐项相同</b>：曲名 16sp / 歌手–专辑 14sp 弱文字档 /
 * 时长 16sp 弱文字档 / 行高 48dp / 行底近透明三层 + 1dp 发丝边。
 *
 * <p><b>零新增色值</b>：全部走 {@code sg_*} 双档令牌。
 */
final class MusicLibraryRemoteRow {

    /** 行高（dp）：车规可聚焦行 ≥48dp（界面规范 §5）。 */
    private static final int ROW_HEIGHT_DP = 48;

    /** 曲名字号（sp）：与本机行同一档。 */
    private static final float TITLE_SP = 16f;

    /** 副信息字号（sp）：与本机行同一档。 */
    private static final float META_SP = 14f;

    /** 曲名与副信息的宽度配比（2 : 2），时长自己占剩下的。 */
    private static final float TITLE_WEIGHT = 2f;
    private static final float META_WEIGHT = 2f;

    private MusicLibraryRemoteRow() {
    }

    /**
     * 造一行远端曲目（曲名 / 歌手–专辑 / 时长 + 行尾来源标记片）。
     *
     * @param context    宿主上下文
     * @param song       合流后的一行（远端）
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param onPlay     点正文做什么（起播这一首远端歌）
     * @return 已配好的行
     */
    static View build(Context context, final MergedSong song, int background, boolean night,
                      final OnPick onPlay) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, ROW_HEIGHT_DP)));
        row.setBackgroundResource(background);
        // **顺序是硬要求**：setBackgroundResource 会把 padding 重置成 drawable 的（=0），
        // 所以文字内缩必须写在它**之后**，否则「七」字会贴到行卡边框上被圆角切掉一截。
        int inset = dp(context, MusicLibraryRows.ROW_INSET_DP);
        row.setPadding(inset, 0, inset, 0);
        row.setClickable(true);
        row.setFocusable(true);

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

        TextView title = text(context, song.title(), TITLE_SP,
                SoftGlassScheme.color(colors, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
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

        // 行尾那枚**来源标记片**：不获焦、不可点（§8.12.2 口径）。
        row.addView(sourceChip(context, song.sourceLabel(), background, mode));

        body.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onPlay != null) {
                    onPlay.onPlay(song);
                }
            }
        });
        return row;
    }

    /**
     * 来源标记片（写服务器名）。
     *
     * <p><b>不获焦、不获焦、不可点</b>：它是说明，不是操作位。
     * 若它获焦，方向键就会停在这枚读不出什么的片上，
     * 用户按确定键什么也不会发生。
     */
    private static TextView sourceChip(Context context, String label, int background, int mode) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, META_SP);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setBackgroundResource(background);
        // 顺序同行骨架：设底会把 padding 清零，所以内缩写在设底之后。
        chip.setPadding(dp(context, 8), 0, dp(context, 8), 0);
        chip.setTextColor(SoftGlassScheme.color(context.getResources(),
                SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        chip.setClickable(false);
        chip.setFocusable(false);
        chip.setFocusableInTouchMode(false);
        return chip;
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
    private static String metaOf(MergedSong song) {
        String artist = song.artist() == null ? "" : song.artist();
        String album = song.album() == null ? "" : song.album();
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

    /** 点一行远端曲目的动作。 */
    interface OnPick {
        /**
         * 用户点了这一行。
         *
         * @param song 那一条远端曲目
         */
        void onPlay(MergedSong song);
    }
}
