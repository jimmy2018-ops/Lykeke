package com.lykeke.launcher.music;

import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.List;

/**
 *
 * 整页看着「内容只占了上面一半」。但那一块<b>不能拿装饰元素填</b>
 * （派单原话：「不许新增无意义元素、不许塞占位文字」）。
 * 能填进去的只有<b>真的信息</b>，而这一首播放态下真有的信息就是
 * <b>队列里接下来那首是什么</b>：
 * <ul>
 *   <li>队列还有下一首 →「接下来：歌名」；</li>
 *   <li>这是队列最后一首 →「这是队列里的最后一首」；</li>
 *   <li>队列是空的 → 整行收起（没有信息就不占版面）。</li>
 * </ul>
 *
 * <p><b>为什么取歌名而不是路径</b>：队列里存的是文件路径（{@link PlayQueue}），
 * 路径对驾驶员没有意义。歌名由 {@link MusicTags#titleOf(String)} 从路径推出来
 * （去目录、去扩展名），与曲库页显示的名字是同一套口径。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class UpNextLabel {

    /** 这一行本身（整行一起收起）。 */
    private final View row;
    /** 行里的文字。 */
    private final TextView text;

    /**
     * @param root 音乐页（按 id 找控件）
     */
    UpNextLabel(View root) {
        this.row = root == null ? null : root.findViewById(R.id.ll_music_page_upnext);
        this.text = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_upnext);
    }

    /**
     * 按队列刷一次。
     *
     * @param queue 播放队列；null 视为空队列
     */
    void sync(PlayQueue queue) {
        if (row == null || text == null) {
            return;
        }
        if (queue == null) {
            hide();
            return;
        }
        List<String> tracks = queue.tracks();
        int index = queue.index();
        if (tracks.isEmpty() || index < 0) {
            // 没有队列就没有「接下来」——整行收起，不占版面
            hide();
            return;
        }
        if (index + 1 >= tracks.size()) {
            text.setText(R.string.music_page_upnext_last);
            row.setVisibility(View.VISIBLE);
            return;
        }
        text.setText(text.getContext().getString(R.string.music_page_upnext_next,
                MusicTags.titleOf(tracks.get(index + 1))));
        row.setVisibility(View.VISIBLE);
    }

    /** 整行收起。 */
    private void hide() {
        row.setVisibility(View.GONE);
    }

    /**
     * 按档上色（弱文字档——它是非关键辅助信息，界面规范 §6）。
     *
     * @param muted 弱文字色
     */
    void setColor(int muted) {
        if (text != null) {
            text.setTextColor(muted);
        }
    }

    /** 按实测背景亮度自适应重挑下一首提示墨色。 */
    void applyAdaptiveColor(boolean night) {
        if (text == null || text.getResources() == null) {
            return;
        }
        android.content.res.Resources res = text.getResources();
        int[] layers = com.lykeke.launcher.ui.GlassTextInk.glassLayers(
                res, night, com.lykeke.launcher.ui.GlassArea.MAIN);
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] muted = com.lykeke.launcher.ui.GlassTextInk.mutedCandidates(res);
        text.setTextColor(com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                text, night, muted[0], muted[1], primary[0], primary[1], layers, text));
    }
}
