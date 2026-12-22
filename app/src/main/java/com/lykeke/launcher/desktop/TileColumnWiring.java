package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 *
 * <hr>
 * <p><b>它管什么</b>：列数一变，桌面上要有四处跟着变——网格带露不露、两个大卡行收不收、
 * 布局器认哪一档、设置键写没写。这四件事必须同时成立，所以收在一个类里，
 * 由 {@link WallpaperModeView} 持有一个实例、只在「重排」与「换档」两个入口调它。
 *
 * <p><b>为什么单独一个类</b>：{@code WallpaperModeView} 本来就是全工程最大的模式视图
 * （加本功能之前 499 行纯代码，正贴着 500 行上限）。列数这一块自带「建容器 / 切显隐 /
 * 读写设置 / 落盘失败不重排」四条规则，塞进去必然顶穿门槛。
 *
 * <p><b>只改坐标、不改数据顺序</b>：切档时子视图的先后一个字不动，只是「谁在屏上、
 * 摆在哪」。因此切回 1 列时旧版式照样成立，一张卡都不会丢。
 *
 * <p>不碰磁贴内容、不碰显隐（那是 {@link WallpaperModeView} 的事）、不碰焦点。
 */
final class TileColumnWiring {

    /** 网格带（代码建、出厂 GONE）；布局结构不符时为 null。 */
    private final TileColumnBand band;

    /** 上排大卡行与下排大卡行：多列档要整体收起，让网格带独占剩余高度。 */
    private final ViewGroup topRow;
    private final ViewGroup tilesRow;

    /** 布局器：列数最终要落到它身上（它才是排版权重的持有者）。 */
    private final TileLayoutHelper layout;

    private final Context context;

    private TileColumnWiring(Context context, TileColumnBand band, ViewGroup topRow,
                             ViewGroup tilesRow, TileLayoutHelper layout) {
        this.context = context;
        this.band = band;
        this.topRow = topRow;
        this.tilesRow = tilesRow;
        this.layout = layout;
    }

    /**
     * 按内容列建一次：网格带挂进内容列最后一个位置（排在两个大卡行之后），出厂 GONE。
     *
     * @param context       取密度与资源
     * @param contentColumn 壁纸模式的内容列（竖排）；null 时整块不建，本类退化成空壳
     * @param topRow        上排大卡行
     * @param tilesRow      下排大卡行
     * @param layout        布局器
     * @return 接线对象，永不为 null
     */
    static TileColumnWiring attach(Context context, LinearLayout contentColumn,
                                   ViewGroup topRow, ViewGroup tilesRow,
                                   TileLayoutHelper layout) {
        TileColumnBand band = null;
        if (context != null && contentColumn != null) {
            band = new TileColumnBand(context);
            band.setVisibility(View.GONE);
            contentColumn.addView(band, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        return new TileColumnWiring(context, band, topRow, tilesRow, layout);
    }

    /** 网格带（设计器拖拽落点要用它反查）；没建起来时 null。 */
    TileColumnBand band() {
        return band;
    }

    /** 当前列数（读的是布局器那一份，不另存副本）。 */
    int columns() {
        return layout == null ? TileColumnGrid.DEFAULT : layout.columns();
    }

    /**
     * 拖拽落点反查用的网格带：**只有双排档才交**。
     *
     * <p>单列档如果把 {@link #band()} 直接交出去，拖拽会盯着一个 0 高的带子反查——
     * 越界恒 −1，落点冻在拿起那一刻，出厂默认档直接拖不动。
     * 单列档交 null，拖拽走回原来的行内反查。
     */
    TileColumnBand dragBand() {
        return TileColumnGrid.usesGridForDrag(columns()) ? band : null;
    }

    /**
     * 从设置里回读一次并把版式切过去。
     *
     * @return true 表示列数确实变了
     */
    boolean syncFromSettings() {
        if (layout == null) {
            return false;
        }
        int saved = TileColumnSettings.columns(settings());
        if (saved == layout.columns()) {
            return false;
        }
        layout.setColumns(saved);
        syncContainers();
        return true;
    }

    /**
     * 按当前列数切容器：多列时两个大卡行收起、网格带露出；1 列时反过来。
     *
     * <p><b>小卡行为什么不收</b>：它还装着桌面快捷方式那一段（用户数据，不进设计器白名单）。
     * 多列档下小磁贴已经进了网格带，行里只剩快捷方式——那一段必须继续可见，
     * 否则「切到双排」会把用户配的快捷方式一起藏掉。
     */
    void syncContainers() {
        if (band == null || layout == null) {
            return;
        }
        boolean multi = layout.columns() > TileColumnGrid.ONE;
        band.setColumns(layout.columns());
        band.setVisibility(multi ? View.VISIBLE : View.GONE);
        if (topRow != null) {
            topRow.setVisibility(multi ? View.GONE : View.VISIBLE);
        }
        if (tilesRow != null) {
            tilesRow.setVisibility(multi ? View.GONE : View.VISIBLE);
        }
    }

    /**
     * 换档：落盘成功才把版式切过去。
     *
     * <p><b>为什么失败就不切</b>：写盘失败时若已经把界面重排了，用户看到的是一个重启就
     * 消失的版式。宁可让这一下看起来没反应，也不给一个会自己变回去的绿灯。
     *
     * @param columns 目标列数，越界先收敛
     * @return true 表示已落盘并切过去
     */
    boolean apply(int columns) {
        if (layout == null) {
            return false;
        }
        int safe = TileColumnGrid.clamp(columns);
        if (!TileColumnSettings.setColumns(settings(), safe)) {
            return false;
        }
        layout.setColumns(safe);
        syncContainers();
        return true;
    }

    /** 设置存取口；无 Context（纯 JVM 单测）时为 null，读写退化成默认值 / 静默失败。 */
    private com.lykeke.launcher.domain.ISettingsStore settings() {
        return context == null
                ? null : com.lykeke.launcher.domain.SettingsStores.get(context);
    }

    /**
     * 按落盘值初始化一次（构造期调）。
     *
     * <p>与 {@link #syncFromSettings()} 同一出口：初值与回读走同一条路，
     * 不会出现「开机那次按 A 算、之后按 B 算」。
     *
     * @param saved 落盘列数；非法值由 {@link TileColumnGrid#clamp} 收敛
     */
    void initColumns(int saved) {
        if (layout != null) {
            layout.setColumns(TileColumnGrid.clamp(saved));
        }
        syncContainers();
    }

    /**
     * 重排之后补一帧新布局。
     *
     * <p>切档那一刻必须立刻要一帧，否则屏幕会停在切换前那一帧（等下一次别的原因触发的
     * measure）。网格带、宿主页两处都要请求：带子的宽高由它自己算。
     *
     * @param host 宿主页（壁纸模式视图）
     */
    void requestRelayout(ViewGroup host) {
        if (band != null) {
            band.requestLayout();
        }
        if (host != null) {
            host.requestLayout();
        }
    }
}
