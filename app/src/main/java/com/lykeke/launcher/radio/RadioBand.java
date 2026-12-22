package com.lykeke.launcher.radio;

/**
 * 波段与频段边界（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>数值来源</b>：`docs/收音机协议取证.md` §3 记录波段 id；频率区间、步进与单位是
 * 步进 100 kHz（0.1 MHz）；AM 531 ~ 1629 kHz，步进 9 kHz——
 * 这回答了取证文档 §6 那条「频率单位未确认」：不是 10 kHz 步进，也不是 MHz 浮点。
 *
 * <p><b>为什么把边界写在这里而不是问服务</b>：服务只给 {@code getBand()} /
 * {@code getFrequency()} 两个整数，没有任何「合法区间」查询口。上下调频必须先在本地
 * 算出一个合法频率再 {@code setFrequency}，所以边界只能落在客户端。数值与波段 id
 * 一样是观察所得的协议事实。
 *
 * <p><b>不做猜测</b>：AM 的上限 1629 kHz 与 9 kHz 步进是欧洲/亚洲长波中波的标准划分，
 * 也是固件里该服务自己用的判定口径；本节只把观察到的数值固化成可单测的常量，
 * 不推断别的车型上的差异——不同车机版本是否一致仍列在取证文档 §6 的未验证项里。
 */
public final class RadioBand {

    /** FM 波段：id 0，87.5 ~ 108.0 MHz，步进 100 kHz（整数单位 kHz，87500 = 87.5 MHz）。 */
    public static final int FM_ID = 0;
    public static final int FM_MIN = 87500;
    public static final int FM_MAX = 108000;
    public static final int FM_STEP = 100;

    /** AM 波段：id 1，531 ~ 1629 kHz，步进 9 kHz。 */
    public static final int AM_ID = 1;
    public static final int AM_MIN = 531;
    public static final int AM_MAX = 1629;
    public static final int AM_STEP = 9;

    /** 两个波段的 id，声明顺序即界面顺序（FM 在前）。 */
    public static final int[] BAND_IDS = {FM_ID, AM_ID};

    /**
     * 波段 id 是否合法。
     *
     * @param bandId 服务返回的波段 id
     * @return 只认 {@link #FM_ID} 与 {@link #AM_ID}
     */
    public static boolean isValidBand(int bandId) {
        return bandId == FM_ID || bandId == AM_ID;
    }

    /** 波段 id → 人话名字；未知 id 返回"未知波段"，不编一个像样的名字。 */
    public static String nameOf(int bandId) {
        if (bandId == FM_ID) {
            return "FM";
        }
        return bandId == AM_ID ? "AM" : "未知波段";
    }

    /** 该波段的最小频率；未知波段返回 0。 */
    public static int minOf(int bandId) {
        if (bandId == FM_ID) {
            return FM_MIN;
        }
        return bandId == AM_ID ? AM_MIN : 0;
    }

    /** 该波段的最大频率；未知波段返回 0。 */
    public static int maxOf(int bandId) {
        if (bandId == FM_ID) {
            return FM_MAX;
        }
        return bandId == AM_ID ? AM_MAX : 0;
    }

    /** 该波段的步进；未知波段返回 0。 */
    public static int stepOf(int bandId) {
        if (bandId == FM_ID) {
            return FM_STEP;
        }
        return bandId == AM_ID ? AM_STEP : 0;
    }

    /** 该波段的默认落点（= 最小频率，与「切波段后从头开始」的行为一致）。 */
    public static int defaultOf(int bandId) {
        return minOf(bandId);
    }

    /**
     * 频率是否落在该波段的合法格里。
     *
     * <p>三个条件缺一不可：在区间内、且是步进的整数倍——与观察到的服务端判据
     * {@code freq <= max && freq >= min && freq % step == 0} 逐字对应（取证文档 §9.1）。
     *
     * <p><b>不合步进为什么必须拒绝而不是替用户对齐</b>：客户端擅自 {@code 87550 → 87500}
     * 不合法的输入由 {@link RadioSession#setFrequency} 直接拒掉并说明，不再静默改动。
     *
     * @param bandId    波段
     * @param frequency 频率（kHz）
     * @return 未知波段或越界/不合步进时返回 false
     */
    public static boolean isValidFrequency(int bandId, int frequency) {
        int step = stepOf(bandId);
        if (step <= 0) {
            return false;
        }
        return frequency >= minOf(bandId) && frequency <= maxOf(bandId)
                && frequency % step == 0;
    }

    /**
     * 频率不合法时的人话原因（界面直接显示）。
     *
     * <p>分三种而不是一句「频率不合法」：用户要知道是<b>太高</b>、<b>太低</b>、
     * 还是<b>不在 0.1 MHz / 9 kHz 的格上</b>。三者处置完全不同——前两种是输入越界，
     * 第三种是输入了一个这个波段根本表示不出来的数。
     *
     * @param bandId    波段
     * @param frequency 频率（kHz）
     * @return 合法时返回空串
     */
    public static String rejectReason(int bandId, int frequency) {
        if (!isValidBand(bandId)) {
            return "不支持的波段";
        }
        int min = minOf(bandId);
        int max = maxOf(bandId);
        if (frequency < min) {
            return "低于 " + nameOf(bandId) + " 下限 " + RadioFrequency.displayOf(bandId, min);
        }
        if (frequency > max) {
            return "高于 " + nameOf(bandId) + " 上限 " + RadioFrequency.displayOf(bandId, max);
        }
        if (frequency % stepOf(bandId) != 0) {
            // 这里给原始 kHz 而不是换算后的 MHz：FM 的显示只留一位小数，
            // 87550 会被写成 "87.5"，用户看到的正好是他以为已经设好的那个值。
            return nameOf(bandId) + " 只能以 "
                    + RadioFrequency.stepTextOf(bandId) + " 为一档，"
                    + frequency + " kHz 不在格上";
        }
        return "";
    }

    /**
     * 上下调频一格。
     *
     * <p><b>到头不绕回</b>：FM 顶到 108.0 再按上键仍停在 108.0，不跳回 87.5。
     * 收音机是「频段扫描」的心智模型，绕回会让人以为跑到了另一个台。
     *
     * @param bandId    波段
     * @param frequency 当前频率（非法值先钳到区间内再走一格）
     * @param delta     步数，正数向上、负数向下
     * @return 新频率；未知波段原样返回入参
     */
    public static int step(int bandId, int frequency, int delta) {
        int step = stepOf(bandId);
        if (step <= 0) {
            return frequency;
        }
        int min = minOf(bandId);
        int max = maxOf(bandId);
        long target = (long) frequency + (long) delta * step;
        if (target < min) {
            return min;
        }
        if (target > max) {
            return max;
        }
        return alignToGrid(bandId, (int) target);
    }

    /**
     * 把任意频率对齐到该波段的步进格（就近向下取整，再钳进区间）。
     *
     * @param bandId    波段
     * @param frequency 频率
     * @return 合法频率；未知波段返回入参
     */
    public static int alignToGrid(int bandId, int frequency) {
        int step = stepOf(bandId);
        if (step <= 0) {
            return frequency;
        }
        int min = minOf(bandId);
        int max = maxOf(bandId);
        int clamped = Math.max(min, Math.min(max, frequency));
        int offset = Math.max(0, (clamped - min) / step);
        return min + offset * step;
    }

    /** 工具类不实例化。 */
    private RadioBand() {
    }
}
