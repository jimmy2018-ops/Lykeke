package com.lykeke.launcher.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 入站字节流解析。
 *
 * <p>蓝牙是字节流，不是消息流：一次 {@code InputStream.read} 可能只给半个帧，
 * 也可能一口气给三帧加一段噪声。本类负责把这堆字节重新切成一条条
 * {@link HudMessage}，并把切不动的半帧留在缓冲区里等下一次数据。
 *
 * <p>三条硬规则：
 * <ul>
 *   <li><b>不信任对端</b>：SOF 之前的一切当噪声丢掉；{@code LEN} 超过
 *       {@link HudProtocol#MAX_PAYLOAD} 直接判为假帧，绝不按它去申请内存；</li>
 *   <li><b>校验不过就重同步</b>：CRC 或版本对不上时只前进 1 字节重新找 SOF，
 *       而不是整段丢弃 —— 否则一个坏字节会连带吃掉后面几帧好数据；</li>
 *   <li><b>纯逻辑</b>：零 android import、无线程、无 IO，可在桌面 JVM 上直接测。</li>
 * </ul>
 */
public final class HudInboundParser {

    /** 初始缓冲区。单帧最大也就 500 多字节，给两帧余量就够，省得频繁扩容。 */
    private static final int INITIAL_CAPACITY = 1024;

    private byte[] buf = new byte[INITIAL_CAPACITY];
    /** 已缓存字节数。 */
    private int size;
    /** 当前待处理位置。drain 结束后统一压缩到 0。 */
    private int head;

    private int parsed;
    private int dropped;
    private int garbage;

    /**
     * 喂入一段字节，返回本次能完整解析出的所有消息。
     *
     * <p>调用方可以按任意粒度切分输入 —— 一个字节一次、整包一次，结果都一样。
     *
     * @param data   字节
     * @param offset 起始偏移
     * @param length 长度；非正数时直接返回空列表
     * @return 解析出的消息，按到达顺序；没有完整帧时返回空列表（不返回 null）
     */
    public List<HudMessage> feed(byte[] data, int offset, int length) {
        List<HudMessage> out = new ArrayList<HudMessage>();
        if (data == null || length <= 0 || offset < 0 || offset + length > data.length) {
            return out;
        }
        append(data, offset, length);
        // step 每轮要么消费一整帧、要么至少前进 1 字节，因此必然收敛
        while (step(out)) {
            // 继续切下一帧
        }
        compact();
        return out;
    }

    /** 便捷重载。 */
    public List<HudMessage> feed(byte[] data) {
        return data == null ? new ArrayList<HudMessage>() : feed(data, 0, data.length);
    }

    /** 断线重连时清空半帧残留，避免上一台设备的尾巴串到新连接里。 */
    public void reset() {
        size = 0;
        head = 0;
        parsed = 0;
        dropped = 0;
        garbage = 0;
    }

    /** 累计成功解析的消息数。 */
    public int parsedCount() {
        return parsed;
    }

    /** 累计丢弃的坏帧数（CRC 错、版本不符、长度非法）。 */
    public int droppedCount() {
        return dropped;
    }

    /** 累计跳过的噪声字节数（SOF 之前的内容）。 */
    public int garbageBytes() {
        return garbage;
    }

    /** 缓冲区里还没凑成整帧的字节数。 */
    public int pendingBytes() {
        return size;
    }

    // ---------------- 内部实现 ----------------

    /**
     * 推进一步。
     *
     * @return true 表示有进展（消费了一帧或跳过了一段），应继续循环；
     *         false 表示数据不够，需要等下一批
     */
    private boolean step(List<HudMessage> out) {
        int avail = size - head;
        if (avail < HudProtocol.HEADER_LEN) {
            return false;
        }
        if (buf[head] != HudProtocol.SOF) {
            skipToSof();
            return true;
        }
        int payloadLen = HudProtocol.payloadLenAt(buf, head);
        if (payloadLen > HudProtocol.MAX_PAYLOAD) {
            // 长度字段本身不可信，当它是噪声，只挪一个字节重新找帧头
            head++;
            garbage++;
            return true;
        }
        int total = HudProtocol.frameLenOf(payloadLen);
        if (avail < total) {
            return false;
        }
        return takeFrame(total, out);
    }

    /** 当前帧数据已齐，校验通过就产出，不通过就跳过 SOF 重同步。 */
    private boolean takeFrame(int total, List<HudMessage> out) {
        boolean ok = HudProtocol.verify(buf, head, total)
                && HudProtocol.versionAt(buf, head) == HudProtocol.VERSION;
        if (!ok) {
            dropped++;
            head++;
            return true;
        }
        int type = HudProtocol.typeAt(buf, head);
        int seq = HudProtocol.seqAt(buf, head);
        int payloadLen = total - HudProtocol.HEADER_LEN - HudProtocol.CRC_LEN;
        byte[] payload = new byte[payloadLen];
        System.arraycopy(buf, head + HudProtocol.HEADER_LEN, payload, 0, payloadLen);
        out.add(new HudMessage(type, seq, payload));
        parsed++;
        head += total;
        return true;
    }

    /** 跳过帧头之前的所有噪声字节。 */
    private void skipToSof() {
        int from = head + 1;
        int found = -1;
        for (int i = from; i < size; i++) {
            if (buf[i] == HudProtocol.SOF) {
                found = i;
                break;
            }
        }
        int next = found < 0 ? size : found;
        garbage += next - head;
        head = next;
    }

    private void append(byte[] data, int offset, int length) {
        ensureCapacity(size + length);
        System.arraycopy(data, offset, buf, size, length);
        size += length;
    }

    private void ensureCapacity(int needed) {
        if (needed <= buf.length) {
            return;
        }
        int cap = buf.length;
        while (cap < needed) {
            cap <<= 1;
        }
        byte[] next = new byte[cap];
        System.arraycopy(buf, 0, next, 0, size);
        buf = next;
    }

    /** 把已消费的前缀丢掉，剩下的半帧移到开头。 */
    private void compact() {
        if (head == 0) {
            return;
        }
        int remain = size - head;
        if (remain > 0) {
            System.arraycopy(buf, head, buf, 0, remain);
        }
        size = remain;
        head = 0;
    }
}
