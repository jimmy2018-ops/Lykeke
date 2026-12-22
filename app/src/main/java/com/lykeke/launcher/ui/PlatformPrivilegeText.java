package com.lykeke.launcher.ui;

/**
 * 探测页那三行「平台签名」状态行的拼装（UI 表现层，纯 Java，零 android import，可 JVM 单测）。
 *
 * <p><b>为什么单独一格</b>：本工程没有 Robolectric，{@code TextView#setText} 在开发机上跑不动。
 * 而这三行最容易出的错恰好是<b>拼装</b>上的：把「可用」贴到不可用的那一档、
 * 原因漏拼、或者两档标签贴反。把拼装抽成纯函数，这些都能直接断言，
 * {@code MainActivity} 只剩「取三条结论 → 调这里 → setText」三步。
 *
 * {@code 功能名：✓ 可用} 或 {@code 功能名：✗ 没有平台签名授权 —— 人话原因}。
 * 原因那句<b>只在不可用时出现</b>：可用时说「为什么不能」是自相矛盾。
 *
 * <p><b>原因从哪来</b>：一律由调用方从能力门的 {@code reasonOf(feature)} 取，
 * 本类不写任何一句原因文案——两处各写一份必然漂移。
 */
public final class PlatformPrivilegeText {

    /** 功能名与档位标签之间的分隔（与「主机内嵌」那行的冒号一致，全角）。 */
    private static final String NAME_SUFFIX = "：";

    /** 原因前面那个破折号；与 {@code MainActivity#bindHostEmbedState} 用的是同一对。 */
    private static final String REASON_LEAD = " —— ";

    private PlatformPrivilegeText() {
    }

    /**
     * 拼一行状态。
     *
     * @param name      功能名（「静默安装」/「媒体直读」/「默认桌面」）
     * @param okLabel   「✓ 可用」那一档的文案
     * @param noLabel   「✗ 没有平台签名授权」那一档的文案
     * @param available 能力门 {@code can(feature)} 的结论
     * @param reason    能力门 {@code reasonOf(feature)}；可用时会被忽略
     * @return 一行可直接 {@code setText} 的字符串，<b>永不为 null</b>
     */
    public static String of(String name, String okLabel, String noLabel,
                            boolean available, String reason) {
        StringBuilder line = new StringBuilder(safe(name)).append(NAME_SUFFIX);
        if (available) {
            // 可用时不拼原因：那句本来就只在不可用时才有内容
            return line.append(safe(okLabel)).toString();
        }
        line.append(safe(noLabel));
        String why = reason == null ? "" : reason.trim();
        if (!why.isEmpty()) {
            line.append(REASON_LEAD).append(why);
        }
        return line.toString();
    }

    /**
     * 三行里「有没有至少一行是真可用」——给页面决定要不要在顶部写一句汇总。
     *
     * <p>写成一个可测的函数而不是在 {@code MainActivity} 里 {@code ||} 三次：
     * 将来若真要那一句汇总，判定只有一处。
     *
     * @param silentInstall 静默安装
     * @param mediaControl  媒体直读
     * @param defaultHome   默认桌面
     * @return true 表示至少一条具备
     */
    public static boolean anyAvailable(boolean silentInstall, boolean mediaControl,
                                       boolean defaultHome) {
        return silentInstall || mediaControl || defaultHome;
    }

    /** null 当空串：调用方拿到的是资源，理论上不会是 null，但拼字符串不该因此 NPE。 */
    private static String safe(String text) {
        return text == null ? "" : text;
    }
}
