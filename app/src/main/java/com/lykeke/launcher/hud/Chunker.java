package com.lykeke.launcher.hud;

/**
 * HUD 下行数据的分帧。
 *
 * <p>BLE 单次写入的有效载荷受 MTU 限制（默认只有 20 字节，其中还要扣掉协议头），
 * 而车道条带 JPEG 通常有几十 KB，必须切成很多帧依次发出。对端按帧头把
 * 序号、总数和校验和拼回去，还原成完整图片。
 *
 * <p>这一层不碰任何蓝牙 API，纯粹是字节拼装，因此可以在桌面 JVM 上直接测。
 */
public final class Chunker {

    /** 帧头长度：魔数 1 + 序号 2 + 总帧数 2 + 校验和 2。 */
    public static final int HEADER_LEN = 8;

    /** 帧头魔数，对端用它判断帧边界。 */
    public static final byte MAGIC = (byte) 0xA5;

    /** BLE 默认 MTU。 */
    public static final int DEFAULT_MTU = 23;

    private Chunker() {
    }

    /** 每帧携带的字节数上限（含帧头），按 MTU 折算。 */
    public static int payloadPerFrame(int mtu) {
        int usable = Math.max(HEADER_LEN + 1, mtu);
        return usable - HEADER_LEN;
    }

    /**
     * 把整块数据切成若干帧。
     *
     * @param data 待发送的完整数据（通常是一张 JPEG）
     * @param mtu  链路 MTU，BLE 传 {@link #DEFAULT_MTU}，SPP 传一个很大的值
     * @return 帧数组，顺序即发送顺序；输入为空时返回长度为 1 的空载荷帧，
     *         这样"发一张空图"也能表达成一次完整的事务
     */
    public static byte[][] split(byte[] data, int mtu) {
        int per = payloadPerFrame(mtu);
        int total = Math.max(1, (data.length + per - 1) / per);
        if (total > 0xFFFF) {
            throw new IllegalArgumentException("数据过大，超出 16 位帧序号范围: " + data.length);
        }
        byte[][] frames = new byte[total][];
        for (int i = 0; i < total; i++) {
            int from = i * per;
            int len = Math.min(per, data.length - from);
            if (len < 0) {
                len = 0;
            }
            byte[] f = new byte[HEADER_LEN + len];
            f[0] = MAGIC;
            f[1] = (byte) ((i >> 8) & 0xFF);
            f[2] = (byte) (i & 0xFF);
            f[3] = (byte) ((total >> 8) & 0xFF);
            f[4] = (byte) (total & 0xFF);
            int crc = crc16(data, from, len);
            f[5] = (byte) ((crc >> 8) & 0xFF);
            f[6] = (byte) (crc & 0xFF);
            f[7] = 0; // 保留位，给后续扩展用
            if (len > 0) {
                System.arraycopy(data, from, f, HEADER_LEN, len);
            }
            frames[i] = f;
        }
        return frames;
    }

    /** 读出帧头里的序号；对端重组时用它排序。 */
    public static int seqOf(byte[] frame) {
        return ((frame[1] & 0xFF) << 8) | (frame[2] & 0xFF);
    }

    /** 读出帧头里的总帧数。 */
    public static int totalOf(byte[] frame) {
        return ((frame[3] & 0xFF) << 8) | (frame[4] & 0xFF);
    }

    /** 读出帧头里的校验和。 */
    public static int crcOf(byte[] frame) {
        return ((frame[5] & 0xFF) << 8) | (frame[6] & 0xFF);
    }

    /** 去掉帧头，只留载荷。 */
    public static byte[] payloadOf(byte[] frame) {
        byte[] p = new byte[frame.length - HEADER_LEN];
        System.arraycopy(frame, HEADER_LEN, p, 0, p.length);
        return p;
    }

    /** 校验单帧载荷与帧头里记录的校验和是否一致。 */
    public static boolean verify(byte[] frame) {
        if (frame == null || frame.length < HEADER_LEN || frame[0] != MAGIC) {
            return false;
        }
        byte[] p = payloadOf(frame);
        return crc16(p, 0, p.length) == crcOf(frame);
    }

    /**
     * CRC-16/CCITT-FALSE。
     *
     * <p>选它是因为多项式固定、无需查表初始化，接收端只要几行代码就能对齐，
     * 而 BLE 一帧只有十几个字节，查表省下来的时间没有意义。
     */
    public static int crc16(byte[] data, int offset, int length) {
        int crc = 0xFFFF;
        for (int i = 0; i < length; i++) {
            crc ^= (data[offset + i] & 0xFF) << 8;
            for (int b = 0; b < 8; b++) {
                if ((crc & 0x8000) != 0) {
                    crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
                } else {
                    crc = (crc << 1) & 0xFFFF;
                }
            }
        }
        return crc & 0xFFFF;
    }

    /**
     * 对端侧重组器：喂进收到的帧，凑齐后吐出完整数据。
     *
     * <p>车机作为发送端时把它挂在读取回调上即可；单测也用它验证分帧是自洽的。
     */
    public static class Reassembler {
        private final byte[][] buf;
        private int filled;
        private int total = -1;

        public Reassembler(int expectedFrames) {
            if (expectedFrames <= 0 || expectedFrames > 0xFFFF) {
                throw new IllegalArgumentException("帧数不合法: " + expectedFrames);
            }
            buf = new byte[expectedFrames][];
        }

        /** 收到一帧。返回 true 表示这次刚好凑齐了整份数据。 */
        public boolean accept(byte[] frame) {
            if (frame == null || frame.length < HEADER_LEN || frame[0] != MAGIC) {
                return false;
            }
            if (!verify(frame)) {
                return false;
            }
            int seq = seqOf(frame);
            int t = totalOf(frame);
            if (total < 0) {
                total = t;
            }
            if (t != total || seq < 0 || seq >= buf.length) {
                return false;
            }
            if (buf[seq] == null) {
                buf[seq] = payloadOf(frame);
                filled++;
            }
            return filled == buf.length;
        }

        /** 凑齐后取回完整数据；未凑齐返回 null。 */
        public byte[] result() {
            if (total < 0 || filled != buf.length) {
                return null;
            }
            int n = 0;
            for (byte[] b : buf) {
                n += b.length;
            }
            byte[] out = new byte[n];
            int off = 0;
            for (byte[] b : buf) {
                System.arraycopy(b, 0, out, off, b.length);
                off += b.length;
            }
            return out;
        }

        /** 已经收到的帧数。 */
        public int received() {
            return filled;
        }
    }
}