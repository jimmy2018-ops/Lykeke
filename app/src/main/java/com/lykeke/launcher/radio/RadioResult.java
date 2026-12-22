package com.lykeke.launcher.radio;

/**
 * 一次收音机操作的结果（业务领域层纯数据，零 {@code android.*}）。
 *
 * <p><b>三档而不是布尔</b>：用户需要知道的是「成了 / 车机拒绝了 / 根本没连上」，
 * 这三件事的处置完全不同——成了就刷新界面，被拒是车机当前状态不允许（比如正打电话），
 * 没连上要重新绑定。压成一个 false 就只能显示「操作失败」，用户无从下手。
 *
 * <p><b>不可变</b>：每次调用新建一份，界面拿到旧引用时它仍然自洽。
 */
public final class RadioResult {

    /** 成功。 */
    public static final RadioResult OK = new RadioResult(true, "");

    /** 是否成功。 */
    public final boolean ok;

    /** 失败原因（人话）；成功为空串。 */
    public final String reason;

    private RadioResult(boolean ok, String reason) {
        this.ok = ok;
        this.reason = reason == null ? "" : reason;
    }

    /** 成功。 */
    public static RadioResult ok() {
        return OK;
    }

    /**
     * 车机那边回了非 1（拒绝 / 当前不允许）。
     *
     * @param reason 人话原因，null 按空串
     */
    public static RadioResult rejected(String reason) {
        return new RadioResult(false, reason);
    }

    /**
     * 没连上 / 没有响应 / 读不到前提值。
     *
     * @param reason 人话原因，null 按空串
     */
    public static RadioResult failed(String reason) {
        return new RadioResult(false, reason);
    }

    @Override
    public String toString() {
        return ok ? "RadioResult{ok}" : "RadioResult{fail: " + reason + "}";
    }
}
