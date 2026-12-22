package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>形态</b>（派单 §1.2）：一行三段——
 * <pre>
 * ┌────────────────────────────────────────────┐
 * │  ▶  全部播放                        12 首   │
 * └────────────────────────────────────────────┘
 * </pre>
 * 左侧一枚 24dp 播放三角 + 「全部播放」，右侧右对齐的「N 首」。
 * **整行可点** = 按当前列表的顺序起播（接 {@link MusicPageController}）。
 *
 * <p><b>为什么单独一个类</b>：曲库页已经守着 500 行门槛（{@code check_thresholds}
 * 按纯代码行算），而「一行长什么样」与「页面现在是什么形态」是两条互不相干的事。
 * 这一行的造法与按档上色搬出来之后，页面只剩「摆这一行、点了做什么」两句。
 *
 * <p><b>零新增色值</b>：图标与文字都走 {@link SoftGlassScheme} 的角色
 * （强调 / 主文字 / 弱文字），本类不写任何色值。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibraryPlayAllRow extends LinearLayout {

    /** 行高（dp）：车规可聚焦行 ≥48dp（界面规范.md §5）。 */
    private static final int ROW_HEIGHT_DP = 48;
    /** 播放三角边长（dp）：与全站线性图标同档（§5）。 */
    private static final int ICON_SIZE_DP = 24;

    /** 播放三角（自绘）。 */
    private final MusicLibraryGlyphView icon;
    /** 「全部播放」那四个字。 */
    private final TextView label;
    /** 右侧的「N 首」。 */
    private final TextView count;

    /**
     *
     * <p><b>为什么远端那部分不混进计数</b>（§8.14.5）：混进去用户会以为
     * 15 首都能播，而「全部播放」只排本机——那一下按下去远端那几首不会响，
     * 于是用户以为坏了。写「N 首可播」把口径说准。
     */
    private int countRes = R.string.music_library_group_count;

    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * @param context 宿主上下文
     * @param onPlay  点了这一行做什么（起播当前列表）
     */
    MusicLibraryPlayAllRow(Context context, final OnPlay onPlay) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT,
                dp(context, ROW_HEIGHT_DP)));
        setFocusable(true);
        setClickable(true);

        icon = new MusicLibraryGlyphView(context);
        icon.setGlyph(MusicLibraryGlyphView.GLYPH_PLAY);
        icon.setLayoutParams(new LayoutParams(dp(context, ICON_SIZE_DP),
                dp(context, ICON_SIZE_DP)));
        addView(icon);

        label = new TextView(context);
        label.setText(R.string.music_library_play_all);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySp(context));
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(context, 8);
        label.setLayoutParams(labelParams);
        addView(label);

        count = new TextView(context);
        count.setSingleLine(true);
        count.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        count.setLayoutParams(new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(count);

        if (onPlay != null) {
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onPlay.onPlayAll();
                }
            });
        }
    }

    /** 右侧的计数（「N 首」）。 */
    void setCount(int songs) {
        count.setText(getContext().getString(countRes, songs));
    }

    /**
     *
     * @param res 计数文案的 res id
     */
    void setCountLabel(int res) {
        countRes = res;
    }

    /** 按当前档刷一遍颜色。 */
    void applyLook(boolean isNight) {
        night = isNight;
        int mode = night ? 1 : 0;
        if (com.lykeke.launcher.ui.WallpaperBlur.current() != null
                && getWidth() > 0 && getWindowToken() != null) {
            applyAdaptiveLook();
            return;
        }
        icon.setColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_ACCENT, mode));
        label.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        count.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode));
    }

    private void applyAdaptiveLook() {
        android.content.res.Resources res = getResources();
        int[] layers = com.lykeke.launcher.ui.GlassTextInk.glassLayers(
                res, night, com.lykeke.launcher.ui.GlassArea.MAIN);
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] muted = com.lykeke.launcher.ui.GlassTextInk.mutedCandidates(res);
        icon.setColor(com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                icon, night, primary[0], primary[1], layers, null));
        label.setTextColor(com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                label, night, primary[0], primary[1], layers, label));
        count.setTextColor(com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                count, night, muted[0], muted[1], primary[0], primary[1], layers, count));
    }

    /** 正文字号（sp）：取 dimens 令牌那一份（§2「字号只在这几档里取」）。 */
    private static float bodySp(Context context) {
        return context.getResources().getDimension(R.dimen.text_card_body)
                / context.getResources().getDisplayMetrics().scaledDensity;
    }

    /** dp → px。 */
    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 「用户点了全部播放」的回调。 */
    interface OnPlay {
        /** 按当前列表顺序起播。 */
        void onPlayAll();
    }
}
