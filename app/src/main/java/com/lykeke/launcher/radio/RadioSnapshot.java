package com.lykeke.launcher.radio;

/**
 * 一次读到的收音机快照（业务领域层纯数据，零 {@code android.*}）。
 *
 * <p>界面只认这一份：波段、频率、状态、可用性四件事一起读、一起显示。
 * 分开读会出现「波段已经是 AM、频率还是 FM 的 98.0」这种自相矛盾的中间态——
 * 那是三次独立 transact 之间服务被别的应用改过导致的，车机上真的会发生
 * （原车桌面也有收音机控件）。
 *
 * <p><b>不可变</b>：每次读都新建一份，不提供 setter。界面拿到旧引用时它仍然自洽。
 */
public final class RadioSnapshot {

    /** 没读到频率时的占位（不是 0：0 不是合法频率，用它当占位会被误当成真值显示）。 */
    public static final int NO_FREQUENCY = -1;

    /** 波段 id；未知时为 {@link #NO_FREQUENCY}。 */
    public final int bandId;

    /** 频率（kHz）；未读到为 {@link #NO_FREQUENCY}。 */
    public final int frequency;

    /** 状态码；未读到为 {@link RadioStatus#UNKNOWN}。 */
    public final int status;

    /** 这条快照是不是读成功（三项都拿到了）。 */
    public final boolean valid;

    private RadioSnapshot(int bandId, int frequency, int status, boolean valid) {
        this.bandId = bandId;
        this.frequency = frequency;
        this.status = status;
        this.valid = valid;
    }

    /** 一条完整快照。 */
    public static RadioSnapshot of(int bandId, int frequency, int status) {
        return new RadioSnapshot(bandId, frequency, status, true);
    }

    /** 读失败 / 服务不在时的空快照：三项都是占位值，{@link #valid} 为 false。 */
    public static RadioSnapshot unavailable() {
        return new RadioSnapshot(NO_FREQUENCY, NO_FREQUENCY, RadioStatus.UNKNOWN, false);
    }

    /** 波段名字（"FM" / "AM" / "未知波段"）。 */
    public String bandName() {
        return RadioBand.nameOf(bandId);
    }

    /**
     * 频率的人话显示。
     *
     * <p>FM 用 MHz（87500 → "87.5 MHz"），AM 用 kHz 整数（531 → "531 kHz"）。
     * 单位来自波段而不是靠数值大小猜——531 在 FM 区间外，但把一个非法 FM 频率猜成 AM
     * 会让显示与波段标签对不上。读不到时返回 {@code "—"}，不显示 0。
     *
     * 一次，两处各写一遍就会「上面 87.5、下面 87.50」。现在只有一处实现，
     * 本方法只是替它补了个单位。
     *
     * @return 可直接贴到界面上的字符串
     */
    public String frequencyText() {
        if (frequency == NO_FREQUENCY) {
            return "—";
        }
        return RadioFrequency.displayOf(bandId, frequency);
    }

    /** 状态码的人话说明。 */
    public String statusText() {
        return RadioStatus.describe(status);
    }

    @Override
    public String toString() {
        return "RadioSnapshot{" + bandName() + " " + frequencyText() + " " + statusText()
                + (valid ? "" : " 无效") + "}";
    }
}
