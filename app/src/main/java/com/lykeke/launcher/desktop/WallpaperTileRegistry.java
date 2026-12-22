package com.lykeke.launcher.desktop;

import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 壁纸模式的「磁贴 token → 视图」登记表（ui 层）。
 *
 * <p>从 {@link WallpaperModeView} 抽出来的唯一职责：把 token 与视图的对应关系、以及
 * 编辑覆盖层认磁贴用的 {@link TileTag} 标记，收在一处。重排（按 token 找视图）、
 * 编排名（打 tag）、焦点遍历（列出全部磁贴）三个用途都从这里取，不再各写一份查找表。
 *
 * <p><b>登记顺序即遍历顺序</b>：{@link #all()} 按登记先后返回，与桌面上的出厂顺序一致，
 * 焦点落点与动效错峰因此不需要另一份序号。
 *
 * <p><b>只装引用</b>：不持有存储、不读配置、不落盘、不认识尺寸档与显隐态——
 * 那些的唯一真相在 {@link com.lykeke.launcher.designer.IDesignerController}。
 * 未知 token 查不到就是 null（既有语义），不抛异常、不凭空造视图。
 */
final class WallpaperTileRegistry {

    /** token → 视图，保持登记顺序（{@link LinkedHashMap} 的顺序即桌面出厂顺序）。 */
    private final Map<String, View> tiles = new LinkedHashMap<String, View>();

    /**
     * 登记一块磁贴：给视图打上 token 标记，并记住它供按 token 查找。
     *
     * <p>同一 token 重复登记时以后登记者为准（布局里出现两块同 token 视图时，
     * 桌面只认最后挂上的那块，避免同一块磁贴被摆两次）。
     *
     * @param tileId 磁贴 token，取值见 {@code IDesignerController.TILE_*}；为 null 时忽略
     * @param view   磁贴视图；为 null 时忽略（布局缺件不该让桌面崩）
     */
    void register(String tileId, View view) {
        if (tileId == null || view == null) {
            return;
        }
        tiles.remove(tileId);
        tiles.put(tileId, view);
        TileTag.mark(view, tileId);      // 编辑覆盖层按 tag 认磁贴，不认视图类型
    }

    /**
     * 按 token 取视图。
     *
     * @param tileId 磁贴 token
     * @return 对应视图；未登记的 token 返回 null（调用方跳过，不编造）
     */
    View view(String tileId) {
        return tileId == null ? null : tiles.get(tileId);
    }

    /** 全部磁贴，顺序 = 登记顺序，供焦点遍历与动效错峰用；只读副本。 */
    List<View> all() {
        return Collections.unmodifiableList(new ArrayList<View>(tiles.values()));
    }

    /** 是否为本登记表管的磁贴（焦点遍历用它把磁贴与文本块区分开）。 */
    boolean contains(View view) {
        return view != null && tiles.containsValue(view);
    }
}
