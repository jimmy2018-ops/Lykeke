package com.lykeke.launcher.hud;

/**
 * HUD 回传帧格式与协议常量。
 *
 * <p>下行（车机 → HUD）走 {@link Chunker} 的分片格式；本类是反方向：HUD 把状态、
 * 握手与确认回传给车机。帧结构是公开蓝牙串口/透传里通用的「定长帧头 + 变长载荷 + 校验」，
 * 不依赖任何厂商私有协议：
 *
 * <pre>
 * 偏移  长度  字段      说明
 *   0     1   SOF       固定 0xAA，接收端靠它找帧边界
 *   1     1   VERSION   协议版本，当前为 1
 *   2     1   TYPE      帧类型，见 TYPE_* 常量
 *   3     2   SEQ       序号，大端
 *   5     2   LEN       载荷字节数，大端，0 ~ {@link #MAX_PAYLOAD}
 *   7   LEN   PAYLOAD   载荷
 *  7+LEN   2  CRC16     对 SOF 到载荷末尾的 CRC-16/CCITT-FALSE，大端
 * </pre>
 *
 * <p>校验算法直接复用 {@link Chunker#crc16}，全工程只保留一份实现。
 * 本类零 android import，可在桌面 JVM 上直接测。
 */
public final class HudProtocol {

    /** 帧起始字节。接收端靠它把字节流切成帧。 */
    public static final byte SOF = (byte) 0xAA;

    /** 当前协议版本。收到其它版本的帧一律丢弃，不做兼容猜测。 */
    public static final int VERSION = 1;

    // ---- 帧类型 ----

    /** HUD 上线握手，载荷为设备名等文本。 */
    public static final int TYPE_HELLO = 0x01;
    /** 心跳，载荷可为空。 */
    public static final int TYPE_HEARTBEAT = 0x02;
    /** 确认收到某序号的下行数据。 */
    public static final int TYPE_ACK = 0x03;
    /** 拒收某序号的下行数据，载荷首字节为原因码。 */
    public static final int TYPE_NACK = 0x04;
    /** 车道状态回传。 */
    public static final int TYPE_LANE = 0x10;
    /** 导航转向信息回传。 */
    public static final int TYPE_NAV = 0x11;
    /** HUD 自身状态（亮度、工作时长等）。 */
    public static final int TYPE_STATUS = 0x12;
    /** HUD 侧设置回传。 */
    public static final int TYPE_SETTINGS = 0x20;

    // ---- 字段偏移 ----

    /** SOF 偏移。 */
    public static final int OFF_SOF = 0;
    /** 版本偏移。 */
    public static final int OFF_VERSION = 1;
    /** 类型偏移。 */
    public static final int OFF_TYPE = 2;
    /** 序号偏移（2 字节）。 */
    public static final int OFF_SEQ = 3;
    /** 载荷长度偏移（2 字节）。 */
    public static final int OFF_LEN = 5;

    /** 帧头长度。 */
    public static final int HEADER_LEN = 7;

    /** 校验字段长度。 */
    public static final int CRC_LEN = 2;

    /** 最小帧长：帧头 + 空载荷 + 校验。 */
    public static final int MIN_FRAME_LEN = HEADER_LEN + CRC_LEN;

    /**
     * 单帧载荷上限。
     *
     * <p>HUD 回传的都是状态量，几十字节就够。定 512 是给「一次回传整条车道数组」
     * 留余量，同时保证解析端缓冲区不会被一个伪造的 LEN 撑爆。
     */
    public static final int MAX_PAYLOAD = 512;

    /** 单帧最大长度。 */
    public static final int MAX_FRAME_LEN = HEADER_LEN + MAX_PAYLOAD + CRC_LEN;

    private HudProtocol() {
    }

    /** 是否是本协议定义的帧类型。未知类型由调用方决定忽略还是报错。 */
    public static boolean isKnownType(int type) {
        switch (type) {
            case TYPE_HELLO:
            case TYPE_HEARTBEAT:
            case TYPE_ACK:
            case TYPE_NACK:
            case TYPE_LANE:
            case TYPE_NAV:
            case TYPE_STATUS:
            case TYPE_SETTINGS:
                return true;
            default:
                return false;
        }
    }

    /** 帧类型的人话名字，只用于日志与调试。 */
    public static String typeName(int type) {
        switch (type) {
            case TYPE_HELLO:
                return "HELLO";
            case TYPE_HEARTBEAT:
                return "HEARTBEAT";
            case TYPE_ACK:
                return "ACK";
            case TYPE_NACK:
                return "NACK";
            case TYPE_LANE:
                return "LANE";
            case TYPE_NAV:
                return "NAV";
            case TYPE_STATUS:
                return "STATUS";
            case TYPE_SETTINGS:
                return "SETTINGS";
            default:
                return "UNKNOWN";
        }
    }

    /**
     * 按本协议打包一帧，供测试与将来上行使用。
     *
     * @param type    帧类型
     * @param seq     序号，只取低 16 位
     * @param payload 载荷，可为 null（按空载荷处理）
     * @return 完整帧
     * @throws IllegalArgumentException 载荷超过 {@link #MAX_PAYLOAD}
     */
    public static byte[] encode(int type, int seq, byte[] payload) {
        int len = payload == null ? 0 : payload.length;
        if (len > MAX_PAYLOAD) {
            throw new IllegalArgumentException("载荷超过上限 " + MAX_PAYLOAD + " 字节: " + len);
        }
        byte[] frame = new byte[HEADER_LEN + len + CRC_LEN];
        frame[OFF_SOF] = SOF;
        frame[OFF_VERSION] = (byte) VERSION;
        frame[OFF_TYPE] = (byte) type;
        frame[OFF_SEQ] = (byte) ((seq >> 8) & 0xFF);
        frame[OFF_SEQ + 1] = (byte) (seq & 0xFF);
        frame[OFF_LEN] = (byte) ((len >> 8) & 0xFF);
        frame[OFF_LEN + 1] = (byte) (len & 0xFF);
        if (len > 0) {
            System.arraycopy(payload, 0, frame, HEADER_LEN, len);
        }
        int crc = Chunker.crc16(frame, 0, HEADER_LEN + len);
        frame[HEADER_LEN + len] = (byte) ((crc >> 8) & 0xFF);
        frame[HEADER_LEN + len + 1] = (byte) (crc & 0xFF);
        return frame;
    }

    /** 从帧头读出载荷长度。调用方需保证缓冲区至少有 {@link #HEADER_LEN} 字节。 */
    public static int payloadLenAt(byte[] buf, int off) {
        return ((buf[off + OFF_LEN] & 0xFF) << 8) | (buf[off + OFF_LEN + 1] & 0xFF);
    }

    /** 从帧头读出序号。 */
    public static int seqAt(byte[] buf, int off) {
        return ((buf[off + OFF_SEQ] & 0xFF) << 8) | (buf[off + OFF_SEQ + 1] & 0xFF);
    }

    /** 从帧头读出类型。 */
    public static int typeAt(byte[] buf, int off) {
        return buf[off + OFF_TYPE] & 0xFF;
    }

    /** 从帧头读出协议版本。 */
    public static int versionAt(byte[] buf, int off) {
        return buf[off + OFF_VERSION] & 0xFF;
    }

    /** 一帧的完整长度（帧头 + 载荷 + 校验）。 */
    public static int frameLenOf(int payloadLen) {
        return HEADER_LEN + payloadLen + CRC_LEN;
    }

    /**
     * 校验一帧的完整性：SOF、长度自洽、CRC。
     *
     * @param buf   缓冲区
     * @param off   帧起始偏移
     * @param total 帧完整长度，必须等于 {@link #frameLenOf(int)}
     */
    public static boolean verify(byte[] buf, int off, int total) {
        if (buf == null || off < 0 || total < MIN_FRAME_LEN || off + total > buf.length) {
            return false;
        }
        if (buf[off + OFF_SOF] != SOF) {
            return false;
        }
        if (total != frameLenOf(payloadLenAt(buf, off))) {
            return false;
        }
        int bodyLen = total - CRC_LEN;
        int expected = ((buf[off + bodyLen] & 0xFF) << 8) | (buf[off + bodyLen + 1] & 0xFF);
        return Chunker.crc16(buf, off, bodyLen) == expected;
    }
}
