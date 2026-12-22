package com.lykeke.launcher.music;

import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么单独一个类</b>：{@code MusicPageView} 已经贴着 500 行门槛，
 * 而「一枚按钮接一个出口、出口没注入就藏起来」是一句与播放编排无关的话。
 * 写成两段就是十几行；抽出来是十几行，但页面少十几行、这一段逻辑也有地方放。
 *
 * 底部那一排四个入口原来压在桌面 Dock 那条水平带上，
 * 而且那一带的触摸会被 Dock 抢走（同一文档 §2.1）。
 * 四个入口因此全部搬进 {@link MusicPageActionRail}（左侧竖轨）。
 *
 * <p><b>口径</b>：出口没注入 → 那一条<b>不显示</b>（GONE）——
 *
 * <p><b>分层</b>：本类只 import {@code android.view.*} 与本包的 UI 类。
 */
final class MusicPageEntryBinder {

    private MusicPageEntryBinder() {
    }

    /**
     *
     * @param page     音乐页
     * @param launcher 打开曲库页的动作；null 表示没有这个出口
     */
    static void bindLibraryEntry(MusicPageView page, MusicPageView.LibraryLauncher launcher) {
        bind(page, MusicPageActionRail.ITEM_LIBRARY, launcher == null ? null : new Runnable() {
            @Override
            public void run() {
                launcher.openLibrary();
            }
        });
    }

    /**
     *
     * @param page     音乐页
     * @param launcher 打开队列页的动作；null 表示没有这个出口
     */
    static void bindQueueEntry(MusicPageView page, MusicQueueLauncher launcher) {
        bind(page, MusicPageActionRail.ITEM_QUEUE, launcher == null ? null : new Runnable() {
            @Override
            public void run() {
                launcher.openQueue();
            }
        });
    }

    /**
     * 通用接线：找竖轨里那一项、接点击、按出口有没有决定显隐。
     *
     * @param page    音乐页
     * @param index   竖轨里的项号
     * @param action  按下去做什么；null 表示不显示这一项
     */
    private static void bind(MusicPageView page, int index, final Runnable action) {
        if (page == null) {
            return;
        }
        View item = page.actionRailItem(index);
        if (item == null) {
            return;
        }
        if (action == null) {
            item.setVisibility(View.GONE);
            return;
        }
        item.setVisibility(View.VISIBLE);
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
    }
}
