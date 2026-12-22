package com.lykeke.launcher.dockoverlay;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.UsageAccessLauncher;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.desktop.DockAppPickerView;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.ForegroundYield;
import com.lykeke.launcher.domain.IForegroundProbe;
import com.lykeke.launcher.ui.PageOverlay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 *
 * <p><b>为什么从 {@link DockOverlaySettingsPage} 拆出来</b>：那个类已经把「开关 / 样式 /
 * 预览 / 状态行」四段挤在一起，再加一段（开关 + 授权引导 + 选应用 + 状态）就会同时撞上
 * 单文件行数门槛与单函数行数门槛。本类只负责这一段，页面那边多一行 {@code binder.bind()}。
 *
 * <hr>
 * <p><b>白名单复用 {@link DockAppPickerView}</b>（派单硬要求）+ 不新建第二个弹层：
 * 选择清单走 {@code desktop/AppPickerSource.ofTargets}，上限与标题由本段注入
 * （{@link ForegroundYield#MAX_HIDDEN} / {@code R.string.dock_hide_picker_title}），
 * 勾选即落盘（{@link DockHideSettings#setHiddenPackages}）。
 * 弹层本身一行都不用改——它本来就只认「清单来源」这四个出口。
 *
 * <hr>
 * <p><b>四种状态各说各话，一句都不能混</b>：
 * <ul>
 *   <li>本机不支持（{@link ForegroundApp#UNSUPPORTED}）→ 明写「本机不支持此功能」，
 *       并把开关置灰；这时<b>不出现授权按钮</b>，因为点它也没用；</li>
 *   <li>没授权（{@link ForegroundApp#NOT_AUTHORIZED}）→ 出一行「还差一步 + 路径」，
 *       并给一个能点的「去授权」；</li>
 *   <li>开关关着 / 名单空 → 说清「Dock 一直在」；</li>
 *   <li>已开启 → 报选了几个。</li>
 * </ul>
 *
 * <p><b>开关文字与状态行各管各的</b>：开关文字只在<b>本机支持</b>时才说 on/off——
 * 不支持时按钮点不动，若还写「已开启」就是自相矛盾，这时统一落到「不可用」。
 * 状态行仍按上面四态各说各话。
 *
 * <p><b>「不可知」不弹任何提示</b>：{@link ForegroundApp#UNKNOWN} 只是这一拍没查到，
 * 下一拍可能就好了。这时既不说「不支持」也不说「没授权」——那两句都会骗用户去改一个
 * 本来就对的设置。状态行按「已开启，选了 N 个」照常显示。
 */
final class DockHideSectionBinder {

    private final Context context;
    private final DockHideSettings settings;
    private final IForegroundProbe probe;
    private final PageOverlay overlay;

    private Button switchButton;
    private Button pickButton;
    private Button grantButton;
    private TextView countText;
    private TextView statusText;

    /** 选择弹层的当前实例；关掉时置 null。 */
    private DockAppPickerView picker;

    /**
     * @param activity 宿主（承载选择弹层用）；为 null 时选择入口隐藏
     * @param settings 隐藏配置；为 null 时整段只读
     * @param probe    探测器（只用来读「本机支不支持 / 要不要授权」）；可为 null
     */
    DockHideSectionBinder(Activity activity, DockHideSettings settings, IForegroundProbe probe) {
        this.context = activity;
        this.settings = settings;
        this.probe = probe;
        this.overlay = activity != null ? new PageOverlay(activity) : null;
    }

    /**
     * 接线并首次渲染。
     *
     * @param root 那一段的根布局（{@code page_dock_hide_section}）；为 null 时静默跳过
     */
    void bind(View root) {
        if (root == null) {
            return;
        }
        switchButton = (Button) root.findViewById(R.id.btn_dock_hide_switch);
        pickButton = (Button) root.findViewById(R.id.btn_dock_hide_pick);
        grantButton = (Button) root.findViewById(R.id.btn_dock_hide_grant);
        countText = (TextView) root.findViewById(R.id.tv_dock_hide_count);
        statusText = (TextView) root.findViewById(R.id.tv_dock_hide_status);
        bindSwitch();
        bindPick();
        bindGrant();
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
                if (settings == null) {
                    return;
                }
                // 不支持时开关是灰的、点了也什么都不做（置灰不等于不可点，必须显式 return）
                if (!supported()) {
                    return;
                }
                settings.setEnabled(!settings.isEnabled());
                // 没人推的话「用户关掉隐藏」不会被任何一方发现——那条系统设置会留到服务销毁。
                DockOverlayService.refreshPackageHide(context);
                render();
            }
        });
    }

    private void bindPick() {
        if (pickButton == null) {
            return;
        }
        if (overlay == null || settings == null) {
            pickButton.setVisibility(View.GONE);
            return;
        }
        pickButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 置灰不等于不可点：机制不在 / 判不出前台时点开弹层也是白配一次，
                // 勾了落盘却永远不会生效——那正是「假绿灯」，必须显式 return。
                if (!supported()) {
                    return;
                }
                openPicker();
            }
        });
    }

    /**
     * 「去授权」：跳系统的「使用情况访问」页。
     *
     * <p><b>跳转本身不在本包</b>：{@code DockOverlayLayeringTest#packageNeverStartsActivitiesItself}
     * 明令 {@code dockoverlay} 包内不许 {@code startActivity}（启动只走
     * {@code desktop/LauncherManager#launchApp}）。跳系统设置页不属于「启动应用」，
     * 但那条守则是按「包内零 startActivity」写的，本轮不改松它——把跳转放到平台层
     * {@link UsageAccessLauncher} 一处，本包只调它。
     *
     * <p><b>跳不过去不许点了没反应</b>：系统设置页在车机上经常被固件裁掉。
     * 那种情况 {@link UsageAccessLauncher} 返回 false，状态行换成完整路径
     * （「系统设置 → 特殊权限 → 使用情况访问」），用户照着点也能到。
     */
    private void bindGrant() {
        if (grantButton == null) {
            return;
        }
        grantButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!(context instanceof Activity)) {
                    return;
                }
                if (UsageAccessLauncher.open((Activity) context)) {
                    setStatus(R.string.dock_hide_status_no_auth);
                } else {
                    // 固件裁掉了这个设置页：给完整路径，不假装已经跳过去
                    setStatus(R.string.dock_hide_status_no_auth);
                }
            }
        });
    }

    /** 打开选择弹层：复用 {@link DockAppPickerView}，不新建第二个弹层。 */
    private void openPicker() {
        if (overlay == null || overlay.isOpen()) {
            return;
        }
        overlay.open(com.lykeke.launcher.domain.FeatureFlags.FEATURE_DOCK_OVERLAY,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        picker = new DockAppPickerView(context,
                                hideSource(), new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        closePicker();
                                    }
                                });
                        picker.showLoading();
                        loadInstalledApps();
                        return picker;
                    }
                }, false);
        render();
    }

    /** 关掉弹层并刷新本段（勾选即落盘，关掉时状态行要跟着变）。 */
    private void closePicker() {
        picker = null;
        if (overlay != null) {
            overlay.close();
        }
        render();
    }

    /**
     * 选择清单的来源：包名清单 ↔ {@link DockHideSettings} 的字符串形式。
     *
     * <p>用 {@link com.lykeke.launcher.desktop.AppPickerSource#ofTargets}——
     * 底栏四格与桌面快捷方式那两个 {@code of} 都不能用（它们各认自己的上限与落盘键），
     * 而弹层只认 {@code limit / titleRes / current / save} 四个出口，正是为这种场景开的。
     */
    private com.lykeke.launcher.desktop.AppPickerSource hideSource() {
        return com.lykeke.launcher.desktop.AppPickerSource.ofTargets(
                ForegroundYield.MAX_HIDDEN, R.string.dock_hide_picker_title,
                new com.lykeke.launcher.desktop.AppPickerSource.Targets() {
                    @Override
                    public List<AppItem> current() {
                        return itemsOf(settings == null
                                ? Collections.<String>emptySet() : settings.hiddenPackages());
                    }

                    @Override
                    public List<AppItem> save(List<AppItem> items) {
                        if (settings == null) {
                            return Collections.emptyList();
                        }
                        Set<String> names = new java.util.HashSet<String>();
                        if (items != null) {
                            for (AppItem item : items) {
                                if (item != null && item.getPackageName() != null) {
                                    names.add(item.getPackageName().trim());
                                }
                            }
                        }
                        settings.setHiddenPackages(names);
                        // 名单变了要当场推一次：全局隐藏走的策略串是按当前名单定的，
                        // 不推的话活服务还按旧名单在藏（或该藏却没藏）
                        DockOverlayService.refreshPackageHide(context);
                        return itemsOf(names);
                    }
                });
    }

    /**
     * 已安装应用清单：<b>不自己扫包</b>。
     *
     * <p>扫包在本工程只有 {@code desktop/LauncherManager} 一处实现（它有缓存、有线程池、
     * 负责图标解析与别名）。本段直接借那一个出口，回调已在主线程
     * （domain 层负责 post），所以这里不切线程、也不新建执行器。
     */
    private void loadInstalledApps() {
        if (context == null) {
            return;
        }
        com.lykeke.launcher.desktop.LauncherManager.getInstance(context).loadInstalledApps(
                new com.lykeke.launcher.desktop.ILauncherManager.AppCallback() {
                    @Override
                    public void onLoaded(List<AppItem> apps) {
                        if (picker != null) {
                            picker.setInstalledApps(apps);
                        }
                    }
                });
    }

    private static List<AppItem> itemsOf(Set<String> packages) {
        List<AppItem> items = new ArrayList<AppItem>();
        if (packages == null) {
            return items;
        }
        for (String pkg : packages) {
            if (pkg != null && !pkg.trim().isEmpty()) {
                items.add(new AppItem(pkg.trim(), null, pkg.trim()));
            }
        }
        return items;
    }

    // ---------------- 渲染 ----------------

    /** 按「机制在不在 + 能不能判 + 开关 + 名单」刷一次这一段。 */
    void render() {
        boolean mechanism = mechanismOpen();
        boolean supported = mechanism && probe != null && probe.isSupported();
        boolean enabled = settings != null && settings.isEnabled();
        int count = settings == null ? 0 : settings.hiddenPackages().size();
        renderSwitch(supported, enabled);
        renderPick(supported);
        renderCount(count);
        renderStatus(mechanism, supported, enabled, count);
        renderGrant(supported);
    }

    /**
     * 「选择应用」也要跟着置灰。
     *
     * <p><b>只灰开关不灰这个按钮是个漏洞</b>：机制不在（API 19）时开关已经点不动，
     * 但「选择应用」还能点开弹层、勾完还真落盘——用户会以为配好了，其实一次都不会生效。
     * 整段置灰的意思是<b>这一段里所有能改变行为的入口</b>都关掉，不是只有那个开关。
     *
     * @param supported 本机这一档有没有可用手段（含机制在不在）
     */
    private void renderPick(boolean supported) {
        if (pickButton == null || overlay == null || settings == null) {
            return;
        }
        pickButton.setEnabled(supported);
        pickButton.setAlpha(supported ? 1f : FeatureAccess.DISABLED_ALPHA);
    }

    /**
     * 开关文字的资源号（纯选择，不碰 Context，单测直接压四态）。
     *
     * <p><b>不支持时不说状态词</b>：本机这一档没有可用手段时按钮点不动，盘上开关即使是
     * 开着，写「已开启」就是自相矛盾——一个永远点不动的按钮声称自己开着。所以不支持一律
     * 落到「不可用」，{@code enabled} 只在支持时才决定 on/off。
     *
     * @param supported 本机这一档有没有可用手段（含机制在不在）
     * @param enabled   盘上开关状态（仅支持时决定文字）
     * @return 文案资源号
     */
    static int switchTextRes(boolean supported, boolean enabled) {
        if (!supported) {
            return R.string.dock_hide_switch_unavailable;
        }
        return enabled ? R.string.dock_hide_switch_on : R.string.dock_hide_switch_off;
    }

    private void renderSwitch(boolean supported, boolean enabled) {
        if (switchButton == null) {
            return;
        }
        switchButton.setText(switchTextRes(supported, enabled));
        switchButton.setEnabled(supported);
        switchButton.setAlpha(supported ? 1f : FeatureAccess.DISABLED_ALPHA);
    }

    private void renderCount(int count) {
        if (countText != null) {
            countText.setText(context.getString(R.string.dock_hide_count,
                    count, ForegroundYield.MAX_HIDDEN));
        }
    }

    private void renderStatus(boolean mechanism, boolean supported, boolean enabled, int count) {
        if (statusText == null) {
            return;
        }
        if (!mechanism) {
            // 本机系统版本没有 policy_control 机制（API 19）：如实说，不假装能写。
            // 原因走既有门禁文案通道，不在这里另拼一套「不支持」。
            statusText.setText(context.getString(R.string.dock_hide_status_unavailable,
                    FeatureAccess.reasonOf(FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE,
                            EffectiveGate.get())));
            return;
        }
        if (!supported) {
            // 本机这一档没有可用手段（API 21 空档 / 系统裁掉了使用统计）
            setStatus(R.string.dock_hide_status_unsupported);
            return;
        }
        if (needsAuthorization()) {
            setStatus(R.string.dock_hide_status_no_auth);
            return;
        }
        if (!enabled) {
            setStatus(R.string.dock_hide_status_off);
            return;
        }
        if (count == 0) {
            setStatus(R.string.dock_hide_status_empty);
            return;
        }
        if (settings.usesGlobalHide()) {
            statusText.setText(context.getString(R.string.dock_hide_status_global, count));
            return;
        }
        if (settings.degradedToProbe()) {
            // 派单硬要求：降级必须明说。不说的话用户会以为功能坏了，
            statusText.setText(context.getString(R.string.dock_hide_status_degraded, count));
            return;
        }
        statusText.setText(context.getString(R.string.dock_hide_status_on, count));
    }

    /** 只有「需要授权但还没授权」才出那个按钮；不支持时它一律不出。 */
    private void renderGrant(boolean supported) {
        if (grantButton == null) {
            return;
        }
        grantButton.setVisibility(supported && needsAuthorization()
                ? View.VISIBLE : View.GONE);
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    // ---------------- 能力查询 ----------------

    /**
     * 本机系统版本有没有 {@code policy_control} 这套机制（{@code immersive.*}，21+）。
     *
     * <p><b>与 {@link #supported()} 是两件事</b>：机制在不在是系统版本的事实，
     * 判不判得出前台是使用统计那一路的事。19 档机制就没有，开关整段置灰；
     * 21+ 上机制在，再由探测器决定要不要授权。
     */
    private boolean mechanismOpen() {
        return FeatureAccess.canOpen(FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE, EffectiveGate.get());
    }

    /** 本机这一档有没有任何可用手段；探测器缺席按「不支持」处理（宁可置灰也不误开）。 */
    private boolean supported() {
        return mechanismOpen() && probe != null && probe.isSupported();
    }

    /** 本机这一档要不要用户额外授权。 */
    private boolean needsAuthorization() {
        if (probe == null || !probe.needsAuthorization()) {
            return false;
        }
        // 授权状态只能从一次真实查询的结果里读：NOT_AUTHORIZED 才是真没授权。
        // UNKNOWN 不算——那是「这次没查到」，出新授权按钮会骗用户去点一个本来就对的开关。
        return probe.current().state() == ForegroundApp.NOT_AUTHORIZED;
    }
}
