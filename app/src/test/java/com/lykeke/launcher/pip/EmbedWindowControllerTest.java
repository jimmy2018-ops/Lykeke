package com.lykeke.launcher.pip;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 *
 * 零生产消费」——本类自己持有 {@code MIN_SDK = 26} 并直接比 {@code SDK_INT}，
 * 把该用门的判定内联写了一遍。改走门之后，纯函数的入参从「系统版本号」
 * 变成「能力门放不放行」，因此这里的用例也跟着改：
 * <ul>
 *   <li>版本那一档的正确性<b>移到能力门自己的单测</b>（{@code CapabilityGateTest}
 *       已覆盖 API 19 / 21 / 23 / 25 / 26 边界），本类不再重复验版本数字；</li>
 *   <li>本类只验<b>两个布尔怎么合成结论</b>——门放行但没开多窗口、门不放行但开了多窗口、
 *       两者都行、两者都不行，以及各自的理由码。</li>
 * </ul>
 *
 * <p><b>为什么矩形换算测 {@code int[]} 而不是 {@code Rect}</b>：
 * 本工程的 JVM 单测跑在 {@code android.jar} 的桩实现上（{@code returnDefaultValues = true}），
 * {@code Rect} 的构造器与 {@code equals} 都是空壳，任何断言都过不了。
 * 因此算术本体放在纯 {@code int[]} 的 {@code clamp} 里，真机上的 {@code Rect} 只包一层壳。
 */
public class EmbedWindowControllerTest {

    // ---------------- 1. 能嵌判定（门 + freeform 两条件） ----------------

    /** 门不放行（低版本车机）：一律不能嵌，理由必须是「版本太低」。 */
    @Test
    public void gateClosedCannotEmbed() {
        assertFalse("能力门 5 不放行时不能嵌——setLaunchBounds 根本不存在",
                EmbedWindowController.canEmbed(false, true));
        assertEquals("门不放行要给版本理由",
                IEmbedWindowController.REASON_LOW_SDK,
                EmbedWindowController.reasonOf(false, true));
    }

    /** 门放行但本车机没开放多窗口：不能嵌，理由必须是「没开放多窗口」。 */
    @Test
    public void gateOpenWithoutFreeformCannotEmbed() {
        assertFalse("系统装的时候就把多窗口裁掉了，传 bounds 也会被忽略",
                EmbedWindowController.canEmbed(true, false));
        assertEquals("门放行但没特性：说「没开放多窗口」而不是「版本太低」",
                IEmbedWindowController.REASON_NO_FREEFORM,
                EmbedWindowController.reasonOf(true, false));
    }

    /** 两条都满足：能嵌，理由为空串。 */
    @Test
    public void gateOpenAndFreeformAvailableCanEmbed() {
        assertTrue(EmbedWindowController.canEmbed(true, true));
        assertEquals("能嵌时理由为空串", "", EmbedWindowController.reasonOf(true, true));
    }

    /** 两条都不满足：判不能嵌，且理由优先说「版本」——那是更根本的那一条。 */
    @Test
    public void bothClosedPrefersTheVersionReason() {
        assertFalse(EmbedWindowController.canEmbed(false, false));
        assertEquals("两条都不满足时先说版本：升级都升不上去，多窗口就更不用谈",
                IEmbedWindowController.REASON_LOW_SDK,
                EmbedWindowController.reasonOf(false, false));
    }

    // ---------------- 2. 门与版本的一致性（钉住「改走门之后没换语义」） ----------------

    /**
     * 门 5 在 API 26 起放行、25 及以下不放行——本类的判定强度一个字没降。
     *
     * <p>这条用例是把「原先内联在 {@code MIN_SDK} 上的语义」迁到能力门上之后留下的护栏：
     * 哪天有人在能力门里把 {@code FEATURE_APP_WIDGET} 的门槛改错，本类会立刻跟着错，
     * 而这条用例会先在能力门这一侧报出来。
     */
    @Test
    public void capabilityGateFiveMatchesTheDocumentedBoundary() {
        assertFalse("API 25 上 setLaunchBounds 还不存在",
                CapabilityGate.forTest(25).can(ICapabilityGate.FEATURE_APP_WIDGET));
        assertTrue("API 26 起 setLaunchBounds 是公开方法",
                CapabilityGate.forTest(26).can(ICapabilityGate.FEATURE_APP_WIDGET));
        assertTrue("API 28 车机必须真能用（用户需求）",
                CapabilityGate.forTest(28).can(ICapabilityGate.FEATURE_APP_WIDGET));
    }

    // ---------------- 3. 卡片矩形换算（纯 int[]） ----------------

    @Test
    public void cardRectInsideScreenIsUntouched() {
        assertArrayEquals("卡在屏内就该原样交出去",
                new int[]{14, 245, 507, 498},
                EmbedWindowController.clamp(new int[]{14, 245, 507, 498}, 1024, 600));
    }

    @Test
    public void cardRectBeyondRightEdgeIsPulledBack() {
        int[] clamped = EmbedWindowController.clamp(new int[]{900, 300, 1400, 560}, 1024, 600);

        assertEquals("右边缘不能出屏", 1024, clamped[2]);
        assertEquals("宽度保持（屏内放得下）", 500, clamped[2] - clamped[0]);
        assertEquals("左边缘被拉回来", 524, clamped[0]);
    }

    @Test
    public void cardRectBeyondBottomEdgeIsPulledUp() {
        int[] clamped = EmbedWindowController.clamp(new int[]{10, 500, 500, 900}, 1024, 600);

        assertEquals(600, clamped[3]);
        assertEquals(400, clamped[3] - clamped[1]);
        assertEquals(200, clamped[1]);
    }

    @Test
    public void negativeOriginIsPulledToZero() {
        int[] clamped = EmbedWindowController.clamp(new int[]{-50, -20, 450, 380}, 1024, 600);

        assertEquals("左边缘不能为负", 0, clamped[0]);
        assertEquals("上边缘不能为负", 0, clamped[1]);
    }

    @Test
    public void oversizedCardIsCroppedToScreen() {
        int[] clamped = EmbedWindowController.clamp(new int[]{0, 0, 2000, 1200}, 1024, 600);

        assertEquals("比屏幕大的卡按屏宽裁", 1024, clamped[2] - clamped[0]);
        assertEquals("比屏幕大的卡按屏高裁", 600, clamped[3] - clamped[1]);
    }

    @Test
    public void degenerateInputIsReturnedAsIs() {
        assertArrayEquals("空矩形原样返回，由调用方判非正宽高",
                new int[]{0, 0, 0, 0},
                EmbedWindowController.clamp(new int[]{0, 0, 0, 0}, 1024, 600));
        assertArrayEquals("屏幕尺寸非法时不做换算",
                new int[]{14, 245, 507, 498},
                EmbedWindowController.clamp(new int[]{14, 245, 507, 498}, 0, 0));
        assertArrayEquals("倒过来的矩形也原样返回",
                new int[]{500, 400, 100, 100},
                EmbedWindowController.clamp(new int[]{500, 400, 100, 100}, 1024, 600));
    }

    // ---------------- 4. 常量口径 ----------------

    @Test
    public void freeformFeatureNameMatchesThePlatformConstant() {
        assertEquals("自由窗口特性名与 PackageManager 的公开常量值一致",
                "android.software.freeform_window_management",
                EmbedWindowController.FEATURE_FREEFORM);
    }
}
