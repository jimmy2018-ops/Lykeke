package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.FactoryResetRunner;
import com.lykeke.launcher.domain.FactoryResetPlan;

import java.util.List;

/**
 *
 * <hr>
 * <p><b>两步确认是这一页的全部设计</b>：
 * <ol>
 *   <li><b>第一步——说清会重置什么</b>：清单由 {@link FactoryResetPlan#groups()} 逐组铺出来，
 *       每组一行中文标题（版式 / 底栏 / 快捷方式 / 壁纸主题 / 任务计划 / 快捷键映射 / 各页开关 / 启动偏好）。
 *       清单<b>不做成常量散在页面里</b>：加一个新功能只要去清单登记一组，这一页自动跟着变；</li>
 *   <li><b>第二步——再问一次</b>：点「开始重置」不直接删，先弹系统 {@code AlertDialog} 二次确认，
 *       确认框里把「不会删除」那两条再写一遍，用户按「确认重置」才真正执行。</li>
 * </ol>
 * 没有「一键静默重置」这条路：本页不存在任何绕过二次确认的调用点。
 *
 * <p><b>「不会删除」写在界面上</b>：云盘凭据与音乐库索引缓存删了重填成本极高
 * （要重新找回地址、账号、密码），而且它们不是「被用户设坏的配置」，是数据。
 * 判据在 {@link FactoryResetPlan#resets(String)} 一处，页面只负责把结论说给用户听。
 *
 * <p><b>原子性</b>：写标记 → 逐键删 → 清标记在 {@link FactoryResetRunner#perform()} 里。
 * 中途断电，下次启动 {@link FactoryResetRunner#finishPending()} 认出来接着清。
 * 本页只显示结果，不自己维护第二份「删到哪了」。
 *
 * <p><b>不做的事</b>：不重启进程、不清缓存目录、不动 {@code SharedPreferences} 之外任何存储。
 * 重置完成后桌面靠各单例自己的「读不到就回默认」入口生效（下一次进页面 / 下一次重启），
 * 不在这里逐个通知它们刷新——那是各功能自己的读路径，页面不该反向持有它们。
 */
public class FactoryResetPage extends LinearLayout {

    private final FactoryResetRunner runner;
    private final Runnable confirmDialog;

    /**
     *
     * <p><b>为什么挂在这一页</b>：两者是同一件事的两端——<b>先导出再重置</b>、重置完再导入。
     * 放在一起用户不用记两条路径；单独开一页只为放两个按钮，代价大于收益。
     */
    private ConfigBackupSection backup;

    private TextView statusText;
    private Button startButton;
    private LinearLayout list;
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
            glass = new PageGlassBinder(this, R.id.page_factory_reset_root)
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

    /**
     * @param context 宿主 Context
     * @param runner  执行器（生产实现由 {@link FactoryResetRunner#create(Context)} 建）
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public FactoryResetPage(Context context, FactoryResetRunner runner, View.OnClickListener onClose) {
        this(context, runner, onClose, null);
    }

    /**
     * 便于单测注入的构造：二次确认的弹窗做成一个 {@link Runnable}。
     *
     * <p>为什么把确认框做成注入点：本工程没有 Robolectric，{@code AlertDialog} 在 JVM 上
     * 造不出来。把「弹确认框」抽成一个动作之后，「未确认 → 零改动」这条要求就能在
     * JVM 上直接断言（注入一个什么都不做的确认动作，然后验存储一个字节没变）。
     *
     * @param confirmDialog 二次确认的弹出动作；null 时用系统 {@code AlertDialog}（生产路径）
     */
    FactoryResetPage(Context context, FactoryResetRunner runner, View.OnClickListener onClose,
                     Runnable confirmDialog) {
        super(context);
        setOrientation(VERTICAL);
        this.runner = runner;
        this.confirmDialog = confirmDialog;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_factory_reset, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        bindStart();
        bindBackup();
        bindFocusChain();
        renderGroupList();
        renderStatus();
        if (context != null) {
            bindGlass();
            applyChrome(PageNightMode.isNight());
        }
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        if (list != null) {
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                if (backup != null && child == backup.view()) {
                    FrostedPageChrome.applySectionGlass(child, night);
                } else if (child instanceof TextView) {
                    FrostedPageChrome.styleGlassButton(child, night, false);
                }
            }
        }
        if (backup != null) {
            backup.applyStyle(night);
        }
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_factory_reset_close,
                R.id.btn_config_backup_export);
        FrostedPageChrome.styleGlassButton(startButton, night, true);
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        statusText = findViewById(R.id.tv_factory_reset_status);
        startButton = findViewById(R.id.btn_factory_reset_start);
        list = findViewById(R.id.factory_reset_list);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_factory_reset_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /** 返回 → 清单（可滚）→ 开始重置；中间是 focusable=false 的 ScrollView，不钉死会跳段。 */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_factory_reset_close), startButton);
    }

    /**
     *
     * <p><b>为什么不改布局 XML</b>：整段由 {@link ConfigBackupSection} 在代码里按既有范式建，
     * 挂进滚动区清单的<b>末尾</b>（那正是「重置之前先备份」这一步落的位置）。
     * 无 Context（纯 JVM 单测）或找不到清单容器时整段跳过，不崩。
     *
     * <p><b>执行器借宿主的后台池</b>：写盘 / 读盘都不压主线程，而本页是弹层里的独立视图，
     * 自建线程池会在每次开页时漏一个（与 {@link BugReportPage} 同一口径）。
     */
    private void bindBackup() {
        if (list == null || getContext() == null) {
            return;
        }
        backup = new ConfigBackupSection(this,
                com.lykeke.launcher.desktop.ConfigBackupFiles.create(getContext()),
                new ConfigBackupSection.Worker() {
                    @Override
                    public void run(Runnable task) {
                        com.lykeke.launcher.data.DiagnosticExporter.worker().execute(task);
                    }
                },
                list);
        PagePanelStyle.applySection(backup.view(), PageNightMode.isNight(), false);
    }

    /** 配置备份一段（供单测与宿主核对；未挂上时为 null）。 */
    ConfigBackupSection backupSection() {
        return backup;
    }

    /**
     * 会重置什么：清单逐组铺一行。
     *
     * <p>行是可聚焦的 {@link TextView}：无触摸屏时焦点落到哪一行，ScrollView 就滚到哪一行，
     * 长清单才读得完（与故障汇报页的正文行同一做法）。
     */
    private void renderGroupList() {
        if (list == null) {
            return;
        }
        list.removeAllViews();
        for (FactoryResetPlan.Group group : FactoryResetPlan.groups()) {
            list.addView(rowOf(group));
        }
        list.addView(protectedRow());
    }

    /** 一组：标题 + 该组覆盖的键数，整行可聚焦。 */
    private View rowOf(FactoryResetPlan.Group group) {
        TextView row = new TextView(getContext());
        row.setText(getString(group.titleRes) + describeOf(group));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        row.setTextColor(getResources().getColor(R.color.fg));
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setBackgroundResource(R.drawable.bg_item_selector);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        return row;
    }

    /**
     * 该组覆盖多少个键——只数<b>整键</b>，前缀族按「按前缀」示意。
     *
     * <p>不给精确总数：前缀族的条数在用户操作前根本不存在（没配过按键就不会有键），
     * 报一个数只会误导。这里给的是「这一组会动到哪些东西」的规模感。
     */
    private String describeOf(FactoryResetPlan.Group group) {
        List<String> keys = group.keys();
        List<String> prefixes = group.prefixes();
        if (prefixes.isEmpty()) {
            return getString(R.string.factory_reset_group_count, String.valueOf(keys.size()));
        }
        return getString(R.string.factory_reset_group_count_prefix,
                String.valueOf(keys.size()), String.valueOf(prefixes.size()));
    }

    /** 「不会删除」那一条：固定放在清单末尾，独立一行、独立可聚焦。 */
    private View protectedRow() {
        TextView row = new TextView(getContext());
        row.setText(getString(R.string.factory_reset_protected_line,
                String.valueOf(FactoryResetPlan.protectedKeys().size())));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        row.setTextColor(getResources().getColor(R.color.muted_fg));
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setBackgroundResource(R.drawable.bg_item_selector);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        return row;
    }

    // ---------------- 两步确认 ----------------

    private void bindStart() {
        if (startButton != null) {
            startButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestReset();
                }
            });
        }
    }

    /**
     * 第一步的点按：<b>只弹二次确认，不动任何数据</b>。
     *
     * <p>把「弹确认」与「执行」拆成两个方法，是为了让前者可以被单测替换掉：
     * 未确认路径上必须零改动，这条要求在 JVM 上可断言（见 {@code ui/FactoryResetPageTest}）。
     */
    void requestReset() {
        Runnable action = confirmDialog != null ? confirmDialog : defaultConfirm();
        action.run();
    }

    /**
     *
     * <p><b>为什么换</b>：系统对话框是<b>系统窗口</b>，底是系统主题画的实色板，
     * 跟本工程的玻璃材质没有关系——屏幕上会同时出现「玻璃卡片 / 玻璃页面 / 实色系统板」
     * 三种东西（{@code ui/GlassDialog} 类注释里写的就是这条）。
     * 现在走 {@link GlassDialog}：与桌面卡片、与 Dock 同一块玻璃。
     *
     * <p><b>三条口径一条没动</b>：
     * <ol>
     *   <li><b>安全的那一枚在左边</b>（{@code GlassDialog} 的类注释里钉死的那条）——
     *       重置不可撤销，安全的那个必须是默认落点；</li>
     *   <li><b>BACK 等同取消</b>（{@code GlassDialog} 自己处理）；</li>
     *   <li><b>焦点链</b>：两枚按钮各自可获焦、方向键上下走（{@code GlassDialog} 自己钉）。</li>
     * </ol>
     */
    private Runnable defaultConfirm() {
        return new Runnable() {
            @Override
            public void run() {
                Activity activity = asActivity(getContext());
                if (activity == null) {
                    return;
                }
                new GlassDialog(activity).show(
                        activity.getString(R.string.factory_reset_confirm_title),
                        activity.getString(R.string.factory_reset_confirm_body),
                        activity.getString(R.string.factory_reset_confirm_cancel),
                        activity.getString(R.string.factory_reset_confirm_ok),
                        new Runnable() {
                            @Override
                            public void run() {
                                executeReset();
                            }
                        });
            }
        };
    }

    /**
     * 顺着 {@link ContextWrapper} 往上找宿主 Activity（{@code GlassDialog} 的宿主）。
     *
     * <p>与 {@code ui/ClusterPositionPage}、{@code music/RecentClearAction} 同一做法：
     * 页面拿到的 {@code getContext()} 可能是 {@code ContextThemeWrapper}，
     * 而 {@code GlassDialog} 需要一个真正的 {@code Activity} 才能起窗口。
     *
     * @param context 任意 Context；null 时返回 null
     * @return Activity；找不到返回 null
     */
    private static Activity asActivity(Context context) {
        if (context instanceof Activity) {
            return (Activity) context;
        }
        Context current = context;
        while (current instanceof ContextWrapper) {
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == current) {
                break;
            }
            if (base instanceof Activity) {
                return (Activity) base;
            }
            current = base;
        }
        return null;
    }

    /**
     * 第二步：用户已确认，真正执行。
     *
     * <p>包私有：单测直接调它来验「确认之后删了什么、没删什么」。
     *
     * @return 执行结果；执行器不可用时返回 null
     */
    FactoryResetRunner.Report executeReset() {
        if (runner == null) {
            setStatus(R.string.factory_reset_status_unavailable);
            return null;
        }
        FactoryResetRunner.Report report = runner.perform();
        setStatusText(reportText(report));
        if (startButton != null) {
            startButton.setEnabled(!report.completed());
        }
        return report;
    }

    /** 结果行：成功 / 部分失败（标记保留，下次启动接着清）/ 一步没动。 */
    private String reportText(FactoryResetRunner.Report report) {
        if (report == null || !report.started) {
            return getString(R.string.factory_reset_status_not_started);
        }
        if (report.failed > 0) {
            return getString(R.string.factory_reset_status_partial,
                    String.valueOf(report.removed), String.valueOf(report.failed));
        }
        return getString(R.string.factory_reset_status_done, String.valueOf(report.removed));
    }

    // ---------------- 状态 ----------------

    /** 进页先问一次：上次有没有没做完的重置（断电 / 中途被杀）。 */
    private void renderStatus() {
        if (runner != null && runner.pending()) {
            setStatus(R.string.factory_reset_status_pending);
            return;
        }
        setStatus(R.string.factory_reset_status_idle);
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

    private String getString(int resId, Object... args) {
        return getContext() == null ? "" : getContext().getString(resId, args);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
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
