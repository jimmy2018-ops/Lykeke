package com.lykeke.launcher.data;

/**
 * 820A 循环与吹风模式的<b>取值</b>常量（data 层，纯常量，零 import）。
 *
 * <p>与 {@link Hvac800Ids} 分开的原因：那边是「属性号 + 区域号」（读写寻址），
 * 这边是「属性值域」（读到之后怎么解释）。两者的变动原因不同——换车机改属性号，
 * 换固件语义改值域——混在一个类里会让读者分不清哪个数字是寻址、哪个是取值。
 *
 * <p><b>来源</b>：已存档的接口实读记录第 128 条（B 类样本，只取接口参数）。
 * 只抄数值，不含任何参考代码。
 */
final class Hvac800Values {

    /** 循环：内循环。 */
    static final int CIRC_INNER = 0x10030101;

    /** 循环：外循环。 */
    static final int CIRC_OUTSIDE = 0x10030102;

    /** 循环：自动。 */
    static final int CIRC_AUTO = 0x10030103;

    /** 吹风：吹面。 */
    static final int BLOWING_FACE = 0x10070101;

    /** 吹风：吹面 + 吹脚。 */
    static final int BLOWING_FACE_FEET = 0x10070102;

    /** 吹风：吹脚。 */
    static final int BLOWING_FEET = 0x10070103;

    /** 吹风：吹脚 + 除霜。 */
    static final int BLOWING_FEET_DEFROST = 0x10070104;

    /** 吹风：除霜 + 吹面。 */
    static final int BLOWING_DEFROST_FACE = 0x10070105;

    /** 吹风：除霜。 */
    static final int BLOWING_DEFROST = 0x10070106;

    /** 吹风：全自动。 */
    static final int BLOWING_AUTO = 0x10070107;

    private Hvac800Values() {
    }
}
