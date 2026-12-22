package com.lykeke.launcher.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 入站解析单元测试。
 *
 * <p>全部是纯字节逻辑，不碰蓝牙、不碰 Android 框架，可以在模拟器与桌面 JVM 上直接跑。
 * 覆盖：单帧/多帧、逐字节喂入、粘包与半包、噪声重同步、CRC 与版本错误、
 * 超长长度字段、以及消息对象的载荷访问。
 */
public class HudInboundParserTest {

    private HudInboundParser parser;

    @Before
    public void setUp() {
        parser = new HudInboundParser();
    }

    // ---------- 基本解析 ----------

    @Test
    public void parsesSingleFrame() {
        byte[] payload = {0x01, 0x02, 0x03};
        List<HudMessage> got = parser.feed(HudProtocol.encode(HudProtocol.TYPE_LANE, 7, payload));

        assertEquals(1, got.size());
        HudMessage m = got.get(0);
        assertEquals(HudProtocol.TYPE_LANE, m.type());
        assertEquals(7, m.seq());
        assertArrayEquals(payload, m.payload());
        assertEquals(1, parser.parsedCount());
        assertEquals(0, parser.droppedCount());
        assertEquals(0, parser.pendingBytes());
    }

    @Test
    public void parsesEmptyPayloadFrame() {
        List<HudMessage> got = parser.feed(HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 1, null));

        assertEquals(1, got.size());
        assertEquals(0, got.get(0).length());
        assertEquals(HudProtocol.TYPE_HEARTBEAT, got.get(0).type());
    }

    @Test
    public void parsesMultipleFramesInOneFeed() {
        byte[] a = HudProtocol.encode(HudProtocol.TYPE_HELLO, 1, "hud".getBytes());
        byte[] b = HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 2, null);
        byte[] c = HudProtocol.encode(HudProtocol.TYPE_ACK, 3, new byte[]{0x00, 0x09});

        List<HudMessage> got = parser.feed(concat(a, b, c));

        assertEquals(3, got.size());
        assertEquals(HudProtocol.TYPE_HELLO, got.get(0).type());
        assertEquals("hud", got.get(0).text());
        assertEquals(HudProtocol.TYPE_HEARTBEAT, got.get(1).type());
        assertEquals(HudProtocol.TYPE_ACK, got.get(2).type());
        assertEquals(9, got.get(2).int16At(0));
        assertEquals(3, parser.parsedCount());
    }

    @Test
    public void parsesAcrossByteByByteFeeding() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_NAV, 42, new byte[]{5, 6, 7, 8});
        List<HudMessage> all = new ArrayList<HudMessage>();
        for (byte b : frame) {
            all.addAll(parser.feed(new byte[]{b}));
        }

        assertEquals(1, all.size());
        assertEquals(42, all.get(0).seq());
        assertArrayEquals(new byte[]{5, 6, 7, 8}, all.get(0).payload());
    }

    @Test
    public void parsesAcrossArbitraryChunkBoundaries() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_STATUS, 9, new byte[]{1, 2, 3, 4, 5});
        // 故意在帧头中间、载荷中间各切一刀
        List<HudMessage> all = new ArrayList<HudMessage>();
        all.addAll(parser.feed(frame, 0, 3));
        all.addAll(parser.feed(frame, 3, 4));
        all.addAll(parser.feed(frame, 7, frame.length - 7));

        assertEquals(1, all.size());
        assertEquals(HudProtocol.TYPE_STATUS, all.get(0).type());
    }

    @Test
    public void halfFrameIsBufferedUntilRestArrives() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[20]);
        int half = frame.length / 2;

        assertTrue(parser.feed(frame, 0, half).isEmpty());
        assertEquals(half, parser.pendingBytes());

        List<HudMessage> rest = parser.feed(frame, half, frame.length - half);
        assertEquals(1, rest.size());
        assertEquals(0, parser.pendingBytes());
    }

    // ---------- 重同步与容错 ----------

    @Test
    public void skipsLeadingNoise() {
        byte[] noise = {(byte) 0x00, (byte) 0xFF, 0x12};
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 1, null);

        List<HudMessage> got = parser.feed(concat(noise, frame));

        assertEquals(1, got.size());
        assertEquals(3, parser.garbageBytes());
    }

    @Test
    public void noiseBetweenFramesDoesNotEatNextFrame() {
        byte[] a = HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 1, null);
        byte[] b = HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 2, null);
        // 线噪里冒出一个假 SOF，后面跟一个明显不合法的长度（0xFFFF）
        byte[] junk = {(byte) 0xAA, 0x01, 0x02, 0x00, 0x00, (byte) 0xFF, (byte) 0xFF};

        List<HudMessage> got = parser.feed(concat(a, junk, b));

        assertEquals(2, got.size());
        assertEquals(1, got.get(0).seq());
        assertEquals(2, got.get(1).seq());
    }

    @Test
    public void plausibleHeaderWaitsForRestInsteadOfGivingUp() {
        // 假 SOF 后面碰巧是个合法长度：流式解析没法立刻判定是噪声，
        // 只能等够字节再靠 CRC 否决。这里验证它会等，而不是把后面的好帧吐错。
        byte[] a = HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 1, null);
        byte[] fakeHeader = {(byte) 0xAA, 0x01, 0x02, 0x00, 0x00, 0x00, 0x05};

        List<HudMessage> first = parser.feed(concat(a, fakeHeader));
        assertEquals("好帧照常产出，假帧头进入等待", 1, first.size());
        assertEquals(1, first.get(0).seq());
        assertTrue("假帧头需要的后续字节还没到，必须留在缓冲区", parser.pendingBytes() > 0);
        assertEquals(0, parser.droppedCount());
    }

    @Test
    public void rejectsFrameWithBadCrc() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[]{1, 2, 3});
        frame[frame.length - 1] ^= 0xFF;

        assertTrue(parser.feed(frame).isEmpty());
        assertEquals(1, parser.droppedCount());
        assertEquals(0, parser.parsedCount());
    }

    @Test
    public void badFrameDoesNotSwallowFollowingGoodFrame() {
        byte[] bad = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[]{1, 2, 3});
        bad[HudProtocol.HEADER_LEN] ^= 0xFF; // 破坏载荷，CRC 对不上
        byte[] good = HudProtocol.encode(HudProtocol.TYPE_LANE, 2, new byte[]{9});

        List<HudMessage> got = parser.feed(concat(bad, good));

        assertEquals(1, got.size());
        assertEquals(2, got.get(0).seq());
        assertTrue(parser.droppedCount() >= 1);
    }

    @Test
    public void rejectsFrameWithUnknownVersion() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[]{1});
        frame[HudProtocol.OFF_VERSION] = (byte) 99;

        assertTrue(parser.feed(frame).isEmpty());
        assertEquals(1, parser.droppedCount());
    }

    @Test
    public void oversizedLengthFieldIsTreatedAsNoiseNotAllocation() {
        // 伪造一个声明 60000 字节载荷的帧头：解析器不能照着申请内存
        byte[] forged = new byte[HudProtocol.HEADER_LEN];
        forged[HudProtocol.OFF_SOF] = HudProtocol.SOF;
        forged[HudProtocol.OFF_VERSION] = (byte) HudProtocol.VERSION;
        forged[HudProtocol.OFF_TYPE] = (byte) HudProtocol.TYPE_LANE;
        forged[HudProtocol.OFF_LEN] = (byte) 0xEA;
        forged[HudProtocol.OFF_LEN + 1] = 0x60;

        assertTrue(parser.feed(forged).isEmpty());
        assertEquals(0, parser.parsedCount());
        assertTrue("超长声明必须当噪声丢掉", parser.garbageBytes() > 0);
    }

    @Test
    public void truncatedFrameStaysPendingAndDoesNotParse() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[]{1, 2, 3});
        assertTrue(parser.feed(frame, 0, frame.length - 1).isEmpty());
        assertEquals(0, parser.parsedCount());
        assertTrue(parser.pendingBytes() > 0);
    }

    @Test
    public void unknownTypeStillParsesForForwardCompatibility() {
        byte[] frame = HudProtocol.encode(0x7F, 1, new byte[]{1});
        List<HudMessage> got = parser.feed(frame);

        assertEquals(1, got.size());
        assertFalse(got.get(0).isKnownType());
        assertEquals("UNKNOWN", got.get(0).typeName());
    }

    @Test
    public void resetClearsPendingBytesAndCounters() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[10]);
        parser.feed(frame, 0, 5);
        parser.reset();

        assertEquals(0, parser.pendingBytes());
        assertEquals(0, parser.parsedCount());
        assertEquals(0, parser.droppedCount());
        assertEquals(0, parser.garbageBytes());
    }

    // ---------- 入参防御 ----------

    @Test
    public void nullAndEmptyInputAreSafe() {
        assertTrue(parser.feed(null).isEmpty());
        assertTrue(parser.feed(new byte[0]).isEmpty());
        assertTrue(parser.feed(new byte[]{1, 2}, 0, 0).isEmpty());
        assertEquals(0, parser.parsedCount());
    }

    @Test
    public void outOfRangeArgumentsAreIgnored() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[]{1});
        assertTrue(parser.feed(frame, -1, 3).isEmpty());
        assertTrue(parser.feed(frame, 0, frame.length + 10).isEmpty());
        assertTrue(parser.feed(frame, frame.length, 1).isEmpty());
    }

    // ---------- HudMessage ----------

    @Test
    public void messageCopiesPayloadOnConstructionAndRead() {
        byte[] payload = {1, 2, 3};
        HudMessage m = new HudMessage(HudProtocol.TYPE_LANE, 1, payload);
        payload[0] = 99;
        assertEquals(1, m.byteAt(0));

        byte[] read = m.payload();
        read[1] = 88;
        assertEquals(2, m.byteAt(1));
    }

    @Test
    public void messageToleratesNullPayload() {
        HudMessage m = new HudMessage(HudProtocol.TYPE_HEARTBEAT, 0, null);
        assertEquals(0, m.length());
        assertEquals("", m.text());
        assertEquals(-1, m.byteAt(0));
        assertEquals(-1, m.int16At(0));
    }

    @Test
    public void messageTextStripsTrailingNulPadding() {
        byte[] raw = "hud\0\0\0".getBytes();
        HudMessage m = new HudMessage(HudProtocol.TYPE_HELLO, 1, raw);
        assertEquals("hud", m.text());
    }

    @Test
    public void messageEqualityCoversTypeSeqAndPayload() {
        byte[] p = {1, 2};
        HudMessage a = new HudMessage(HudProtocol.TYPE_LANE, 1, p);
        HudMessage b = new HudMessage(HudProtocol.TYPE_LANE, 1, p);
        HudMessage c = new HudMessage(HudProtocol.TYPE_NAV, 1, p);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertFalse(a.equals(c));
        assertNotNull(a.toString());
    }

    @Test
    public void int16AtReadsBigEndian() {
        HudMessage m = new HudMessage(HudProtocol.TYPE_ACK, 1, new byte[]{0x01, 0x02});
        assertEquals(0x0102, m.int16At(0));
        assertEquals(-1, m.int16At(1));
    }

    // ---------- HudProtocol ----------

    @Test
    public void encodeRejectsOversizedPayload() {
        try {
            HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[HudProtocol.MAX_PAYLOAD + 1]);
            org.junit.Assert.fail("超过上限的载荷必须被拒绝");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void encodedFrameHeaderMatchesConstants() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_SETTINGS, 0x1234, new byte[]{9, 9});

        assertEquals(HudProtocol.SOF, frame[HudProtocol.OFF_SOF]);
        assertEquals(HudProtocol.VERSION, frame[HudProtocol.OFF_VERSION]);
        assertEquals(HudProtocol.TYPE_SETTINGS, HudProtocol.typeAt(frame, 0));
        assertEquals(0x1234, HudProtocol.seqAt(frame, 0));
        assertEquals(2, HudProtocol.payloadLenAt(frame, 0));
        assertEquals(HudProtocol.frameLenOf(2), frame.length);
        assertTrue(HudProtocol.verify(frame, 0, frame.length));
    }

    @Test
    public void verifyRejectsWrongLengthAndOffset() {
        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[]{1});
        assertFalse(HudProtocol.verify(frame, 0, frame.length - 1));
        assertFalse(HudProtocol.verify(frame, 1, frame.length));
        assertFalse(HudProtocol.verify(null, 0, 10));
        assertFalse(HudProtocol.verify(new byte[2], 0, 2));
    }

    @Test
    public void everyDeclaredTypeHasNameAndIsKnown() {
        int[] types = {
                HudProtocol.TYPE_HELLO, HudProtocol.TYPE_HEARTBEAT, HudProtocol.TYPE_ACK,
                HudProtocol.TYPE_NACK, HudProtocol.TYPE_LANE, HudProtocol.TYPE_NAV,
                HudProtocol.TYPE_STATUS, HudProtocol.TYPE_SETTINGS
        };
        for (int type : types) {
            assertTrue("类型 " + type + " 应被识别", HudProtocol.isKnownType(type));
            assertFalse(HudProtocol.typeName(type).isEmpty());
            assertFalse("UNKNOWN".equals(HudProtocol.typeName(type)));
        }
        assertFalse(HudProtocol.isKnownType(0x7F));
        assertEquals("UNKNOWN", HudProtocol.typeName(0x7F));
    }

    // ---------- 组合场景 ----------

    @Test
    public void realisticSessionWithAckAndLaneReports() {
        // HUD 上线 → 心跳 → 确认第 3 帧 → 回传车道状态，全粘在一个读事件里
        byte[] hello = HudProtocol.encode(HudProtocol.TYPE_HELLO, 0, "hud-01".getBytes());
        byte[] beat = HudProtocol.encode(HudProtocol.TYPE_HEARTBEAT, 1, null);
        byte[] ack = HudProtocol.encode(HudProtocol.TYPE_ACK, 2, new byte[]{0x00, 0x03});
        byte[] lane = HudProtocol.encode(HudProtocol.TYPE_LANE, 3, new byte[]{0x01, 0x02, 0x03});

        List<HudMessage> got = parser.feed(concat(hello, beat, ack, lane));

        assertEquals(4, got.size());
        assertEquals("hud-01", got.get(0).text());
        assertEquals(3, got.get(2).int16At(0));
        assertEquals(3, got.get(3).length());
        assertEquals(4, parser.parsedCount());
        assertEquals(0, parser.pendingBytes());
    }

    @Test
    public void nackPayloadCarriesReasonCode() {
        byte[] nack = HudProtocol.encode(HudProtocol.TYPE_NACK, 5, new byte[]{0x00, 0x07, 0x02});
        List<HudMessage> got = parser.feed(nack);

        assertEquals(1, got.size());
        assertEquals(HudProtocol.TYPE_NACK, got.get(0).type());
        assertEquals(7, got.get(0).int16At(0));
        assertEquals(2, got.get(0).byteAt(2));
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int off = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, off, p.length);
            off += p.length;
        }
        return out;
    }
}
