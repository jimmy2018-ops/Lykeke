package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.lykeke.launcher.R;

import org.junit.Test;

/**
 *
 * <p>守复审点出来的自相矛盾：<b>本机不支持时开关文字不许说状态词</b>。机制不在 / 判不出
 * 前台时按钮置灰、点了不动，盘上开关即使是开着，写「已开启」就是「一个永远点不动的按钮
 * 声称自己开着」。所以不支持一律落到「不可用」，{@code enabled} 只在支持时决定文字。
 *
 * <p>判据抽成不碰 Context 的纯选择（{@code switchTextRes}），JVM 上直接压四态组合。
 */
public class DockHideSectionBinderTest {

    /** (supported, enabled) = (true, true)：本机支持、盘上开着 → 「已开启」。 */
    @Test
    public void supportedAndEnabledShowsOn() {
        assertEquals(R.string.dock_hide_switch_on,
                DockHideSectionBinder.switchTextRes(true, true));
    }

    /** (supported, enabled) = (true, false)：本机支持、盘上关着 → 「已关闭」。 */
    @Test
    public void supportedAndDisabledShowsOff() {
        assertEquals(R.string.dock_hide_switch_off,
                DockHideSectionBinder.switchTextRes(true, false));
    }

    /** (supported, enabled) = (false, true)：本机不支持、盘上开着 → 必须落到「不可用」。 */
    @Test
    public void unsupportedWithEnabledOnNeverShowsOn() {
        int res = DockHideSectionBinder.switchTextRes(false, true);
        assertEquals(R.string.dock_hide_switch_unavailable, res);
        assertNotEquals("本机不支持时按钮点不动，不许显示「已开启」",
                R.string.dock_hide_switch_on, res);
    }

    /** (supported, enabled) = (false, false)：本机不支持、盘上关着 → 同样是「不可用」。 */
    @Test
    public void unsupportedWithDisabledOffShowsUnavailable() {
        assertEquals(R.string.dock_hide_switch_unavailable,
                DockHideSectionBinder.switchTextRes(false, false));
    }
}
