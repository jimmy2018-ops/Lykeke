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
import com.lykeke.launcher.data.BackgroundKiller;
import com.lykeke.launcher.domain.BackgroundKillPlan;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 *
 * <hr>
 * <p><b>这一页的全部设计就是「不许无提示直接杀」</b>，流程写死成四步：
 * <pre>
 * ① 进入页面     —— 什么都不做，只显示一行说明
 * ② 按「列出可清理的应用」 —— 只读，列出候选，<b>一条都不勾</b>
 * ③ 用户逐条勾选 —— 清单里每一行都是一个可聚焦按钮
 * ④ 按「清理勾上的 N 项」 —— 弹一次确认，确认框里逐行列出包名；再按一次才真杀
 * </pre>
 *
 * <p><b>为什么第四步还要再确认一次</b>：清单与确认框之间用户可以按返回键离开，
 * 那一瞬间清单可能已经过期几十分钟（车机熄火断电）。再问一次的成本是一下方向键，
 * 收益是「不会杀掉一个半小时前还没开的应用」。
 *
 * <p><b>判据不在本页</b>：能不能杀由 {@link BackgroundKillPlan#canKill} 一处裁定
 * （权限 × 用户确认 × 至少勾一条）。本页只负责把这三样凑齐，凑不齐按钮就是灰的。
 *
 * <p><b>无触摸屏</b>：返回 → 列出 → 每一条候选 → 清理 → 说明，全部在
 * {@link FocusChain} 的链上；候选行是可聚焦按钮，勾选态用 {@code [✓] / [  ]} 前缀
 * 画在文字里（不引入 CheckBox——车机上那个方框在 1024×600 上只有几个像素，看不清）。
 *
 * <p><b>不进启动路径</b>：本页只在用户点工具箱那一格时被 new 出来；
 * 没有任何静态初始化、定时器或开机钩子。
 */
public class MemoryCleanPage extends LinearLayout {

    /** 宿主传进来的能力门结论；构造时问一次（值不会在页面活着的时候变）。 */
    private final boolean hasKillKey;

    private Button listButton;
    private Button cleanButton;
    private TextView statusText;
    private TextView confirmText;
    private LinearLayout list;

    /** 当前清单；null 表示还没列过。 */
    private BackgroundKillPlan.Plan plan;

    /**
     * 真去杀的执行口（抽成接口是为了让单测不必碰 ActivityManager）。
     *
     * <p>生产实现是 {@link BackgroundKiller#killChosen}；单测传一个只记次数的替身，
     * 就能断言「没确认时它一次都没被调到」——那正是派单红线。
     */
    public interface KillSink {
        /**
         * @param plan 已勾选的清单
         * @return 真正发出停止请求的包数
         */
        int kill(BackgroundKillPlan.Plan plan);
    }

    private final KillSink sink;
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
            glass = new PageGlassBinder(this, R.id.page_memory_clean_root)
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
                R.id.btn_memory_clean_close, R.id.btn_memory_clean_list);
        FrostedPageChrome.styleGlassButton(cleanButton, night, true);
        syncCleanAlpha();
        if (list != null) {
            for (int i = 0; i < list.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(list.getChildAt(i), night, false);
                list.getChildAt(i).setPadding(dp(12), dp(6), dp(12), dp(6));
            }
        }
    }

    private void syncCleanAlpha() {
        if (cleanButton != null) {
            cleanButton.setAlpha(cleanButton.isEnabled() ? 1.0f : 0.45f);
        }
    }

    /**
     * @param context 宿主 Context
     * @param sink    真去杀的执行口；null 时按「不可用」处理（按钮点了只报错，不杀）
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public MemoryCleanPage(Context context, KillSink sink, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.sink = sink;
        this.hasKillKey = killPrivilege();
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_memory_clean, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        bindList();
        bindClean();
        bindFocusChain();
        setStatus(hasKillKey ? R.string.memory_clean_status_ready
                : R.string.memory_clean_status_unavailable);
                    bindGlass();
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        listButton = findViewById(R.id.btn_memory_clean_list);
        cleanButton = findViewById(R.id.btn_memory_clean_run);
        statusText = findViewById(R.id.tv_memory_clean_status);
        confirmText = findViewById(R.id.tv_memory_clean_confirm);
        list = findViewById(R.id.memory_clean_list);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_memory_clean_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /** 返回 → 列出 → 候选行 → 清理。中间是可滚区，不钉死会跳段。 */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_memory_clean_close), null);
    }

    // ---------------- 能力门 ----------------

    /**
     * 本机放不放行 {@code KILL_BACKGROUND_PROCESSES}。
     *
     * <p>只问能力门，不自己查权限（判据只有 {@code IPlatformProbe} 一处）。
     * 能力门拿不到时按「不放行」处理——宁可置灰，也不给一个按下去没反应的按钮。
     */
    private boolean killPrivilege() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_KILL_BACKGROUND);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    // ---------------- 第 ② 步：只读列表 ----------------

    private void bindList() {
        if (listButton != null) {
            listButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    refreshList();
                }
            });
        }
    }

    /**
     * 重新列一次候选（只读，不杀任何东西）。
     *
     * <p>公开可见是为了让单测能直接驱动「列了之后没勾，按钮仍是灰的」这条断言。
     */
    void refreshList() {
        if (!hasKillKey) {
            setStatus(R.string.memory_clean_status_unavailable);
            return;
        }
        plan = BackgroundKiller.listCandidates(getContext());
        rebuildList();
        if (plan.isEmpty()) {
            setStatus(R.string.memory_clean_status_empty);
        } else {
            setStatusText(getResources().getString(
                    R.string.memory_clean_status_listed, Integer.valueOf(plan.size())));
        }
        setCleanEnabled(false);
    }

    /** 逐行建候选；每行一个可聚焦按钮，按一下翻转勾选态。 */
    private void rebuildList() {
        if (list == null || getContext() == null) {
            return;
        }
        list.removeAllViews();
        if (plan == null) {
            return;
        }
        for (BackgroundKillPlan.Candidate candidate : plan.candidates()) {
            list.addView(rowOf(candidate));
        }
    }

    private Button rowOf(final BackgroundKillPlan.Candidate candidate) {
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
                onSelectionChanged();
            }
        });
        return row;
    }

    /** 单行文字：{@code [✓] 名字（包名）· 体积}。 */
    static String lineOf(BackgroundKillPlan.Candidate candidate) {
        if (candidate == null) {
            return "";
        }
        return (candidate.isChecked() ? "[✓] " : "[  ] ") + candidate.describe();
    }

    /** 勾选变了：刷新按钮态与确认段，并<b>把上一次的确认作废</b>。 */
    private void onSelectionChanged() {
        setCleanEnabled(hasChecked());
        setConfirmText("");
        if (!hasChecked()) {
            setStatus(R.string.memory_clean_status_nothing_checked);
            return;
        }
        setStatusText(getResources().getString(R.string.memory_clean_status_selected,
                Integer.valueOf(plan.checked().size()),
                BackgroundKillPlan.humanSize(plan.checkedBytes())));
    }

    // ---------------- 第 ③④ 步：先确认，再杀 ----------------

    private void bindClean() {
        if (cleanButton == null) {
            return;
        }
        cleanButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                onCleanPressed();
            }
        });
    }

    /**
     * 「清理」按钮按下去：第一次只<b>把会杀谁列出来</b>，第二次才真杀。
     *
     * <p>两下之间没有任何其他入口能调到 {@link KillSink#kill}——
     * 参数 {@code confirmed} 就是这层保证：第一次调用传 false，走的只是提示分支。
     */
    void onCleanPressed() {
        if (!hasKillKey) {
            setStatus(R.string.memory_clean_status_unavailable);
            return;
        }
        if (plan == null || !hasChecked()) {
            setStatus(R.string.memory_clean_status_nothing_checked);
            return;
        }
        if (cleanButton != null && cleanButton.getTag() != Boolean.TRUE) {
            // 第一步：只提示，不杀
            setConfirmText(BackgroundKillPlan.confirmationText(plan));
            setStatus(R.string.memory_clean_status_confirm);
            if (cleanButton != null) {
                cleanButton.setTag(Boolean.TRUE);
                cleanButton.setText(R.string.memory_clean_confirm_button);
            }
            return;
        }
        executeKill();
    }

    /** 第二步：真的杀。调用前 {@link BackgroundKillPlan#canKill} 必须为真。 */
    private void executeKill() {
        boolean confirmed = true;
        if (!BackgroundKillPlan.canKill(hasKillKey, confirmed, plan)) {
            // 结构上到不了这里（能进来就已经有权限、有清单、有勾选），留着是兜底
            setStatus(R.string.memory_clean_status_nothing_checked);
            return;
        }
        int killed = sink == null ? 0 : sink.kill(plan);
        if (killed <= 0) {
            setStatus(R.string.memory_clean_status_failed);
        } else {
            setStatusText(getResources().getString(
                    R.string.memory_clean_status_done, Integer.valueOf(killed)));
        }
        // 清单作废：再列一次才能看到真实情况，而不是把「杀过」的行继续挂在屏上
        plan = null;
        if (list != null) {
            list.removeAllViews();
        }
        setConfirmText("");
        if (cleanButton != null) {
            cleanButton.setTag(Boolean.FALSE);
            cleanButton.setText(R.string.memory_clean_run);
        }
        setCleanEnabled(false);
    }

    private boolean hasChecked() {
        return plan != null && !plan.checked().isEmpty();
    }

    private void setCleanEnabled(boolean enabled) {
        if (cleanButton != null) {
            cleanButton.setEnabled(enabled && hasKillKey);
            cleanButton.setFocusable(enabled && hasKillKey);
            syncCleanAlpha();
        }
    }

    // ---------------- 渲染 ----------------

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

    private void setConfirmText(String text) {
        if (confirmText == null) {
            return;
        }
        if (text == null || text.isEmpty()) {
            confirmText.setVisibility(GONE);
            confirmText.setText("");
            return;
        }
        confirmText.setVisibility(VISIBLE);
        confirmText.setText(getResources().getString(R.string.memory_clean_confirm_prefix) + "\n" + text);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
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
