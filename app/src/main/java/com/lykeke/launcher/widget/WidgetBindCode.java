package com.lykeke.launcher.widget;

/**
 * 绑定桌面小部件的四种结果码（业务层常量，零 android import）。
 *
 * <p>把「绑定成功 / 需要用户放行 / 系统不许绑 / 入参非法」摊成四个明确的返回码，
 * 而不是一个 boolean：车机上最常见的两种失败（没有可挂的小部件、系统没给桌面
 * 绑定权限）必须给出不同的人话提示，界面上也要落到不同的空状态。
 */
public final class WidgetBindCode {

    /** 绑定成功，实例可以落盘并显示。 */
    public static final int OK = 0;

    /**
     * 系统要求用户先在授权页放行。
     *
     * <p>API 21+ 是常态（白名单机制）；API 19 上只有「系统没给桌面绑定特权、
     * 但仍带授权页」的特殊固件才会走到这里。
     */
    public static final int NEEDS_APPROVAL = 1;

    /** 系统直接拒绝绑定（提供方失效 / 本机没有该能力 / 没有授权页可走）。 */
    public static final int CANNOT_BIND = 2;

    /** 入参非法（提供方身份不完整、绑定号无效），什么都没做。 */
    public static final int INVALID = 3;

    private WidgetBindCode() {
    }

    /**
     * 返回码是否表示「已经绑上了」。
     *
     * @param code {@link #OK} 等
     * @return 仅 {@link #OK} 返回 true
     */
    public static boolean isBound(int code) {
        return code == OK;
    }
}
