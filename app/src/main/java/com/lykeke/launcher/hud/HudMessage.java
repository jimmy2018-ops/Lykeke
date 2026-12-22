package com.lykeke.launcher.hud;

import java.nio.charset.Charset;

/**
 * 一条已解析完成的 HUD 回传消息。
 *
 * <p>由 {@link HudInboundParser} 从原始字节流里切出来，携带帧类型、序号与载荷。
 * 不可变值对象：构造时复制载荷，之后任何一方改字节都不会污染这条消息。
 *
 * <p>零 android import，可直接在桌面 JVM 上测。
 */
public final class HudMessage {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final int type;
    private final int seq;
    private final byte[] payload;

    public HudMessage(int type, int seq, byte[] payload) {
        this.type = type;
        this.seq = seq;
        this.payload = payload == null ? new byte[0] : payload.clone();
    }

    /** 帧类型，取值见 {@link HudProtocol#TYPE_HELLO} 等常量。 */
    public int type() {
        return type;
    }

    /** 帧序号，由 HUD 侧生成，用于与下行序号对账。 */
    public int seq() {
        return seq;
    }

    /** 载荷字节数。 */
    public int length() {
        return payload.length;
    }

    /** 载荷副本，调用方随便改不影响本对象。 */
    public byte[] payload() {
        return payload.clone();
    }

    /** 载荷第 {@code index} 字节的无符号值；越界返回 -1 而不是抛异常。 */
    public int byteAt(int index) {
        if (index < 0 || index >= payload.length) {
            return -1;
        }
        return payload[index] & 0xFF;
    }

    /**
     * 载荷前两字节按大端拼成 16 位数，用于 ACK / NACK 的确认序号。
     * 载荷不足两字节返回 -1。
     */
    public int int16At(int index) {
        int hi = byteAt(index);
        int lo = byteAt(index + 1);
        if (hi < 0 || lo < 0) {
            return -1;
        }
        return (hi << 8) | lo;
    }

    /**
     * 载荷按 UTF-8 解成文本，去掉尾部的 NUL 填充。
     *
     * <p>HUD 固件习惯把定长字符串补零，直接展示会带一串不可见字符。
     */
    public String text() {
        int end = payload.length;
        while (end > 0 && payload[end - 1] == 0) {
            end--;
        }
        return new String(payload, 0, end, UTF8);
    }

    /** 帧类型的人话名字，未知类型返回 {@code UNKNOWN}。 */
    public String typeName() {
        return HudProtocol.typeName(type);
    }

    /** 是否是本协议已定义的类型。 */
    public boolean isKnownType() {
        return HudProtocol.isKnownType(type);
    }

    @Override
    public String toString() {
        return "HudMessage{" + typeName() + " seq=" + seq + " len=" + payload.length + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof HudMessage)) {
            return false;
        }
        HudMessage other = (HudMessage) o;
        return type == other.type && seq == other.seq && java.util.Arrays.equals(payload, other.payload);
    }

    @Override
    public int hashCode() {
        return (type * 31 + seq) * 31 + java.util.Arrays.hashCode(payload);
    }
}
