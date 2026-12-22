package com.lykeke.launcher.camera360;

import android.content.Intent;

/**
 *
 * <p><b>为什么要有这个类型</b>：改之前探测和执行各写一遍「先找包、找不到就发广播」，
 * 于是执行侧 {@code catch} 之后无条件 {@code return true}——广播发出去没人接也报成功，
 * 页面说能用、按下去没反应。判据合流成一份之后，「怎么开」必须能作为一个确定的值
 * 从判据传给执行，而不是让执行侧再猜一遍。这个类就是那个值。
 *
 * <p>三种形态：
 * <ul>
 *   <li>{@link #KIND_BROADCAST}：本机有<b>本应用以外</b>的组件接收 {@code OPEN_AVM}
 *       —— <b>协议层，主判据</b>；</li>
 *   <li>{@link #KIND_LAUNCH}：某个候选包能直接拉起 —— <b>线索层</b>，只在这台固件
 *       不发/不接广播时才是唯一的路；</li>
 *   <li>{@link #KIND_NONE}：两条都不通 —— 执行侧必须返回 false。</li>
 * </ul>
 *
 * <p>实例不可变，由 {@link AvmEntryResolver#resolve} 造出来；本类不做任何查询。
 */
public final class AvmEntry {

    /** 一条路都走不通。 */
    public static final int KIND_NONE = 0;

    /** 能直接拉起某个候选包的主界面（附加线索）。 */
    public static final int KIND_LAUNCH = 1;

    /** 有外部组件接收 {@code OPEN_AVM} 广播（协议，主判据）。 */
    public static final int KIND_BROADCAST = 2;

    private static final AvmEntry NONE = new AvmEntry(KIND_NONE, null, null);
    private static final AvmEntry BROADCAST = new AvmEntry(KIND_BROADCAST, null, null);

    private final int kind;
    private final String packageName;
    private final Intent launchIntent;

    private AvmEntry(int kind, String packageName, Intent launchIntent) {
        this.kind = kind;
        this.packageName = packageName;
        this.launchIntent = launchIntent;
    }

    /** 无路可走：执行侧据此返回 false，不许再「试一下就当成功」。 */
    public static AvmEntry none() {
        return NONE;
    }

    /** 走协议：发 {@code OPEN_AVM} 广播（判据已确认有外部接收方）。 */
    public static AvmEntry broadcast() {
        return BROADCAST;
    }

    /**
     * 走线索：直接拉起这个包。
     *
     * @param packageName 命中的候选包名，只用于脱敏日志
     * @param intent      该包的启动入口；null 时退化成 {@link #none()}
     */
    public static AvmEntry launch(String packageName, Intent intent) {
        return intent == null ? NONE : new AvmEntry(KIND_LAUNCH, packageName, intent);
    }

    /** {@link #KIND_NONE} / {@link #KIND_LAUNCH} / {@link #KIND_BROADCAST}。 */
    public int kind() {
        return kind;
    }

    /** 命中的候选包名；非 {@link #KIND_LAUNCH} 时为 null。 */
    public String packageName() {
        return packageName;
    }

    /** 要拉起的 Intent；非 {@link #KIND_LAUNCH} 时为 null。 */
    public Intent launchIntent() {
        return launchIntent;
    }

    /** 这一条路径此刻真能不能走通——探测的返回值就是它。 */
    public boolean isOpenable() {
        return kind != KIND_NONE;
    }

    /** 日志与单测用的短名，不含任何车辆信息。 */
    public String kindName() {
        switch (kind) {
            case KIND_BROADCAST:
                return "broadcast";
            case KIND_LAUNCH:
                return "launch";
            default:
                return "none";
        }
    }
}
