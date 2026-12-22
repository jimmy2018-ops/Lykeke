package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.LogcatReader;
import com.lykeke.launcher.domain.CommunityLinks;
import com.lykeke.launcher.domain.DiagnosticReport;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IDiagnosticExporter;
import com.lykeke.launcher.domain.LogDumpPolicy;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 *
 * <p><b>这一页回答三个问题</b>：怎么把现场留下来（① 生成诊断包）、怎么从车机里拿出来
 * （② 导出教程）、怎么交给维护者（③ GitHub 上传教程）。车主不需要懂 ADB、不需要装驱动、
 * 也不需要车机能上网。
 *
 * <p><b>红线：本页一条外联都没有</b>。按钮只调 {@link IDiagnosticExporter#generate()}
 * （纯本机 IO），教程里的地址是给车主在手机或电脑上敲的<b>文本</b>，本页不打开浏览器、
 * 不发起任何网络请求。诊断包出车机只能靠车主手动导出。
 *
 * <p><b>无触摸屏</b>：返回 / 两段教程 / 生成按钮都可聚焦，四向链条由 {@link FocusChain#link}
 * 显式钉死（中间是 {@code focusable=false} 的滚动区，不钉就从顶部进不到正文）。
 * 两段教程正文本身可聚焦，焦点一落到长段，系统会把它滚进视野——这是长文本在无触摸屏
 * 车机上唯一能读完的办法。
 *
 * <p><b>线程</b>：打包要读几 MB 文件，跑在<b>宿主传进来的后台执行器</b>上，回来后
 * {@code post} 回主线程。本页不自建线程池：弹层每开一次就是一个新实例，自建池没人关
 * 就是每开一次漏一个空闲线程（与 {@link ProbePage} 同一口径）。
 *
 * 抓的是整机 logcat 的 {@code -d} 快照；没有时按钮置灰、那一行如实写「读不到系统日志」，
 * {@link LogDumpPolicy}，本页只负责在用户按下那一下调一次
 * {@link LogcatReader#capture}。
 */
public class BugReportPage extends LinearLayout {

    /** 诊断包生成器（domain 契约）；null 时按钮只报「不可用」，不崩。 */
    private final IDiagnosticExporter exporter;
    /** 宿主后台执行器；null 时在当前线程直接打包（只可能发生在构造期误传）。 */
    private final Executor worker;

    private Button generateButton;
    private View closeButton;
    private TextView statusLine;
    private TextView githubText;
    private Button logsButton;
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
            glass = new PageGlassBinder(this, R.id.page_bug_report_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(PageNightMode.isNight());
                        }
                    });
        }
        glass.bind();
    }
    private TextView logsSourceText;

    /**
     * @param context  宿主 Context
     * @param exporter 诊断包生成器；null 时按钮只报「不可用」，不崩
     * @param worker   宿主后台执行器；null 时在调用线程直接打包
     * @param onClose  关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public BugReportPage(Context context, IDiagnosticExporter exporter, Executor worker,
                         View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.exporter = exporter;
        this.worker = worker;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_bug_report, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindGenerate();
        bindLogs();
        bindTutorialText();
        bindFocusChain();
        setStatus(R.string.bug_report_status_ready);
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        generateButton = findViewById(R.id.btn_bug_report_generate);
        closeButton = findViewById(R.id.btn_bug_report_close);
        statusLine = findViewById(R.id.tv_bug_report_status);
        githubText = findViewById(R.id.tv_bug_report_github);
        logsButton = findViewById(R.id.btn_bug_report_logs);
        logsSourceText = findViewById(R.id.tv_bug_report_logs_source);
    }

    /** 全屏页统一版面：页边距 + 底与字同档；色值全部来自既有色板，本页不写颜色。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.bug_report_section_package), night, true);
        PagePanelStyle.applySection(findViewById(R.id.bug_report_section_export), night, false);
        PagePanelStyle.applySection(findViewById(R.id.bug_report_section_github), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.bug_report_section_package,
                R.id.bug_report_section_export,
                R.id.bug_report_section_github);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.tv_bug_report_export,
                R.id.tv_bug_report_github);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_bug_report_close,
                R.id.btn_bug_report_logs);
        FrostedPageChrome.styleGlassButton(generateButton, night, true);
        if (logsButton != null) {
            logsButton.setAlpha(logsButton.isEnabled() ? 1f : 0.45f);
        }
    }

    private void bindClose(View.OnClickListener onClose) {
        if (closeButton == null) {
            return;
        }
        if (onClose == null) {
            closeButton.setVisibility(GONE);
            return;
        }
        closeButton.setOnClickListener(onClose);
    }

    /**
     * 接方向键链条：返回 → 诊断包说明 → 导出教程 → 上传教程 → 生成诊断包 → 按键提示。
     *
     * <p><b>为什么必须接</b>：中间是 {@code focusable=false} 的 ScrollView，几何焦点搜索
     */
    private void bindFocusChain() {
        FocusChain.link(this, closeButton, generateButton);
    }

    /** 教程里要车主自己敲的地址：只在<b>文本</b>里出现，本页不发起任何请求。 */
    private void bindTutorialText() {
        if (githubText != null && getContext() != null) {
            githubText.setText(getContext().getString(
                    R.string.bug_report_github_body, CommunityLinks.issuesUrl()));
        }
    }

    // ---------------- 生成诊断包 ----------------

    private void bindGenerate() {
        if (generateButton == null) {
            return;
        }
        generateButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                generate();
            }
        });
    }

    /** 后台打一次包；回来后刷新状态行。打包期间关掉按钮，防连点打出两份同一时刻的包。 */
    void generate() {
        if (exporter == null) {
            setStatus(R.string.bug_report_status_failed, getString(R.string.probe_page_no_source));
            return;
        }
        setStatus(R.string.bug_report_generating);
        setGenerating(true);
        final Runnable task = new Runnable() {
            @Override
            public void run() {
                final DiagnosticReport report = exporter.generate();
                post(new Runnable() {
                    @Override
                    public void run() {
                        onGenerated(report);
                    }
                });
            }
        };
        if (worker == null) {
            task.run();
        } else {
            worker.execute(task);
        }
    }

    /** 打完了：成功就把体积 / 条目数 / 时间 / 路径全写进状态行，失败给人话原因。 */
    private void onGenerated(DiagnosticReport report) {
        setGenerating(false);
        if (report == null) {
            setStatus(R.string.bug_report_status_failed, getString(R.string.probe_page_no_source));
            return;
        }
        if (!report.ok()) {
            setStatus(R.string.bug_report_status_failed, report.message());
            return;
        }
        if (statusLine != null && getContext() != null) {
            statusLine.setText(getContext().getString(R.string.bug_report_status_done,
                    humanSize(report.bytes()), report.entries(), timeOf(report.createdAtMs())));
            statusLine.append("\n" + getString(R.string.bug_report_status_env));
        }
        if (statusLine != null) {
            statusLine.append("\n" + report.path());
            statusLine.append("\n" + getString(R.string.bug_report_status_offline));
        }
    }

    /** 打包期间关按钮；完成或失败都放开。 */
    private void setGenerating(boolean generating) {
        if (generateButton != null) {
            generateButton.setEnabled(!generating);
        }
    }


    /**
     * 接「抓一份日志」按钮。
     *
     * <p><b>没有 {@code READ_LOGS} 时按钮置灰</b>，并在上面那行如实写「读不到系统日志」。
     *
     * <p><b>红线</b>：抓取只在这里发生（用户按下的那一下），
     * 不在启动路径、不周期抓、不落任何网络——见 {@link LogDumpPolicy}。
     */
    private void bindLogs() {
        boolean hasReadLogs = readLogsPrivilege();
        if (logsSourceText != null) {
            logsSourceText.setText(hasReadLogs
                    ? R.string.bug_report_logs_source_system
                    : R.string.bug_report_logs_source_app);
        }
        if (logsButton == null) {
            return;
        }
        logsButton.setEnabled(hasReadLogs);
        logsButton.setFocusable(hasReadLogs);
        logsButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                captureLogs();
            }
        });
    }

    /**
     * 抓一份日志快照并落盘到应用私有目录（不导出、不上传）。
     *
     * <p>快照落在 {@code <filesDir>/logs/} 下，文件名是采集时刻——
     * 与 {@code data/GetpropSource} 那份快照同一套命名口径（毫秒时间戳 + .txt）。
     */
    void captureLogs() {
        if (!readLogsPrivilege()) {
            setStatus(R.string.bug_report_logs_empty);
            return;
        }
        LogcatReader.Dump dump = LogcatReader.capture(true, LogDumpPolicy.MAX_LINES);
        if (!dump.ok()) {
            setStatus(R.string.bug_report_logs_empty);
            return;
        }
        String path = writeDump(dump);
        if (statusLine != null && getContext() != null) {
            statusLine.setText(getContext().getString(R.string.bug_report_logs_captured,
                    Integer.valueOf(dump.size()), path == null ? "" : path));
        }
    }

    /** 把快照写穿到盘（熄火即断电）；写失败返回 null，不撒谎说存下了。 */
    private String writeDump(LogcatReader.Dump dump) {
        if (getContext() == null) {
            return null;
        }
        try {
            java.io.File dir = new java.io.File(getContext().getFilesDir(), "logs");
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            java.io.File file = new java.io.File(dir, System.currentTimeMillis() + ".txt");
            java.io.FileOutputStream out = new java.io.FileOutputStream(file);
            try {
                out.write(dump.toText().getBytes("UTF-8"));
                out.flush();
                out.getFD().sync();       // 熄火即断电：必须写穿，不能只留在页缓存
            } finally {
                out.close();
            }
            return file.getAbsolutePath();
        } catch (java.io.IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 本机放不放行 {@code READ_LOGS}；只问能力门，不自己查权限。 */
    private boolean readLogsPrivilege() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_READ_LOGS);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    // ---------------- 文案 ----------------

    /**
     * 字节数转人话：诊断包通常几十 KB，超过 1 MB 才显示小数。
     *
     * 这段逻辑原来有三份拷贝（本类 / {@code StorageCleanPage} /
     * {@code BackgroundKillPlan}），文件管理页要显示 KB / MB，抄第四份就是四处口径。
     * 输出逐字不变，本方法保留包可见签名，现有调用点与截图对照一行没动。
     */
    static String humanSize(long bytes) {
        return com.lykeke.launcher.domain.ByteSize.of(bytes);
    }

    /** 生成时刻：{@code MM-dd HH:mm}，与「应用更新」页同一格式，不新立第三套。 */
    static String timeOf(long atMs) {
        if (atMs <= 0L) {
            return "";
        }
        return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(atMs));
    }

    private void setStatus(int resId) {
        if (statusLine != null) {
            statusLine.setText(resId);
        }
    }

    private void setStatus(int resId, String value) {
        if (statusLine != null && getContext() != null) {
            statusLine.setText(getContext().getString(resId, value));
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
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
