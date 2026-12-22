package com.lykeke.launcher.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link WidgetBindPolicy} 单测：API 19 与 API 21+ 的授权模型必须分档，不许一刀切。
 *
 * <p>派单书 D 条明确要求「按 {@code Build.VERSION.SDK_INT} 分支处理」。本类把这条要求
 * 钉成可执行的断言：同一次绑定失败，在 19 与 21 上推出的返回码可以不同。
 */
public class WidgetBindPolicyTest {

    // ---------------- 1. 绑成功一律 OK，与版本无关 ----------------

    @Test
    public void boundIsOkOnEveryVersion() {
        for (int sdk : new int[]{19, 21, 23, 26, 34}) {
            assertEquals("绑定成功在任何版本上都是 OK: " + sdk,
                    WidgetBindCode.OK, WidgetBindPolicy.outcomeOf(true, sdk, true));
            assertEquals("没有授权页也是 OK: " + sdk,
                    WidgetBindCode.OK, WidgetBindPolicy.outcomeOf(true, sdk, false));
        }
    }

    // ---------------- 2. API 21+：白名单机制，失败即需要授权 ----------------

    @Test
    public void api21AndAboveAlwaysAskForApproval() {
        for (int sdk : new int[]{21, 22, 23, 26, 29, 34}) {
            assertEquals("白名单机制下绑不上就是要授权: " + sdk,
                    WidgetBindCode.NEEDS_APPROVAL,
                    WidgetBindPolicy.outcomeOf(false, sdk, true));
            // 没有授权页也还是走授权语义：21+ 本机没有授权页属于固件裁剪，交给界面提示
            assertEquals("21+ 不受「有没有授权页」影响: " + sdk,
                    WidgetBindCode.NEEDS_APPROVAL,
                    WidgetBindPolicy.outcomeOf(false, sdk, false));
        }
    }

    // ---------------- 3. API 19：没有白名单，失败只剩「固件没给特权」 ----------------

    @Test
    public void api19WithoutApprovalPageCannotBind() {
        assertEquals("API 19 无白名单且无授权页：如实判 CANNOT_BIND，不许假装成功",
                WidgetBindCode.CANNOT_BIND, WidgetBindPolicy.outcomeOf(false, 19, false));
    }

    @Test
    public void api19WithApprovalPageAsksUser() {
        assertEquals("API 19 但固件带授权页：交给用户确认一次",
                WidgetBindCode.NEEDS_APPROVAL, WidgetBindPolicy.outcomeOf(false, 19, true));
    }

    @Test
    public void api19BoundDirectly() {
        assertEquals("API 19 作为桌面的硬前提已满足，可直接绑",
                WidgetBindCode.OK, WidgetBindPolicy.outcomeOf(true, 19, false));
    }

    // ---------------- 4. 版本边界恰好落在 21 ----------------

    @Test
    public void thresholdIsExactlyTwentyOne() {
        assertTrue("20 尚未进入白名单机制",
                WidgetBindPolicy.approvalIsTheNorm(20) == false);
        assertTrue("21 起进入白名单机制", WidgetBindPolicy.approvalIsTheNorm(21));
        assertEquals(21, WidgetBindPolicy.MIN_SDK_APPROVAL_ALWAYS);
    }

    @Test
    public void api20BehavesLike19() {
        assertEquals("20 走低版本语义：没有授权页就绑不了",
                WidgetBindCode.CANNOT_BIND, WidgetBindPolicy.outcomeOf(false, 20, false));
        assertEquals(WidgetBindCode.NEEDS_APPROVAL,
                WidgetBindPolicy.outcomeOf(false, 20, true));
    }

    // ---------------- 5. 返回码本身 ----------------

    @Test
    public void onlyOkCountsAsBound() {
        assertTrue(WidgetBindCode.isBound(WidgetBindCode.OK));
        assertFalse(WidgetBindCode.isBound(WidgetBindCode.NEEDS_APPROVAL));
        assertFalse(WidgetBindCode.isBound(WidgetBindCode.CANNOT_BIND));
        assertFalse(WidgetBindCode.isBound(WidgetBindCode.INVALID));
    }

    @Test
    public void codesAreDistinct() {
        int[] all = {WidgetBindCode.OK, WidgetBindCode.NEEDS_APPROVAL,
                WidgetBindCode.CANNOT_BIND, WidgetBindCode.INVALID};
        for (int i = 0; i < all.length; i++) {
            for (int j = i + 1; j < all.length; j++) {
                assertNotEquals("返回码不能撞值", all[i], all[j]);
            }
        }
    }
}
