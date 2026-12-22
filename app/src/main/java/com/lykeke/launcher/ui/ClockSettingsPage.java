package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.SystemClockWriter;
import com.lykeke.launcher.domain.ClockAdjust;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import java.util.Calendar;

/**
 *
 * <hr>
 * <p><b>两格，各自独立</b>：时刻一格、时区一格。<b>不合并成一次「全部应用」</b>——
 * 两条权限在 ROM 上可能只放行其中一个，合并之后就会出现「能改时间不能改时区时，
 * 整页一起灰」的假话。每格的可用性各自问一次能力门，各自有一个按钮。
 *
 * <p><b>改完必回读</b>：写入通道与回读确认都在 {@link SystemClockWriter}，
 * 本页只把结局翻成一句人话。五档结局各有各的下一步（见 {@link #statusOf}），
 * 一句「失败」等于什么都没说。
 *
 * <p><b>没钥匙时行为与现在一致</b>：两格都只显示当前值，按钮置灰且退出焦点链，
 * 状态行直接写「本应用没有平台签名授权……只能跳到系统设置里手动改」，
 *
 * <p><b>无触摸屏</b>：返回 → 当前时间 → 年月日时分秒六格 → 应用时间 → 时区 → 应用时区
 * → 手动路径，整条链由 {@link FocusChain} 显式钉死；六格都是 {@code EditText}
 * （车机上唯一能「按确认键改一个数」的控件，方向键 + 数字键都收）。
 *
 * <p><b>不做什么</b>：不联网对时、不改「自动确定时间」开关、不在开机 / 熄屏时自动改。
 * 改系统时间必须是人明确按下去的一次——理由写在 {@link ClockAdjust} 类注释里。
 *
 * <p><b>不进启动路径</b>：本页只在用户点工具箱那一格时被 new 出来。
 */
public class ClockSettingsPage extends LinearLayout {

    /** 六格的输入控件，顺序：年 月 日 时 分 秒。 */
    private final EditText[] fields = new EditText[6];

    /** 本机改时刻 / 改时区的钥匙，构造时各问一次能力门。 */
    private final boolean hasTimeKey;
    private final boolean hasZoneKey;

    private TextView nowText;
    private TextView statusText;
    private EditText zoneField;
    private Button applyTime;
    private Button applyZone;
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
            glass = new PageGlassBinder(this, R.id.page_clock_settings_root)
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
                R.id.btn_clock_close, R.id.btn_clock_fill_now, R.id.btn_clock_apply_zone);
        FrostedPageChrome.styleGlassButton(applyTime, night, true);
        if (applyTime != null) {
            applyTime.setAlpha(hasTimeKey ? 1.0f : 0.45f);
        }
        if (applyZone != null) {
            applyZone.setAlpha(hasZoneKey ? 1.0f : 0.45f);
        }
        FrostedPageChrome.styleGlassInputs(this, night,
                R.id.et_clock_year, R.id.et_clock_month, R.id.et_clock_day,
                R.id.et_clock_hour, R.id.et_clock_minute, R.id.et_clock_second,
                R.id.et_clock_zone);
    }
    private Button fillNow;

    /**
     * @param context 宿主 Context
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public ClockSettingsPage(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.hasTimeKey = clockTimePrivilege();
        this.hasZoneKey = clockZonePrivilege();
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_clock_settings, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        bindFields();
        bindApply();
        bindFocusChain();
        fillNow();
        refreshNow();
        setStatus(initialStatus());
            bindGlass();
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        nowText = findViewById(R.id.tv_clock_now);
        statusText = findViewById(R.id.tv_clock_status);
        zoneField = findViewById(R.id.et_clock_zone);
        applyTime = findViewById(R.id.btn_clock_apply_time);
        applyZone = findViewById(R.id.btn_clock_apply_zone);
        fillNow = findViewById(R.id.btn_clock_fill_now);
        fields[0] = findViewById(R.id.et_clock_year);
        fields[1] = findViewById(R.id.et_clock_month);
        fields[2] = findViewById(R.id.et_clock_day);
        fields[3] = findViewById(R.id.et_clock_hour);
        fields[4] = findViewById(R.id.et_clock_minute);
        fields[5] = findViewById(R.id.et_clock_second);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_clock_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /** 返回 → 六个输入格 → 填入当前时间 → 应用时间 → 时区 → 应用时区。 */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_clock_close), findViewById(R.id.btn_clock_apply_zone));
    }

    // ---------------- 能力门 ----------------

    /** 本机放不放行 {@code SET_TIME}；只问能力门，不自己查权限。 */
    private boolean clockTimePrivilege() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /** 本机放不放行 {@code SET_TIME_ZONE}；与时间那条各问各的。 */
    private boolean clockZonePrivilege() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_ZONE);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    // ---------------- 输入 ----------------

    private void bindFields() {
        for (EditText field : fields) {
            if (field == null) {
                continue;
            }
            field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            field.setTextColor(getResources().getColor(R.color.fg));
            field.setEnabled(hasTimeKey);
            field.setFocusable(hasTimeKey);
            field.setFocusableInTouchMode(hasTimeKey);
        }
        if (zoneField != null) {
            zoneField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            zoneField.setTextColor(getResources().getColor(R.color.fg));
            zoneField.setEnabled(hasZoneKey);
            zoneField.setFocusable(hasZoneKey);
            zoneField.setFocusableInTouchMode(hasZoneKey);
            String zone = SystemClockWriter.readTimeZone();
            zoneField.setText(zone == null ? "" : zone);
        }
    }

    private void bindApply() {
        if (fillNow != null) {
            fillNow.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    fillNow();
                    refreshNow();
                }
            });
        }
        if (applyTime != null) {
            applyTime.setEnabled(hasTimeKey);
            applyTime.setFocusable(hasTimeKey);
            applyTime.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyTime();
                }
            });
        }
        if (applyZone != null) {
            applyZone.setEnabled(hasZoneKey);
            applyZone.setFocusable(hasZoneKey);
            applyZone.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyZone();
                }
            });
        }
    }

    /** 把六格填成「此刻」：用户改的通常只是其中一两格，其余保持当前值最省事。 */
    void fillNow() {
        Long now = SystemClockWriter.readNow();
        if (now == null) {
            return;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(now.longValue());
        setField(0, calendar.get(Calendar.YEAR));
        setField(1, calendar.get(Calendar.MONTH) + 1);   // Calendar 月份从 0 起
        setField(2, calendar.get(Calendar.DAY_OF_MONTH));
        setField(3, calendar.get(Calendar.HOUR_OF_DAY));
        setField(4, calendar.get(Calendar.MINUTE));
        setField(5, calendar.get(Calendar.SECOND));
    }

    private void setField(int index, int value) {
        if (index >= 0 && index < fields.length && fields[index] != null) {
            fields[index].setText(String.valueOf(value));
        }
    }

    // ---------------- 应用 ----------------

    /**
     * 应用时刻：先校验六格，再交给 {@link SystemClockWriter} 写 + 回读。
     *
     * <p>包内可见是为了让单测能直接驱动「没钥匙时一次都不写」这条断言。
     */
    void applyTime() {
        if (!ClockAdjust.canWriteTime(hasTimeKey)) {
            setStatus(R.string.clock_status_view_only);
            return;
        }
        int hour = intOf(3);
        int minute = intOf(4);
        int second = intOf(5);
        if (!ClockAdjust.isValidRequest(hour, minute, second)) {
            setStatus(R.string.clock_status_invalid);
            return;
        }
        long target = ClockAdjust.epochMillisOf(intOf(0), intOf(1), intOf(2), hour, minute, second);
        if (target <= 0L) {
            setStatus(R.string.clock_status_invalid);
            return;
        }
        int outcome = SystemClockWriter.setTime(getContext(), target);
        setStatus(statusOf(outcome, R.string.clock_status_done));
        refreshNow();
    }

    /**
     * 应用时区：独立一格、独立一条权限。
     *
     * <p>包内可见理由同上。
     */
    void applyZone() {
        if (!ClockAdjust.canWriteZone(hasZoneKey)) {
            setStatus(R.string.clock_status_zone_view_only);
            return;
        }
        String zone = zoneField == null ? "" : String.valueOf(zoneField.getText()).trim();
        if (zone.isEmpty()) {
            setStatus(R.string.clock_status_invalid);
            return;
        }
        int outcome = SystemClockWriter.setTimeZone(getContext(), zone);
        setStatus(statusOf(outcome, R.string.clock_status_zone_done));
        refreshNow();
    }

    /** 重读一次「现在」，让人看到改完之后的真实值（回读的界面那一半）。 */
    private void refreshNow() {
        if (nowText == null) {
            return;
        }
        Long now = SystemClockWriter.readNow();
        if (now == null) {
            nowText.setText(getResources().getString(R.string.clock_now_prefix)
                    + getResources().getString(R.string.clock_now_unknown));
            return;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(now.longValue());
        String text = String.format(java.util.Locale.US, "%04d-%02d-%02d %02d:%02d:%02d",
                Integer.valueOf(calendar.get(Calendar.YEAR)),
                Integer.valueOf(calendar.get(Calendar.MONTH) + 1),
                Integer.valueOf(calendar.get(Calendar.DAY_OF_MONTH)),
                Integer.valueOf(calendar.get(Calendar.HOUR_OF_DAY)),
                Integer.valueOf(calendar.get(Calendar.MINUTE)),
                Integer.valueOf(calendar.get(Calendar.SECOND)));
        nowText.setText(getResources().getString(R.string.clock_now_prefix) + text);
    }

    // ---------------- 渲染 ----------------

    /** 进页时的状态行：两条钥匙都在就说「改完会回读」，缺哪条说哪条。 */
    private int initialStatus() {
        if (hasTimeKey && hasZoneKey) {
            return R.string.clock_status_ready;
        }
        if (hasTimeKey) {
            return R.string.clock_status_zone_view_only;
        }
        return R.string.clock_status_view_only;
    }

    /**
     * 把结局翻成状态行文案。
     *
     * <p>五档各有各的话：成了说成了；被拒 / 被改回去 / 确认不了 / 出错四种失败
     * 各给一句原因，页底常驻的手动路径继续可见。
     *
     * @param outcome 五档结局
     * @param doneRes 「成了」那一句（时刻与时区各一句，不共用）
     * @return 可直接 {@code setText} 的资源 id
     */
    int statusOf(int outcome, int doneRes) {
        if (outcome == ClockAdjust.OUTCOME_APPLIED) {
            return doneRes;
        }
        if (outcome == ClockAdjust.OUTCOME_REVERTED) {
            return R.string.clock_status_reverted;
        }
        if (outcome == ClockAdjust.OUTCOME_UNCONFIRMED) {
            return R.string.clock_status_unconfirmed;
        }
        if (outcome == ClockAdjust.OUTCOME_REFUSED) {
            return R.string.clock_status_refused;
        }
        return R.string.clock_status_failed;
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /** 读某一格的整数；读不出按 {@code -1}（一定落在非法区间，会被 {@link ClockAdjust#isValidRequest} 拦下）。 */
    private int intOf(int index) {
        if (index < 0 || index >= fields.length || fields[index] == null) {
            return -1;
        }
        try {
            return Integer.parseInt(String.valueOf(fields[index].getText()).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 供单测核对「两格各自的钥匙」而不必碰真实能力门。 */
    static boolean canWriteTimeForTest(boolean gateSaysYes) {
        return ClockAdjust.canWriteTime(gateSaysYes);
    }

    /** 供单测核对时区那一格。 */
    static boolean canWriteZoneForTest(boolean gateSaysYes) {
        return ClockAdjust.canWriteZone(gateSaysYes);
    }

    /** 供单测核对状态行不被合并（两侧结局必须落到不同资源）。 */
    static int doneResForTime() {
        return R.string.clock_status_done;
    }

    /** 时区那一句。 */
    static int doneResForZone() {
        return R.string.clock_status_zone_done;
    }

    /** 时间输入格的条数（供单测核对六格：年月日时分秒）。 */
    static int fieldCount() {
        return 6;
    }

    /** 时间输入格的顺序（供单测核对「年月日时分秒」不变形）。 */
    static int[] fieldIdsInOrder() {
        return new int[]{
                R.id.et_clock_year, R.id.et_clock_month, R.id.et_clock_day,
                R.id.et_clock_hour, R.id.et_clock_minute, R.id.et_clock_second,
        };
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
