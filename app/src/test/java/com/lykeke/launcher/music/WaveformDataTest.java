package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>压的是验收点名的三件事，外加两条这条实现自己必须守住的性格：
 * <ol>
 *   <li><b>波形数据生成</b>：形状与取值范围合法，同一进度一定得到同一组柱子（可复现）；</li>
 *   <li><b>暂停态</b>：收敛到静止底线并停住，不再随进度变；</li>
 *   <li><b>降级</b>：静止底线仍在合法区间内（减少动画时画的就是它）；</li>
 *   <li>柱子随进度真的变化（不是一张静止图）；</li>
 *   <li>入参为 null / 负数 / 超长数组都不崩。</li>
 * </ol>
 *
 * <p>不测 {@link MusicWaveView} 本身：JVM 上没有 Canvas，也没有真窗口。
 * 视图那一层能测的是「暂停时不再排帧」，那需要 Android 运行时，属设备验证范围。
 */
public class WaveformDataTest {

    private float[] buf() {
        return new float[WaveformData.BAR_COUNT];
    }

    // ---------------- 1. 数据生成 ----------------

    @Test
    public void generatesExactlyOneLevelPerBar() {
        float[] out = buf();
        assertEquals(WaveformData.BAR_COUNT, WaveformData.generate(1234L, out));
        for (float level : out) {
            assertTrue("每根柱子都必须落在 0~1：" + level, level >= 0f && level <= 1f);
        }
    }

    @Test
    public void everyLevelStaysAboveTheFloor() {
        float[] out = buf();
        for (long position = 0; position < 12000L; position += 137L) {
            WaveformData.generate(position, out);
            for (float level : out) {
                assertTrue("柱子不许塌到 0（那看起来像没在播）：" + level,
                        level >= WaveformData.restLevel());
            }
        }
    }

    @Test
    public void samePositionGivesTheSameShape() {
        float[] first = buf();
        float[] second = buf();
        WaveformData.generate(4321L, first);
        WaveformData.generate(4321L, second);
        for (int i = 0; i < WaveformData.BAR_COUNT; i++) {
            assertEquals("同一进度必须可复现（否则单测压不住）", first[i], second[i], 0.0001f);
        }
    }

    @Test
    public void shapeActuallyChangesWithPosition() {
        float[] first = buf();
        float[] second = buf();
        WaveformData.generate(0L, first);
        WaveformData.generate(1700L, second);
        boolean moved = false;
        for (int i = 0; i < WaveformData.BAR_COUNT; i++) {
            if (Math.abs(first[i] - second[i]) > 0.01f) {
                moved = true;
                break;
            }
        }
        assertTrue("波形必须随播放位置变化，不能是一张静止图", moved);
    }

    @Test
    public void neighbouringBarsDifferSoItLooksLikeAWave() {
        float[] out = buf();
        WaveformData.generate(2500L, out);
        int differing = 0;
        for (int i = 1; i < out.length; i++) {
            if (Math.abs(out[i] - out[i - 1]) > 0.005f) {
                differing++;
            }
        }
        assertTrue("柱子之间必须有高差，否则画出来是一条平框",
                differing > out.length / 2);
    }

    @Test
    public void levelAtIsPureAndStable() {
        float value = WaveformData.levelAt(5, 3.5d);
        assertEquals(value, WaveformData.levelAt(5, 3.5d), 0f);
        assertNotEquals("不同下标必须错开相位",
                WaveformData.levelAt(5, 3.5d), WaveformData.levelAt(6, 3.5d), 0.0001f);
    }

    // ---------------- 2. 暂停态 ----------------

    @Test
    public void decayBringsEveryBarToRest() {
        float[] out = buf();
        WaveformData.generate(9000L, out);
        WaveformData.decay(out, 20);
        for (float level : out) {
            assertEquals("收敛到底只留下静止底线", WaveformData.restLevel(), level, 0.0001f);
        }
    }

    @Test
    public void decayIsMonotonicTowardsRest() {
        float[] out = buf();
        WaveformData.generate(9000L, out);
        float[] before = out.clone();
        WaveformData.decay(out, 1);
        for (int i = 0; i < out.length; i++) {
            float rest = WaveformData.restLevel();
            float distanceBefore = Math.abs(before[i] - rest);
            float distanceAfter = Math.abs(out[i] - rest);
            assertTrue("每一步都必须更靠近静止值，不许反向弹",
                    distanceAfter <= distanceBefore + 0.0001f);
        }
    }

    @Test
    public void zeroStepsLeavesTheArrayUntouched() {
        float[] out = buf();
        WaveformData.generate(9000L, out);
        float[] before = out.clone();
        WaveformData.decay(out, 0);
        for (int i = 0; i < out.length; i++) {
            assertEquals(before[i], out[i], 0f);
        }
    }

    @Test
    public void restFillsTheStaticLevel() {
        float[] out = buf();
        WaveformData.rest(out);
        for (float level : out) {
            assertEquals(WaveformData.restLevel(), level, 0f);
        }
    }

    // ---------------- 3. 降级与边界 ----------------

    @Test
    public void staticLevelIsStillWithinTheDrawableBand() {
        float rest = WaveformData.restLevel();
        assertTrue("静止波形必须留在 0~1 内，减少动画时就画它：" + rest,
                rest > 0f && rest < 1f);
    }

    @Test
    public void nullAndEmptyBuffersAreSafe() {
        assertEquals(0, WaveformData.generate(100L, null));
        assertEquals(0, WaveformData.generate(100L, new float[0]));
        WaveformData.decay(null, 3);
        WaveformData.rest(null);
    }

    @Test
    public void negativePositionIsTreatedAsZero() {
        float[] negative = buf();
        float[] zero = buf();
        WaveformData.generate(-5000L, negative);
        WaveformData.generate(0L, zero);
        for (int i = 0; i < WaveformData.BAR_COUNT; i++) {
            assertEquals(zero[i], negative[i], 0f);
        }
    }

    @Test
    public void shortBufferOnlyFillsWhatFits() {
        float[] small = new float[4];
        assertEquals(4, WaveformData.generate(1000L, small));
        for (float level : small) {
            assertFalse(Float.isNaN(level));
        }
    }
}
