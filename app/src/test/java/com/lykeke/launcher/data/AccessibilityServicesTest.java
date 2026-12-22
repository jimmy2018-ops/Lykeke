package com.lykeke.launcher.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 无障碍授权判据单测（纯 JVM，只测 {@link AccessibilityServices#matches} 这个纯函数）。
 *
 * <p>为什么单测只打这一处：
 * <ul>
 *   <li>{@code matches} 是唯一有分支的纯函数，字符串格式错了就是「服务明明开着、
 *       悬浮球却永远置灰」，或反过来「服务没开、点了却什么也不发生」——
 *       两头都是真机上极难定位的静默失败；</li>
 *   <li>另外两条判据（{@code Settings.Secure} / {@code AccessibilityManager}）在 JVM 上
 *       只能读到桩返回 null，测不出东西，归真机验证。</li>
 * </ul>
 *
 * <p><b>按服务名精确匹配是硬要求</b>：本工程有两个无障碍服务，按包名兜底匹配会把
 * 「只开了抓码服务」误判成「导航服务也开了」，于是悬浮球的返回键不置灰但点了没反应。
 * 下面的跨服务用例锁的就是这一条。
 */
public class AccessibilityServicesTest {

    private static final String PKG = "com.lykeke.launcher";
    private static final String NAV = "com.lykeke.launcher.floatball.GlobalActionService";
    private static final String KEY = "com.lykeke.launcher.ui.KeyCaptureService";

    @Test
    public void shortFormIsExpandedWithPackagePrefix() {
        // 系统往 Settings 里常写省略包名的短形式
        assertTrue(AccessibilityServices.matches(PKG + "/.floatball.GlobalActionService",
                PKG, NAV));
    }

    @Test
    public void fullFormMatchesDirectly() {
        assertTrue(AccessibilityServices.matches(PKG + "/" + NAV, PKG, NAV));
    }

    @Test
    public void listedAmongOtherServices() {
        String flat = "com.android.talkback/.TalkBackService:" + PKG + "/.floatball.GlobalActionService";
        assertTrue("冒号分隔的列表里任意一条命中即算开启",
                AccessibilityServices.matches(flat, PKG, NAV));
    }

    @Test
    public void otherServiceOfSamePackageDoesNotCount() {
        // 抓码服务开着、导航服务没开：这是最危险的假阳性，必须判 false
        assertFalse("同包另一个无障碍服务不能算数，否则返回键不置灰却点了没反应",
                AccessibilityServices.matches(PKG + "/.ui.KeyCaptureService", PKG, NAV));
        assertFalse(AccessibilityServices.matches(PKG + "/" + KEY, PKG, NAV));
    }

    @Test
    public void prefixOfLongerNameDoesNotCount() {
        // 子串匹配会让 .floatball.GlobalActionService 命中 .floatball.GlobalActionService2
        assertFalse("名字相近的服务不能被子串命中",
                AccessibilityServices.matches(PKG + "/.floatball.GlobalActionService2", PKG, NAV));
    }

    @Test
    public void otherPackageDoesNotCount() {
        assertFalse("别家包名下的同名类不算",
                AccessibilityServices.matches("com.other.app/" + NAV, PKG, NAV));
    }

    @Test
    public void blankEntriesAreIgnored() {
        assertFalse(AccessibilityServices.matches("", PKG, NAV));
        assertFalse(AccessibilityServices.matches(null, PKG, NAV));
        assertFalse(AccessibilityServices.matches(PKG + "/", PKG, NAV));
        assertFalse(AccessibilityServices.matches(PKG, PKG, NAV));      // 没有斜杠
        assertFalse(AccessibilityServices.matches("/.floatball.GlobalActionService", PKG, NAV));
    }

    @Test
    public void nullArgumentsDoNotThrow() {
        assertFalse(AccessibilityServices.matches(PKG + "/" + NAV, null, NAV));
        assertFalse(AccessibilityServices.matches(PKG + "/" + NAV, PKG, null));
    }

    @Test
    public void trailingSeparatorDoesNotHideALaterEntry() {
        assertTrue("末尾带分隔符时最后一段仍要能被读到",
                AccessibilityServices.matches(PKG + "/.floatball.GlobalActionService:", PKG, NAV));
    }
}
