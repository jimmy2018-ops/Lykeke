package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>复用既有数据，不重写一份</b>：曲目来自 data 层 {@code PlayingListener} 的
 * {@link NowPlaying} 快照，与媒体宽格 {@link DockMediaInfo} 同一来源——宿主把
 * <b>同一次</b>播放回调同时推给宽格与本槽，两边不会一个显示新歌、一个停在旧歌。
 * 本类<b>不持有监听器、不读系统服务、不启动任何线程</b>。
 *
 * <p><b>没在播放时必须显示文案</b>：显示「未在播放」，不许留空块。空块在底栏里
 * 与「这一格坏了」无法区分，用户会以为槽位没生效。有歌名没歌手时只显示歌名，
 * 不硬拼一个「未知歌手」把 48dp 的一格撑满。
 *
 * <p><b>无触摸屏</b>：本槽可获焦（重排模式要用方向键选中它换位 / 换类型），
 * 但没有可执行动作，确认键不做事。
 *
 * <p>窄档（640dp，{@code dock_show_labels=false}）只留音符记号：一格约 30dp，
 * 任何歌名在这里都只剩两个半字，截断后与旁边的时钟混在一起读不出是什么。
 * 完整歌名仍在媒体宽格与音乐全屏页可看。
 *
 * <p>本类只依赖 {@code R}、{@code android.*} 与 music 包里的只读值对象，
 * 不 import domain / data / net。
 */
public class DockMediaSlot extends LinearLayout {

    private final TextView lineView;

    /** 最近一次推下来的曲目；{@code hasTrack=false} 时两字段都为空串。 */
    private String title = "";
    private String artist = "";
    private boolean hasTrack;

    /**
     * SmartBar 档的字色（柔和玻璃 主 / 弱两档）与开关。
     *
     * <p><b>为什么留两套色档</b>：既有 Dock 色档是给「深色胶囊底」配的；SmartBar 的底
     * 是磨砂玻璃，两套色的亮度档不同。
     */
    private int flyPrimary;
    private int flyMuted;
    private boolean flyLook;

    /** 没在播时的文案，构造时取一次（渲染路径里不再查资源）。 */
    private final String idleText;

    public DockMediaSlot(Context context) {
        this(context, null);
    }

    public DockMediaSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        // 透明：Dock 胶囊底已承担背景；Color.TRANSPARENT 是平台常量，不单立色板令牌
        setBackgroundColor(android.graphics.Color.TRANSPARENT);
        setFocusable(true);
        setFocusableInTouchMode(true);
        idleText = context.getString(R.string.dock_slot_media_idle);
        lineView = new TextView(context);
        lineView.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        lineView.setSingleLine(true);
        lineView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lineView.setGravity(Gravity.CENTER);
        addView(lineView);
        if (!getResources().getBoolean(R.bool.dock_show_labels)) {
            lineView.setVisibility(GONE);
            TextView glyph = new TextView(context);
            glyph.setText("\u266A");      // ♪ 音符，平台字体自带，不引图片资源
            glyph.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_number_main));
            glyph.setGravity(Gravity.CENTER);
            glyph.setTextColor(ContextCompat.getColor(context, R.color.dock_icon_primary));
            addView(glyph);
        }
        render();
    }

    /**
     * 绑定当前曲目。可重复调用；内容没变就不重绘。
     *
     * <p>播放通知会把整条 Dock 刷新得很频繁，内容一致时跳过重绘对 IMX6 是实打实的省电。
     *
     * @param nowPlaying 当前播放信息，可为 null（按「未在播放」显示）
     */
    public void bindTrack(NowPlaying nowPlaying) {
        boolean valid = nowPlaying != null && nowPlaying.isValid();
        String newTitle = valid && nowPlaying.title != null ? nowPlaying.title : "";
        String newArtist = valid && nowPlaying.artist != null ? nowPlaying.artist : "";
        if (valid == hasTrack && newTitle.equals(title) && newArtist.equals(artist)) {
            return;
        }
        hasTrack = valid;
        title = newTitle;
        artist = newArtist;
        render();
    }

    /**
     * 单行显示文本。纯函数，可单测。
     *
     * <p>三种情形各自有话说，都不返回空串：
     * 没在播 → {@code idleText}；只有歌名 → 歌名；歌名 + 歌手 → 「歌名 · 歌手」。
     *
     * @param title    歌名，可为 null / 空
     * @param artist   歌手，可为 null / 空
     * @param idleText 没在播时的文案
     */
    static String lineOf(String title, String artist, String idleText) {
        String song = title == null ? "" : title.trim();
        if (song.isEmpty()) {
            return idleText;
        }
        String who = artist == null ? "" : artist.trim();
        return who.isEmpty() ? song : song + " · " + who;
    }

    /** 当前显示的那一行文本；单测与装机核对用。 */
    String lineText() {
        CharSequence text = lineView.getText();
        return text == null ? "" : text.toString();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        invalidate();
    }

    /**
     *
     * @param primary  主文字色
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        this.flyPrimary = primary;
        this.flyMuted = muted;
        this.flyLook = true;
        render();
    }

    /** 单帧渲染：文本、配色与可读名一起刷，界面不缓存业务状态。 */
    private void render() {
        String text = hasTrack ? lineOf(title, artist, idleText) : idleText;
        lineView.setText(text);
        // 在播用主图标色、未播用次一档：与媒体宽格「有曲目 / 无曲目」的分工一致
        lineView.setTextColor(colorOf(hasTrack));
        // 窄档文字行被藏掉，语义只剩读屏：可读名要说清「没在播」而不只是一个词
        setContentDescription(hasTrack ? text
                : getContext().getString(R.string.dock_slot_media_idle_hint));
    }

    /**
     * 取某态的字色：SmartBar 档走 柔和玻璃 三档，其余走既有 Dock 色档。
     *
     * <p><b>为什么留两套</b>：既有 Dock 色档是给「深色胶囊底」配的；SmartBar 的底
     * 是磨砂玻璃，两套色的亮度档不同。
     *
     * @param active true 表示「有曲目」，走主文字档
     */
    private int colorOf(boolean active) {
        if (flyLook) {
            return active ? flyPrimary : flyMuted;
        }
        return ContextCompat.getColor(getContext(), active
                ? R.color.dock_icon_primary : R.color.dock_text_tertiary);
    }
}
