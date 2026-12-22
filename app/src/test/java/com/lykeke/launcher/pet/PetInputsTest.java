package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.NowPlaying;

import org.junit.Test;

/**
 *
 * <p><b>用假时钟</b>：{@link PetInputs.Clock} 是唯一的时间来源，喂一个可推进的假时钟
 * 就能验「90 秒没动算休眠」「事件 1.5 秒后过期」，不需要真的等。
 */
public class PetInputsTest {

    /** 可手动推进的假时钟。 */
    private static final class FakeClock implements PetInputs.Clock {
        long now = 1_000L;

        @Override
        public long nowMs() {
            return now;
        }

        void advance(long ms) {
            now += ms;
        }
    }

    private FakeClock clock;
    private PetInputs inputs;

    private PetInputs newInputs() {
        clock = new FakeClock();
        inputs = new PetInputs(clock, PetStateMachine.SLEEP_AFTER_MS);
        return inputs;
    }

    @Test
    public void idleStartsAtZeroRightAfterConstruction() {
        newInputs();
        assertEquals("刚建出来就是「刚刚操作过」", 0L, inputs.idleMs());
    }

    @Test
    public void idleGrowsWithTheClockWithoutAnyTimer() {
        newInputs();
        clock.advance(3_000);
        assertEquals("没有定时器也能算出空闲时长", 3_000L, inputs.idleMs());
        clock.advance(87_000);
        assertEquals("凑满 90 秒", PetStateMachine.SLEEP_AFTER_MS, inputs.idleMs());
    }

    @Test
    public void aUserActionResetsTheIdleCounter() {
        newInputs();
        clock.advance(50_000);
        inputs.markUserAction();
        assertEquals("用户一碰就归零", 0L, inputs.idleMs());
        clock.advance(1_000);
        assertEquals(1_000L, inputs.idleMs());
    }

    @Test
    public void eventsAreAbsentByDefault() {
        newInputs();
        assertFalse("从没标记过就没有事件", inputs.hasEvent());
    }

    @Test
    public void anEventIsPresentRightAfterMarking() {
        newInputs();
        inputs.markEvent();
        assertTrue("刚标记就有事件", inputs.hasEvent());
    }

    @Test
    public void anEventExpiresAfterItsFlashWindow() {
        newInputs();
        inputs.markEvent();
        clock.advance(PetInputs.EVENT_FLASH_MS - 1);
        assertTrue("有效期最后一毫秒还算数", inputs.hasEvent());
        clock.advance(2);
        assertFalse("过了有效期就不算数了", inputs.hasEvent());
    }

    @Test
    public void playingComesFromTheSnapshotNotFromAPoll() {
        newInputs();
        assertFalse("默认没在播", inputs.isPlaying());
        inputs.onPlayingChanged(new NowPlaying("com.tencent.qqmusic", "歌名", "歌手", "专辑",
                Boolean.TRUE, 1L));
        assertTrue("推了一次快照就该读到在播", inputs.isPlaying());
    }

    @Test
    public void invalidOrPausedNowPlayingIsNotPlaying() {
        newInputs();
        inputs.onPlayingChanged(null);
        assertFalse("null 不算在播", inputs.isPlaying());
        inputs.onPlayingChanged(new NowPlaying("com.tencent.qqmusic", "", "", "",
                Boolean.TRUE, 1L));
        assertFalse("无效曲目（没有歌名）不算在播", inputs.isPlaying());
        inputs.onPlayingChanged(new NowPlaying("com.tencent.qqmusic", "歌名", "歌手", "专辑",
                Boolean.FALSE, 1L));
        assertFalse("明确暂停不算在播", inputs.isPlaying());
        inputs.onPlayingChanged(new NowPlaying("com.tencent.qqmusic", "歌名", "歌手", "专辑",
                null, 1L));
        assertFalse("播放态未知时按没在播处理（宁可不兴奋）", inputs.isPlaying());
    }

    @Test
    public void theDrivingSignalIsAlwaysFalseBecauseThereIsNoSource() {
        newInputs();
        assertFalse("本工程没有车速信号源：行驶态如实恒 false，不编假判断",
                inputs.isDriving());
        clock.advance(3_600_000);
        assertFalse("过一小时也还是 false（它本来就是常量）", inputs.isDriving());
    }

    @Test
    public void theSleepThresholdFlowsFromTheStateMachine() {
        newInputs();
        assertEquals("门槛必须与状态机同一份，不得各写一个数",
                PetStateMachine.SLEEP_AFTER_MS, inputs.sleepAfterMs());
    }

    @Test
    public void nullClockFallsBackToTheSystemClockInsteadOfCrashing() {
        PetInputs safe = new PetInputs(null, PetStateMachine.SLEEP_AFTER_MS);
        assertTrue("null 时钟也必须给出非负的空闲时长", safe.idleMs() >= 0L);
    }
}
