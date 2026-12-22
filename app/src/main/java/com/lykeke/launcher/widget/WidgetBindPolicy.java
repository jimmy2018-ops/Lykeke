package com.lykeke.launcher.widget;

/**
 * 绑定结果判定（业务层纯函数，零 android import）。
 *
 * <p><b>为什么单独抽出来</b>：API 19 与 API 21+ 的授权模型不一样，这条分支必须
 * 能被单测逐条钉死，而不是靠读一眼 {@code if (Build.VERSION.SDK_INT >= 21)} 猜。
 * 判定逻辑与版本判断都在这里，平台适配层只负责把「系统怎么说」告诉本类。
 *
 * <p><b>两档语义</b>：
 * <ul>
 *   <li><b>API 21+</b>：白名单机制。{@code bindAppWidgetIdIfAllowed} 返回 false 的
 *       正常含义就是「还没在系统设置里给这个桌面放行」，因此一律走授权页；</li>
 *   <li><b>API 19</b>：没有白名单机制，以桌面身份运行的 App 可以直接绑。此时返回 false
 *       说明这条固件没给桌面绑定特权（或者提供方已经失效）。若系统里还带着授权页
 *       就交给用户确认一次，否则如实判 {@link WidgetBindCode#CANNOT_BIND}——
 *       <b>绝不假装成功，也绝不把「没有授权页」的情况反复弹授权页</b>。</li>
 * </ul>
 */
public final class WidgetBindPolicy {

    /** 白名单机制成为常态的最低系统版本（Android 5.0）。 */
    public static final int MIN_SDK_APPROVAL_ALWAYS = 21;

    private WidgetBindPolicy() {
    }

    /**
     * 该版本上「绑定失败」是否必然意味着要走授权页。
     *
     * @param sdkInt 系统版本号
     * @return API 21 及以上返回 true
     */
    public static boolean approvalIsTheNorm(int sdkInt) {
        return sdkInt >= MIN_SDK_APPROVAL_ALWAYS;
    }

    /**
     * 由系统的绑定结果推出最终返回码。
     *
     * @param bound              {@code bindAppWidgetIdIfAllowed} 的返回值
     * @param sdkInt             系统版本号
     * @param approvalAvailable  本机是否真有一个可用的授权页（平台适配层查得）
     * @return {@link WidgetBindCode#OK} / {@link WidgetBindCode#NEEDS_APPROVAL} /
     *         {@link WidgetBindCode#CANNOT_BIND}
     */
    public static int outcomeOf(boolean bound, int sdkInt, boolean approvalAvailable) {
        if (bound) {
            return WidgetBindCode.OK;
        }
        if (approvalIsTheNorm(sdkInt)) {
            // 21+ 白名单机制：没放行就是需要授权，授权页由系统设置提供
            return WidgetBindCode.NEEDS_APPROVAL;
        }
        // 低版本本应直接绑成功：失败只剩「固件没给桌面绑定特权」一种解释
        return approvalAvailable ? WidgetBindCode.NEEDS_APPROVAL : WidgetBindCode.CANNOT_BIND;
    }
}
