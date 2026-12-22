package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.DefaultHomeState;

import org.junit.Test;

/**
 *
 * <p>派单要求「单测覆盖：默认桌面判定（是/不是/查不到三种）」。三种状态各自的意义：
 * <ul>
 *   <li>{@link DefaultHomeState#YES} —— 用户已经设好了，不必再引导；</li>
 *   <li>{@link DefaultHomeState#NO} —— 需要引导去设；</li>
 *   <li>{@link DefaultHomeState#UNKNOWN} —— 系统不让查。<b>不许当成 NO</b>：
 *       车机固件裁掉 HOME 解析时用户可能已经设好了，冲他喊「你还没设」是错的。</li>
 * </ul>
 */
public class DefaultHomeStateTest {

    private static final String SELF = "com.lykeke.launcher";

    // ---------------- 1. 三种判定 ----------------

    @Test
    public void resolvesToYesWhenTheSystemReturnsOurOwnPackage() {
        DefaultHomeState state = DefaultHomeState.of(SELF, SELF);
        assertTrue(state.isYes());
        assertFalse(state.isNo());
        assertFalse(state.isUnknown());
        assertEquals(DefaultHomeState.YES, state.state());
    }

    @Test
    public void resolvesToNoWhenAnotherLauncherIsDefault() {
        DefaultHomeState state = DefaultHomeState.of(SELF, "com.android.launcher3");
        assertTrue(state.isNo());
        assertFalse(state.isYes());
        assertFalse(state.isUnknown());
        assertEquals(DefaultHomeState.NO, state.state());
    }

    @Test
    public void resolvesToUnknownWhenNothingCanBeResolved() {
        DefaultHomeState state = DefaultHomeState.of(SELF, null);
        assertTrue(state.isUnknown());
        assertFalse("查不到不是「不是」，两个状态不许混", state.isNo());
        assertFalse(state.isYes());
        assertEquals(DefaultHomeState.UNKNOWN, state.state());
    }

    @Test
    public void blankResolvedPackageIsUnknownNotNo() {
        assertTrue(DefaultHomeState.of(SELF, "").isUnknown());
        assertTrue(DefaultHomeState.of(SELF, "   ").isUnknown());
    }

    @Test
    public void blankSelfPackageIsUnknown() {
        // 拿不到自己的包名说明调用方传错了；这时任何结论都不可信
        assertTrue(DefaultHomeState.of(null, "com.other").isUnknown());
        assertTrue(DefaultHomeState.of("", SELF).isUnknown());
        assertTrue(DefaultHomeState.of("   ", SELF).isUnknown());
    }

    @Test
    public void comparisonTrimsBothSides() {
        assertTrue(DefaultHomeState.of("  " + SELF + "  ", " " + SELF + " ").isYes());
    }

    // ---------------- 2. 要不要引导 ----------------

    @Test
    public void onlyNoTriggersGuidance() {
        assertTrue("不是默认桌面才需要引导", DefaultHomeState.no().shouldGuide());
        assertFalse("已经设好了不该再推一遍", DefaultHomeState.yes().shouldGuide());
        assertFalse("查不到时不许替用户下结论，也不引导", DefaultHomeState.unknown().shouldGuide());
    }

    // ---------------- 3. 值语义 ----------------

    @Test
    public void threeStatesAreMutuallyDistinct() {
        DefaultHomeState yes = DefaultHomeState.yes();
        DefaultHomeState no = DefaultHomeState.no();
        DefaultHomeState unknown = DefaultHomeState.unknown();
        assertNotEquals(yes, no);
        assertNotEquals(no, unknown);
        assertNotEquals(yes, unknown);
        assertEquals(yes, DefaultHomeState.yes());
        assertEquals(no, DefaultHomeState.no());
        assertEquals(unknown, DefaultHomeState.unknown());
    }

    @Test
    public void hashCodeIsStableForEqualValues() {
        assertEquals(DefaultHomeState.yes().hashCode(), DefaultHomeState.yes().hashCode());
        assertEquals(DefaultHomeState.of(SELF, SELF).hashCode(),
                DefaultHomeState.yes().hashCode());
    }

    @Test
    public void toStringIsHumanReadable() {
        String[] texts = {
                DefaultHomeState.yes().toString(),
                DefaultHomeState.no().toString(),
                DefaultHomeState.unknown().toString(),
        };
        for (String text : texts) {
            assertTrue("文案不能是空的", text != null && !text.trim().isEmpty());
            assertFalse("文案不许出现 API 字样", text.contains("API"));
        }
        assertNotEquals(texts[0], texts[1]);
        assertNotEquals(texts[1], texts[2]);
        assertNotEquals(texts[0], texts[2]);
    }
}
