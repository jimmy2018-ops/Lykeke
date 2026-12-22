package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.StatusBarHideSettings;

/**
 *
 * <hr>
 * <p><b>为什么不新建页面</b>：与 {@link DockHideSectionBinder} 同一处、同一页、同一套控件规格——
 * 它写的是「哪些应用里藏 Dock」，本段写「藏不藏系统状态栏」，两件事在用户眼里是相邻的一对。
 * 分成两个类而不是塞进同一个，是因为两者的<b>状态语义不同</b>：
 * Dock 那半有三档结局（全局 / 降级到探测 / 不支持），本段只有两档（成 / 不成），
 * 而且本段<b>没有降级档</b>（状态栏是系统画的，我们没有第二种办法让它消失）。
 *
 * <hr>
 * <p><b>三态各说各话，一句都不能混</b>：
 * <ul>
 *   <li>还没试过（{@link StatusBarHideSettings#MODE_UNKNOWN}）→ 明写「还没试过：开一次才知道」。
 *       首次装机时任何断言都是猜的，<b>不许</b>出现「本机不支持」；</li>
 *   <li>开关关着 → 「现在关着，状态栏正常显示」；</li>
 *   <li>开关开着 → 「已开启：状态栏现在不显示，关掉开关就回来」。
 *       最后半句是给用户的退路：这个功能改了系统全局设置，必须让用户知道怎么退。</li>
 * </ul>
 *
 * <p><b>开关文字与状态行各管各的</b>：开关文字只在<b>入口开着</b>时才说 on/off——
 * 门关着（入口被能力门关掉）时按钮点不动，若还写「已开启」就是自相矛盾，这时统一落到
 * 「不可用」。状态行仍按上面三态各说各话。
 *
 * <p><b>不可用那一档要说清为什么</b>：{@link StatusBarHideSettings#MODE_UNAVAILABLE} 时
 * 状态行写成「本机不支持：<人话原因>」。原因取两处，<b>都来自既有通道</b>：
 * ①能力门 {@link StatusBarImmersiveWiring#entryReason()}（入口被哪一档卡住）；
 * ②写不进去的原因，三档分流（见 {@link #reason()}）：有能力门那条权限却写不进去 →
 * 系统不吃这个键；缺的是用户能自己放行的 appop → 给去系统设置放行的指引；
 * 缺的是平台签名级权限 → 才说「平台签名缺失」。
 * 本类不自己拼「不支持」的理由——那会与真正的判据（一次真实的写入尝试）各说各话。
 *
 * <hr>
 * <p><b>「拨开关」做三件事，顺序不能反</b>：
 * <ol>
 *   <li>先把用户的选择落盘（{@link StatusBarImmersiveWiring#setEnabled}）。
 *       车机熄火即断电，「用户关掉了」这件事不能丢；</li>
 *   <li>再同步系统设置（{@link StatusBarImmersiveWiring#sync}）——
 *       这一次会连带把上一次没还完的账平掉；</li>
 *   <li>最后刷新本段文案。</li>
 * </ol>
 * 写盘失败时<b>不动开关的显示</b>：界面上的状态必须是盘上真实的状态，不能给假绿灯。
 */
final class StatusBarHideSectionBinder {

    private final Context context;

    private Button switchButton;

    private TextView statusText;

    /**
     * @param context 宿主 Context（取字符串与落盘用）；null 时本段只读
     */
    StatusBarHideSectionBinder(Context context) {
        this.context = context;
    }

    /**
     * 接线并首次渲染。
     *
     * @param root 那一段的根布局（{@code page_status_hide_section}）；为 null 时静默跳过
     */
    void bind(View root) {
        if (root == null) {
            return;
        }
        switchButton = (Button) root.findViewById(R.id.btn_status_hide_switch);
        statusText = (TextView) root.findViewById(R.id.tv_status_hide_status);
        bindSwitch();
        render();
    }

    // ---------------- 接线 ----------------

    private void bindSwitch() {
        if (switchButton == null) {
            return;
        }
        switchButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (context == null) {
                    return;
                }
                // 入口被能力门关掉时点了也什么都不做（置灰不等于不可点，必须显式 return）
                if (!StatusBarImmersiveWiring.entryOpen()) {
                    return;
                }
                boolean next = !StatusBarImmersiveWiring.isEnabled(context);
                // 顺序不能反：先落盘用户的选择，再动系统设置，最后刷新文案
                if (!StatusBarImmersiveWiring.setEnabled(context, next)) {
                    return;         // 落盘失败：界面保持盘上的真实状态，不给假绿灯
                }
                StatusBarImmersiveWiring.sync(context);
                render();
            }
        });
    }

    // ---------------- 渲染 ----------------

    /** 按「入口开不开 + 开关 + 上次结局」刷一次这一段。 */
    void render() {
        if (context == null) {
            return;
        }
        boolean open = StatusBarImmersiveWiring.entryOpen();
        boolean enabled = StatusBarImmersiveWiring.isEnabled(context);
        renderSwitch(open, enabled);
        renderStatus(open, enabled);
    }

    /**
     * 开关文字的资源号（纯选择，不碰 Context，单测直接压四态）。
     *
     * <p><b>门关时不说状态词</b>：入口被能力门关掉时按钮点不动，盘上开关即使是开着，
     * 写「已开启」就是自相矛盾——一个永远点不动的按钮声称自己开着。所以门关一律落到
     * 「不可用」，{@code enabled} 只在门开时才决定 on/off。
     *
     * @param open     入口开不开（门关 = 点不动）
     * @param enabled  盘上开关状态（仅门开时决定文字）
     * @return 文案资源号
     */
    static int switchTextRes(boolean open, boolean enabled) {
        if (!open) {
            return R.string.status_hide_switch_unavailable;
        }
        return enabled ? R.string.status_hide_switch_on : R.string.status_hide_switch_off;
    }

    private void renderSwitch(boolean open, boolean enabled) {
        if (switchButton == null) {
            return;
        }
        switchButton.setText(switchTextRes(open, enabled));
        switchButton.setEnabled(open);
        switchButton.setAlpha(open ? 1f : 0.4f);
    }

    private void renderStatus(boolean open, boolean enabled) {
        if (statusText == null) {
            return;
        }
        if (!open) {
            statusText.setText(context.getString(R.string.status_hide_status_unavailable,
                    StatusBarImmersiveWiring.entryReason()));
            return;
        }
        if (!enabled) {
            statusText.setText(R.string.status_hide_status_off);
            return;
        }
        if (StatusBarImmersiveWiring.isUnavailable(context)) {
            // 开着但上次没写进去：如实说，并给出原因（没有写权限 / 系统不吃这个键）
            statusText.setText(context.getString(R.string.status_hide_status_unavailable,
                    reason()));
            return;
        }
        if (StatusBarImmersiveWiring.mode(context) == StatusBarHideSettings.MODE_UNKNOWN) {
            statusText.setText(R.string.status_hide_status_unknown);
            return;
        }
        statusText.setText(R.string.status_hide_status_on);
    }

    /**
     * 「本机不支持」后面那句人话的三种取值。
     *
     * <ul>
     *   <li>{@link #REJECTED}：有能力门那条权限（{@code WRITE_SECURE_SETTINGS}），
     *       是系统不吃这个键；</li>
     *   <li>{@link #WRITE_SETTINGS_APPOP}：缺的权限是用户能在系统设置里自己放行的 appop；</li>
     *   <li>{@link #SECURE_SETTINGS}：缺的是平台签名级权限，用户自己放行不了。</li>
     * </ul>
     */
    enum ReasonKind {
        REJECTED, WRITE_SETTINGS_APPOP, SECURE_SETTINGS
    }

    /**
     * 三种原因的<b>纯选择</b>（不碰 Context，单测直接压三种组合）。
     *
     * @param privileged true 表示有能力门那条权限（{@code WRITE_SECURE_SETTINGS}）
     * @param grantable  缺的权限是不是用户能自己放行的 appop
     * @return 该用哪一句人话
     */
    static ReasonKind reasonKind(boolean privileged, boolean grantable) {
        if (privileged) {
            return ReasonKind.REJECTED;
        }
        return grantable ? ReasonKind.WRITE_SETTINGS_APPOP : ReasonKind.SECURE_SETTINGS;
    }

    /**
     * 本地图文案的资源号；{@link ReasonKind#SECURE_SETTINGS} 走能力门，不在这里取。
     *
     * @param kind 原因档位
     * @return 文案资源号；非本地图档位返回 0
     */
    static int reasonRes(ReasonKind kind) {
        switch (kind) {
            case REJECTED:
                return R.string.status_hide_reason_rejected;
            case WRITE_SETTINGS_APPOP:
                return R.string.status_hide_reason_write_settings;
            default:
                return 0;
        }
    }

    /**
     * 「本机不支持」后面那句人话。
     *
     * <p>三档分流，一句都不能混：
     * <ul>
     *   <li>有能力门那条权限却写不进去 → 系统不吃这个键（既有文案）；</li>
     *   <li>缺的权限是用户能自己放行的 appop → 给可执行的指引（去系统设置放行），
     *       <b>不说「点开」</b>——本段没有跳转入口，说了做不到；</li>
     *   <li>缺的是平台签名级权限 → 才用「平台签名缺失」那句（公共文案，不在这里改）。</li>
     * </ul>
     */
    private String reason() {
        ReasonKind kind = reasonKind(hasSecureSettingsPrivilege(),
                StatusBarImmersiveWiring.writeSettingsGrantable(context));
        if (kind == ReasonKind.SECURE_SETTINGS) {
            return StatusBarImmersiveWiring.privilegeReason();
        }
        return context.getString(reasonRes(kind));
    }

    /** 能力门那条权限（{@code WRITE_SECURE_SETTINGS}）在不在；在则原因不是权限问题。 */
    private static boolean hasSecureSettingsPrivilege() {
        String privilege = StatusBarImmersiveWiring.privilegeReason();
        return privilege == null || privilege.isEmpty();
    }
}
