package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.List;

/**
 *
 * <p>职责只有一件：计划说哪块磁贴进哪个容器、用什么布局参数，本类就照着挂。
 * 版式怎么算（格数、权重、是否换行）在 {@link TileLayoutHelper}，
 * 显隐与内容态在 {@link WallpaperModeView}——三者不互相掺。
 *
 * 计划里带 {@code SLOT_GRID} 的卡一律进它，其余三个容器的老路径一个字没动——
 * 1 列档因此逐像素不变。
 *
 * <p>抽出它的直接原因：{@code WallpaperModeView} 已贴着 500 行红线，而本轮 F1 要往里加
 * 「按实测底亮度选字色」的接线；把这四十来行搬走，宿主才留得下改动余量。
 */
final class WallpaperTileArranger {

    private final WallpaperTileRegistry tiles;
    private final ViewGroup heroRow;
    private final ViewGroup tilesRow;
    private final ViewGroup smallRow;

    private final TileColumnBand gridBand;

    /**
     * @param tiles    磁贴登记表（token → 视图）
     * @param heroRow  上排大卡位（时钟右侧）
     * @param tilesRow 下排大卡行
     * @param smallRow 小卡行
     * @param gridBand 网格带（双排布局）；null 表示本页没有这块容器
     */
    WallpaperTileArranger(WallpaperTileRegistry tiles, ViewGroup heroRow,
                          ViewGroup tilesRow, ViewGroup smallRow, TileColumnBand gridBand) {
        this.tiles = tiles;
        this.heroRow = heroRow;
        this.tilesRow = tilesRow;
        this.smallRow = smallRow;
        this.gridBand = gridBand;
    }

    /**
     * 按计划重排：先把磁贴全摘下来，再按新顺序挂回去。
     *
     * @param plan 摆放计划（顺序即挂载顺序）
     */
    void apply(List<TileLayoutHelper.Placement> plan) {
        detachAll();
        if (plan == null) {
            return;
        }
        for (TileLayoutHelper.Placement placement : plan) {
            place(placement);
        }
    }

    /**
     * 一条摆放计划落到真实容器上；视图缺失（未知 token）就跳过，不挂空位。
     *
     * <p><b>网格带那一条不带布局参数</b>：{@link TileColumnBand} 自己量自己排，
     * 子视图的宽高由它统一给，传进去的 {@code LayoutParams} 会被覆盖——直接按带子的
     * 那一份占位参数挂，避免出现「XML 参数与网格算法各说一套」。
     */
    private void place(TileLayoutHelper.Placement placement) {
        View tile = tiles.view(placement.tileId());
        if (tile == null) {
            return;
        }
        if (placement.isGrid() && gridBand != null) {
            gridBand.addView(tile, TileColumnBand.paramsFor());
            return;
        }
        containerFor(placement.slot()).addView(tile, placement.params());
    }

    /** 摆放计划里的容器编号 → 真实容器。 */
    private ViewGroup containerFor(int slot) {
        if (slot == TileLayoutHelper.SLOT_HERO) {
            return heroRow;
        }
        return slot == TileLayoutHelper.SLOT_SMALL ? smallRow : tilesRow;
    }

    /** 先把所有磁贴从容器摘下来，再按新顺序挂回去。 */
    private void detachAll() {
        for (View tile : tiles.all()) {
            ViewGroup parent = (ViewGroup) tile.getParent();
            if (parent != null) {
                parent.removeView(tile);
            }
        }
    }

    /**
     * 取某个视图的左边距（大卡之间靠它留白）。
     *
     * @return 不是 {@link LinearLayout.LayoutParams} 时返回 0
     */
    static int leftMarginOf(View view) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        return lp instanceof LinearLayout.LayoutParams
                ? ((LinearLayout.LayoutParams) lp).leftMargin : 0;
    }
}
