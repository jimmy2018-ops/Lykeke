package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <hr>
 * <p><b>补的是用户实报的两条缺失</b>：「桌面小部件怎么增减？好像没办法删除」与
 * 「小部件没办法调大小」。在这之前，这两件事分别只藏在「确认键切显隐」与
 * 「长按确认键循环格数」里——功能在，但<b>屏幕上没有任何入口</b>，触摸屏用户永远找不到。
 *
 * <p><b>它由三块组成</b>：
 * <ol>
 *   <li>{@link DesignerToolbar}：常显的三个按钮——添加 / 移除 / 调大小；</li>
 *   <li>{@link DesignerPickerPanel}：点「添加」后弹出的<b>居中小弹层 + 图标网格</b>
 *       已加的带「✓」、没加的半透明，点一下切换；</li>
 *   <li>本类：把两者的按钮翻成控制器调用，并维护「清单开着吗」这一个状态。</li>
 * </ol>
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 已经贴着 500 行纯代码门槛，
 * 而这一块（两套视图 + 五个动作 + 焦点接力）是完整的、可独立阅读的一件事。
 * 抽出来之后覆盖层只保留一句 {@code actions.bind(controller, desktop)} 与三个转发。
 *
 * <p><b>写路径只有一条</b>：三种动作全落到 {@link IDesignerController} 的既有写原语
 * （{@code toggleVisible} / {@code setSpan}），因此落盘时机、回滚快照、能力门拦截
 * 与方向键路径<b>完全同一套</b>，不存在「按钮改了不落盘」这类两套答案。
 *
 * <p><b>「移除」= 置为未启用</b>：磁贴注册表是编译期常量（每种模式认哪几张卡），
 * 删项会让落盘串与老版本解析对不上。用户看到的效果是「这张卡从桌面上没了」，
 * 在「添加」里还能拿回来——这也是本工程既有「隐藏只是不显示、卡仍留在清单里」的口径。
 */
final class DesignerActionDock {

    /** 磁贴文案 key → 字符串资源 id；与状态条、绘制层同一套 key。 */
    private static final Map<String, Integer> LABEL_RES = new HashMap<String, Integer>();

    static {
        LABEL_RES.put("tile_music", R.string.designer_tile_music);
        LABEL_RES.put("tile_weather", R.string.designer_tile_weather);
        LABEL_RES.put("tile_tire", R.string.designer_tile_tire);
        LABEL_RES.put("tile_clock", R.string.designer_tile_clock);
        LABEL_RES.put("tile_vehicle", R.string.designer_tile_vehicle);
        LABEL_RES.put("tile_mileage", R.string.designer_tile_mileage);
        LABEL_RES.put("tile_energy", R.string.designer_tile_energy);
        LABEL_RES.put("tile_widget", R.string.designer_tile_widget);
        LABEL_RES.put("tile_embed", R.string.designer_tile_embed);
        LABEL_RES.put("tile_combined", R.string.designer_tile_combined);
    }

    private final DesignerToolbar toolbar;
    private final DesignerPickerPanel picker;

    /** 覆盖层，用于重绘（清单开合会改变布局，需要让覆盖层知道）。 */
    private View host;

    private IDesignerController controller;

    /**
     * @param host 覆盖层根（本类把两个视图挂进它的子视图表）
     */
    DesignerActionDock(FrameLayout host) {
        Context context = host.getContext();
        this.host = host;
        this.toolbar = new DesignerToolbar(context);
        this.picker = new DesignerPickerPanel(context);
        toolbar.setVisibility(View.GONE);
        picker.setVisibility(View.GONE);
        toolbar.setListener(new DesignerToolbar.Listener() {
            @Override
            public void onAddRequested() {
                openPicker();
            }

            @Override
            public void onRemoveRequested() {
                removeSelected();
            }

            @Override
            public void onResizeRequested() {
                resizeSelected();
            }
        });
        picker.setListener(new DesignerPickerPanel.Listener() {
            @Override
            public void onTileToggled(int index) {
                toggleTileAt(index);
            }
        });
        picker.setOnClose(new Runnable() {
            @Override
            public void run() {
                closePicker();
            }
        });
        host.addView(toolbar, toolbar.layoutParamsFor(0));
        host.addView(picker, picker.layoutParamsFor());
    }

    /** 换控制器（与覆盖层 {@code bind} 同步）。 */
    void bind(IDesignerController controller) {
        this.controller = controller;
    }

    /** 进编辑态：工具条出现，清单收起。 */
    void onEnterEdit() {
        toolbar.setVisibility(View.VISIBLE);
        picker.setVisibility(View.GONE);
        refreshAvailability();
    }

    /** 退出编辑态：两个都收（否则下一次进别处还飘着上一轮的清单）。 */
    void onExitEdit() {
        toolbar.setVisibility(View.GONE);
        picker.setVisibility(View.GONE);
    }

    /** 选中项变了：刷新「移除 / 调大小」的可用性。 */
    void onSelectionChanged() {
        refreshAvailability();
    }

    /** 「添加小部件」清单是否开着（按键路由要据此决定返回键归谁）。 */
    boolean isPickerOpen() {
        return picker.getVisibility() == View.VISIBLE;
    }

    /** 收起清单；返回 false 表示本来就没开。 */
    boolean closePicker() {
        if (picker.getVisibility() != View.VISIBLE) {
            return false;
        }
        picker.setVisibility(View.GONE);
        host.invalidate();
        return true;
    }

    /** 焦点给工具条第一个按钮（覆盖层从最后一块磁贴按下键时走这条）。 */
    boolean focusToolbar() {
        return toolbar.getVisibility() == View.VISIBLE && toolbar.focusFirst();
    }

    /** 焦点给网格第一格（弹层打开时）。 */
    boolean focusPicker() {
        return picker.getVisibility() == View.VISIBLE && picker.focusFirstRow();
    }

    /**
     * 打开「添加小部件」清单。
     *
     * <p>每次都按当前控制器状态重画：用户可能刚切过显隐，缓存一份会把旧状态当新初值。
     */
    void openPicker() {
        if (controller == null) {
            return;
        }
        renderPicker();
        picker.applyMaxHeight(host.getHeight());
        picker.setVisibility(View.VISIBLE);
        picker.focusFirstRow();
        host.invalidate();
    }

    /**
     * 移除当前选中的磁贴（置为未启用）。
     *
     * @return true 表示确实提交了一次改动
     */
    boolean removeSelected() {
        int index = selectedIndex();
        if (index < 0 || controller.tiles().get(index).visible() == false) {
            return false;
        }
        controller.toggleVisible(index);
        refreshAvailability();
        host.invalidate();
        return true;
    }

    /**
     * 把当前选中的磁贴调大一格（与长按确认键同一个出口 {@link DesignerSizeBadge#cycle}）。
     *
     * <p><b>这就是「小部件没办法调大小」的屏幕入口</b>：每按一次宽一格，
     * 6 格之后回到 2 格（{@link DesignerSizeBadge#nextSpan} 的口径）。
     * 尺寸经 {@code setSpan} 落盘，退出编辑时统一提交，重启后保持。
     *
     * @return true 表示确实提交了一次改动
     */
    boolean resizeSelected() {
        if (selectedIndex() < 0) {
            return false;
        }
        boolean changed = DesignerSizeBadge.cycle(controller);
        refreshAvailability();
        host.invalidate();
        return changed;
    }

    // ---------------- 内部 ----------------

    /** 当前选中下标；没选中返回 -1。 */
    private int selectedIndex() {
        return controller == null ? -1 : controller.selectedIndex();
    }

    /** 按有没有选中项收敛按钮可用性。 */
    private void refreshAvailability() {
        toolbar.setSelectionAvailable(selectedIndex() >= 0);
    }

    /** 按当前清单重画「添加小部件」面板。 */
    private void renderPicker() {
        picker.render(controller.tiles(), new DesignerPickerPanel.NameSource() {
            @Override
            public String nameOf(TileConfig tile, int index) {
                return nameOfTile(tile);
            }
        });
    }

    /** 清单里点了某一格：切它的显隐，再重画网格（用户要当场看见状态变了）。 */
    private void toggleTileAt(int index) {
        if (controller == null || index < 0 || index >= controller.tiles().size()) {
            return;
        }
        controller.toggleVisible(index);
        renderPicker();
        // 重画会重建所有格子：焦点必须搬回同一格，否则连按确认键的第二次会落空
        picker.focusCell(index);
        host.invalidate();
    }

    /** 磁贴 token → 中文名；未知 key 原样显示，不吞信息。 */
    String nameOfTile(TileConfig tile) {
        if (tile == null) {
            return "";
        }
        Integer res = LABEL_RES.get(tile.label());
        if (res == null) {
            String key = tile.label();
            return key == null || key.length() == 0 ? tile.id() : key;
        }
        return host.getContext().getString(res);
    }
}
