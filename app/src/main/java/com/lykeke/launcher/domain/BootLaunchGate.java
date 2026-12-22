package com.lykeke.launcher.domain;

/**
 * 开机拉起的唯一判定处（业务领域层，<b>零 android import</b>）。
 *
 * <hr>
 * <p><b>它解决什么问题</b>：本工程<b>已经有</b>一条完整的开机路径——三个接收器
 * （{@code keepalive/KeepAliveReceiver} / {@code task/ScheduledTaskReceiver} /
 * {@code daynight/DayNightReceiver}）都挂在 {@code BOOT_COMPLETED} 上，
 * 各自按自己的开关决定干不干。若在这条路径之外再造一条「延时拉起」，
 * 两条通路会抢 {@code BOOT_COMPLETED} 那十秒窗口（见 {@code TaskScheduler} 类头对窗口的说明）。
 *
 * <p>所以本轮<b>不加接收器、不加第四条开机通路</b>，只把「这一次开机要不要拉起」
 * 抽成一处可判定的函数，让既有接收器问它一句。这样：
 * <ol>
 *   <li>「关了开关就不拉起」这条能在一台没有设备的 JVM 上把每条分支跑一遍；</li>
 *   <li>将来若真要加第二条通路，它必须也走这里，不会各写一套 if。</li>
 * </ol>
 *
 * <p><b>为什么是纯函数</b>：{@code BroadcastReceiver} 由系统实例化，无法单测。
 * 判据全在这里，接收器里只剩一行转发。
 */
public final class BootLaunchGate {

    /** 结果：已按既有路径拉起。 */
    public static final int LAUNCHED = 0;

    /** 结果：开关关着，什么都不做。 */
    public static final int SKIPPED_OFF = 1;

    /** 结果：这条广播不是开机广播，与自启无关。 */
    public static final int SKIPPED_NOT_BOOT = 2;

    /** 结果：本机收不到开机广播（权限被裁），什么都不做。 */
    public static final int SKIPPED_NO_PERMISSION = 3;

    /**
     * {@code BOOT_COMPLETED} 的 action 字符串（与 {@code Intent.ACTION_BOOT_COMPLETED} 同值）。
     *
     * <p>本类不 import {@code android.content.Intent}（domain 层零 Android 依赖），
     * 但同值必须成立——由 {@code BootLaunchGateTest} 拿真实常量比对钉死。
     */
    public static final String ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED";

    /** 开机拉起动作的出口；生产实现就一句 {@code KeepAliveController.onBootCompleted()}。 */
    public interface Launcher {

        /** 按既有路径拉起。实现方自己处理重复调用（既有实现已幂等）。 */
        void launch();
    }

    private BootLaunchGate() {
    }

    /**
     * 判定并执行。
     *
     * <p><b>判定顺序不可调换</b>：先看是不是开机广播（不是就直接走，连开关都不读，
     * 省一次闪存访问）；再看开关（关着就绝不拉起）；最后看权限（没有权限时拉起
     * 是不存在的动作，如实报出来而不是假装拉起了）。
     *
     * @param autostart 开机自启开关；null 时按「关」处理（拿不到开关不得拉起）
     * @param action    收到的广播 action；null 视为不是开机
     * @param source    平台事实来源；null 时视为「收不到开机广播」
     * @param launcher  拉起出口；null 时只判定不执行（结果仍如实返回 LAUNCHED 以外的判定结论）
     * @return 取值见本类 {@code LAUNCHED} / {@code SKIPPED_*} 常量
     */
    public static int handle(StartupAutostartSwitch autostart, String action,
                             StartupAutostartSwitch.Source source, Launcher launcher) {
        if (!isBootAction(action)) {
            return SKIPPED_NOT_BOOT;
        }
        if (autostart == null || !autostart.isEnabled()) {
            return SKIPPED_OFF;
        }
        if (source == null || !source.canReceiveBoot()) {
            return SKIPPED_NO_PERMISSION;
        }
        if (launcher == null) {
            return SKIPPED_OFF;            // 没有出口＝不会被拉起，如实说，不假报 LAUNCHED
        }
        launcher.launch();
        return LAUNCHED;
    }

    /**
     * 这条 action 是不是开机完成。
     *
     * @param action 广播 action；大小写不敏感（部分固件发的是大写）
     * @return true 表示是
     */
    public static boolean isBootAction(String action) {
        return action != null && ACTION_BOOT_COMPLETED.equalsIgnoreCase(action.trim());
    }

    /**
     * 结果码 → 一句人话（诊断页 / 日志用，不带车辆信息）。
     *
     * @param result 取值见本类 {@code LAUNCHED} / {@code SKIPPED_*} 常量
     * @return 永不为 null
     */
    public static String describe(int result) {
        switch (result) {
            case LAUNCHED:
                return "已按开机自启拉起";
            case SKIPPED_OFF:
                return "开机自启关着，本次不拉起";
            case SKIPPED_NO_PERMISSION:
                return "本机收不到开机广播，本次不拉起";
            default:
                return "不是开机广播，与自启无关";
        }
    }
}
