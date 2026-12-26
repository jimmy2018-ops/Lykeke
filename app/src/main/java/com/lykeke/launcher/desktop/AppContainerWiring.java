package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 壁纸模式「应用容器卡片」（方向 B）装配器（UI 表现层）。
 *
 * <p>负责把闭合态底部横条（{@link AppContainerBarView}）与展开态疏排分页浮卡
 * （{@link AppContainerFloatCardView}）挂载进 {@link WallpaperModeView}，并在展开期间
 * 暂隐底层重叠大卡/车控条及锁死底层焦点以杜绝双层玻璃重影；同时向宿主与工程师暴露清晰的数据与动作接线口。
 */
public final class AppContainerWiring {

    private final WallpaperModeView host;
    private final ViewGroup contentColumn;
    private final View topRow;
    /** 重叠底层（暂隐对象）：建得比本接线晚的（如双排档网格带）可以再往里加。 */
    private final List<View> overlapViews = new ArrayList<View>();
    private final Map<View, Integer> maskedVisibilities = new IdentityHashMap<View, Integer>();
    private boolean masked;
    private final AppContainerBarView barView;
    private final AppContainerFloatCardView floatCard;

    private boolean expanded;
    private AppContainerContract.ActionListener actionListener;
    private AppContainerContract.ExpandedChangeListener expandedChangeListener;

    private AppContainerWiring(WallpaperModeView host, View contentRoot,
                               View topRow, View... overlapViews) {
        this.host = host;
        this.contentColumn = contentRoot instanceof ViewGroup ? (ViewGroup) contentRoot : null;
        this.topRow = topRow;
        if (overlapViews != null) {
            for (View v : overlapViews) {
                addOverlapView(v);
            }
        }
        this.barView = contentRoot != null
                ? (AppContainerBarView) contentRoot.findViewById(R.id.view_app_container_bar)
                : null;
        this.floatCard = new AppContainerFloatCardView(host.getContext());
        if (host != null) {
            host.addView(floatCard, new WallpaperModeView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        wireInternal();
    }

    static AppContainerWiring attach(WallpaperModeView host, View contentRoot,
                                     View topRow, View... overlapViews) {
        return new AppContainerWiring(host, contentRoot, topRow, overlapViews);
    }

    private void wireInternal() {
        if (barView != null) {
            barView.setOnExpandRequested(this::expand);
            barView.setOnAppClickListener(item -> {
                if (actionListener != null) {
                    actionListener.onAppActivated(item);
                }
            });
            barView.setOnAppLongClickListener(floatCard::showActionMenu);
            barView.setOnRefreshRequested(() -> {
                if (actionListener != null) {
                    actionListener.onRefreshRequested();
                }
            });
        }
        floatCard.setOnCollapseRequested(this::collapse);
    }

    void registerWith(CardRegistration cards) {
        if (cards != null && barView != null) {
            cards.registerPlate(barView);
        }
    }

    void setDayNightMode(int mode) {
        if (barView != null) {
            barView.setDayNightMode(mode);
        }
        floatCard.setDayNightMode(mode);
    }

    void setSoftGlassLook(int mode) {
        if (barView != null) {
            barView.setSoftGlassLook(mode);
        }
        floatCard.setDayNightMode(mode);
    }

    /** 注入已装应用列表：非空进正常态，空或 null 进空态。 */
    public void setApps(List<AppItem> apps) {
        if (barView != null) {
            barView.setApps(apps);
        }
        floatCard.setApps(apps);
    }

    /** 通知容器进入加载骨架态。 */
    public void showLoading() {
        if (barView != null) {
            barView.showLoading();
        }
        floatCard.showLoading();
    }

    /** 通知容器进入错误重试态。 */
    public void showError() {
        if (barView != null) {
            barView.showError();
        }
        floatCard.showError();
    }

    /** 更新最近选定/启动的应用包名高亮。 */
    public void setSelectedPackage(String packageName) {
        if (barView != null) {
            barView.setSelectedPackage(packageName);
        }
        floatCard.setSelectedPackage(packageName);
    }

    /** 注册应用点击 / 菜单动作 / 刷新回调（工程师接线入口）。 */
    public void setActionListener(AppContainerContract.ActionListener listener) {
        this.actionListener = listener;
        floatCard.setActionListener(listener);
    }

    /** 注册展开/收起状态监听（宿主用于刷新返回钮与模式切页守卫）。 */
    public void setExpandedChangeListener(AppContainerContract.ExpandedChangeListener listener) {
        this.expandedChangeListener = listener;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void expand() {
        if (expanded) {
            return;
        }
        expanded = true;
        updateTopSafeInset();
        maskOverlapViews(true);
        floatCard.show();
        notifyExpandedChanged(true);
    }

    public void collapse() {
        if (!expanded) {
            return;
        }
        expanded = false;
        floatCard.hide(() -> {
            if (!expanded) {
                maskOverlapViews(false);
                if (barView != null) {
                    barView.restoreFocusAfterCollapse();
                }
            }
        });
        notifyExpandedChanged(false);
    }

    boolean handleMenuKey() {
        if (!expanded) {
            return false;
        }
        View focused = floatCard.findFocus();
        if (focused instanceof AppContainerSlotCell && ((AppContainerSlotCell) focused).item() != null) {
            floatCard.showActionMenu(((AppContainerSlotCell) focused).item());
            return true;
        }
        return false;
    }

    AppContainerBarView barView() {
        return barView;
    }

    AppContainerFloatCardView floatCard() {
        return floatCard;
    }

    private void updateTopSafeInset() {
        if (topRow == null || contentColumn == null) {
            return;
        }
        int safeTop = contentColumn.getPaddingTop() + topRow.getBottom();
        if (safeTop > 0) {
            floatCard.setTopSafeInsetPx(safeTop);
        }
    }

    /**
     * 把一个展开期间要暂隐的重叠底层登记进来。
     *
     * <p>双排档的网格带建得比本接线晚，所以除了 {@link #attach} 的入参还留了这个入口。
     * 重复登记同一视图会被忽略。
     */
    void addOverlapView(View view) {
        if (view == null || overlapViews.contains(view)) {
            return;
        }
        overlapViews.add(view);
        if (masked) {
            maskOne(view);
        }
    }

    /**
     * 展开期间的重叠底层遮挡：暂隐大卡 / 车控条 / 小卡行 / 网格带，并锁死底层焦点。
     *
     * <p>原可见性只记一次：重复 expand / collapse 不能把上一次的 {@code INVISIBLE}
     * 当成原态再存回去，否则底层再也回不来。
     */
    private void maskOverlapViews(boolean hide) {
        if (hide) {
            if (contentColumn != null) {
                contentColumn.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            }
            for (int i = 0; i < overlapViews.size(); i++) {
                maskOne(overlapViews.get(i));
            }
            masked = true;
        } else {
            for (int i = 0; i < overlapViews.size(); i++) {
                View v = overlapViews.get(i);
                if (v == null) {
                    continue;
                }
                Integer original = maskedVisibilities.remove(v);
                if (original != null) {
                    v.setVisibility(original);
                }
            }
            if (contentColumn != null) {
                contentColumn.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            }
            masked = false;
            // 遮罩期间 syncSmallRow() 被闸住不写入；此处立刻补一次重算，
            // 覆盖「展开前小卡行 GONE、展开中新增快捷方式」这一时序下的残缺态。
            host.syncSmallRow();
        }
    }

    private void maskOne(View view) {
        if (view == null || maskedVisibilities.containsKey(view)) {
            return;
        }
        int original = view.getVisibility();
        maskedVisibilities.put(view, original);
        if (original == View.VISIBLE) {
            view.setVisibility(View.INVISIBLE);
        }
    }

    /** 当前是否处于遮罩（重叠底层已暂隐、底层焦点已锁）。 */
    boolean isMaskingOverlaps() {
        return masked;
    }

    private void notifyExpandedChanged(boolean value) {
        if (expandedChangeListener != null) {
            expandedChangeListener.onExpandedChanged(value);
        }
    }
}
