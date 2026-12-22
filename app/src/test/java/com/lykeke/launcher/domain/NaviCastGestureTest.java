package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 *
 * <p>钉住的行为：
 * <ul>
 *   <li>无通道（null / isAvailable=false）→ {@link NaviCastGesture.Outcome#UNAVAILABLE}，不调 toggle；</li>
 *   <li>开成功（before=false, after=true）→ {@link NaviCastGesture.Outcome#OPENED}；</li>
 *   <li>关成功（before=true, after=false）→ {@link NaviCastGesture.Outcome#CLOSED}；</li>
 *   <li>开失败（toggle 返回 false 且 isCasting 仍 false）→ {@link NaviCastGesture.Outcome#FAILED}；</li>
 *   <li>关失败（toggle 返回 false 且 isCasting 仍 true）→ {@link NaviCastGesture.Outcome#FAILED}；</li>
 *   <li>每次 attempt 只拨一次（toggles == 1 或 0）。</li>
 * </ul>
 */
public class NaviCastGestureTest {

    /** 记录 toggle 次数，状态由外部直接设置。 */
    private static class FakeCastSwitch implements INaviCastSwitch {
        boolean available = true;
        boolean casting;
        int toggles;

        /** 控制 toggle 执行后 casting 是否翻转：true=成功翻，false=保持原样（失败）。 */
        boolean flipOnToggle = true;

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public boolean isCasting() {
            return casting;
        }

        @Override
        public boolean toggle() {
            toggles++;
            if (flipOnToggle) {
                casting = !casting;
            }
            return casting;
        }
    }

    // ---- 无通道 ----

    @Test
    public void nullSwitchIsUnavailable() {
        assertEquals(NaviCastGesture.Outcome.UNAVAILABLE, NaviCastGesture.attempt(null));
    }

    @Test
    public void unavailableSwitchIsUnavailableAndNeverToggled() {
        FakeCastSwitch sw = new FakeCastSwitch();
        sw.available = false;

        assertEquals(NaviCastGesture.Outcome.UNAVAILABLE, NaviCastGesture.attempt(sw));
        assertEquals("无通道时一次都不许拨", 0, sw.toggles);
    }

    // ---- 开成功 ----

    @Test
    public void openSuccessReturnsOpened() {
        FakeCastSwitch sw = new FakeCastSwitch();
        sw.casting = false;
        sw.flipOnToggle = true;

        assertEquals(NaviCastGesture.Outcome.OPENED, NaviCastGesture.attempt(sw));
        assertEquals(1, sw.toggles);
    }

    // ---- 关成功 ----

    @Test
    public void closeSuccessReturnsClosed() {
        FakeCastSwitch sw = new FakeCastSwitch();
        sw.casting = true;
        sw.flipOnToggle = true;

        assertEquals(NaviCastGesture.Outcome.CLOSED, NaviCastGesture.attempt(sw));
        assertEquals(1, sw.toggles);
    }

    // ---- 开失败：toggle 执行但 isCasting 仍为 false ----

    @Test
    public void openFailureReturnsFailed() {
        FakeCastSwitch sw = new FakeCastSwitch();
        sw.casting = false;
        sw.flipOnToggle = false;   // 拨了，但仪表没响应，状态没翻

        assertEquals(NaviCastGesture.Outcome.FAILED, NaviCastGesture.attempt(sw));
        assertEquals("有通道时必须真的调了 toggle", 1, sw.toggles);
    }

    // ---- 关失败：toggle 执行但 isCasting 仍为 true ----

    @Test
    public void closeFailureReturnsFailed() {
        FakeCastSwitch sw = new FakeCastSwitch();
        sw.casting = true;
        sw.flipOnToggle = false;   // 拨了，但仪表没响应，状态没翻

        assertEquals(NaviCastGesture.Outcome.FAILED, NaviCastGesture.attempt(sw));
        assertEquals(1, sw.toggles);
    }

    /**
     * 额外覆盖：toggle 返回 false 但 isCasting 实际上翻转了（极端情形——
     * 实现返回值与实际状态不一致），此时应判成功，不能因为返回值就报 FAILED。
     *
     * <p>这正是「不看 toggle 返回值，只看前后状态」的设计动机。
     */
    @Test
    public void returnValueFalseButActuallyFlippedCountsAsSuccess() {
        INaviCastSwitch sw = new INaviCastSwitch() {
            boolean c = false;

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isCasting() {
                return c;
            }

            @Override
            public boolean toggle() {
                c = true;      // 实际翻了
                return false;  // 但返回值是 false
            }
        };

        assertEquals("实际翻了就是成功，不看返回值", NaviCastGesture.Outcome.OPENED,
                NaviCastGesture.attempt(sw));
    }
}
