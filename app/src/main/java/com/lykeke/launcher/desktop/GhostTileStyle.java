package com.lykeke.launcher.desktop;

import android.view.View;

import com.lykeke.launcher.designer.TileConfig;

/**
 *
 * <p><b>为什么要有这个类</b>：上一版两处模式视图各写一遍
 * {@code tile.setAlpha(editMode && !wanted ? 0.35f : 1f)}，于是幽灵态把
 * <b>整块</b>（卡片底 + 全部文字）一起压到 35% 不透明。卡片底从 70% 白淡到约 24% 白、
 * 文字同时淡到 35%，对比度被<b>双向</b>削掉：最暗壁纸上音乐副标题只剩 1.25:1、
 * 天气弱文字 1.18:1，正文门槛 4.5:1 差了将近四倍。
 *
 * <p><b>本轮的判决：幽灵态不压整块 alpha</b>（{@link #TILE_ALPHA} 恒为 1）。
 * 「这块没启用」由<b>卡片外的装饰</b>表达——见 {@link DesignerOverlayPainter} 的虚线框；
 * 卡片内部一个像素都不压，文字因此与正常态<b>完全同对比度</b>。
 * 理由写在 {@code DESIGN.md §9}：看不见的提示等于把信息删掉，而幽灵态要表达的恰恰是
 * 「它还在，只是没开」。
 *
 * <p><b>为什么不走「只淡卡片底」</b>：卡片底是共享 {@code ConstantState} 的状态列表
 * drawable（{@code bg_card_light_selector}），{@code setAlpha} 会连带改到同屏其它卡片，
 * 且焦点态换 drawable 后又会丢；想按实例调透明度只能新增 drawable 变体，触碰
 * 「不新增颜色 / dimens / drawable」这条红线。描边在覆盖层画，既不动卡片资源，
 * 也不会因为卡片换 drawable 而失效。
 *
 * <p><b>分层</b>：本类只读 {@link TileConfig#visible()}，不落盘、不读存储、不认识日夜档。
 * 静态无状态，不持有 View。
 */
final class GhostTileStyle {

    /**
     * 幽灵磁贴的整块透明度。
     *
     * <p>恒为 1，不是「暂时调高」：整块透明会让文字与卡底同时变淡，
     * 这是被本轮实测否决的表达方式，不是可调参数。
     */
    static final float TILE_ALPHA = 1f;

    private GhostTileStyle() {
    }

    /**
     * 把一块磁贴刷成幽灵态（或从幽灵态还原）。
     *
     * <p>只有一件事：把整块 alpha 钉在 {@link #TILE_ALPHA}。显隐（VISIBLE / GONE）
     * 仍归调用方的编辑态逻辑——编辑态下幽灵磁贴必须铺出来，否则选不中也切不回来。
     *
     * @param tile 磁贴视图；为 null 时零动作（布局缺件不该让编辑态崩）
     */
    static void apply(View tile) {
        if (tile != null) {
            tile.setAlpha(TILE_ALPHA);
        }
    }

    /**
     * 这块磁贴当前是不是幽灵态（未启用）。
     *
     * @param tile 磁贴配置；为 null 视为不是（没有配置时按显示处理，与模式视图同一条判据）
     * @return true 表示未启用，覆盖层该给它画幽灵描边
     */
    static boolean isGhost(TileConfig tile) {
        return tile != null && !tile.visible();
    }
}
