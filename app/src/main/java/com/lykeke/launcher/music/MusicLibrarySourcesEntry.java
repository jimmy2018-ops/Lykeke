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
 * <p><b>它是什么</b>：一行 48dp 的入口（服务器图标 + 「音乐服务器」+ 右侧提示
 * 「可以连 NAS」），点了开「添加来源」页。
 *
 * ① 远端曲目就出现在曲库里，入口摆在看得见那些歌的地方，不必先回桌面再找工具箱；
 * ② 左侧竖向导航那四项（曲库 / 收藏 / 歌单 / 最近）是<b>内容块</b>，
 * 服务器是<b>配置</b>——塞进导航轨会让「去哪一块」这条语义变浑；
 * ③ 它<b>不进</b>音乐页来源片（那是「正在放哪一路」），也<b>不进</b>搜索页来源下拉
 * （那是「用哪个搜索服务找歌」）——三处「来源」语义互不借用（§8.14.1）。
 *
 * <p><b>入口本身要说明「可以连 NAS」</b>：没配过来源时不弹「还没配置」的占位提示，
 * 入口那句话已经把「这台机器能接 NAS」说清了。
 *
 * <p><b>零新增色值</b>：底走 {@code bg_music_library_row_day/_night}（含焦点框），
 * 字色走 {@link SoftGlassScheme} 的两个文字角色。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibrarySourcesEntry extends LinearLayout {

    /** 行高（dp）：车规可聚焦行 ≥48dp（界面规范 §5）。 */
    private static final int ROW_HEIGHT_DP = 48;

    /** 服务器图标边长（dp）：与全站线性图标同档（§5）。 */
    private static final int ICON_SIZE_DP = 24;

    /** 服务器图标（自绘）。 */
    private final MusicLibraryGlyphView icon;

    /** 「音乐服务器」那五个字。 */
    private final TextView label;

    /** 右侧那行提示（「可以连 NAS」）。 */
    private final TextView hint;

    /**
     * @param context 宿主上下文
     * @param onOpen  用户按了这枚入口（开「添加来源」页）
     */
    MusicLibrarySourcesEntry(Context context, final Runnable onOpen) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
        setPadding(dp(16), 0, dp(16), 0);
        setClickable(true);
        setFocusable(true);

        icon = new MusicLibraryGlyphView(context);
        icon.setGlyph(MusicLibraryGlyphView.GLYPH_SERVER);
        icon.setLayoutParams(new LayoutParams(dp(ICON_SIZE_DP), dp(ICON_SIZE_DP)));
        addView(icon);

        label = new TextView(context);
        label.setText(R.string.music_library_sources_entry);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        label.setSingleLine(true);
        LinearLayout.LayoutParams labelLp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = dp(10);
        label.setLayoutParams(labelLp);
        addView(label);

        hint = new TextView(context);
        hint.setText(R.string.music_library_sources_entry_hint);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        hint.setSingleLine(true);
        addView(hint);

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onOpen != null) {
                    onOpen.run();
                }
            }
        });
    }

    /** 按当前档刷一遍颜色。 */
    void applyLook(boolean isNight) {
        int mode = isNight ? 1 : 0;
        setBackgroundResource(isNight
                ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day);
        icon.setColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        label.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        hint.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        MusicGlassInk.adaptMedian(this, isNight, 0);
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
