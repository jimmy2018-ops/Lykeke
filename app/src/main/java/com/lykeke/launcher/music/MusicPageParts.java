package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么抽出来</b>：{@code MusicPageView} 本轮开工时已 550 行纯代码
 * 而「空曲库提示块 / 收音机整块 / 来源横排」这三件的造法各带一段历史坑注释，
 * 与「播放这一首」无关——搬到这里之后页面只留一行构造。
 *
 * <p><b>三件的口径（原样保留）</b>：
 * <ul>
 *       所以出口与提示同生同灭；</li>
 *       因此直接插在歌词区**之前**（交给 {@link MusicSourceBar} 那条「沿视图树找竖直栈」
 *       的路会把它排到页面最末，来源片之后）；</li>
 *       否则云盘列表被追加到末尾又被 weight 压成 0，云盘态整块列表看不见。</li>
 * </ul>
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicPageParts {

    private MusicPageParts() {
    }

    /**
     * 造空曲库提示块。
     *
     * @param page       音乐页（提示块要挂成它的子视图）
     * @param controller 播放编排（重扫走它）
     * @return 提示块
     */
    static EmptyLibraryHint emptyHint(final MusicPageView page,
                                      final MusicPageController controller) {
        return new EmptyLibraryHint(page, new EmptyLibraryHint.Rescan() {
            @Override
            public void onRescanRequested() {
                controller.rescanLocalLibrary();
                page.toastRescanStarted();
            }
        });
    }

    /**
     *
     * @param page    音乐页
     * @param context 宿主上下文
     * @return 收音机块（默认 GONE）
     */
    static RadioSection radioSection(MusicPageView page, Context context) {
        RadioSection section = new RadioSection(context);
        section.setVisibility(View.GONE);
        insertBeforeBody(page, section);
        return section;
    }

    /**
     *
     * @param page    音乐页（作为「竖直内容栈」的入口）
     * @param context 宿主上下文
     * @return 来源横排
     */
    static MusicSourceBar sourceBar(MusicPageView page, Context context) {
        LinearLayout sources = (LinearLayout) page.findViewById(R.id.ll_music_page_sources);
        LinearLayout container = (LinearLayout) page.findViewById(R.id.ll_music_page_content);
        return new MusicSourceBar(context, sources, container, page.findViewById(
                R.id.ll_music_page_body));
    }

    /**
     * 把一块面板插进内容层、且排在「主体容器」之前。
     *
     * 左右分栏之后「主体容器」（{@code ll_music_page_body}）装着两栏，
     * 收音机整块与它**同级**、排在它前面——收音机态下主体容器整块收起
     * （{@link SourceLayout#applyBody}），收音机那一块就吃掉整页高度。
     * 若插在歌词区（= 右栏）里面，它会被挤进 60% 那一栏里，读数面板根本摆不开。
     *
     * <p>找不到内容层时退回页面根容器末尾（宁可位置靠后，也不能让面板消失——
     * 那是整块功能不见了）。
     *
     * @param page  音乐页
     * @param panel 面板
     */
    static void insertBeforeBody(MusicPageView page, View panel) {
        View body = page.findViewById(R.id.ll_music_page_body);
        View container = page.findViewById(R.id.ll_music_page_content);
        if (body != null && container instanceof LinearLayout
                && ((LinearLayout) container).getOrientation() == LinearLayout.VERTICAL) {
            LinearLayout stack = (LinearLayout) container;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            stack.addView(panel, stack.indexOfChild(body), lp);
            return;
        }
        page.addView(panel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }
}
