package com.lykeke.launcher.hud;

/**
 * HUD 可调项的下行编码（纯字节，零 android import，可在 JVM 上直接单测）。
 *
 * <p>可调项走 HUD 已有的 {@link HudProtocol#TYPE_SETTINGS} 帧类型 —— 那个类型本来就是
 * 「HUD 侧设置」，一直只有一个常量、没人发过。载荷就这么四个字节：
 *
 * <pre>
 * 偏移  长度  字段       说明
 *   0     1   BRIGHTNESS 亮度，{@link HudPrefs#BRIGHTNESS_MIN}~{@link HudPrefs#BRIGHTNESS_MAX}
 *   1     1   SPEED_ADJ  限速校正 + {@link #SPEED_ADJ_OFFSET}，使负值变成无符号
 *   2     1   FLAGS      bit0 = 扩展项
 *   3     1   RESERVED   保留 0，将来加项不必改帧长
 * </pre>
 *
 * <p><b>为什么限速校正要加偏移</b>：{@link HudProtocol} 的载荷是裸字节，没有字段类型。
 * 负值直接写进 byte 会变成 246 这种，对端要猜「这是 -10 还是 246」。加一个满量程偏移
 * 之后所有合法值都落在正区，对端减回来即可，没有二义性。
 *
 * <p><b>解码也在这里</b>：{@link #decode(byte[])} 给将来 HUD 回传设置（
 * {@link HudProtocol#TYPE_SETTINGS} 反向）留一条现成的路，同时让单测能
 * 「编码 → 解码 → 与原值相等」地验一把，而不是只断言几个数字。
 */
public final class HudPrefsCodec {

    /** 载荷长度（字节）。 */
    public static final int PAYLOAD_LEN = 4;

    /** 限速校正的编码偏移：{@code -10} 编成 {@code 0}。 */
    public static final int SPEED_ADJ_OFFSET = -HudPrefs.SPEED_ADJ_MIN;

    /** FLAGS 里的扩展项位。 */
    public static final int FLAG_EXTENDED = 0x01;

    private HudPrefsCodec() {
    }

    /**
     * 可调项 → {@link HudProtocol#TYPE_SETTINGS} 帧载荷。
     *
     * @param prefs 可调项；null 时按出厂默认编码（不发比发一份错的好，但这里给了确定结果）
     * @return 长度恒为 {@link #PAYLOAD_LEN} 的载荷
     */
    public static byte[] encode(HudPrefs prefs) {
        HudPrefs value = prefs == null ? HudPrefs.defaults() : prefs;
        byte[] out = new byte[PAYLOAD_LEN];
        out[0] = (byte) (value.brightness() & 0xFF);
        out[1] = (byte) ((value.speedAdjust() + SPEED_ADJ_OFFSET) & 0xFF);
        out[2] = (byte) (value.extended() ? FLAG_EXTENDED : 0);
        out[3] = 0;
        return out;
    }

    /**
     * 可调项 → 一条完整的 {@link HudProtocol#TYPE_SETTINGS} 帧。
     *
     * @param prefs 可调项，可为 null（按出厂默认）
     * @param seq   帧序号，只取低 16 位
     * @return 可直接交给 {@link IHudController#send(byte[])} 的整帧
     */
    public static byte[] encodeFrame(HudPrefs prefs, int seq) {
        return HudProtocol.encode(HudProtocol.TYPE_SETTINGS, seq, encode(prefs));
    }

    /**
     * 帧载荷 → 可调项。
     *
     * <p>载荷短于 {@link #PAYLOAD_LEN} 时缺的字段按出厂默认补 —— 收到的可能是一个
     * 只带亮度的老固件，不能因为少三个字节就整条丢掉。
     *
     * @param payload 载荷，可为 null
     * @return 可调项；越界值由 {@link HudPrefs#of} 钳到边界
     */
    public static HudPrefs decode(byte[] payload) {
        HudPrefs defaults = HudPrefs.defaults();
        if (payload == null || payload.length == 0) {
            return defaults;
        }
        int brightness = payload.length > 0 ? (payload[0] & 0xFF) : defaults.brightness();
        int speedAdjust = payload.length > 1
                ? (payload[1] & 0xFF) - SPEED_ADJ_OFFSET : defaults.speedAdjust();
        boolean extended = payload.length > 2 && (payload[2] & FLAG_EXTENDED) != 0;
        return HudPrefs.of(brightness, speedAdjust, extended);
    }
}
