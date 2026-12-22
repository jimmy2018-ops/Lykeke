package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.lykeke.launcher.R;

/**
 *
 * <p>它钉住三件事：
 * <ol>
 *   <li><b>回落方向永远是「老观感」</b>：不认识的值 / 空串 / null 一律落 classic，
 *       绝不落进一个用户没见过的档位；</li>
 *   <li><b>三档的背景与尺寸互不串台</b>：方向一不许拿到方向二的资源，
 *       反之亦然（串台了就是「两个方向长得一样」，白拍一轮）；</li>
 *   <li><b>默认档与今天逐像素相同</b>：classic 的 selector 必须是既有那支
 *       {@code bg_float_ball_selector}，不许被悄悄换掉。</li>
 * </ol>
 */
public class FloatBallLookTest {

    /** 不认识的档位必须落 classic。 */
    @Test
    public void unknownValuesFallBackToClassic() {
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.normalize(-1));
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.normalize(99));
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.fromName(null));
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.fromName(""));
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.fromName("pet"));
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.fromName("classic"));
    }

    /** 大小写与空白都不该影响判定。 */
    @Test
    public void namesAreTrimmedAndCaseInsensitive() {
        assertEquals(FloatBallLook.LOOK_VOLUME, FloatBallLook.fromName("VOLUME"));
        assertEquals(FloatBallLook.LOOK_VOLUME, FloatBallLook.fromName("  volume  "));
        assertEquals(FloatBallLook.LOOK_GLOW, FloatBallLook.fromName("Glow"));
        assertEquals(FloatBallLook.LOOK_GLOW, FloatBallLook.fromName(" glow "));
    }

    /** 三档两两不同，且 normalize 不改变已知档位。 */
    @Test
    public void threeLooksAreDistinct() {
        assertEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.normalize(FloatBallLook.LOOK_CLASSIC));
        assertEquals(FloatBallLook.LOOK_VOLUME, FloatBallLook.normalize(FloatBallLook.LOOK_VOLUME));
        assertEquals(FloatBallLook.LOOK_GLOW, FloatBallLook.normalize(FloatBallLook.LOOK_GLOW));
        assertNotEquals(FloatBallLook.LOOK_VOLUME, FloatBallLook.LOOK_GLOW);
        assertNotEquals(FloatBallLook.LOOK_CLASSIC, FloatBallLook.LOOK_VOLUME);
    }

    /**
     * 方向一必须拿到方向一那支 selector，**不许**拿到现状那支——
     * 拿错了就等于方向一没做出来，实拍图与现状一模一样。
     */
    @Test
    public void volumeUsesItsOwnSelector() {
        assertEquals(R.drawable.bg_float_ball_volume_selector,
                FloatBallLook.selectorRes(FloatBallLook.LOOK_VOLUME));
        assertNotEquals(FloatBallLook.selectorRes(FloatBallLook.LOOK_CLASSIC),
                FloatBallLook.selectorRes(FloatBallLook.LOOK_VOLUME));
    }

    /** 默认档必须还是既有那支 selector（老用户观感零变化）。 */
    @Test
    public void classicKeepsTheExistingSelector() {
        assertEquals(R.drawable.bg_float_ball_selector,
                FloatBallLook.selectorRes(FloatBallLook.LOOK_CLASSIC));
    }

    /**
     * 方向二走自绘 drawable，<b>不落在 selector 那一支上</b>。
     *
     * <p>它必须是<b>抛异常</b>而不是回落到现状那支 selector：
     * 回落的后果是「方向二画出来跟现状那颗一模一样」，
     * 一轮实拍白拍，而且看不出是哪里错了。</p>
     */
    @Test
    public void glowDoesNotUseASelector() {
        try {
            int res = FloatBallLook.selectorRes(FloatBallLook.LOOK_GLOW);
            org.junit.Assert.fail("方向二竟拿到了 selector 资源 id = " + res);
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("方向二"));
        }
    }

    /** 两个方向的判别函数互斥，且对 classic 都是 false。 */
    @Test
    public void directionPredicatesAreExclusive() {
        assertTrue(FloatBallLook.isVolume(FloatBallLook.LOOK_VOLUME));
        assertFalse(FloatBallLook.isGlow(FloatBallLook.LOOK_VOLUME));
        assertTrue(FloatBallLook.isGlow(FloatBallLook.LOOK_GLOW));
        assertFalse(FloatBallLook.isVolume(FloatBallLook.LOOK_GLOW));
        assertFalse(FloatBallLook.isVolume(FloatBallLook.LOOK_CLASSIC));
        assertFalse(FloatBallLook.isGlow(FloatBallLook.LOOK_CLASSIC));
    }

    /** 未登记的档位落到 classic 之后，两个方向判别都必须为假。 */
    @Test
    public void unknownLookIsNeitherDirection() {
        assertFalse(FloatBallLook.isVolume(42));
        assertFalse(FloatBallLook.isGlow(42));
    }
}
