package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.SettingsDestinationLauncher;
import com.lykeke.launcher.data.SettingsSwitchWriter;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.SettingsDestination;
import com.lykeke.launcher.domain.SystemSwitch;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：全工程原来只有一个系统设置入口
 * （{@code desktop/QuickActions#launchSystemSettings}），打开的是 {@code ACTION_SETTINGS}
 * 首页。车机的设置首页与手机完全不是一回事，很多固件里根本没有「默认桌面」「未知来源」
 * 这两个词——车主在设置里翻三页找不到，就以为功能没做。
 *
 * 保护级别之后，这条<b>不再是做不到</b>——{@code WRITE_SECURE_SETTINGS} 是
 * {@code signature|privileged|development|installer|role}，平台签名命中 signature 分支。
 * 于是本页现在有两种走法：
 *
 * <pre>
 * 用户点某一项
 *   -&gt; 持有 WRITE_SECURE_SETTINGS 且这一项在 AOSP 里有可写的键？
 *        是 -&gt; 直接改系统设置，改完回读一次
 *              -&gt; 回读一致   -&gt; 「已开启 / 已关闭」
 *              -&gt; 回读不一致 -&gt; 「系统拒绝了这个改动」+ 手动路径
 * </pre>
 *
 * <p><b>走哪条路不由本类判</b>：{@link SystemSwitch#modeOf} 是唯一判据
 * （「这一项有没有可写的键」× 「本机有没有钥匙」）。本类只负责把结论翻成按钮文案与动作。
 * 这样「没钥匙时行为一字不变」这件事是<b>结构上成立</b>的，不是靠本类记得判。
 *
 * <p><b>能直改的只有 ADB 一项</b>，另外两条看着像能做、其实不做的写在
 * {@link SystemSwitch} 类注释里（未知来源在 26+ 是 appop 按包授权，Secure 上没有键；
 * 无障碍那两个键是系统维护的派生值，直写会绕过服务绑定）。
 *
 * <hr>
 * 用 {@code PackageManager.resolveActivity} 问一次这台固件认不认那个 action。
 * 探测放在页面构造时<b>一次性做完</b>，之后每次重画只读结论。
 *
 * <p><b>打不开的三层交代</b>：① 按钮置灰且不可获焦（方向键不会停在死按钮上）；
 * ② 状态行当场写「本机没有这一页」；③ 手动路径那一行<b>本来就常驻可见</b>，
 * 所以即便探测判错、用户自己点开发现没有，页面里也能找到路。
 *
 * <p><b>方向键可达</b>：每项一个可聚焦按钮，加上返回，全部在 {@link FocusChain} 的链上。
 * 置灰那几项通过 {@code setEnabled(false)} 退出焦点链。
 *
 * <p><b>分层</b>：跳转、探测在 {@code data/SettingsDestinationLauncher}，
 * 写系统开关在 {@code data/SettingsSwitchWriter}；本类<b>不 import
 * {@code android.provider.Settings}、不认识任何 action 字符串、也不认任何系统键名</b>，
 * 只认 {@link SettingsDestination} 与它返回的结果码。
 *
 * <p><b>不进启动路径</b>：本页只在用户点「系统设置」那一项时被 new 出来，
 * 里面的探测与写入都发生在那之后；熄火断电不丢状态，因为这里不存状态。
 */
public class SettingsDirectPage extends LinearLayout {

    /** 六个目标，顺序即界面顺序与焦点顺序。 */
    private static final SettingsDestination[] DESTS = {
            SettingsDestination.HOME,
            SettingsDestination.ACCESSIBILITY,
            SettingsDestination.UNKNOWN_SOURCES,
            SettingsDestination.NOTIFICATIONS,
            SettingsDestination.STORAGE,
            SettingsDestination.ADB,
    };

    /** 与 {@link #DESTS} 逐项对应的「手动路径」文案。 */
    private static final int[] MANUAL_RES = {
            R.string.settings_direct_home_manual,
            R.string.settings_direct_accessibility_manual,
            R.string.settings_direct_unknown_sources_manual,
            R.string.settings_direct_notifications_manual,
            R.string.settings_direct_storage_manual,
            R.string.settings_direct_adb_manual,
    };

    private final Activity host;
    /** 六项探测结果，与 {@link #DESTS} 下标对齐；构造时算一次。 */
    private final int[] probes = new int[DESTS.length];

    /**
     * 本机有没有直接改系统开关的钥匙；构造时问一次能力门。
     *
     * <p>每项都问一次没有必要——能力门读的是启动期缓存的探针结论，值不会在页面活着的时候变。
     */
    private final boolean hasWriteKey;

    private TextView statusText;

    /**
     * @param context 宿主 Context
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public SettingsDirectPage(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.host = context instanceof Activity ? (Activity) context : null;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_settings_direct, this, true);
        }
        this.hasWriteKey = secureSettingsPrivilege();
        collectStaticViews();
        boolean night = PageNightMode.isNight();
        applyPageStyle(night);
        probeAll();
        buildRows();
        //
        // 这一屏是「浮层 / 面板」那一档（§12B.1）：它自己铺的是**不透明规范底**
        // （`applyOpaqueGlassPanel`），字压的是规范底、不是壁纸。按界面规范.md §12B.3
        // 「带底的那一段不归自适应墨色管」，它的字色该走 `PageTextPalette`（按档），
        // 不该走 `PageGlassInk`（按实测壁纸亮度）。
        //
        // 改前这一屏**一次都没刷过字色**：`titleOf` / `whyOf` / `manualOf` 与布局里的
        // 说明行都直接取 `@color/fg`（#F8FAFC 近白）/ `@color/muted_fg`（#B4C0CE）
        // 那两支「深底浅字」令牌——夜间对，日间就是**白字压白规范底**。
        // 盖掉了、字实际压着橙色壁纸（本轮 `PagePanelStyle#buildOpaqueGlassPanel` 已修）。
        // 底修回来之后，日间必须有日间字色，否则白字压白底反而更糟——所以这一步与那一处
        // 是同一件事的两半：**底先归规范底，字再按档**。
        PageTextPalette.apply(this, night);
        LocalTextBackdrop.applyFrostedGlass(this, night, true, null);
        bindClose(onClose);
        bindFocusChain();
        setStatus(R.string.settings_direct_status_ready);
    }

    // ---------------- 版面 ----------------

    private void collectStaticViews() {
        statusText = findViewById(R.id.tv_settings_direct_status);
    }

    private void applyPageStyle(boolean night) {
        if (getContext() == null) {
            return;
        }
        PagePanelStyle.applyPageInset(this);
        setTag(R.id.tag_owns_background, Boolean.TRUE);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_settings_direct_close);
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
     * 接方向键链条：返回 → 六个目的地按钮。
     *
     * <p>中间是 {@code focusable=false} 的 ScrollView，几何焦点搜索会先命中它，
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_settings_direct_close), null);
    }

    // ---------------- 能力门 ----------------

    /**
     * 本应用有没有 {@code WRITE_SECURE_SETTINGS}。
     *
     * <p><b>只问能力门，不自己查权限</b>：判据只有 {@code IPlatformProbe} 一处，
     * 在这里再查一遍就会出现「探测页说没授权、这里却在写」的分叉。
     */
    private boolean secureSettingsPrivilege() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_SECURE_SETTINGS);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    // ---------------- 探测 ----------------

    /** 六项一次性探完；探测结果与「本机有没有」是同一个事实，之后只读不重探。 */
    private void probeAll() {
        for (int i = 0; i < DESTS.length; i++) {
            probes[i] = SettingsDestinationLauncher.probe(host, DESTS[i]);
        }
    }

    /**
     * 某一项本机能不能打开。
     *
     * <p>{@link SettingsDestinationLauncher#PROBE_ERROR}（探测抛异常）按<b>可点</b>处理：
     * 探测过程出错不代表这一页不存在，让用户试一次比替他判死更合理；
     * 真打不开时 {@link #openOne} 会当场说实话。
     */
    static boolean available(int probe) {
        return probe != SettingsDestinationLauncher.PROBE_MISSING;
    }

    // ---------------- 行 ----------------

    /** 逐项建行：名字 + 「为什么」+ 手动路径 + 按钮。 */
    private void buildRows() {
        LinearLayout list = findViewById(R.id.settings_direct_list);
        if (list == null || getContext() == null) {
            return;
        }
        list.removeAllViews();
        for (int i = 0; i < DESTS.length; i++) {
            list.addView(buildRow(i));
        }
    }

    private View buildRow(final int index) {
        final SettingsDestination dest = DESTS[index];
        boolean writable = modeOf(index) == SystemSwitch.MODE_WRITE;
        // 直改那一项的可用性只看钥匙，不看页面探测：Settings.Global 的写通道与
        boolean usable = writable || available(probes[index]);
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(VERTICAL);
        row.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));
        row.setPadding(0, dp(6), 0, dp(6));

        LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleOf(dest.labelRes()), weightParams());
        head.addView(whyOf(dest.whyRes()), weightParams());

        Button open = openButtonOf(index, usable, writable);

        row.addView(head);
        row.addView(manualOf(MANUAL_RES[index]));
        // 「本机没有这一页」只在真要走跳转、而且跳不过去时才说：能直改的那一项
        // 与页面存不存在无关，写「本机没有这一页」是错的（写入走的是系统键空间）
        if (!usable) {
            row.addView(unavailableOf());
        }
        row.addView(open);
        return row;
    }

    /**
     * 动作按钮：走直改时叫「修改」，走跳转时仍叫「打开」。
     *
     * <p>可用性由调用方算好（直改看钥匙、跳转看探测），本方法只负责把它落到
     * {@code setEnabled} / {@code setFocusable} 上——两处必须同源，否则会出现
     * 「按钮灰着却还能用方向键停上去按」。
     *
     * @param index    与 {@link #DESTS} 对齐的下标
     * @param usable   按钮是否可用
     * @param writable true 表示这一项走直改
     */
    private Button openButtonOf(final int index, boolean usable, boolean writable) {
        Button open = new Button(getContext());
        open.setId(BUTTON_IDS[index]);
        open.setText(writable ? R.string.settings_direct_apply : R.string.settings_direct_open);
        open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        open.setMinWidth(0);
        open.setMinHeight(dp(44));
        open.setBackgroundResource(R.drawable.input);
        open.setTextColor(getResources().getColor(R.color.fg));
        open.setEnabled(usable);
        open.setFocusable(usable);
        open.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                activate(index);
            }
        });
        return open;
    }

    private TextView titleOf(int labelRes) {
        TextView tv = new TextView(getContext());
        tv.setText(labelRes);
        tv.setTextColor(getResources().getColor(R.color.fg));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        tv.setSingleLine(true);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return tv;
    }

    private TextView whyOf(int whyRes) {
        TextView tv = new TextView(getContext());
        tv.setText(whyRes);
        tv.setTextColor(getResources().getColor(R.color.muted_fg));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        return tv;
    }

    private TextView manualOf(int manualRes) {
        TextView tv = new TextView(getContext());
        tv.setText(manualRes);
        tv.setTextColor(getResources().getColor(R.color.muted_fg));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    private TextView unavailableOf() {
        TextView tv = new TextView(getContext());
        tv.setText(R.string.settings_direct_unavailable);
        tv.setTextColor(getResources().getColor(R.color.warn));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        return tv;
    }

    private static LinearLayout.LayoutParams weightParams() {
        return new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
    }

    // ---------------- 动作 ----------------

    /**
     * 第 index 项该走哪条路（唯一判据在 {@link SystemSwitch#modeOf}）。
     *
     * @param index 与 {@link #DESTS} 对齐的下标
     * @return {@link SystemSwitch#MODE_WRITE} 或 {@link SystemSwitch#MODE_OPEN_PAGE}
     */
    private int modeOf(int index) {
        return index < 0 || index >= DESTS.length
                ? SystemSwitch.MODE_OPEN_PAGE
                : SystemSwitch.modeOf(DESTS[index], hasWriteKey);
    }

    /**
     * 按下某一项：有钥匙且这一项能直改就直改，否则原样打开系统页面。
     *
     * @param index 与 {@link #DESTS} 对齐的下标
     */
    private void activate(int index) {
        if (index < 0 || index >= DESTS.length) {
            return;
        }
        if (modeOf(index) == SystemSwitch.MODE_WRITE) {
            applyOne(index);
            return;
        }
        openOne(index);
    }

    /**
     * 打开第 index 项的系统页面；打不开就当场说实话，绝不静默。
     *
     * @param index 与 {@link #DESTS} 对齐的下标
     */
    private void openOne(int index) {
        boolean opened = SettingsDestinationLauncher.open(host, DESTS[index]);
        setStatus(opened ? R.string.settings_direct_opened : R.string.settings_direct_open_failed);
    }

    /**
     *
     * <p><b>只改一个键</b>：本方法只认 {@code ADB} 一项，别的一律转回
     * {@link #openOne}。{@link SystemSwitch#isWritable} 已经把「哪几项有可写的键」
     * 收敛成一个判据，这里再兜一次是因为「写系统设置」这件事的代价太高，
     * 宁可多一道门也不给一个通用写入口。
     *
     * <p><b>四档结局各有各的话</b>：
     * <ul>
     *   <li>回读一致 → 「已开启 / 已关闭」；</li>
     *   <li>没写成 / 被改回去 / 抛异常 → 各给一句原因，并让手动路径在页面上继续可见
     *       （手动路径本来就常驻，这里只额外在状态行点一句「按上面的手动路径走」）。</li>
     * </ul>
     *
     * @param index 与 {@link #DESTS} 对齐的下标
     */
    private void applyOne(int index) {
        if (DESTS[index] != SettingsDestination.ADB) {
            openOne(index);
            return;
        }
        boolean target = !SettingsSwitchWriter.readAdbEnabled(host);
        int outcome = SettingsSwitchWriter.setAdbEnabled(host, target);
        setStatus(statusOf(outcome, target));
    }

    /**
     * 把结局翻成状态行文案。
     *
     * <p>五档各有各的话：成了说成了；被拒 / 被改回去 / 确认不了 / 出错四种失败
     * 各给一句原因，并都指向页面上常驻的手动路径。
     *
     * @param outcome 五档结局
     * @param target  目标状态（true 表示开启）
     * @return 可直接 {@code setText} 的资源 id
     */
    private int statusOf(int outcome, boolean target) {
        if (outcome == SystemSwitch.OUTCOME_APPLIED) {
            return target ? R.string.settings_direct_adb_on : R.string.settings_direct_adb_off;
        }
        if (outcome == SystemSwitch.OUTCOME_REVERTED) {
            return R.string.settings_direct_adb_reverted;
        }
        if (outcome == SystemSwitch.OUTCOME_UNCONFIRMED) {
            return R.string.settings_direct_adb_unconfirmed;
        }
        if (outcome == SystemSwitch.OUTCOME_REFUSED) {
            return R.string.settings_direct_adb_refused;
        }
        return R.string.settings_direct_adb_failed;
    }

    // ---------------- 渲染 ----------------

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /**
     * 第 index 项的按钮 id（动态建行，用固定 id 数组保证单测可核对）。
     *
     * @param index 与 {@link #DESTS} 对齐的下标；越界返回 0
     */
    static int buttonIdOf(int index) {
        return index < 0 || index >= BUTTON_IDS.length ? 0 : BUTTON_IDS[index];
    }

    /** 六项目的地（供单测核对顺序与条数）。 */
    static SettingsDestination[] destinations() {
        return DESTS.clone();
    }

    /** 与 {@link #DESTS} 对齐的按钮 id。 */
    private static final int[] BUTTON_IDS = {
            R.id.btn_settings_direct_home,
            R.id.btn_settings_direct_accessibility,
            R.id.btn_settings_direct_unknown_sources,
            R.id.btn_settings_direct_notifications,
            R.id.btn_settings_direct_storage,
            R.id.btn_settings_direct_adb,
    };

    /** 目的地名字资源（供单测核对「六项各有各的名字」）。 */
    static int labelResOf(SettingsDestination dest) {
        return dest == null ? 0 : dest.labelRes();
    }

    /** 「手动路径」文案资源（供单测核对「打不开时用户仍有路可走」）。 */
    static int manualResOf(SettingsDestination dest) {
        if (dest == null) {
            return 0;
        }
        for (int i = 0; i < DESTS.length; i++) {
            if (DESTS[i] == dest) {
                return MANUAL_RES[i];
            }
        }
        return 0;
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
