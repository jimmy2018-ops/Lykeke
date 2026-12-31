package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewGroup;

import java.util.concurrent.Callable;

/**
 * 壁纸模式「快捷方式段该不该显示」的判定与行显隐写入。
 *
 * <hr>
 * <p><b>为什么抽出来</b>：{@link WallpaperModeView} 贴着单文件行数门槛，
 * 而这一段是完整可独立阅读的一件事——「开关判定 + 兜底方向 + 一行显隐」。
 * 抽出来之后视图那边只剩两句调用（{@link #apply} / {@link #refresh}），
 * 判定口径也只有这一处。
 *
 * <p><b>兜底方向必须是「显示」</b>：判定抛异常时宁可多显示一格，也不让用户配好的
 * 快捷方式凭空消失——「看不见」比「多一块」更难排查。
 *
 * <p><b>没注入判定时按「有内容就显示」</b>：这是改前行为，探针页与单测不必为了
 * 显示一格而先造一个设置源。
 */
final class ShortcutRowVisibility {

    /** 是否显示；null = 没注入过（按「有内容就显示」处理）。 */
    private Callable<Boolean> visible;

    /**
     * @param visible 判定；null 时退回改前行为
     */
    void bind(Callable<Boolean> visible) {
        this.visible = visible;
    }

    /**
     * 此刻该不该显示快捷方式段。
     *
     * @return true 表示显示（含「没注入判定」与「判定抛异常」两种兜底）
     */
    boolean isVisible() {
        if (visible == null) {
            return true;
        }
        try {
            return Boolean.TRUE.equals(visible.call());
        } catch (Exception ignored) {
            return true;        // 判定坏掉不许吃掉用户配好的东西
        }
    }

    /**
     * 按开关把那一行写成 VISIBLE / GONE。
     *
     * <p>关着时整段 GONE（连空态「按这里添加」也不出），但清单数据一个字都不动。
     * 开着时按子视图内容收敛（{@link #syncByContent}）。
     *
     * @param row 快捷方式那一行的容器；null 时什么都不做
     */
    void apply(ViewGroup row) {
        if (row == null) {
            return;
        }
        if (!isVisible()) {
            row.setVisibility(View.GONE);
            return;
        }
        syncByContent(row);
    }

    /**
     * 没有可显示项（格与空态格都没有）时整行收起。
     *
     * <p>GONE 而不是 INVISIBLE：这一行连 marginTop 一起让出来，大卡行因此填满。
     *
     * @param row 快捷方式那一行的容器；null 时什么都不做
     */
    static void syncByContent(ViewGroup row) {
        if (row == null) {
            return;
        }
        boolean anyVisible = false;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i).getVisibility() == View.VISIBLE) {
                anyVisible = true;
                break;
            }
        }
        row.setVisibility(anyVisible ? View.VISIBLE : View.GONE);
    }
}
