package com.lykeke.launcher.desktop;

import android.view.View;

import com.lykeke.launcher.R;

/**
 * 设计器几何标记（ui 层，一处定义两处用）：把「视图 ↔ 可编辑对象的 token」写进 View 的 tag。
 *
 * <p>设计器覆盖层（{@link DesignerOverlayView}）不认具体的容器类型，只按 {@code ViewGroup}
 * 遍历子 View 取几何；子 View 是不是可编辑对象、是哪一个，靠本类打上的 tag 认。
 * 打 tag 的一侧是各模式视图（壁纸 / 车辆）与 Dock 快捷行，读 tag 的一侧只有覆盖层——
 * 两边共用这一份常量，字符串不会各写一套写歪。
 *
 * {@code music / weather / tire / …}，Dock 槽位的 token 是 {@code dock_slot_0 … dock_slot_3}
 * （见 {@code DockDesigner.slotToken}）。两者词表不相交，且查询时容器也不同
 * （磁贴容器 vs Dock 快捷行），因此不需要第二个专属 id——多一个 id 只是多一处会对不齐的定义。
 *
 * <p>用 {@link View#setTag(int, Object)} 的专属资源 id 而不是 {@link View#setTag(Object)}：
 * 后者是通用槽，第三方控件与列表复用也可能占用，专属 id 不会互相踩。
 */
final class TileTag {

    /** 对象 token 标记：值为 {@code String}，磁贴取 {@code IDesignerController.TILE_*}、槽位取 {@code DockDesigner.slotToken(int)}。 */
    static final int TILE_ID = R.id.tag_tile_id;

    private TileTag() {
    }

    /** 给可编辑视图打上 token 标记。 */
    static void mark(View tile, String tileId) {
        if (tile != null) {
            tile.setTag(TILE_ID, tileId);
        }
    }

    /** 取视图的 token 标记；不是可编辑对象（或没打过标记）返回 null。 */
    static String idOf(View view) {
        Object tag = view == null ? null : view.getTag(TILE_ID);
        return tag instanceof String ? (String) tag : null;
    }
}
