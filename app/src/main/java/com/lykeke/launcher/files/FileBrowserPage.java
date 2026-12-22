package com.lykeke.launcher.files;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ByteSize;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>它是什么</b>：一个<b>只扫一层</b>的 APK 清单——扫下载目录、传输目录、
 * U 盘的根与其下载目录，逐行显示文件名 / 大小 / 版本名与 versionCode；
 * 确认键安装、菜单键出操作表、多选后批量删除。
 *
 * <p><b>它不是什么</b>：不是通用文件管理器。不递归、不预览、不改名、不移动、
 * 不显示非 {@code .apk} 的文件。这些「顺手能做」的功能每一个都要独立的一套交互
 * 与失败处理，而车主用这一页做的事只有一件：把包装上。
 *
 * <h3>为什么自己写而不引 {@code com.molihuan:pathselector}</h3>
 * <p>业界那个库（MIT）是<b>通用文件树选择器</b>：目录钻取、面包屑、自定义图标、
 * 主题定制。本页要的是「扫几个固定目录、列一层、装或删」，用不到那套树。
 * 引进来要多三样代价：①新的第三方依赖与 apk 体积；②许可证副本进 {@code third_party/}
 * 与一条接口来源记录；③它自带的列表焦点行为与本工程逐页钉过的
 * {@link FocusChain} 不一致，得再包一层。自己写的代价是这两个类（本类 + {@link FileRowView}），
 * 收益是零新依赖、焦点与配色与全站一致。
 *
 * <h3>分层</h3>
 * <ul>
 *   <li>本类只碰 {@code View} 与 {@link Actions} 两个回调，<b>不 import</b>
 *       {@code update} 包、不认识 {@code ApkInstaller}；</li>
 *   <li>扫描 / 排序 / 勾选 / 删除 / 路由全部在 {@link ApkScanner} / {@link ApkOrder} /
 *       {@link CheckedPaths} / {@link ApkDelete} / {@link InstallPolicy}（纯逻辑，JVM 可测）；</li>
 *   <li>真正落盘与装机在 {@link Actions} 的实现里（生产实现是
 *       {@code data/FileBrowserActions}）。</li>
 * </ul>
 *
 * <h3>线程</h3>
 * <p>扫描会碰 {@code File.listFiles()} 与 {@code getPackageArchiveInfo}，在慢卡上
 * 每个包几十毫秒。所以扫描跑在注入的 {@link Worker} 上，回来 {@code post} 回主线程。
 * <b>本页不自建线程池</b>：弹层每开一次就是新实例，自建池没人关就是每开一次漏线程。
 */
public class FileBrowserPage extends LinearLayout {

    /** 后台执行口（生产实现是宿主的 io 线程池）。 */
    public interface Worker {
        /**
         * 排一个后台任务。
         *
         * @param task 待跑任务；实现方不得在主线程直接跑它
         */
        void run(Runnable task);
    }

    /** 页面要的三件真事：列、装、删；外加权限两件。全部在页面之外实现。 */
    public interface Actions {
        /**
         * 扫一遍候选目录。
         *
         * @return 条目表（未排序），永不为 null
         */
        List<ApkEntry> scan();

        /**
         * 装一个包。
         *
         * @param entry 待装条目
         * @return {@link InstallResult} 的码；界面据此查文案
         */
        int install(ApkEntry entry);

        /**
         * 删一批（已确认过）。
         *
         * @param batch 待删文件
         * @return 逐条结果，永不为 null
         */
        List<ApkDelete.Result> delete(List<File> batch);

        /** 存储权限的当前档（{@link StorageAccess} 的四个常量之一）。 */
        int storageState();

        /** 去申请「读取存储」权限（API 23+ 才真的弹框）。 */
        void requestStoragePermission();

        /** 去系统设置里给本应用开「读取存储」权限（永久拒绝时的手动路径）。 */
        void openAppSettings();
    }

    /**
     * 二次确认与操作表（抽成注入点）。
     *
     * <p><b>为什么是注入点</b>：本工程没有 Robolectric，{@code AlertDialog} 在 JVM 上
     * 造不出来。抽成接口之后，「未确认 → 一个文件都没删」这条能在单测里直接断言
     * （与 {@code ui/ClusterPositionPage} 同一手法）。
     */
    public interface Dialogs {
        /**
         * 问一次「确定删吗」。
         *
         * @param message 要显示的那句
         * @param onYes   用户点了删除
         */
        void confirmDelete(String message, Runnable onYes);

        /**
         * 出一张操作表。
         *
         * @param title  标题（文件名）
         * @param items  选项文字
         * @param onPick 选中回调（下标）；取消不回调
         */
        void showActions(String title, List<String> items, Pick onPick);
    }

    /** 操作表的选中回调。 */
    public interface Pick {
        /**
         * @param index 选中的下标
         */
        void onPick(int index);
    }

    private static final int ACTION_INSTALL = 0;
    private static final int ACTION_DELETE = 1;
    private static final int ACTION_CHECK = 2;

    private final Actions actions;
    private final Dialogs dialogs;
    private final Worker worker;

    /** 当前清单（排序后的样子，也就是屏幕上的样子）。 */
    private final List<ApkEntry> entries = new ArrayList<ApkEntry>();
    /** 多选态的勾选簿（按路径记，排序一变不会丢勾）。 */
    private final CheckedPaths checked = new CheckedPaths();

    private int sortMode = ApkOrder.BY_TIME;
    private boolean multiSelect;

    private TextView permissionText;
    private Button permissionButton;
    private Button scanButton;
    private Button sortButton;
    private Button multiButton;
    private LinearLayout list;
    private TextView emptyText;
    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.page_file_browser_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChromeTheme();
                        }
                    });
        }
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_file_browser_close, R.id.btn_file_browser_permission,
                R.id.btn_file_browser_scan, R.id.btn_file_browser_sort,
                R.id.btn_file_browser_multi);
        if (list != null) {
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                if (child instanceof FileRowView) {
                    ((FileRowView) child).applyTheme(night);
                }
            }
        }
    }
    private TextView statusText;

    /**
     * @param context  宿主 Context
     * @param worker   后台执行口；null 时在调用线程直接跑（只可能发生在构造期误传）
     * @param actions  列 / 装 / 删 / 权限的执行口
     * @param dialogs  确认框与操作表
     * @param onClose  关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public FileBrowserPage(Context context, Worker worker, Actions actions, Dialogs dialogs,
                           View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.worker = worker;
        this.actions = actions;
        this.dialogs = dialogs;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_file_browser, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        bindToolbar();
        renderPermission();
        reload();
            bindGlass();
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        permissionText = findViewById(R.id.tv_file_browser_permission);
        permissionButton = findViewById(R.id.btn_file_browser_permission);
        scanButton = findViewById(R.id.btn_file_browser_scan);
        sortButton = findViewById(R.id.btn_file_browser_sort);
        multiButton = findViewById(R.id.btn_file_browser_multi);
        list = findViewById(R.id.file_browser_list);
        emptyText = findViewById(R.id.tv_file_browser_empty);
        statusText = findViewById(R.id.tv_file_browser_status);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_file_browser_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    private void bindToolbar() {
        if (scanButton != null) {
            scanButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    reload();
                }
            });
        }
        if (sortButton != null) {
            sortButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    cycleSort();
                }
            });
        }
        if (multiButton != null) {
            multiButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onMultiPressed();
                }
            });
        }
        syncSortLabel();
        syncMultiLabel();
    }

    // ---------------- 权限 ----------------

    /**
     * 按当前权限档刷新提示行。
     *
     * <p><b>为什么不干脆给一片空白</b>：拒绝授权后看到空清单的用户会以为
     * 「这个目录里确实没有安装包」——那是错的判断。所以权限行常驻写明
     * 「哪一块看得到、哪一块看不到」，按钮分两种：能再问时是「申请」，
     * 被永久拒绝时是「去设置」（那一档点「申请」不会再弹系统框）。
     */
    private void renderPermission() {
        if (permissionText == null || permissionButton == null || actions == null) {
            return;
        }
        int state = actions.storageState();
        if (state == StorageAccess.GRANTED) {
            permissionText.setVisibility(GONE);
            permissionButton.setVisibility(GONE);
            return;
        }
        boolean forever = state == StorageAccess.DENIED_FOREVER;
        permissionText.setText(forever
                ? R.string.file_browser_permission_denied : R.string.file_browser_permission_ask);
        permissionText.setVisibility(VISIBLE);
        permissionButton.setText(forever
                ? R.string.file_browser_permission_settings
                : R.string.file_browser_permission_grant);
        permissionButton.setVisibility(VISIBLE);
        permissionButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                onPermissionPressed();
            }
        });
    }

    private void onPermissionPressed() {
        if (actions == null) {
            return;
        }
        if (actions.storageState() == StorageAccess.DENIED_FOREVER) {
            actions.openAppSettings();
        } else {
            actions.requestStoragePermission();
        }
    }

    // ---------------- 扫描 ----------------

    /**
     * 重扫一遍；权限刚授权完、删完一批之后也走这里。
     *
     * <p>扫描前后各刷一次状态行：慢卡上扫几十个包要一两秒，不写「正在扫描…」
     * 会让用户以为按钮坏了又去点一次。
     */
    void reload() {
        setStatus(R.string.file_browser_status_scanning);
        setBusy(true);
        runInBackground(new Runnable() {
            @Override
            public void run() {
                final List<ApkEntry> found = actions == null
                        ? new ArrayList<ApkEntry>() : actions.scan();
                post(new Runnable() {
                    @Override
                    public void run() {
                        onScanned(found);
                    }
                });
            }
        });
    }

    private void onScanned(List<ApkEntry> found) {
        entries.clear();
        if (found != null) {
            entries.addAll(ApkOrder.sorted(found, sortMode));
        }
        checked.retainOnly(pathsOf(entries));
        rebuildList();
        setBusy(false);
        if (entries.isEmpty()) {
            setStatus(actions != null && actions.storageState() == StorageAccess.GRANTED
                    ? R.string.file_browser_empty
                    : R.string.file_browser_status_no_roots);
            return;
        }
        long total = 0L;
        for (ApkEntry entry : entries) {
            total += entry.bytes();
        }
        setStatusText(getResources().getString(R.string.file_browser_status_scanned,
                Integer.valueOf(entries.size()), ByteSize.of(total)));
    }

    // ---------------- 清单 ----------------

    /**
     * 重铺清单。
     *
     * <p><b>为什么每次重铺都重建焦点链</b>：行是动态 {@code addView} 出来的，
     * 每次重铺都是新 {@code View}；对着已经被 {@code removeAllViews} 掉的旧行设
     * {@code nextFocus*} 等于没接（与 {@code desktop/LanTransferPageView} 同一处理）。
     */
    private void rebuildList() {
        if (list == null || getContext() == null) {
            return;
        }
        list.removeAllViews();
        if (emptyText != null) {
            emptyText.setVisibility(entries.isEmpty() ? VISIBLE : GONE);
        }
        FileRowView.Listener listener = new FileRowView.Listener() {
            @Override
            public void onActivate(ApkEntry entry) {
                if (multiSelect) {
                    checked.toggle(entry.path());
                    refreshRows();
                } else {
                    install(entry);
                }
            }

            @Override
            public void onMenu(ApkEntry entry) {
                showActionMenu(entry);
            }
        };
        for (ApkEntry entry : entries) {
            list.addView(FileRowView.of(getContext(), entry, listener));
        }
        syncMultiLabel();
        FocusChain.link(this, findViewById(R.id.btn_file_browser_close), multiButton);
        focusFirstRow();
    }

    /** 只改每行的勾选文字，不重建视图——重建会把用户刚走到的焦点冲掉。 */
    private void refreshRows() {
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.getChildCount() && i < entries.size(); i++) {
            View child = list.getChildAt(i);
            if (child instanceof FileRowView) {
                ((FileRowView) child).setCheckedMark(checked.contains(entries.get(i).path()));
            }
        }
        syncMultiLabel();
    }

    /**
     * 重铺后把焦点落到第一行，让方向键入口确定（不落会走几何搜索，跳到返回按钮上）。
     *
     * 行是 {@code FileRowView}（Button 子类，clickable，且挂了 setOnClickListener），
     * 补 touchFocus 之后手指第一下只抢焦点、performClick 被跳过（framework：
     * {@code View.onTouchEvent} 的 focusTaken 分支），文件列表点不开。
     * {@code requestFocusFromTouch()} 先退出 touch mode 再请求，效果相同但不污染属性。
     */
    private void focusFirstRow() {
        if (list == null || list.getChildCount() == 0) {
            return;
        }
        final View row = list.getChildAt(0);
        if (row == null) {
            return;
        }
        row.post(new Runnable() {
            @Override
            public void run() {
                row.requestFocusFromTouch();
            }
        });
    }

    // ---------------- 安装 ----------------

    /** 装一个包：结果码 → 文案 → 状态行；缺「安装未知应用」时补一颗去设置的按钮。 */
    void install(ApkEntry entry) {
        if (actions == null || entry == null) {
            return;
        }
        int result = actions.install(entry);
        setStatusText(InstallMessage.textOf(getContext(), result));
        syncMultiLabel();
    }

    // ---------------- 操作表与删除 ----------------

    /** 操作表：安装 / 删除 / 勾选。菜单键与长按都进来。 */
    void showActionMenu(final ApkEntry entry) {
        if (dialogs == null || entry == null) {
            return;
        }
        List<String> items = new ArrayList<String>();
        items.add(getString(R.string.file_browser_action_install));
        items.add(getString(R.string.file_browser_action_delete));
        items.add(getString(R.string.file_browser_action_check));
        String title = getResources().getString(
                R.string.file_browser_actions_title, entry.name());
        dialogs.showActions(title, items, new Pick() {
            @Override
            public void onPick(int index) {
                onActionPicked(entry, index);
            }
        });
    }

    private void onActionPicked(ApkEntry entry, int index) {
        if (index == ACTION_INSTALL) {
            install(entry);
        } else if (index == ACTION_DELETE) {
            confirmDeleteOne(entry);
        } else {
            multiSelect = true;
            checked.toggle(entry.path());
            rebuildList();
        }
    }

    /** 删一个：先问一句，点「删除」才真删。 */
    void confirmDeleteOne(final ApkEntry entry) {
        if (entry == null) {
            return;
        }
        List<File> batch = new ArrayList<File>();
        File file = entry.file();
        if (file != null) {
            batch.add(file);
        }
        confirmThenDelete(batch, getResources().getString(
                R.string.file_browser_confirm_delete_one, entry.name()));
    }

    /** 删勾选的那一批（多选态下主按钮就是它）。 */
    void deleteChecked() {
        List<File> batch = checked.filesIn(entries);
        if (batch.isEmpty()) {
            setStatus(R.string.file_browser_status_nothing_checked);
            return;
        }
        confirmThenDelete(batch, getResources().getString(
                R.string.file_browser_confirm_delete_many, Integer.valueOf(batch.size())));
    }

    /** 二次确认的统一出口：有对话框就问，没有（单测注入 null）就直接执行。 */
    private void confirmThenDelete(final List<File> batch, String message) {
        if (batch == null || batch.isEmpty()) {
            setStatus(R.string.file_browser_status_nothing_checked);
            return;
        }
        if (dialogs == null) {
            deleteBatch(batch);
            return;
        }
        dialogs.confirmDelete(message, new Runnable() {
            @Override
            public void run() {
                deleteBatch(batch);
            }
        });
    }

    /** 真删：后台跑，回来刷新清单与状态行。 */
    private void deleteBatch(final List<File> batch) {
        setBusy(true);
        setStatus(R.string.file_browser_status_scanning);
        final long bytes = ApkDelete.bytesOf(batch);
        runInBackground(new Runnable() {
            @Override
            public void run() {
                final List<ApkDelete.Result> results = actions == null
                        ? new ArrayList<ApkDelete.Result>() : actions.delete(batch);
                post(new Runnable() {
                    @Override
                    public void run() {
                        onDeleted(results, bytes);
                    }
                });
            }
        });
    }

    private void onDeleted(List<ApkDelete.Result> results, long bytes) {
        int deleted = ApkDelete.count(results, ApkDelete.DELETED);
        int failed = ApkDelete.count(results, ApkDelete.FAILED);
        if (deleted > 0) {
            setStatusText(getResources().getString(R.string.file_browser_status_deleted,
                    Integer.valueOf(deleted), ByteSize.of(bytes)));
        } else if (failed > 0) {
            setStatusText(getResources().getString(R.string.file_browser_status_delete_failed,
                    Integer.valueOf(failed)));
        }
        checked.clear();
        reload();
    }

    // ---------------- 排序与多选 ----------------

    private void cycleSort() {
        sortMode = sortMode == ApkOrder.BY_TIME ? ApkOrder.BY_NAME
                : (sortMode == ApkOrder.BY_NAME ? ApkOrder.BY_SIZE : ApkOrder.BY_TIME);
        syncSortLabel();
        entries.clear();
        entries.addAll(ApkOrder.sorted(entries, sortMode));
        rebuildList();
        setStatusText(getResources().getString(R.string.file_browser_status_scanned,
                Integer.valueOf(entries.size()), ByteSize.of(totalBytes(entries))));
    }

    private void syncSortLabel() {
        if (sortButton == null) {
            return;
        }
        int resId = R.string.file_browser_sort_time;
        if (sortMode == ApkOrder.BY_NAME) {
            resId = R.string.file_browser_sort_name;
        } else if (sortMode == ApkOrder.BY_SIZE) {
            resId = R.string.file_browser_sort_size;
        }
        sortButton.setText(resId);
    }

    /** 多选态下主按钮是「删除勾选的（n）」，点它直接走删除；否则是进出多选。 */
    private void onMultiPressed() {
        if (multiSelect && !checked.isEmpty()) {
            deleteChecked();
            return;
        }
        multiSelect = !multiSelect;
        if (!multiSelect) {
            checked.clear();
        }
        rebuildList();
    }

    private void syncMultiLabel() {
        if (multiButton == null) {
            return;
        }
        if (!multiSelect) {
            multiButton.setText(R.string.file_browser_multi);
            return;
        }
        if (checked.isEmpty()) {
            multiButton.setText(R.string.file_browser_multi_on);
            return;
        }
        multiButton.setText(getResources().getString(R.string.file_browser_delete_checked,
                Integer.valueOf(checked.size())));
    }

    // ---------------- 杂项 ----------------

    private void runInBackground(Runnable task) {
        if (task == null) {
            return;
        }
        if (worker == null) {
            task.run();
            return;
        }
        worker.run(task);
    }

    private void setBusy(boolean busy) {
        if (scanButton != null) {
            scanButton.setEnabled(!busy);
        }
        if (sortButton != null) {
            sortButton.setEnabled(!busy);
        }
        if (multiButton != null) {
            multiButton.setEnabled(!busy);
        }
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    private void setStatusText(String text) {
        if (statusText != null && text != null) {
            statusText.setText(text);
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }

    private static long totalBytes(List<ApkEntry> source) {
        long total = 0L;
        if (source == null) {
            return total;
        }
        for (ApkEntry entry : source) {
            total += entry.bytes();
        }
        return total;
    }

    private static List<String> pathsOf(List<ApkEntry> source) {
        List<String> paths = new ArrayList<String>();
        if (source == null) {
            return paths;
        }
        for (ApkEntry entry : source) {
            if (entry != null) {
                paths.add(entry.path());
            }
        }
        return paths;
    }

    /**
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面——
     * 用户在设置里改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

}
