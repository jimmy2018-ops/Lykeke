package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.widget.WidgetProvider;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>照既有 {@link DockAppPickerView} 的范式</b>：整页走 {@code ui/PageOverlay} 承载，
 * 不新增 Activity，返回键天然关闭；列表每行 {@code focusable} + {@code clickable}，
 * 方向键上下遍历、确认键选定、返回键关闭，全程不依赖坐标点击。
 *
 * <p><b>本类不查系统、不落盘</b>：可挂清单由宿主经 {@link #setProviders} 灌进来，
 * 「选中哪个」经 {@link OnProviderPick} 交回宿主，绑定与落盘全在业务层
 * {@code widget/IAppWidgetHostController}。
 *
 * <p><b>空状态是主路径</b>：车机上一个第三方小部件都没有是预期情况，
 * 此时给一句「这台车机没有可挂的桌面小部件」并收起列表，不乱画空行。
 *
 * <p><b>已挂标记</b>：已经挂上的条目在行首显示「已挂」，确认键对它执行解绑，
 * 对未挂的执行挂载——一个键两件事，不额外加删除按钮。
 */
public class WidgetPickerView extends LinearLayout {

    /** 选定回调：宿主据此绑定 / 解绑，本类不做事。 */
    public interface OnProviderPick {
        /**
         * @param provider 用户选中的提供方，不为 null
         * @param mounted  该提供方当前是否已经挂着（true = 这次是解绑）
         */
        void onPick(WidgetProvider provider, boolean mounted);
    }

    private final ProviderAdapter adapter = new ProviderAdapter();

    private final List<WidgetProvider> providers = new ArrayList<WidgetProvider>();
    private final List<String> mountedKeys = new ArrayList<String>();

    private ListView listView;
    private TextView statusView;
    private TextView hintView;
    private TextView emptyView;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg}（100% 不透明），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private com.lykeke.launcher.ui.PageGlassBinder glass;

    private OnProviderPick pickListener;

    /**
     * @param context 宿主 Context
     * @param onClose 关闭回调；为 null 时页内「返回」隐藏，由弹层兜底
     */
    public WidgetPickerView(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.view_widget_picker, this, true);
        }
        listView = (ListView) findViewById(R.id.lv_widget_picker);
        statusView = (TextView) findViewById(R.id.tv_widget_picker_status);
        hintView = (TextView) findViewById(R.id.tv_widget_picker_hint);
        emptyView = (TextView) findViewById(R.id.tv_widget_picker_empty);
        if (listView != null) {
            listView.setAdapter(adapter);
            // 与 DockAppPickerView / AppDrawerView 同一口径：ListView 自己抢焦点会吞掉 DPAD
            listView.setFocusable(false);
        }
        bindClose(onClose);
        refreshStatus();
        glass = new com.lykeke.launcher.ui.PageGlassBinder(this, R.id.widget_picker_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        applyChromeTheme();
                    }
                });
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night, R.id.btn_widget_picker_close);
        adapter.notifyDataSetChanged();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    private void bindClose(View.OnClickListener onClose) {
        Button close = (Button) findViewById(R.id.btn_widget_picker_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /** 选定回调（宿主接绑定 / 解绑）。 */
    public void setOnProviderPick(OnProviderPick listener) {
        this.pickListener = listener;
    }

    /**
     * 灌入可挂清单与「已经挂着哪些」。
     *
     * @param available 可挂提供方，可为 null / 空表（车机常态）
     * @param mounted   当前已挂载的提供方 key 列表，可为 null
     */
    public void setProviders(List<WidgetProvider> available, List<String> mounted) {
        providers.clear();
        if (available != null) {
            providers.addAll(available);
        }
        mountedKeys.clear();
        if (mounted != null) {
            mountedKeys.addAll(mounted);
        }
        adapter.notifyDataSetChanged();
        applyEmptyState();
        refreshStatus();
        // 清单到了就把「正在加载」换成操作提示，否则提示行会一直停在加载态
        showHint(R.string.widget_picker_hint);
        focusFirst();
    }

    /** 列表还没到时先给一句「正在加载」，别让用户对着空面板猜。 */
    public void showLoading() {
        showHint(R.string.drawer_loading);
        refreshStatus();
    }

    /** 把焦点交给第一行（无触摸屏车机打开弹层后方向键要有落点）。 */
    public void focusFirst() {
        post(new Runnable() {
            @Override
            public void run() {
                if (listView != null && listView.getChildCount() > 0) {
                    linkFocusChain();
                    listView.getChildAt(0).requestFocus();
                } else if (emptyView != null) {
                    linkFocusChain();
                    emptyView.requestFocus();
                }
            }
        });
    }

    /**
     * 接方向键链条：顶部「返回」→ 列表各行 / 空态块 → 回到「返回」。
     *
     * <p><b>本页不继承任何父页面的链</b>：弹层是 {@code PageOverlay} 开的独立 Dialog 窗口，
     * 根视图不在宿主 Activity 的视图树里，宿主的 {@code nextFocus*} 一条都传不下来，必须单独接。
     *
     * <p><b>接的时机只能在 layout 之后</b>：{@code ListView} 的行由 {@code getView} 现造，
     * 布局走完之前 {@code getChildCount() == 0}，接链只会得到空链。所以接链放在
     * {@link #focusFirst} 投递的那一拍里——那里已确认过落点存在。
     */
    private void linkFocusChain() {
        FocusChain.link(findViewById(R.id.ll_widget_picker_content),
                findViewById(R.id.btn_widget_picker_close), null);
    }

    /** 当前候选条数（单测核对空状态用）。 */
    int providerCount() {
        return providers.size();
    }

    /** 清单里的第 index 项是否已挂载；越界返回 false。 */
    boolean isMounted(int index) {
        WidgetProvider provider = providerAt(index);
        return provider != null && mountedKeys.contains(provider.key());
    }

    /** 点 / 确认键第 index 行：把结果交给宿主，本类不绑定。 */
    void pick(int index) {
        WidgetProvider provider = providerAt(index);
        if (provider == null || pickListener == null) {
            return;
        }
        pickListener.onPick(provider, mountedKeys.contains(provider.key()));
    }

    // ---------------- 内部 ----------------

    private WidgetProvider providerAt(int index) {
        return index >= 0 && index < providers.size() ? providers.get(index) : null;
    }

    /** 空表时收起列表、亮出空状态文字；有内容时反过来。 */
    private void applyEmptyState() {
        boolean empty = providers.isEmpty();
        if (listView != null) {
            listView.setVisibility(empty ? GONE : VISIBLE);
        }
        if (emptyView != null) {
            emptyView.setVisibility(empty ? VISIBLE : GONE);
            if (empty) {
                emptyView.setText(R.string.widget_picker_empty);
            }
        }
    }

    /** 状态行：已挂几个（不显示「已选 x / y」——小部件没有上限语义）。 */
    private void refreshStatus() {
        if (statusView == null) {
            return;
        }
        statusView.setText(getResources().getString(R.string.widget_picker_status,
                mountedKeys.size()));
    }

    /** 提示行显隐；{@code textRes} 为 0 表示收起。 */
    private void showHint(int textRes) {
        if (hintView == null) {
            return;
        }
        if (textRes == 0) {
            hintView.setVisibility(GONE);
            return;
        }
        hintView.setText(textRes);
        hintView.setVisibility(VISIBLE);
    }

    private class ProviderAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return providers.size();
        }

        @Override
        public Object getItem(int position) {
            return providerAt(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(getContext())
                        .inflate(R.layout.item_widget_picker, parent, false);
            }
            WidgetProvider provider = providerAt(position);
            TextView check = (TextView) row.findViewById(R.id.tv_widget_picker_check);
            TextView label = (TextView) row.findViewById(R.id.tv_widget_picker_label);
            TextView pkg = (TextView) row.findViewById(R.id.tv_widget_picker_pkg);
            if (provider == null) {
                return row;
            }
            boolean mounted = mountedKeys.contains(provider.key());
            boolean night = PageNightMode.isNight();
            int mode = night ? 1 : 0;
            int primary = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
            int secondary = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
            FrostedPageChrome.styleGlassButton(row, night, mounted);
            if (check != null) {
                check.setText(mounted ? R.string.widget_picker_mounted : R.string.dock_picker_blank);
                check.setTextColor(primary);
            }
            if (label != null) {
                label.setText(provider.displayName());
                label.setTextColor(primary);
            }
            if (pkg != null) {
                pkg.setText(provider.packageName());
                pkg.setTextColor(secondary);
            }
            row.setAlpha(mounted ? 1f : 0.85f);
            // 点击挂在行视图自身：ListView 的 OnItemClickListener 在 API 19 上受 hasFocusable() 影响收不到
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick(position);
                }
            });
            return row;
        }
    }
}
