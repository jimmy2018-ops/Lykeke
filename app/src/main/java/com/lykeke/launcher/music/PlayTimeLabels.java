package com.lykeke.launcher.music;

import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * 「1:23&nbsp;&nbsp;&nbsp;3:45」。进度条那一格在行驶中常常只有几个像素的位移，
 * 光看它读不出「这歌还剩多久」；两个数字是同一件事的<b>文字答案</b>，
 * 驾驶员扫一眼就知道。旧版完全没有这一对。
 *
 * <p><b>为什么单独一个类</b>：它只做两件事——把毫秒写成 {@code m:ss}、
 * 把「拿不到真实时长」这件事翻译成「整行收起」，
 * 与播放编排、歌词擦除都没有交集。留在 {@link MusicPageView} 里只会把页面顶过
 * 500 行门槛（它开工时已经 496 行纯代码）。
 *
 * <p><b>整行收起的口径与进度条一致</b>：进度条在拿不到真实时长时
 * （API 19 外部源 / 播放器没报时长）被 {@code MusicPageView} 整条 {@code GONE}，
 * 因为「一条永远停在 0 的假进度」比没有进度更坏。时刻那一对同理：
 * 没有真实时长就显示 {@code 00:00 / 00:00} 是编造数据，所以整行收起。
 *
 * <p><b>时刻格式</b>：{@code m:ss}（不足一小时不带小时位），
 * 与 {@link LocalSong#durationText()} 同一口径。
 */
final class PlayTimeLabels {

    /** 当前时刻那一格。 */
    private final TextView position;
    /** 总时长那一格。 */
    private final TextView duration;
    /** 装这两个的那一行（整行一起收起）。 */
    private final View row;

    /**
     * @param root 音乐页（按 id 找控件）
     */
    PlayTimeLabels(View root) {
        this.position = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_pos);
        this.duration = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_dur);
        this.row = root == null ? null : root.findViewById(R.id.ll_music_page_time);
    }

    /**
     * 刷一次时刻。
     *
     * @param positionMs 当前播放位置（毫秒）
     * @param durationMs 总时长（毫秒）；小于等于 0 表示拿不到，整行收起
     */
    void sync(int positionMs, int durationMs) {
        if (row == null) {
            return;
        }
        if (durationMs <= 0) {
            // 拿不到真实时长就不显示——显示 00:00 是编造数据
            row.setVisibility(View.GONE);
            return;
        }
        row.setVisibility(View.VISIBLE);
        setText(position, format(positionMs));
        setText(duration, format(durationMs));
    }

    /** 改一格文字；缺件不崩。 */
    private static void setText(TextView view, String text) {
        if (view != null) {
            view.setText(text);
        }
    }

    /**
     * 把毫秒写成 {@code m:ss}。
     *
     * @param millis 毫秒；负数按 0 处理
     * @return 形如 {@code 3:05} 的文本
     */
    static String format(int millis) {
        int totalSec = millis <= 0 ? 0 : millis / 1000;
        int min = totalSec / 60;
        int sec = totalSec % 60;
        StringBuilder sb = new StringBuilder(8);
        sb.append(min).append(':');
        if (sec < 10) {
            sb.append('0');
        }
        sb.append(sec);
        return sb.toString();
    }

    /**
     * 按档上色（两格都走弱文字档——时刻是非关键辅助信息，界面规范 §6）。
     *
     * @param muted 弱文字色
     */
    void setColor(int muted) {
        if (position != null) {
            position.setTextColor(muted);
        }
        if (duration != null) {
            duration.setTextColor(muted);
        }
    }

    /** 按实测背景亮度自适应重挑时刻文字墨色。 */
    void applyAdaptiveColor(boolean night) {
        TextView probe = position != null ? position : duration;
        if (probe == null || probe.getResources() == null) {
            return;
        }
        android.content.res.Resources res = probe.getResources();
        int[] layers = com.lykeke.launcher.ui.GlassTextInk.glassLayers(
                res, night, com.lykeke.launcher.ui.GlassArea.MAIN);
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] muted = com.lykeke.launcher.ui.GlassTextInk.mutedCandidates(res);
        if (position != null) {
            position.setTextColor(com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                    position, night, muted[0], muted[1], primary[0], primary[1], layers, position));
        }
        if (duration != null) {
            duration.setTextColor(com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                    duration, night, muted[0], muted[1], primary[0], primary[1], layers, duration));
        }
    }
}
