package com.lykeke.launcher.radio;

/**
 * 频率的显示换算（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>单位是 kHz 整数</b>：这是取证文档 §9.1 确认的协议事实——FM 87500 就是 87.5 MHz，
 * AM 531 就是 531 kHz。服务端收发的一律是整数 kHz，本工程内部也一律用整数 kHz，
 * <b>只在贴到界面上的那一刻</b>换算成人看的写法。
 *
 * <p><b>为什么换算要单独一个类</b>：同一个频点在页面上出现两次——顶部的大读数
 * （{@link RadioSnapshot}）与站点列表的每一行（{@link RadioStation}）。两处各写一遍
 * 就会出现「上面写 87.5、下面写 87.50」，用户会怀疑是两个不同的台。
 * 更要紧的是<b>除数写错没人拦得住</b>：写成 {@code /100} 得到 875，界面照样显示得像真值。
 *
 * <p><b>为什么 FM 只留一位小数</b>：FM 步进 100 kHz = 0.1 MHz，一位小数正好是全部精度，
 * 87500 → {@code "87.5"}、108000 → {@code "108.0"}；写两位会恒定多一个 0。
 * AM 步进 9 kHz 是整数 kHz，不带小数。
 *
 * <p><b>为什么不用 {@code String.format}</b>：车机 ROM 的默认语言可能是任何语言，
 * {@code %.1f} 会跟着区域设置换小数点（部分区域给逗号），界面上就成了 "87,5"。
 * 整数运算没有这个问题，也不额外分配格式化对象。
 */
public final class RadioFrequency {

    /** 1 MHz = 1000 kHz。 */
    private static final int KHZ_PER_MHZ = 1000;

    /** FM 一位小数，所以十分位 = kHz 百位（100 kHz 一档）。 */
    private static final int KHZ_PER_TENTH = 100;

    /**
     * 频率的数字写法（不带单位）。
     *
     * @param bandId    波段 id
     * @param frequency 频率（kHz）
     * @return FM 给一位小数（87500 → {@code "87.5"}、108000 → {@code "108.0"}）；
     *         AM 给整数 kHz（531 → {@code "531"}）；
     *         未知波段原样给整数，不猜一个像样的格式
     */
    public static String textOf(int bandId, int frequency) {
        if (bandId != RadioBand.FM_ID) {
            return String.valueOf(frequency);
        }
        if (frequency < 0) {
            return String.valueOf(frequency);
        }
        return (frequency / KHZ_PER_MHZ) + "." + (frequency % KHZ_PER_MHZ) / KHZ_PER_TENTH;
    }

    /**
     * 频率连单位一起的写法（界面直接显示）。
     *
     * @param bandId    波段 id
     * @param frequency 频率（kHz）
     * @return {@code "87.5 MHz"} / {@code "531 kHz"}；未知波段只给数字
     */
    public static String displayOf(int bandId, int frequency) {
        if (bandId == RadioBand.FM_ID) {
            return textOf(bandId, frequency) + " MHz";
        }
        return bandId == RadioBand.AM_ID ? textOf(bandId, frequency) + " kHz"
                : textOf(bandId, frequency);
    }

    /**
     * 步进的人话写法（界面提示「以 0.1 MHz 为一档」）。
     *
     * @param bandId 波段 id
     * @return {@code "0.1 MHz"}（FM）/ {@code "9 kHz"}（AM）；未知波段返回空串
     */
    public static String stepTextOf(int bandId) {
        int step = RadioBand.stepOf(bandId);
        if (step <= 0) {
            return "";
        }
        return displayOf(bandId, step);
    }

    /** 工具类不实例化。 */
    private RadioFrequency() {
    }
}
