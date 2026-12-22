package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.lykeke.launcher.R;

import org.junit.Test;

/**
 *
 * <p>守复审点出来的「说错话」：<b>「本机不支持」的原因三档分流</b>——有能力门权限却写不进去 /
 * 缺的是用户能自己放行的 appop / 缺的是平台签名级权限，三句不能混。把「用户自己能放行」
 * 说成「只能改签名」，是把能解决的事说成解决不了。
 *
 * <p>判据抽成不碰 Context 的纯选择（{@code reasonKind} / {@code reasonRes}），
 * 于是不需要 Robolectric、不需要真 Context，JVM 上直接压组合。
 */
public class StatusBarHideSectionBinderTest {

    // ---------------- 「本机不支持」的原因三档 ----------------

    /** 缺的是用户能自己放行的 appop ⇒ 给可执行的指引，不是「平台签名缺失」。 */
    @Test
    public void appopGrantableUsesTheGuideCopy() {
        assertEquals(StatusBarHideSectionBinder.ReasonKind.WRITE_SETTINGS_APPOP,
                StatusBarHideSectionBinder.reasonKind(false, true));
        assertEquals(R.string.status_hide_reason_write_settings,
                StatusBarHideSectionBinder.reasonRes(
                        StatusBarHideSectionBinder.ReasonKind.WRITE_SETTINGS_APPOP));
    }

    /** 真不可授予 ⇒ 才用平台签名缺失那句（公共文案，不在本地图里）。 */
    @Test
    public void trulyNotGrantableUsesTheSecureSettingsCopy() {
        assertEquals(StatusBarHideSectionBinder.ReasonKind.SECURE_SETTINGS,
                StatusBarHideSectionBinder.reasonKind(false, false));
        assertEquals("平台签名缺失那句走能力门，不是本地图资源",
                0, StatusBarHideSectionBinder.reasonRes(
                        StatusBarHideSectionBinder.ReasonKind.SECURE_SETTINGS));
    }

    /** 有权限但系统不吃这个键 ⇒ 既有「这套系统没有接受这条设置」。 */
    @Test
    public void privilegedButRejectedUsesTheRejectedCopy() {
        assertEquals(StatusBarHideSectionBinder.ReasonKind.REJECTED,
                StatusBarHideSectionBinder.reasonKind(true, true));
        assertEquals(StatusBarHideSectionBinder.ReasonKind.REJECTED,
                StatusBarHideSectionBinder.reasonKind(true, false));
        assertEquals(R.string.status_hide_reason_rejected,
                StatusBarHideSectionBinder.reasonRes(
                        StatusBarHideSectionBinder.ReasonKind.REJECTED));
    }

    // ---------------- 门关时开关文字不显示状态词 ----------------

    /** (open, enabled) = (true, true)：门开、盘上开着 → 「已开启」。 */
    @Test
    public void openAndEnabledShowsOn() {
        assertEquals(R.string.status_hide_switch_on,
                StatusBarHideSectionBinder.switchTextRes(true, true));
    }

    /** (open, enabled) = (true, false)：门开、盘上关着 → 「已关闭」。 */
    @Test
    public void openAndDisabledShowsOff() {
        assertEquals(R.string.status_hide_switch_off,
                StatusBarHideSectionBinder.switchTextRes(true, false));
    }

    /** (open, enabled) = (false, true)：门关、盘上开着 → 必须落到「不可用」，不显示「已开启」。 */
    @Test
    public void closedDoorWithEnabledOnNeverShowsOn() {
        int res = StatusBarHideSectionBinder.switchTextRes(false, true);
        assertEquals(R.string.status_hide_switch_unavailable, res);
        assertNotEquals("门关时按钮点不动，不许显示「已开启」",
                R.string.status_hide_switch_on, res);
    }

    /** (open, enabled) = (false, false)：门关、盘上关着 → 同样是「不可用」。 */
    @Test
    public void closedDoorWithDisabledOffShowsUnavailable() {
        assertEquals(R.string.status_hide_switch_unavailable,
                StatusBarHideSectionBinder.switchTextRes(false, false));
    }
}
