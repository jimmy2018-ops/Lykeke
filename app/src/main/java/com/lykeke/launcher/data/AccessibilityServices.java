package com.lykeke.launcher.data;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;

import java.util.List;

/**
 * 「某个无障碍服务在系统设置里被用户打开了吗」的唯一实现（数据与平台层）。
 *
 * <p><b>为什么要收成一处</b>：本工程有两个无障碍服务——
 * {@code ui/KeyCaptureService}（抓方控码值）与 {@code floatball/GlobalActionService}
 * （悬浮球调返回 / 回桌面 / 最近任务）。授权检测是同一套三判据，抄第二份必然会有一份先腐烂。
 *
 * <p><b>三判据</b>（{@code docs/无障碍后台抓取与820A厂商方控架构.md} §6.3 的双判据 +
 * 调用方传入的「服务是否真连上」）：
 * <ol>
 *   <li>调用方自己的 {@code connected} 标志——服务真绑上了就是最硬的证据；</li>
 *   <li>{@code Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES} 里出现本服务；</li>
 *   <li>{@link AccessibilityManager} 的已启用服务列表里有本服务——规避个别 ROM
 *       往 Settings 里写短类名 / 特殊分隔符导致的假阴性。</li>
 * </ol>
 * 任一为真即认为已授权；全部读不到时返回 false（当未授权，不崩、不猜）。
 *
 * <p><b>按服务类名精确匹配，不按包名兜底</b>：按包名匹配会把「用户只开了抓码服务」
 * 误判成「导航服务也开了」，于是悬浮球上的返回项不置灰、点下去却什么也不发生——
 * 正是派单禁止的「点了没反应」。
 *
 * <p><b>两种类名写法都要认</b>：系统往 {@code ENABLED_ACCESSIBILITY_SERVICES} 里写的短形式是
 * {@code 包名/.类名}（类名省略包名前缀），长形式是 {@code 包名/全限定类名}；
 * 两者都代表同一个服务。见 {@link #matches(String, String, String)}。
 *
 * <p><b>纯静态、无状态、不落盘</b>：只读系统当下的授权表，进程重启后自然重算。
 */
public final class AccessibilityServices {

    /** Settings 里多条服务记录的分隔符。 */
    private static final char ENTRY_SEPARATOR = ':';

    /** 工具类不实例化。 */
    private AccessibilityServices() {
    }

    /**
     * 服务是否已在系统设置里被用户打开。
     *
     * @param context      任意 Context；为 null 时返回 false（未授权），不抛异常
     * @param serviceClass 无障碍服务的全限定类名，必须与 manifest 里 {@code android:name} 一致
     * @param connected    调用方自己的「服务已绑定」标志——无障碍服务由系统实例化，
     *                     连上与否只有它自己知道，故由调用方传进来
     * @return true 表示用户已授权；不表示服务此刻一定已绑定
     */
    public static boolean isEnabled(Context context, String serviceClass, boolean connected) {
        if (connected) {
            return true;
        }
        if (context == null || serviceClass == null || serviceClass.isEmpty()) {
            return false;
        }
        return enabledInSettings(context, serviceClass) || enabledInManager(context, serviceClass);
    }

    /**
     * 纯函数：{@code ENABLED_ACCESSIBILITY_SERVICES} 的原始串里有没有指定的服务。
     *
     * <p>串的格式是 {@code 包名/类名} 冒号分隔，类名可能是 {@code .ui.Foo}（省略包名前缀）
     * 或 {@code com.x.ui.Foo}（完整）。这里把短形式补全后逐个精确比对，<b>不做子串匹配</b>
     * ——子串匹配会让 {@code .ui.KeyCaptureService} 命中 {@code .ui.KeyCaptureService2}
     * 这类名字相近的服务。
     *
     * @param flat         系统里记的原始串，可为 null
     * @param packageName  本应用包名
     * @param serviceClass 目标服务全限定类名
     * @return 精确命中返回 true
     */
    public static boolean matches(String flat, String packageName, String serviceClass) {
        if (flat == null || flat.isEmpty() || packageName == null || serviceClass == null) {
            return false;
        }
        int start = 0;
        while (start <= flat.length()) {
            int end = flat.indexOf(ENTRY_SEPARATOR, start);
            String entry = end < 0 ? flat.substring(start) : flat.substring(start, end);
            if (isSameService(entry, packageName, serviceClass)) {
                return true;
            }
            if (end < 0) {
                return false;
            }
            start = end + 1;
        }
        return false;
    }

    /** 单条 {@code 包名/类名} 记录是否就是目标服务；类名短形式按包名前缀补全。 */
    private static boolean isSameService(String entry, String packageName, String serviceClass) {
        String trimmed = entry.trim();
        int slash = trimmed.indexOf('/');
        if (slash <= 0) {
            return false;
        }
        if (!packageName.equals(trimmed.substring(0, slash))) {
            return false;
        }
        String className = trimmed.substring(slash + 1);
        if (className.startsWith(".")) {
            className = packageName + className;
        }
        return serviceClass.equals(className);
    }

    /** 判据一：{@code Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES} 里有本服务。 */
    private static boolean enabledInSettings(Context context, String serviceClass) {
        try {
            String flat = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return matches(flat, context.getPackageName(), serviceClass);
        } catch (Throwable t) {
            return false;                       // 部分固件限制读 Settings：当未授权，不崩
        }
    }

    /** 判据二：{@link AccessibilityManager} 的已启用服务列表里有本服务（规避字符串格式差异）。 */
    private static boolean enabledInManager(Context context, String serviceClass) {
        try {
            AccessibilityManager manager = (AccessibilityManager)
                    context.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (manager == null) {
                return false;
            }
            List<AccessibilityServiceInfo> enabled =
                    manager.getEnabledAccessibilityServiceList(
                            AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            if (enabled == null) {
                return false;
            }
            String packageName = context.getPackageName();
            for (AccessibilityServiceInfo info : enabled) {
                if (info != null && matches(info.getId(), packageName, serviceClass)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }
}
