package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;

import org.junit.Test;

/**
 *
 * <p><b>要钉死的东西有两件</b>：
 * <ol>
 *   <li><b>19~34 每一档的返回值</b>——包括 25/26 这条真正的界；
 *       写错一位的表现是「26+ 上浮层一个都画不出来」（系统拒绝 {@code TYPE_SYSTEM_ALERT}）；</li>
 *   <li><b>工程里不再有第八处硬写</b>——这条由 {@code OverlayWindowTypeGuardTest}
 *       扫全仓源码来钉，不在这里。</li>
 * </ol>
 *
 * <p>本类不 import {@code Build}：输入是注入的 {@code sdkInt}，与生产路径同一条。
 */
public class OverlayWindowTypeTest {

    /** 覆盖 minSdk（19）到 compileSdk（34）的每一档。 */
    private static final int LOW = 19;
    private static final int HIGH = 34;

    private static final int SYSTEM_ALERT = WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;
    private static final int APPLICATION_OVERLAY =
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

    @Test
    public void everyApiLevelFrom19To34ReturnsTheRightWindowType() {
        for (int sdk = LOW; sdk <= HIGH; sdk++) {
            int expected = sdk >= 26 ? APPLICATION_OVERLAY : SYSTEM_ALERT;
            assertEquals("API " + sdk + " 的窗口类型不对", expected, OverlayWindowType.of(sdk));
            assertEquals("API " + sdk + " 的布尔形态必须与类型一致",
                    expected, OverlayWindowType.ofApplicationOverlay(
                            OverlayWindowType.isApplicationOverlay(sdk)));
            assertEquals("API " + sdk + " 的 isApplicationOverlay 与 26 门槛不符",
                    sdk >= 26, OverlayWindowType.isApplicationOverlay(sdk));
        }
    }

    @Test
    public void theBoundaryIsExactlyTwentySix() {
        assertEquals("API 25 必须走老类型", SYSTEM_ALERT, OverlayWindowType.of(25));
        assertEquals("API 26 必须走应用覆盖层", APPLICATION_OVERLAY, OverlayWindowType.of(26));
        assertFalse(OverlayWindowType.isApplicationOverlay(25));
        assertTrue(OverlayWindowType.isApplicationOverlay(26));
    }

    @Test
    public void theTwoTypeConstantsAreActuallyDifferent() {
        // 防「两个常量恰好相等」这种让上面所有断言同时失效的幻想
        assertTrue("这两个窗口类型常量必须是不同的值", SYSTEM_ALERT != APPLICATION_OVERLAY);
    }

    @Test
    public void booleanFormMatchesTheIntegerForm() {
        assertTrue("布尔 true 必须等价于 API 26+", 
                OverlayWindowType.ofApplicationOverlay(true) == APPLICATION_OVERLAY);
        assertTrue("布尔 false 必须等价于 API 25-",
                OverlayWindowType.ofApplicationOverlay(false) == SYSTEM_ALERT);
    }

    @Test
    public void currentSdkAgreesWithItsOwnIntegerForm() {
        // ofCurrent() 只是把 Build.VERSION.SDK_INT 递进去；这条防「两处各写一套」
        assertEquals(OverlayWindowType.of(android.os.Build.VERSION.SDK_INT),
                OverlayWindowType.ofCurrent());
    }

    @Test
    public void valuesBelowAndAboveTheRangeStayPredictable() {
        // 低于下限（不会有真机）仍给老类型，高于 compileSdk 仍给新类型：
        // 纯函数不因输入越界而抛异常或返回 0
        assertEquals(SYSTEM_ALERT, OverlayWindowType.of(1));
        assertEquals(APPLICATION_OVERLAY, OverlayWindowType.of(40));
    }
}
