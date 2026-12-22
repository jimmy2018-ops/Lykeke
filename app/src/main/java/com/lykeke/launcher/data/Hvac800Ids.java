package com.lykeke.launcher.data;

/**
 * 820A 空调属性号与区域号（data 层，纯常量，零 import）。
 *
 * <p><b>这是什么</b>：820A 车机的空调状态走 {@code android.car} 的
 * {@code CarPropertyManager}，读写都要「属性号 + 区域号」两个整数。属性号沿用 ECARX
 * AdaptAPI 的 function id 编码（{@code 0x10 | 功能组 | 子项 | 档位}），区域号是座位号。
 *
 * <p><b>为什么单独一个类</b>：这些数字是车机固件与桌面之间的<b>约定</b>，不是可推导的
 * 常量——写错一位就读到别的功能组。全部收在本类里，换车机时只改这一处；
 * 映射的算法在 {@link CarClimateBridge}，两者分开。
 *
 * <p><b>来源</b>：已存档的接口实读记录第 128 条（B 类样本，只取接口参数）。
 * 本类只抄<b>数值</b>，不含参考工程的任何代码、命名与注释结构；参考工程里的中文说明、
 * 辅助数组与写入分区数组一律未取。
 *
 * <p><b>没有取的那几条</b>（参考工程有、本工程不用，理由各自写明）：
 * <ul>
 *   <li>前除霜「写与读两个属性号不同」的那一对 —— 本工程是<b>只读</b>通道（见
 *       {@link CarClimateBridge}），写入侧的号用不上；</li>
 *   <li>其余的除霜写入区域候选数组 —— 同上，只读；</li>
 *   <li>最大制冷 / 双区 / 座椅通风 / 吹风模式细分档位的号 —— 本工程空调栈的
 *       {@code ClimateState} 没有对应字段时接了也到不了界面，见 {@link CarClimateBridge}
 *       的「接了哪几条」。</li>
 * </ul>
 */
public final class Hvac800Ids {

    // ---- 电源簇 ----

    /** 空调总开关。 */
    public static final int POWER = 0x10010100;

    /** 自动模式。 */
    public static final int AUTO = 0x10010200;

    /** AC 压缩机。 */
    public static final int AC = 0x10010300;

    // ---- 风量 ----

    /** 风量档位。 */
    public static final int FAN_SPEED = 0x10020100;

    // ---- 循环 ----

    /** 循环模式。 */
    public static final int CIRCULATION = 0x10030100;

    // ---- 除霜 ----

    /** 前除霜（只读用这一条）。 */
    public static final int DEFROST_FRONT = 0x10040100;

    /** 后除霜。 */
    public static final int DEFROST_REAR = 0x10040300;

    // ---- 座椅 ----

    /** 座椅通风档位。 */
    public static final int SEAT_VENT = 0x10050100;

    /** 座椅加热档位。 */
    public static final int SEAT_HEAT = 0x10050200;

    // ---- 温度 ----

    /** 温度（摄氏度 float）。 */
    public static final int TEMP = 0x10060100;

    /** 双区温度（本工程只读时未接，留作后续批次的锚）。 */
    public static final int TEMP_DUAL = 0x10060500;

    // ---- 吹风模式 ----

    /** 吹风模式。 */
    public static final int BLOWING = 0x10070100;

    // ---- 区域号 ----

    /** 主驾区域号。全局空调属性（电源/AC/AUTO/风量/循环）写入时用的也是它。 */
    public static final int ZONE_DRIVER = 1;

    /** 副驾区域号。 */
    public static final int ZONE_PASSENGER = 4;

    /**
     * 全局空调属性的区域号。
     *
     * <p>与 {@link #ZONE_DRIVER} 同值（1），<b>不是 0</b>——来源工程实车记录写明
     * 「区域号传 0 会被固件拒绝」。单独立一个常量是为了让调用点读得懂意图，
     * 而不是让读者猜「为什么主驾的号也拿来写全局属性」。
     */
    public static final int ZONE_GLOBAL = ZONE_DRIVER;

    private Hvac800Ids() {
    }
}
