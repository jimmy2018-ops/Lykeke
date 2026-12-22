package com.lykeke.launcher.desktop;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

/**
 * 磁贴几何查询（UI 表现层）：按 token 在容器里找磁贴视图，并换算到覆盖层坐标系。
 *
 * 而覆盖层已顶在 500 行上限上。抽出来后「怎么找磁贴、怎么换算坐标」只有一处，
 * 高亮框与落点竖条因此永远对齐同一块磁贴。
 *
 * <p>认磁贴只靠 {@link TileTag} 打上的 token，不认视图类型、也不认容器的层数——
 * 容器与磁贴之间隔着几层布局由各模式视图自己决定。
 *
 * <p>无状态：全部是静态方法，不持有 View、不缓存，避免长生命周期引用钉住已销毁的视图。
 */
final class TileTagGeometry {

    private TileTagGeometry() {
    }

    /**
     * 取磁贴视图在覆盖层坐标系里的矩形。
     *
     * @param container 磁贴容器（壁纸 / 车辆模式视图）
     * @param overlay   覆盖层，坐标系原点
     * @param tileId    磁贴 token
     * @param out       结果矩形
     * @return true 表示取到了；磁贴不在容器里或还没布局（宽高为 0）时为 false
     */
    static boolean boundsOf(ViewGroup container, View overlay, String tileId, Rect out) {
        View tile = find(container, tileId);
        if (tile == null || overlay == null || tile.getWidth() <= 0 || tile.getHeight() <= 0) {
            return false;
        }
        int[] tileLocation = new int[2];
        int[] selfLocation = new int[2];
        tile.getLocationInWindow(tileLocation);
        overlay.getLocationInWindow(selfLocation);
        int left = tileLocation[0] - selfLocation[0];
        int top = tileLocation[1] - selfLocation[1];
        out.set(left, top, left + tile.getWidth(), top + tile.getHeight());
        return true;
    }

    /**
     * 在容器里按 token 找磁贴视图（深度优先）。
     *
     * @param container 容器，可为 null
     * @param tileId    磁贴 token，可为 null
     * @return 对应视图；找不到返回 null
     */
    static View find(ViewGroup container, String tileId) {
        if (container == null || tileId == null) {
            return null;
        }
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (tileId.equals(TileTag.idOf(child))) {
                return child;
            }
            if (child instanceof ViewGroup) {
                View found = find((ViewGroup) child, tileId);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
