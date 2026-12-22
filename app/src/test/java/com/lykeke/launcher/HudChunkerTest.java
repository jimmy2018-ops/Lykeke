package com.lykeke.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.hud.Chunker;

import org.junit.Test;

import java.util.Random;

/** HUD 下行分帧的单元测试。纯字节逻辑，不需要设备。 */
public class HudChunkerTest {

    @Test
    public void splitsIntoCeilDivFrames() {
        byte[] data = new byte[100];
        // BLE 默认 MTU 23，扣掉 8 字节帧头每帧带 15
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        assertEquals(7, frames.length);
        for (int i = 0; i < frames.length; i++) {
            // 前面几帧满载，最后一帧按剩余长度裁剪
            boolean last = (i == frames.length - 1);
            assertEquals(Chunker.HEADER_LEN + (last ? 10 : 15), frames[i].length);
        }
        assertEquals(7, Chunker.totalOf(frames[0]));
    }

    @Test
    public void exactMultipleGetsNoEmptyTailFrame() {
        byte[] data = new byte[30]; // 2 × 15
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        assertEquals(2, frames.length);
    }

    @Test
    public void emptyDataStillProducesOneFrame() {
        byte[][] frames = Chunker.split(new byte[0], Chunker.DEFAULT_MTU);
        assertEquals(1, frames.length);
        assertEquals(Chunker.HEADER_LEN, frames[0].length);
        assertEquals(0, Chunker.payloadOf(frames[0]).length);
    }

    @Test
    public void everyFrameCarriesSameTotalAndSequentialIndex() {
        byte[] data = new byte[1000];
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        int total = Chunker.totalOf(frames[0]);
        for (int i = 0; i < frames.length; i++) {
            assertEquals(i, Chunker.seqOf(frames[i]));
            assertEquals(total, Chunker.totalOf(frames[i]));
        }
    }

    @Test
    public void roundTripRebuildsOriginalBytes() {
        byte[] data = new byte[8192];
        new Random(7).nextBytes(data);

        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        Chunker.Reassembler r = new Chunker.Reassembler(frames.length);
        // accept 只在凑齐最后一帧时才返回 true
        for (int i = 0; i < frames.length - 1; i++) {
            assertFalse(r.accept(frames[i]));
        }
        assertTrue(r.accept(frames[frames.length - 1]));
        assertArrayEquals(data, r.result());
    }

    @Test
    public void roundTripHoldsForSppFrameSize() {
        byte[] data = new byte[4096];
        new Random(11).nextBytes(data);

        byte[][] frames = Chunker.split(data, 1024);
        Chunker.Reassembler r = new Chunker.Reassembler(frames.length);
        for (byte[] f : frames) {
            r.accept(f);
        }
        assertArrayEquals(data, r.result());
    }

    @Test
    public void roundTripSurvivesOutOfOrderDelivery() {
        byte[] data = new byte[2000];
        new Random(3).nextBytes(data);
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);

        // BLE 免响应写不保证顺序，乱着送也应该能拼回来
        Chunker.Reassembler r = new Chunker.Reassembler(frames.length);
        boolean last = false;
        for (int i = frames.length - 1; i >= 0; i--) {
            last = r.accept(frames[i]);
        }
        assertTrue(last);
        assertArrayEquals(data, r.result());
    }

    @Test
    public void partialDeliveryLeavesResultNull() {
        byte[] data = new byte[500];
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        Chunker.Reassembler r = new Chunker.Reassembler(frames.length);
        for (int i = 0; i < frames.length - 1; i++) {
            assertFalse(r.accept(frames[i]));
        }
        assertNull(r.result());
        assertEquals(frames.length - 1, r.received());
    }

    @Test
    public void rejectsFrameWithCorruptedPayload() {
        byte[] data = new byte[40];
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        frames[0][Chunker.HEADER_LEN] ^= 0xFF;
        assertFalse(Chunker.verify(frames[0]));

        Chunker.Reassembler r = new Chunker.Reassembler(frames.length);
        assertFalse(r.accept(frames[0]));
    }

    @Test
    public void rejectsFrameWithWrongMagic() {
        byte[] data = new byte[40];
        byte[][] frames = Chunker.split(data, Chunker.DEFAULT_MTU);
        frames[0][0] = 0x00;
        assertFalse(Chunker.verify(frames[0]));
        assertFalse(new Chunker.Reassembler(frames.length).accept(frames[0]));
    }

    @Test
    public void rejectsTooShortFrame() {
        assertFalse(Chunker.verify(new byte[3]));
        assertFalse(Chunker.verify(null));
    }

    @Test
    public void crcMatchesKnownVector() {
        // CRC-16/CCITT-FALSE 对 "123456789" 的标准校验值是 0x29B1
        byte[] d = "123456789".getBytes();
        assertEquals(0x29B1, Chunker.crc16(d, 0, d.length));
    }

    @Test
    public void payloadPerFrameSubtractsHeader() {
        assertEquals(15, Chunker.payloadPerFrame(Chunker.DEFAULT_MTU));
        assertEquals(1016, Chunker.payloadPerFrame(1024));
        // MTU 比帧头还小时不能返回负数
        assertEquals(1, Chunker.payloadPerFrame(4));
    }

    @Test
    public void oversizedPayloadIsRejectedRatherThanOverflowingSeq() {
        int tooBig = (0xFFFF + 1) * 15;
        try {
            Chunker.split(new byte[tooBig], Chunker.DEFAULT_MTU);
            org.junit.Assert.fail("超大输入应当被拒绝，而不是静默溢出帧序号");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}