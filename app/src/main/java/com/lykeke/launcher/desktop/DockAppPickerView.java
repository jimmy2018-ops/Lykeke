package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 应用选择弹层（UI 表现层，P1-1 起，P1-2 起复用）。
 *
 * <p>整页走 {@code ui/PageOverlay} 承载，不新增 Activity，返回键天然关闭。
 * 页面只做两件事：把候选应用画成可勾选列表、把勾选结果交给
 * {@link AppPickerSource#save}（内部 {@code commit()} 同步落盘）。
 * 本类<b>不读存储、不查包管理器判能力、不认识具体契约</b>：候选清单由宿主经
 * {@link #setInstalledApps} 灌进来，清单来源与上限由 {@link AppPickerSource} 注入
 * （底栏槽位 4 格 / 桌面快捷方式 8 格共用这一份弹层），图标由 {@link AppIcons} 现取。
 *
 * <p><b>无触摸屏</b>：每行 {@code focusable} + {@code clickable}，
 * 方向键上下遍历、确认键勾选 / 取消，全部操作不依赖坐标点击。
 *
 * <p><b>已卸载的槽位</b>：{@link Draft#merge} 把它们排在最前并标「未安装」，
 * 确认键即可取消——这就是派单要求的「移除入口」，不额外加一个删除按钮。
 *
 * <p><b>勾选即落盘</b>：每次勾选 / 取消都立刻写盘（车机熄火即断电），
 * 不攒到「保存」按钮再写，因此本页没有保存键，也不会出现「忘了保存」。
 */
public class DockAppPickerView extends LinearLayout {

    private final AppPickerSource source;
    private final int limit;
    private final PickerAdapter adapter = new PickerAdapter();
    private Draft draft = new Draft(null, null, IDockAppSlots.MAX_APP_SLOTS);

    private ListView listView;
    private TextView statusView;
    private TextView hintView;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg}（100% 不透明），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private com.lykeke.launcher.ui.PageGlassBinder glass;

    /**
     * @param context 宿主 Context
     * @param source  清单来源与上限；为 null 时页面只读展示、勾选不生效
     * @param onClose 关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public DockAppPickerView(Context context, AppPickerSource source, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.source = source;
        this.limit = source != null ? source.limit() : IDockAppSlots.MAX_APP_SLOTS;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.view_dock_app_picker, this, true);
        }
        listView = (ListView) findViewById(R.id.lv_dock_picker);
        statusView = (TextView) findViewById(R.id.tv_dock_picker_status);
        hintView = (TextView) findViewById(R.id.tv_dock_picker_hint);
        if (listView != null) {
            listView.setAdapter(adapter);
            // 与 AppDrawerView 同一口径：ListView 自己抢焦点会吞掉 DPAD，行上才要有焦点框
            listView.setFocusable(false);
        }
        bindTitle();
        bindClose(onClose);
        refreshStatus();
        glass = new com.lykeke.launcher.ui.PageGlassBinder(this, R.id.dock_picker_root)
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
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_dock_picker_close, R.id.btn_dock_picker_reload);
        adapter.notifyDataSetChanged();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    /** 标题按清单来源切（底栏应用 / 桌面快捷方式），弹层本身不写死措辞。 */
    private void bindTitle() {
        TextView title = (TextView) findViewById(R.id.tv_dock_picker_title);
        if (title != null && source != null) {
            title.setText(source.titleRes());
        }
    }

    private void bindClose(View.OnClickListener onClose) {
        Button close = (Button) findViewById(R.id.btn_dock_picker_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /**
     * 灌入候选应用（宿主异步扫出来的已安装列表）并重建草稿。
     *
     * <p>当前选中项从清单来源现读，因此重复调用不会丢用户已勾的项。
     *
     * @param installed 已安装应用，可为 null / 空表
     */
    public void setInstalledApps(List<AppItem> installed) {
        draft = new Draft(installed, source != null ? source.current() : null, limit);
        adapter.notifyDataSetChanged();
        showHint(draft.size() == 0 ? R.string.dock_picker_empty : 0);
        refreshStatus();
        applyEmptyState();
        focusFirst();
    }

    /**
     * 空态与列表的显隐：空态下把 {@code ListView} 收起。
     *
     * <p>留着它的话，方向键会先命中这个空转的列表容器——它可聚焦且一行都没有，
     * 焦点进去就出不来。收起后链上只剩「重新读取 / 返回」，空态照样走得通。
     */
    private void applyEmptyState() {
        boolean empty = draft != null && draft.size() == 0;
        if (listView != null) {
            listView.setVisibility(empty ? GONE : VISIBLE);
        }
    }

    /**
     * 列表真的空着时，「先装应用」这句话之外还要有第二条路。
     *
     * 但车主装完 App 回到这里时，本页<b>不会自己重扫</b>——{@link AppPickerHost} 只在
     * {@code openPicker} 那一刻灌一次清单。所以这里在空状态旁边给一个
     * 「重新读取应用列表」的按钮，按下去回到宿主重新扫一遍，不用退出再进来。
     *
     * @param reload 重新读取清单的出口；null 时不出按钮
     */
    public void setOnReloadRequested(final Runnable reload) {
        Button button = (Button) findViewById(R.id.btn_dock_picker_reload);
        if (button == null) {
            return;
        }
        if (reload == null) {
            button.setVisibility(GONE);
            return;
        }
        button.setVisibility(VISIBLE);
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showLoading();
                reload.run();
            }
        });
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
                } else {
                    // 空态没有行：照样接链，落点交给「重新读取」，否则方向键在空面板上无处可去。
                    linkFocusChain();
                    View reload = findViewById(R.id.btn_dock_picker_reload);
                    if (reload != null && reload.getVisibility() == VISIBLE) {
                        reload.requestFocus();
                    } else {
                        View close = findViewById(R.id.btn_dock_picker_close);
                        if (close != null) {
                            close.requestFocus();
                        }
                    }
                }
            }
        });
    }

    /**
     * 接方向键链条：顶部「返回」→ 列表各行 → 回到「返回」。
     *
     * <p><b>本页不继承任何父页面的链</b>：弹层是 {@code PageOverlay} 开的独立 Dialog 窗口，
     * 它的根视图不在宿主 Activity 的视图树里，宿主的 {@code nextFocus*} 一条都传不下来，
     * 所以必须单独接。
     *
     * <p><b>接的时机只能在 layout 之后</b>：{@code ListView} 的行是 {@code getView} 现造的，
     * 布局走完之前 {@code getChildCount() == 0}，那一刻接链只会得到空链。因此接链放在
     * {@link #focusFirst} 投递的那一拍里——那里已经确认过行存在。
     */
    private void linkFocusChain() {
        FocusChain.link(findViewById(R.id.ll_dock_picker_content),
                findViewById(R.id.btn_dock_picker_close), null);
    }

    /** 当前草稿（单测与宿主核对用）。 */
    Draft draft() {
        return draft;
    }

    /**
     * 勾选 / 取消第 index 行：草稿改完立刻落盘，并按结果给状态行一句话。
     *
     * @return {@link Draft} 的结果码
     */
    int toggle(int index) {
        int result = draft.toggle(index);
        if (result == Draft.RESULT_ADDED || result == Draft.RESULT_REMOVED) {
            if (source != null) {
                source.save(draft.selectedItems());
            }
            adapter.notifyDataSetChanged();
        }
        showHint(result == Draft.RESULT_FULL ? R.string.dock_picker_full : 0);
        refreshStatus();
        return result;
    }

    /** 状态行：当前已选几个 / 上限几个。 */
    private void refreshStatus() {
        if (statusView == null) {
            return;
        }
        statusView.setText(getResources().getString(R.string.dock_picker_status,
                draft.selectedCount(), limit));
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

    // ---------------- 列表 ----------------

    private class PickerAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return draft.size();
        }

        @Override
        public Object getItem(int position) {
            return draft.entryAt(position);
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
                        .inflate(R.layout.item_dock_picker_app, parent, false);
            }
            Draft.Entry entry = draft.entryAt(position);
            TextView check = (TextView) row.findViewById(R.id.tv_dock_picker_check);
            TextView label = (TextView) row.findViewById(R.id.tv_dock_picker_label);
            TextView state = (TextView) row.findViewById(R.id.tv_dock_picker_state);
            ImageView icon = (ImageView) row.findViewById(R.id.iv_dock_picker_icon);
            if (entry == null) {
                return row;
            }
            boolean selected = draft.isSelected(position);
            boolean night = PageNightMode.isNight();
            int mode = night ? 1 : 0;
            int primary = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
            int secondary = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
            FrostedPageChrome.styleGlassButton(row, night, selected);
            if (check != null) {
                check.setText(selected ? R.string.dock_picker_selected : R.string.dock_picker_blank);
                check.setTextColor(primary);
            }
            if (label != null) {
                label.setText(entry.label());
                label.setTextColor(primary);
            }
            if (state != null) {
                state.setText(entry.installed() ? "" : getResources().getString(R.string.dock_picker_missing));
                state.setTextColor(secondary);
            }
            if (icon != null) {
                // 与 Dock 槽位 / 抽屉共用同一份浅色圆角底衬（§9.4 第 4 条）
                Drawable drawable = AppIcons.resolve(getContext(), entry.packageName()).icon();
                AppIconPlate plate = new AppIconPlate(getContext(), drawable);
                plate.setIcon(drawable, "com.lykeke.launcher".equals(entry.packageName()));
                icon.setImageDrawable(plate);
            }
            row.setAlpha(entry.installed() ? 1f : 0.6f);
            // 点击挂在行视图自身：ListView 的 OnItemClickListener 在 API 19 上受 hasFocusable() 影响收不到
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggle(position);
                }
            });
            return row;
        }
    }

    // ---------------- 纯逻辑（零 android import，可单测） ----------------

    /**
     * 选择草稿。
     *
     * <p>只做三件事：候选合并（已安装 ∪ 未安装的现有槽位）、勾选 / 取消、
     * 上限拦截。全部是纯 Java，单测直接覆盖，不必上真机。
     *
     * <p>上限由构造参数注入：底栏槽位传 {@link IDockAppSlots#MAX_APP_SLOTS}，
     * 桌面快捷方式传 {@code IDesktopShortcuts.MAX_SHORTCUTS}，本类不写死任何一个。
     */
    public static final class Draft {

        /** 勾选成功（新增一格）。 */
        public static final int RESULT_ADDED = 0;
        /** 取消成功（腾出一格）。 */
        public static final int RESULT_REMOVED = 1;
        /** 已到上限，本次勾选被拒。 */
        public static final int RESULT_FULL = 2;
        /** 下标非法 / 条目为空，什么都没做。 */
        public static final int RESULT_INVALID = 3;

        private final List<Entry> entries;
        private final int limit;
        /** 已选包名，顺序即槽位顺序：先保留原槽位顺序，新勾的追加到末尾。 */
        private final List<String> selected = new ArrayList<String>();

        /**
         * @param installed 已安装应用，可为 null
         * @param slots     当前槽位，可为 null（新用户没配过时由调用方传默认表）
         * @param limit     本清单上限，见 {@link IDockAppSlots#MAX_APP_SLOTS}
         */
        public Draft(List<AppItem> installed, List<AppItem> slots, int limit) {
            this.limit = Math.max(0, limit);
            this.entries = merge(installed, slots);
            // 初始勾选顺序 = 槽位顺序（不是候选列表顺序）：用户挑的顺序就是显示顺序
            if (slots != null) {
                for (AppItem slot : slots) {
                    if (slot == null || isBlank(slot.getPackageName())) {
                        continue;
                    }
                    String pkg = slot.getPackageName().trim();
                    if (selected.size() >= this.limit || selected.contains(pkg) || !hasEntry(pkg)) {
                        continue;
                    }
                    selected.add(pkg);
                }
            }
        }

        /** 本清单上限。 */
        public int limit() {
            return limit;
        }

        /** 候选里是否真有这个包名（已卸载的槽位也算，要留给用户取消）。 */
        private boolean hasEntry(String packageName) {
            for (Entry entry : entries) {
                if (entry.packageName().equals(packageName)) {
                    return true;
                }
            }
            return false;
        }

        public int size() {
            return entries.size();
        }

        public Entry entryAt(int index) {
            return index >= 0 && index < entries.size() ? entries.get(index) : null;
        }

        public int selectedCount() {
            return selected.size();
        }

        public boolean isSelected(int index) {
            Entry entry = entryAt(index);
            return entry != null && selected.contains(entry.packageName());
        }

        /**
         * 勾选 / 取消第 index 行。
         *
         * @return {@link #RESULT_ADDED} / {@link #RESULT_REMOVED} / {@link #RESULT_FULL} /
         *         {@link #RESULT_INVALID}
         */
        public int toggle(int index) {
            Entry entry = entryAt(index);
            if (entry == null) {
                return RESULT_INVALID;
            }
            if (selected.remove(entry.packageName())) {
                return RESULT_REMOVED;
            }
            if (selected.size() >= limit) {
                return RESULT_FULL;
            }
            selected.add(entry.packageName());
            return RESULT_ADDED;
        }

        /** 已选清单（按槽位顺序），直接喂给清单来源的 {@code save}。 */
        public List<AppItem> selectedItems() {
            List<AppItem> items = new ArrayList<AppItem>();
            for (String pkg : selected) {
                Entry entry = entryOf(pkg);
                items.add(new AppItem(pkg, null,
                        entry != null ? entry.label() : pkg));
            }
            return items;
        }

        private Entry entryOf(String packageName) {
            for (Entry entry : entries) {
                if (entry.packageName().equals(packageName)) {
                    return entry;
                }
            }
            return null;
        }

        /**
         * 候选合并：已卸载的现有槽位排最前（等用户取消），其余按已安装列表顺序。
         *
         * <p>同一包名只出现一次（一个应用可能有多个可启动 Activity）。
         */
        static List<Entry> merge(List<AppItem> installed, List<AppItem> slots) {
            List<Entry> result = new ArrayList<Entry>();
            appendMissingSlots(result, slots, packagesOf(installed));
            appendInstalled(result, installed);
            return result;
        }

        /** 收集包名（去空白、去重）；入参可为 null。 */
        private static Set<String> packagesOf(List<AppItem> apps) {
            Set<String> result = new HashSet<String>();
            if (apps == null) {
                return result;
            }
            for (AppItem app : apps) {
                if (app != null && !isBlank(app.getPackageName())) {
                    result.add(app.getPackageName().trim());
                }
            }
            return result;
        }

        /** 第一段：在槽位里但已卸载的应用，排最前，标「未安装」。 */
        private static void appendMissingSlots(List<Entry> target, List<AppItem> slots,
                                               Set<String> installedPkgs) {
            if (slots == null) {
                return;
            }
            Set<String> seen = new HashSet<String>();
            for (AppItem slot : slots) {
                if (slot == null || isBlank(slot.getPackageName())) {
                    continue;
                }
                String pkg = slot.getPackageName().trim();
                if (seen.add(pkg) && !installedPkgs.contains(pkg)) {
                    target.add(new Entry(pkg, labelOf(slot, pkg), true));
                }
            }
        }

        /** 第二段：已安装应用，按宿主给的顺序，同包名只留第一条。 */
        private static void appendInstalled(List<Entry> target, List<AppItem> installed) {
            if (installed == null) {
                return;
            }
            Set<String> seen = new HashSet<String>();
            for (AppItem app : installed) {
                if (app == null || isBlank(app.getPackageName())) {
                    continue;
                }
                String pkg = app.getPackageName().trim();
                if (seen.add(pkg)) {
                    target.add(new Entry(pkg, labelOf(app, pkg), false));
                }
            }
        }

        private static String labelOf(AppItem app, String packageName) {
            return isBlank(app.getLabel()) ? packageName : app.getLabel().trim();
        }

        private static boolean isBlank(String value) {
            return value == null || value.trim().isEmpty();
        }

        /** 一个候选：包名 + 名称 + 是否还装着。 */
        public static final class Entry {

            private final String packageName;
            private final String label;
            private final boolean missing;

            Entry(String packageName, String label, boolean missing) {
                this.packageName = packageName;
                this.label = label;
                this.missing = missing;
            }

            public String packageName() {
                return packageName;
            }

            public String label() {
                return label;
            }

            /** 应用是否还装着；false 表示该槽位的应用已被卸载。 */
            public boolean installed() {
                return !missing;
            }
        }
    }
}
