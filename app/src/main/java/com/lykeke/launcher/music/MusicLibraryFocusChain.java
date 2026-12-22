package com.lykeke.launcher.music;

import android.view.View;
import android.view.ViewGroup;

/**
 *
 * <p><b>为什么必须显式接</b>：行在 {@code ScrollView} 里，ScrollView 是
 * {@code focusable=false} 的大矩形，几何焦点搜索会先命中它——
 * 从第一行按 DOWN 要么丢焦点、要么跳过整片列表落到几何最远处
 *
 * <p><b>为什么用「按行串」而不是 {@code FocusChain.link}</b>：
 * 一行的两个焦点站（正文与行尾动作片）**横向并排**，
 * 几何排序会把它们排成「正文1 → 动作1 → 正文2 → 动作2」——
 * 按 DOWN 从第一行正文跳到第一行动作片，走两下才下一行。
 * 这里改成**按行串**：纵向一律走「下一行的同一站」。
 *
 * <p><b>横向的那一条</b>：正文 ⇄ 行尾动作片，由
 * {@link MusicLibraryRows} 造行时接好（它知道哪两枚是动作片）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibraryFocusChain {

    private MusicLibraryFocusChain() {
    }

    /**
     * 把行容器里那些行纵向串起来（行 → 行）。
     *
     * @param rowHost 行容器
     */
    static void link(ViewGroup rowHost) {
        if (rowHost == null) {
            return;
        }
        int count = rowHost.getChildCount();
        for (int i = 0; i < count; i++) {
            View body = bodyOf(rowHost.getChildAt(i));
            if (body == null) {
                continue;
            }
            if (i + 1 < count) {
                View nextBody = bodyOf(rowHost.getChildAt(i + 1));
                if (nextBody != null) {
                    body.setNextFocusDownId(MusicLibraryTabChips.idOf(nextBody));
                    nextBody.setNextFocusUpId(MusicLibraryTabChips.idOf(body));
                }
            } else {
                // 最后一行：按 DOWN 不动（不跳到几何最远处）。
                body.setNextFocusDownId(MusicLibraryTabChips.idOf(body));
            }
        }
    }

    /**
     * 一行里的正文站。
     *
     * <p>曲库的曲目行是**整行一个焦点站**（{@link MusicLibraryRows} 的 baseRow
     * 自己 {@code setFocusable(true)}），所以先看行本身；
     * 不是的话再往里找第一个可获焦的子视图。
     *
     * @param row 行
     * @return 正文站；这一行没有可获焦的东西时返回 null
     */
    static View bodyOf(View row) {
        if (row == null) {
            return null;
        }
        if (row.isFocusable() && row.getVisibility() == View.VISIBLE) {
            return row;
        }
        if (!(row instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) row;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.isFocusable() && child.getVisibility() == View.VISIBLE) {
                return child;
            }
        }
        return null;
    }
}
