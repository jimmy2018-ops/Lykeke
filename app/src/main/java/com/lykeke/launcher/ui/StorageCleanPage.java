package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.CleanRootPicker;
import com.lykeke.launcher.domain.ByteSize;
import com.lykeke.launcher.storage.CleanCandidate;
import com.lykeke.launcher.storage.CleanCancel;
import com.lykeke.launcher.storage.CleanExecutor;
import com.lykeke.launcher.storage.CleanHistory;
import com.lykeke.launcher.storage.CleanKind;
import com.lykeke.launcher.storage.CleanResult;
import com.lykeke.launcher.storage.CleanRisk;
import com.lykeke.launcher.storage.CleanRule;
import com.lykeke.launcher.storage.CleanScanner;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 *
 * <hr>
 * <p><b>两步走是这一页的全部设计</b>：<em>扫描</em>只列清单，<em>删除</em>只删勾选项，
 * 两个按钮分开，中间没有任何「顺手清一下」的路径。清单里每一行自带风险档与体积，
 * 需人工确认那一档<b>默认不勾</b>（判定在 {@link CleanRisk#defaultChecked()}，
 * 与单测问同一个答案）。
 *
 * <p><b>熄火即断电</b>：扫描能中断（{@link CleanCancel}），删除逐条记结果
 * （{@link CleanResult}），batch 落进 {@link CleanHistory} —— 重进这一页先读历史档，
 * 上次删了哪些、哪几个没删掉一眼可见。
 *
 * <p><b>线程</b>：扫盘与删除都跑在<b>宿主传进来的后台执行器</b>上，回来后 {@code post}
 * 回主线程。本页不自建线程池：弹层每开一次就是新实例，自建池没人关就是每开一次漏一个线程
 * （与 {@link BugReportPage} 同一口径）。
 *
 * <p><b>不碰什么</b>：只扫 {@link CleanRootPicker} 给的两处自有目录，不碰别的应用的数据目录、
 * 不碰系统分区、不碰音乐 / 照片（{@link CleanRule#isGuarded} 在扫描与删除两处各拦一次）。
 */
public class StorageCleanPage extends LinearLayout {

    /** 宿主后台执行器；null 时在主线程直接跑（只可能发生在构造期误传）。 */
    private final Executor worker;

    /** 历史档落点（应用缓存目录下），断电重进靠它看上次结果。 */
    private final CleanHistory history;

    private Button scanButton;
    private Button stopButton;
    private Button deleteButton;
    private TextView statusText;
    private TextView lastText;
    private LinearLayout list;

    /** 当前清单（扫描完才有；删除后按结果重建）。 */
    private final List<CleanCandidate> candidates = new ArrayList<CleanCandidate>();
    /** 本次扫描 / 删除的中断标志；每次动作换一个新的。 */
    private volatile AtomicBoolean cancelledFlag = new AtomicBoolean(false);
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
            glass = new PageGlassBinder(this, R.id.page_storage_clean_root)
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
                R.id.btn_storage_clean_close, R.id.btn_storage_clean_scan,
                R.id.btn_storage_clean_stop);
        FrostedPageChrome.styleGlassButton(deleteButton, night, true);
        syncDeleteAlpha();
        if (list != null) {
            for (int i = 0; i < list.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(list.getChildAt(i), night, false);
                list.getChildAt(i).setPadding(dp(12), dp(6), dp(12), dp(6));
            }
        }
    }

    private void syncDeleteAlpha() {
        if (deleteButton != null) {
            deleteButton.setAlpha(deleteButton.isEnabled() ? 1.0f : 0.45f);
        }
    }

    /**
     * @param context 宿主 Context
     * @param worker  宿主后台执行器；null 时在调用线程直接跑
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public StorageCleanPage(Context context, Executor worker, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.worker = worker;
        this.history = new CleanHistory(cacheDirOf(context));
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_storage_clean, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        bindScan();
        bindStop();
        bindDelete();
        bindFocusChain();
        renderHistory();
            bindGlass();
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        scanButton = findViewById(R.id.btn_storage_clean_scan);
        stopButton = findViewById(R.id.btn_storage_clean_stop);
        deleteButton = findViewById(R.id.btn_storage_clean_delete);
        statusText = findViewById(R.id.tv_storage_clean_status);
        lastText = findViewById(R.id.tv_storage_clean_last);
        list = findViewById(R.id.storage_clean_list);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_storage_clean_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /** 返回 → 扫描 → … → 删除。中间是可滚区，不显式钉死焦点会跳段。 */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_storage_clean_close), deleteButton);
    }

    // ---------------- 扫描 ----------------

    private void bindScan() {
        if (scanButton != null) {
            scanButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    startScan();
                }
            });
        }
    }

    private void bindStop() {
        if (stopButton != null) {
            stopButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    cancelledFlag.set(true);
                }
            });
        }
    }

    /** 后台扫一遍；扫的过程随时可被「停止」打断，打断后清单作废。 */
    void startScan() {
        setStatus(R.string.clean_scan_running);
        setBusy(true);
        cancelledFlag = new AtomicBoolean(false);
        final List<File> roots = CleanRootPicker.rootsOf(getContext());
        final AtomicBoolean flag = cancelledFlag;
        runInBackground(new Runnable() {
            @Override
            public void run() {
                final List<CleanCandidate> found = CleanScanner.scanRoots(
                        roots, new FlagCancel(flag));
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (flag.get()) {
                            onScanCancelled();
                        } else {
                            onScanned(found);
                        }
                    }
                });
            }
        });
    }

    private void onScanCancelled() {
        candidates.clear();
        rebuildList();
        setBusy(false);
        setStatus(R.string.clean_status_cancelled);
    }

    private void onScanned(List<CleanCandidate> found) {
        candidates.clear();
        if (found != null) {
            candidates.addAll(found);
        }
        rebuildList();
        setBusy(false);
        if (candidates.isEmpty()) {
            setStatus(R.string.clean_status_empty);
            return;
        }
        long total = 0L;
        int review = 0;
        for (CleanCandidate candidate : candidates) {
            total += candidate.bytes();
            if (candidate.kind() != null) {
                CleanRule rule = CleanRule.of(candidate.kind());
                if (rule != null && rule.risk() == CleanRisk.REVIEW) {
                    review++;
                }
            }
        }
        setStatusText(getResources().getString(R.string.clean_status_scanned,
                Integer.valueOf(candidates.size()), humanSize(total), Integer.valueOf(review)));
    }

    // ---------------- 删除 ----------------

    private void bindDelete() {
        if (deleteButton != null) {
            deleteButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    startDelete();
                }
            });
        }
    }

    /** 只把<b>勾上的</b>交出去；一条没勾就当场说清楚，不发空批次。 */
    void startDelete() {
        final List<CleanCandidate> batch = new ArrayList<CleanCandidate>();
        for (CleanCandidate candidate : candidates) {
            if (candidate.isChecked()) {
                batch.add(candidate);
            }
        }
        if (batch.isEmpty()) {
            setStatus(R.string.clean_status_nothing_checked);
            return;
        }
        setStatus(R.string.clean_scan_running);
        setBusy(true);
        cancelledFlag = new AtomicBoolean(false);
        final AtomicBoolean flag = cancelledFlag;
        final long startedAt = System.currentTimeMillis();
        runInBackground(new Runnable() {
            @Override
            public void run() {
                final List<CleanResult> results = new CleanExecutor().execute(
                        batch, new FlagCancel(flag));
                if (history != null) {
                    history.save(results, startedAt);
                }
                post(new Runnable() {
                    @Override
                    public void run() {
                        onDeleted(results);
                    }
                });
            }
        });
    }

    private void onDeleted(List<CleanResult> results) {
        int deleted = CleanResult.countDeleted(results);
        int failed = CleanResult.countFailed(results);
        int skipped = CleanResult.countSkipped(results);
        if (deleted > 0) {
            setStatusText(getResources().getString(R.string.clean_status_done,
                    Integer.valueOf(deleted), humanSize(CleanResult.freedBytes(results)),
                    Integer.valueOf(failed), Integer.valueOf(skipped)));
        } else if (failed > 0) {
            setStatusText(getResources().getString(R.string.clean_status_failed,
                    Integer.valueOf(failed)));
        } else {
            setStatusText(getResources().getString(R.string.clean_status_gone,
                    Integer.valueOf(skipped)));
        }
        setBusy(false);
        // 清单作废，让人重新扫一次看到「真的没了」，而不是把删掉的行继续挂在屏上
        candidates.clear();
        rebuildList();
        renderHistory();
    }

    // ---------------- 清单 ----------------

    private void rebuildList() {
        if (list == null || getContext() == null) {
            return;
        }
        list.removeAllViews();
        setDeleteEnabled(hasChecked());
        for (CleanCandidate candidate : candidates) {
            list.addView(rowOf(candidate));
        }
    }

    /** 一行：勾选态 + 种类 + 档位 + 体积 + 路径。整行就是一个可聚焦按钮。 */
    private Button rowOf(final CleanCandidate candidate) {
        Button row = new Button(getContext());
        row.setText(lineOf(candidate));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        FrostedPageChrome.styleGlassButton(row, PageNightMode.isNight(), false);
        row.setMinHeight(dp(44));
        row.setMinWidth(0);
        row.setPadding(dp(12), dp(6), dp(12), dp(6));
        row.setSingleLine(false);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                candidate.setChecked(!candidate.isChecked());
                ((Button) v).setText(lineOf(candidate));
                setDeleteEnabled(hasChecked());
            }
        });
        return row;
    }

    /** 单行文字：{@code [✓] 种类 · 档位 · 体积 · 路径}。 */
    String lineOf(CleanCandidate candidate) {
        if (candidate == null) {
            return "";
        }
        CleanRule rule = CleanRule.of(candidate.kind());
        String kind = labelOf(candidate.kind());
        String risk = rule == null ? "" : getString(rule.risk().labelRes());
        String size = candidate.isDirectory()
                ? getString(R.string.clean_size_dir) : humanSize(candidate.bytes());
        String mark = candidate.isChecked() ? "[✓] " : "[  ] ";
        return mark + kind + " · " + risk + " · " + size + "  " + candidate.path();
    }

    private String labelOf(CleanKind kind) {
        return kind == null ? "" : getString(kind.labelRes());
    }

    private boolean hasChecked() {
        for (CleanCandidate candidate : candidates) {
            if (candidate.isChecked()) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 历史 ----------------

    /** 读上次的结果档：断电重进也能看到「上次那批删了哪些」。 */
    private void renderHistory() {
        if (lastText == null) {
            return;
        }
        CleanHistory.Report report = history == null ? null : history.load();
        if (report == null || !report.hasData()) {
            lastText.setText(R.string.clean_last_none);
            return;
        }
        lastText.setText(getResources().getString(R.string.clean_last_summary,
                Integer.valueOf(report.deleted()), Integer.valueOf(report.failed())));
        List<CleanResult> results = report.results();
        int shown = 0;
        for (CleanResult result : results) {
            if (result == null || shown >= 3) {
                continue;
            }
            lastText.append("\n" + result.outcome() + "  "
                    + humanSize(result.bytes()) + "  " + result.path());
            shown++;
        }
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
        worker.execute(task);
    }

    /** 忙碌态：扫描 / 删除期间禁掉入口，只留「停止」。 */
    private void setBusy(boolean busy) {
        if (scanButton != null) {
            scanButton.setEnabled(!busy);
        }
        if (deleteButton != null) {
            deleteButton.setEnabled(!busy && hasChecked());
            syncDeleteAlpha();
        }
        if (stopButton != null) {
            stopButton.setVisibility(busy ? VISIBLE : GONE);
        }
    }

    private void setDeleteEnabled(boolean enabled) {
        if (deleteButton != null) {
            deleteButton.setEnabled(enabled && stopButton != null
                    && stopButton.getVisibility() != VISIBLE);
            syncDeleteAlpha();
        }
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /** 已经拼好的整句（带参数时由调用方 {@code getString} 拼好）。 */
    private void setStatusText(String text) {
        if (statusText != null && text != null) {
            statusText.setText(text);
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    /**
     * 字节数转人话。
     *
     * 这段逻辑原来在本工程里存在三份拷贝（本类 / {@code BugReportPage} /
     * {@code BackgroundKillPlan}），文件管理页要显示 KB / MB，抄第四份就是四处口径。
     * 输出逐字不变，本方法保留包可见签名，现有调用点与测试一行没动。
     */
    static String humanSize(long bytes) {
        return ByteSize.of(bytes);
    }

    private static File cacheDirOf(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return context.getCacheDir();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 把界面上的一个布尔标志包成扫描器/执行器要的中断标志。 */
    private static final class FlagCancel implements CleanCancel {

        private final AtomicBoolean flag;

        FlagCancel(AtomicBoolean flag) {
            this.flag = flag;
        }

        @Override
        public boolean isCancelled() {
            return flag != null && flag.get();
        }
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
