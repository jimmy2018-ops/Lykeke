package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>守的是缺陷 1</b>：上一版把下发值写死 {@code 0}，而确认框承诺「写回它现在的值
 * （等于什么都不改）」。空调开着时用户点一下，车上的空调<b>真的被关掉</b>。
 * 那条错误当时还有一条单测把它固化成「预期行为」（断言 {@code Boolean.FALSE}）。
 *
 * <p>所以本类的核心用例是 {@link #writesBackTheCurrentValueWhenItIsTrue()}：
 * 当前值取 {@code true}，断言下发的就是 {@code true}。写死 0 一回来立刻红。
 */
public class ProbeWriteStepsTest {

    @Test
    public void writesBackTheCurrentValueWhenItIsTrue() {
        FakePort port = new FakePort();
        port.parked = true;
        port.current = Integer.valueOf(1);

        ProbeWriteSteps.Result result = ProbeWriteSteps.run(port, null);

        assertEquals(ProbeWriteSteps.Outcome.DONE, result.outcome);
        assertEquals("空调开着时必须写回 1，不许写死 0 —— 写 0 就是替用户把空调关掉",
                1, result.written);
        assertEquals("交给写通路的值必须与读到的当前值一致", 1, port.lastWritten);
        assertEquals(1, port.writes);
    }

    @Test
    public void writesBackTheCurrentValueWhenItIsFalse() {
        FakePort port = new FakePort();
        port.parked = true;
        port.current = Integer.valueOf(0);

        ProbeWriteSteps.Result result = ProbeWriteSteps.run(port, null);

        assertEquals(ProbeWriteSteps.Outcome.DONE, result.outcome);
        assertEquals("关着时写回 0：值与当前状态一致", 0, port.lastWritten);
    }

    @Test
    public void noCurrentValueMeansNoWriteAtAll() {
        FakePort port = new FakePort();
        port.parked = true;
        port.current = null;

        ProbeWriteSteps.Result result = ProbeWriteSteps.run(port, null);

        assertEquals("读不到车上此刻的真值就整步放弃，宁可测不出",
                ProbeWriteSteps.Outcome.NO_CURRENT, result.outcome);
        assertEquals("一步也不许写", 0, port.writes);
    }

    @Test
    public void notParkedMeansNoWriteAndNoRead() {
        FakePort port = new FakePort();
        port.parked = false;
        port.current = Integer.valueOf(1);

        ProbeWriteSteps.Result result = ProbeWriteSteps.run(port, null);

        assertEquals(ProbeWriteSteps.Outcome.NOT_PARKED, result.outcome);
        assertEquals("行驶状态未知时一次也不许碰车控", 0, port.writes);
        assertEquals("连读都不该发生：先判驻车再取值", 0, port.reads);
    }

    @Test
    public void rejectionIsReportedWithTheOriginalReason() {
        FakePort port = new FakePort();
        port.parked = true;
        port.current = Integer.valueOf(1);
        port.failure = "写通路未开启：找不到写方法：power";

        ProbeWriteSteps.Result result = ProbeWriteSteps.run(port, null);

        assertEquals(ProbeWriteSteps.Outcome.FAILED, result.outcome);
        assertTrue("原因要原样带出来，不另造措辞：" + result.reason,
                result.reason.contains("写通路未开启"));
        assertEquals("失败也算走到了写这一步", 1, port.writes);
    }

    @Test
    public void missingPortFailsWithoutTouchingAnything() {
        ProbeWriteSteps.Result result = ProbeWriteSteps.run(null, null);

        assertEquals(ProbeWriteSteps.Outcome.FAILED, result.outcome);
        assertEquals(ProbeWriteSteps.NO_PORT, result.reason);
    }

    @Test
    public void runningNoticeHappensAfterTheValueIsKnown() {
        FakePort port = new FakePort();
        port.parked = true;
        port.current = Integer.valueOf(1);
        final boolean[] noticed = {false};

        ProbeWriteSteps.run(port, new Runnable() {
            @Override
            public void run() {
                noticed[0] = true;
            }
        });

        assertTrue("「正在写一次…」只在真的要走写那一步时才回述", noticed[0]);
    }

    @Test
    public void runningNoticeIsSkippedWhenThereIsNothingToWrite() {
        FakePort port = new FakePort();
        port.parked = true;
        port.current = null;
        final boolean[] noticed = {false};

        ProbeWriteSteps.run(port, new Runnable() {
            @Override
            public void run() {
                noticed[0] = true;
            }
        });

        assertFalse("没走到写那一步就不许回述「正在写」", noticed[0]);
    }

    /** 假出口：记下读了几次、写了几次、最后写的是什么值。 */
    private static final class FakePort implements IHvacWritePort {

        boolean parked;
        Integer current;
        String failure;
        int reads;
        int writes;
        int lastWritten;

        @Override
        public int probeField() {
            return 4;
        }

        @Override
        public Integer currentPowerValue() {
            reads++;
            return current;
        }

        @Override
        public boolean staticReady() {
            return true;
        }

        @Override
        public boolean parked() {
            return parked;
        }

        @Override
        public String writeBack(int power) {
            writes++;
            lastWritten = power;
            return failure;
        }
    }
}
