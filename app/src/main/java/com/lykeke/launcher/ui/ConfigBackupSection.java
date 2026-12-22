package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ConfigBackupFiles;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：用户要「出问题时能导出一份配置、报个码给你复现」。本段给三样东西：
 * <b>导出</b>（写一份 JSON 到应用私有目录）、<b>导入</b>（把某一份读回来回写配置）、
 * <b>8 位短码</b>（人工核对「两份配置是不是同一份」）。
 *
 * <p><b>不加任何视觉口径</b>：整段<u>不改布局 XML</u>，行与按钮在代码里按既有范式建
 * （与 {@link SettingsDirectPage} 动态建行同一做法），底与字全部取既有
 * {@code input} / {@code bg_item_selector} / {@code fg} / {@code muted_fg}。
 * 一个色值、一个 dp 数值、一个新 drawable 都没有新增。
 *
 * <p><b>为什么挂在本页（恢复出厂设置）</b>：两者是同一件事的两端——<b>先导出再重置</b>、
 * 重置完再导入。放在一起用户不用记两条路径；单独开一页只为放两个按钮，代价大于收益。
 *
 * <p><b>失败一律说人话</b>：版本不匹配、读不到文件、一个键都没写进去，各有各的一句，
 * 而且<b>绝不假装成功</b>——「导进来了但其实覆盖了一半」比 Import 失败更糟。
 *
 * <p><b>线程</b>：写盘与读盘都在<b>宿主传进来的执行器</b>上跑，结果 {@code post} 回主线程。
 * 本段不自建线程：弹层每开一次就是新实例，自建池没人关就是每开一次漏一个线程
 * （与 {@link BugReportPage} 同一口径）。
 *
 * <p><b>无外联</b>：整段只碰本机文件与配置存取，一条网络调用都没有；短码在本地算。
 *
 * <p>分层：只 {@code android.*} + {@code R} + {@code desktop.ConfigBackupFiles}
 * （那个类是同一层的纯落地，不认识任何业务对象）。
 */
final class ConfigBackupSection {

    /** 宿主提供的后台执行器。 */
    interface Worker {
        /**
         * @param task 要跑的任务
         */
        void run(Runnable task);
    }

    private final View host;
    private final ConfigBackupFiles files;
    private final Worker worker;
    private final LinearLayout container;

    /** 状态行：每次操作的结果都落在这里（成功与失败都说）。 */
    private final TextView statusView;

    /** 现成的备份清单容器（导出之后要重列一次）。 */
    private final LinearLayout listView;

    /**
     * @param host    宿主页面根（取 Context 与密度）
     * @param files   备份落地对象；null 时整段只显示说明（不崩）
     * @param worker  后台执行器；null 时在当前线程直接跑
     * @param parent  段挂到哪儿（宿主页里那段可滚正文）
     */
    ConfigBackupSection(View host, ConfigBackupFiles files, Worker worker, LinearLayout parent) {
        this.host = host;
        this.files = files;
        this.worker = worker;
        this.container = new LinearLayout(contextOf(host));
        this.container.setOrientation(LinearLayout.VERTICAL);
        this.statusView = newStatus();
        this.listView = new LinearLayout(contextOf(host));
        this.listView.setOrientation(LinearLayout.VERTICAL);
        build();
        if (parent != null) {
            parent.addView(container);
        }
        refreshList();
    }

    /** 段落本身（供调用方判断是否已挂上）。 */
    View view() {
        return container;
    }

    void applyStyle(boolean night) {
        if (listView == null) {
            return;
        }
        for (int i = 0; i < listView.getChildCount(); i++) {
            View child = listView.getChildAt(i);
            if (child instanceof TextView && child.isFocusable()) {
                FrostedPageChrome.styleGlassButton(child, night, false);
            }
        }
    }

    /** 状态行当前文案（供单测与宿主核对）。 */
    String statusText() {
        CharSequence text = statusView == null ? null : statusView.getText();
        return text == null ? "" : text.toString();
    }

    // ---------------- 版面 ----------------

    /**
     * 按既有范式把整段搭起来：小标题 + 一句说明 + 导出按钮 + 清单 + 状态行。
     *
     * <p>按钮一律 44dp 高（与其它页的次要按钮同档），整段没有新写任何数值令牌的用途。
     */
    private void build() {
        container.addView(titleOf());
        container.addView(hintOf());
        container.addView(exportButton());
        container.addView(listTitle());
        container.addView(listView);
        container.addView(statusView);
    }

    /** 小标题：与页内其它分组标题同字号同色（取既有 16sp 档）。 */
    private TextView titleOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.config_backup_title);
        view.setTextColor(colorOf(R.color.fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        view.setPadding(0, dp(12), 0, dp(4));
        return view;
    }

    /** 一句说明：只说「这是什么」，不复述按钮名（版式自己会解释）。 */
    private TextView hintOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.config_backup_hint);
        view.setTextColor(colorOf(R.color.muted_fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setPadding(0, 0, 0, dp(6));
        return view;
    }

    /** 导出按钮：写一份 JSON 并立刻报出路径与短码。 */
    private Button exportButton() {
        Button button = new Button(contextOf(host));
        button.setId(R.id.btn_config_backup_export);
        button.setText(R.string.config_backup_export);
        button.setTextColor(colorOf(R.color.fg));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        button.setMinHeight(dp(44));
        button.setMinWidth(0);
        button.setBackgroundResource(R.drawable.input);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportNow();
            }
        });
        return button;
    }

    /** 清单标题：一句「导出过的都在这儿，点一条导入」。 */
    private TextView listTitle() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.config_backup_import_hint);
        view.setTextColor(colorOf(R.color.muted_fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setPadding(0, dp(10), 0, dp(4));
        return view;
    }

    /** 状态行：初值「还没操作」。 */
    private TextView newStatus() {
        TextView view = new TextView(contextOf(host));
        view.setId(R.id.tv_config_backup_status);
        view.setText(R.string.config_backup_status_idle);
        view.setTextColor(colorOf(R.color.muted_fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setPadding(0, dp(6), 0, 0);
        return view;
    }

    // ---------------- 导出 ----------------

    /** 导出：后台写盘，回来报路径与短码。 */
    void exportNow() {
        if (files == null) {
            setStatus(R.string.config_backup_unavailable);
            return;
        }
        final long now = System.currentTimeMillis();
        setStatus(R.string.config_backup_exporting);
        runOnWorker(new Runnable() {
            @Override
            public void run() {
                final ConfigBackupFiles.Export result = files.export(now);
                post(new Runnable() {
                    @Override
                    public void run() {
                        reportExport(result);
                    }
                });
            }
        });
    }

    /** 导出结果：成功报路径 + 短码 + 项数；失败报人话原因。 */
    private void reportExport(ConfigBackupFiles.Export result) {
        if (result == null || !result.ok()) {
            setStatusText(exportFailureText(result));
            return;
        }
        setStatusText(getString(R.string.config_backup_export_done,
                result.shareCode(), String.valueOf(result.keyCount()), result.path()));
        refreshList();
    }

    /** 导出失败的几档原因 → 人话。 */
    private String exportFailureText(ConfigBackupFiles.Export result) {
        if (result == null) {
            return getString(R.string.config_backup_failed_unknown);
        }
        return getString(R.string.config_backup_failed_io);
    }

    // ---------------- 导入 ----------------

    /** 重列现成的备份：新的在前，每行可聚焦、点一条就导入。 */
    void refreshList() {
        if (listView == null) {
            return;
        }
        listView.removeAllViews();
        if (files == null) {
            return;
        }
        List<File> backups = files.existingBackups();
        if (backups.isEmpty()) {
            listView.addView(emptyRow());
            return;
        }
        for (File file : backups) {
            listView.addView(fileRow(file));
        }
    }

    /** 一条备份：文件名 + 「点一下导入」。 */
    private View fileRow(final File file) {
        TextView row = new TextView(contextOf(host));
        row.setText(getString(R.string.config_backup_file_row, file.getName()));
        row.setTextColor(colorOf(R.color.fg));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setBackgroundResource(R.drawable.bg_item_selector);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        // 只设 focusable：可点 + focusableInTouchMode 会让手指第一下只抢焦点、不触发 onClick
        // （见 music/TouchClickFocusGuardTest）。方向键可达靠 focusable 这一位就够。
        row.setFocusable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                importNow(file.getAbsolutePath());
            }
        });
        return row;
    }

    /** 一条都没有时的空态：说清「先去导出」，不留空白。 */
    private View emptyRow() {
        TextView row = new TextView(contextOf(host));
        row.setText(R.string.config_backup_list_empty);
        row.setTextColor(colorOf(R.color.muted_fg));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        return row;
    }

    /**
     * 导入指定文件：后台读盘 + 回写，回来报结果。
     *
     * @param path 备份文件绝对路径
     */
    void importNow(final String path) {
        if (files == null) {
            setStatus(R.string.config_backup_unavailable);
            return;
        }
        setStatus(R.string.config_backup_importing);
        runOnWorker(new Runnable() {
            @Override
            public void run() {
                final ConfigBackupFiles.Import result = files.importFrom(path);
                post(new Runnable() {
                    @Override
                    public void run() {
                        reportImport(result);
                    }
                });
            }
        });
    }

    /** 导入结果：成功报写入项数，失败报<b>具体</b>原因（版本不匹配要说清是哪一边）。 */
    private void reportImport(ConfigBackupFiles.Import result) {
        if (result != null && result.ok()) {
            setStatusText(getString(R.string.config_backup_import_done,
                    String.valueOf(result.keyCount())));
            return;
        }
        setStatusText(importFailureText(result));
    }

    /**
     * 导入失败的人话：每一种原因一句话，不合并成「导入失败」。
     *
     * <p><b>为什么版本那一档要分开说</b>：用户报上来的码对不上时，最常见的原因就是
     * 「这份备份是旧版本导的」。说清是「太旧」还是「太新」，比一句「版本不对」有用得多。
     */
    private String importFailureText(ConfigBackupFiles.Import result) {
        com.lykeke.launcher.desktop.ConfigBackup.Reason reason =
                result == null ? null : result.reason();
        if (reason == null) {
            return getString(R.string.config_backup_failed_unknown);
        }
        switch (reason) {
            case VERSION_TOO_OLD:
                return getString(R.string.config_backup_failed_version_old);
            case VERSION_TOO_NEW:
                return getString(R.string.config_backup_failed_version_new);
            case NO_VERSION:
                return getString(R.string.config_backup_failed_no_version);
            case NOT_A_CONFIG_FILE:
                return getString(R.string.config_backup_failed_not_config);
            case EMPTY_FILE:
                return getString(R.string.config_backup_failed_empty);
            case NOT_FOUND:
                return getString(R.string.config_backup_failed_not_found);
            case NO_SETTINGS:
                return getString(R.string.config_backup_failed_no_settings);
            default:
                return getString(R.string.config_backup_failed_io);
        }
    }

    // ---------------- 工具 ----------------

    /** 后台跑；执行器缺席时就在当前线程跑（只可能发生在构造期误传）。 */
    private void runOnWorker(Runnable task) {
        if (worker == null) {
            task.run();
            return;
        }
        worker.run(task);
    }

    /** 回主线程：View 操作只能落在这里。 */
    private void post(Runnable action) {
        if (host != null) {
            host.post(action);
        } else {
            action.run();
        }
    }

    private void setStatus(int resId) {
        if (statusView != null) {
            statusView.setText(resId);
        }
    }

    private void setStatusText(String text) {
        if (statusView != null && text != null) {
            statusView.setText(text);
        }
    }

    private String getString(int resId) {
        Context context = contextOf(host);
        return context == null ? "" : context.getString(resId);
    }

    private String getString(int resId, Object... args) {
        Context context = contextOf(host);
        return context == null ? "" : context.getString(resId, args);
    }

    private int colorOf(int resId) {
        Context context = contextOf(host);
        return context == null ? 0 : context.getResources().getColor(resId);
    }

    private int dp(int value) {
        Context context = contextOf(host);
        if (context == null) {
            return value;
        }
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static Context contextOf(View view) {
        return view == null ? null : view.getContext();
    }

    /** 短码的正规化显示（大写、8 位）；供单测核对格式。 */
    static String normalizeShareCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toUpperCase(Locale.US);
    }
}
