package com.lykeke.launcher.desktop;

import android.view.View;

import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.pip.EmbedCardView;

/**
 *
 * <p><b>为什么从这里拆出去</b>：{@link VehicleModeView} 已经贴着 500 行门槛，
 * 这两块卡的共同点是<b>内容都不归本工程画</b>——小部件是别的 App 的视图，
 * 小窗是别的 App 的窗口——因此「建视图 + 把接线事件转出去」是该成组的一件事。
 *
 * <p><b>只做三件事</b>：
 * <ol>
 *   <li>懒建（出厂隐藏的卡不该进构造路径，冷启动不多造两个视图）；</li>
 *   <li>建好时回调一个事件出去，让真正管内容的人（{@code WidgetHost} /
 *       {@code pip/EmbedCardHost}）去接线——本类因此不必认识它们；</li>
 *   <li>日夜档：先记下来，日后才建出来的卡补上同一档。</li>
 * </ol>
 *
 * <p>本类不排位、不判显隐、不落盘、不认识系统小部件 API 与他 App 窗口 API。
 */
final class VehicleExtraTiles {

    /** 新卡建好时通知宿主接线。 */
    interface Listener {
        /** 第三方小部件卡已建好（还没挂进卡片带）。 */
        void onWidgetTileCreated(WidgetTileView tile);

        /** 他 App 小窗卡已建好（还没挂进卡片带）。 */
        void onEmbedCardCreated(EmbedCardView card);
    }

    private final VehicleModeView host;

    /** 接线回调；null 表示没人要接（此时两张卡建出来也不会有人灌内容）。 */
    private Listener listener;

    private WidgetTileView widgetTile;
    private EmbedCardView embedCard;

    /** 最近一次收到的日夜档：卡片懒建，建出来时按这一档上色。 */
    private int dayNightMode = com.lykeke.launcher.daynight.DayNightHelper.MODE_DAY;

    /**
     * @param host 卡片宿主（提供 Context 并成为父视图），不得为 null
     */
    VehicleExtraTiles(VehicleModeView host) {
        this.host = host;
    }

    /**
     * 挂接线回调；传 null 表示不接。
     *
     * <p><b>补发已建好的卡</b>：卡片可能在接线挂上之前就建出来了（{@code VehicleModeView}
     * 构造期的 {@code arrangeTiles} 会把出厂可见卡铺出来，而接线回调要到桌面
     * {@code wireDockBar} 之后才挂得上）。不在这里补发一次，那张卡就永远拿不到内容——
     * 点一下毫无反应，因为它压根没接上选择器。
     */
    void setListener(Listener listener) {
        this.listener = listener;
        if (listener == null) {
            return;
        }
        if (widgetTile != null) {
            listener.onWidgetTileCreated(widgetTile);
        }
        if (embedCard != null) {
            listener.onEmbedCardCreated(embedCard);
        }
    }

    /** 是否已有接线回调（没有时建出来的卡拿不到内容，调用方可据此推迟建卡）。 */
    boolean wired() {
        return listener != null;
    }

    /**
     * 按 token 取卡片视图；不是这两块之一时返回 null（调用方据此回落自己的卡片）。
     *
     * @param tileId 磁贴 token
     */
    View viewOf(String tileId) {
        if (IDesignerController.TILE_WIDGET.equals(tileId)) {
            return widgetTile();
        }
        if (IDesignerController.TILE_EMBED.equals(tileId)) {
            return embedCard();
        }
        return null;
    }

    /** 第三方小部件卡：首用才建，建出来就把接线事件转出去。 */
    WidgetTileView widgetTile() {
        if (widgetTile == null) {
            widgetTile = new WidgetTileView(host.getContext());
            widgetTile.setDayNightMode(dayNightMode);
            if (listener != null) {
                listener.onWidgetTileCreated(widgetTile);
            }
        }
        return widgetTile;
    }

    /** 他 App 小窗卡：同上。状态刷新由宿主在 {@code bind} 里做一次。 */
    EmbedCardView embedCard() {
        if (embedCard == null) {
            embedCard = new EmbedCardView(host.getContext());
            embedCard.setDayNightMode(dayNightMode);
            if (listener != null) {
                listener.onEmbedCardCreated(embedCard);
            }
        }
        return embedCard;
    }

    /** 已建好的小部件卡；没建过返回 null。 */
    WidgetTileView currentWidgetTile() {
        return widgetTile;
    }

    /** 已建好的小窗卡；没建过返回 null。 */
    EmbedCardView currentEmbedCard() {
        return embedCard;
    }

    /** 日夜档：记下来并转发给已建出来的卡。 */
    void setDayNightMode(int mode) {
        dayNightMode = mode;
        if (widgetTile != null) {
            widgetTile.setDayNightMode(mode);
        }
        if (embedCard != null) {
            embedCard.setDayNightMode(mode);
        }
    }

    /**
     *
     *
     * @param mode 日夜档（未判定按日间）
     */
    void setSoftGlassLook(int mode) {
        if (widgetTile != null) {
            widgetTile.setSoftGlassLook(mode);
        }
        // 他 App 小窗的内容由别的 App 画（SurfaceView），我方不碰它的配色；
        // 这里只切本工程自己画的那层外框。
        if (embedCard != null) {
            embedCard.setSoftGlassLook(mode);
        }
    }

    /** 生效显隐：编辑态一律铺出来（隐藏的走幽灵态），否则按该卡的配置收敛。 */
    void applyVisibility(boolean editMode, TileVisibilityQuery query) {
        apply(widgetTile, IDesignerController.TILE_WIDGET, editMode, query);
        apply(embedCard, IDesignerController.TILE_EMBED, editMode, query);
    }

    /** 「这块磁贴该不该显示」的查询口（真相在设计器配置里，本类不持有）。 */
    interface TileVisibilityQuery {
        /** @param tileId 磁贴 token */
        boolean visible(String tileId);
    }

    private static void apply(View tile, String tileId, boolean editMode,
                              TileVisibilityQuery query) {
        if (tile == null) {
            return;
        }
        boolean wanted = query == null || query.visible(tileId);
        tile.setVisibility(editMode || wanted ? View.VISIBLE : View.GONE);
        // 幽灵态不压整块 alpha：卡底与文字一起淡＝对比度被削两次，见 GhostTileStyle
        GhostTileStyle.apply(tile);
    }
}
