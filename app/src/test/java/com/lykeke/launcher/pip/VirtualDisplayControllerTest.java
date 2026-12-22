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
 * <p><b>这一组用例真正守的是什么</b>：{@code VirtualDisplay} 是系统级资源，忘了
 * {@code release()} 它不会自己消失，直到进程死。而「建屏成功但随后失败」「surface 被销毁」
 * 「服务被系统杀掉」这三条路径在真机上极难复现——它们恰恰是最容易漏 release 的地方。
 * 用假宿主在这里跑一遍，就能把「哪条路漏了释放」变成可断言的结论。
 *
 * <p><b>假宿主为什么能替掉平台层</b>：{@link IVirtualDisplayHost} 接口上一个 Android 类型
 * 都没有（屏用整数、尺寸用整数、触摸用三个整数），所以 JVM 上能直接实现它。
 */
public class VirtualDisplayControllerTest {

    // ---------------- 1. 判定：三道关 ----------------

    /** 门不放行（API 20）：判不能嵌，理由是「建不了屏」。 */
    @Test
    public void api20CannotEmbed() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 20, "com.example.navi");

        assertFalse(controller.canEmbed());
        assertEquals(IVirtualDisplayController.REASON_NO_VIRTUAL_DISPLAY, controller.reasonOf());
        assertEquals("21 以下必须落在最低档", VirtualDisplayTier.TIER_UNSUPPORTED,
                controller.tier());
    }

    /** 门放行但只到 21~25：判不能嵌，理由是「装不进别的应用」。 */
    @Test
    public void api21To25CannotEmbedForeignApp() {
        for (int sdk = 21; sdk <= 25; sdk++) {
            VirtualDisplayController controller =
                    controllerAt(new FakeHost(), sdk, "com.example.navi");
            assertFalse("API " + sdk + " 上装不进他 App", controller.canEmbed());
            assertEquals("API " + sdk + " 的理由必须是「装不进」",
                    IVirtualDisplayController.REASON_CANNOT_EMBED_APP, controller.reasonOf());
            assertEquals(VirtualDisplayTier.TIER_SELF_CONTENT, controller.tier());
        }
    }

    /** 26+ 且配了目标：判能嵌。 */
    @Test
    public void api26WithTargetCanEmbed() {
        VirtualDisplayController controller =
                controllerAt(new FakeHost(), 26, "com.example.navi");

        assertTrue(controller.canEmbed());
        assertEquals("", controller.reasonOf());
        assertEquals(VirtualDisplayTier.TIER_FOREIGN_APP, controller.tier());
    }

    /** 26+ 但没配目标：判不能嵌，理由是「还没选应用」（与「这台车不行」分开）。 */
    @Test
    public void noTargetIsADifferentReason() {
        VirtualDisplayController controller = controllerAt(new FakeHost(), 26, "");

        assertFalse(controller.canEmbed());
        assertEquals(IVirtualDisplayController.REASON_NO_TARGET, controller.reasonOf());
    }

    /** 宿主或能力门没注入：一律判不能嵌（宁可置灰也不误放行）。 */
    @Test
    public void missingDependenciesRefuseToEmbed() {
        assertFalse(VirtualDisplayController.attach(null, CapabilityGate.forTest(28), "a.b").canEmbed());
        assertFalse(VirtualDisplayController.attach(new FakeHost(), null, "a.b").canEmbed());
        assertFalse(VirtualDisplayController.attach(new FakeHost(), CapabilityGate.forTest(28), null)
                .canEmbed());
    }

    // ---------------- 2. 建屏与释放 ----------------

    /** 建屏成功：宿主收到 create + launch，屏处于 active。 */
    @Test
    public void successfulEmbedCreatesAndLaunches() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");

        assertTrue(controller.embed(500, 260));
        assertTrue(controller.isActive());
        assertEquals(1, host.createCount);
        assertEquals("com.example.navi", host.launchedPackage);
        assertArrayEquals(new int[]{500, 260}, controller.displaySize());
    }

    /** 建屏失败：宿主不会收到 launch，控制器判不 active，且<b>已经尝试释放</b>。 */
    @Test
    public void createFailureReleasesAndReportsFalse() {
        FakeHost host = new FakeHost();
        host.createSucceeds = false;
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");

        assertFalse(controller.embed(500, 260));
        assertFalse(controller.isActive());
        assertEquals("建屏失败不该再起应用", 0, host.launchCount);
        assertTrue("建屏失败也必须把收尾调下去（平台层承诺不留残骸）", host.releaseCount >= 1);
    }

    /** 屏建出来了但目标应用起不来：必须把屏收掉（否则泄漏一块没人用的合成目标）。 */
    @Test
    public void launchFailureReleasesTheDisplay() {
        FakeHost host = new FakeHost();
        host.launchSucceeds = false;
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");

        assertFalse(controller.embed(500, 260));
        assertFalse("起不来就不能让屏留着", controller.isActive());
        assertTrue(host.releaseCount >= 1);
    }

    /** 尺寸非法：不建屏（建了再释放是最容易漏 release 的写法）。 */
    @Test
    public void badSizeNeverTouchesTheHost() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");

        assertFalse(controller.embed(0, 260));
        assertFalse(controller.embed(500, -1));
        assertEquals("尺寸不合法时一次都不该碰平台", 0, host.createCount);
    }

    /** 重复 embed 不重建：只改尺寸（重建会让内嵌应用回到桌面）。 */
    @Test
    public void repeatedEmbedResizesInsteadOfRecreating() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");

        assertTrue(controller.embed(500, 260));
        assertTrue(controller.embed(600, 300));
        assertEquals("只该建一次屏", 1, host.createCount);
        assertEquals("第二次走 resize", 1, host.resizeCount);
        assertArrayEquals(new int[]{600, 300}, controller.displaySize());
    }

    /** release 幂等：连调三次不抛、宿主只真放一次。 */
    @Test
    public void releaseIsIdempotent() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);

        controller.release();
        controller.release();
        controller.release();

        assertFalse(controller.isActive());
        assertEquals("重复释放只能是空操作（只该真的拆一次屏）", 1, host.activeReleaseCount);
        assertTrue("但每次都要把调用转下去——平台侧自己保证幂等", host.releaseCount >= 1);
    }

    /** 释放后尺寸与触摸状态全部归零（下次是完全新的一轮）。 */
    @Test
    public void releaseClearsInternalState() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(500, 260);
        controller.injectTouch(IVirtualDisplayController.ACTION_DOWN, 10, 10);

        controller.release();

        assertArrayEquals(new int[]{0, 0}, controller.displaySize());
        assertArrayEquals(new int[]{0, 0}, controller.touchPoint());
        assertFalse(controller.isPressing());
    }

    /** 宿主 release 抛异常时控制器不跟着炸（服务销毁路径上不许崩）。 */
    @Test
    public void hostReleaseFailureIsSwallowed() {
        FakeHost host = new FakeHost();
        host.releaseThrows = true;
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);

        controller.release();

        assertFalse(controller.isActive());
    }

    // ---------------- 3. 触摸注入 ----------------

    /** 按下 → 移动 → 抬起：三次注入，坐标按比例换算。 */
    @Test
    public void touchSequenceIsInjectedWithMappedCoordinates() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(250, 130);        // 视图是虚拟屏的一半

        assertTrue(controller.injectTouch(IVirtualDisplayController.ACTION_DOWN, 25f, 13f));
        assertTrue(controller.injectTouch(IVirtualDisplayController.ACTION_MOVE, 50f, 26f));
        assertTrue(controller.injectTouch(IVirtualDisplayController.ACTION_UP, 75f, 39f));

        assertEquals(3, host.injectCount);
        assertArrayEquals(new int[]{150, 78}, controller.touchPoint());
    }

    /** 按下点在画面外：不注入，也不进入按下态。 */
    @Test
    public void downOutsideTheViewIsNotInjected() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(250, 130);

        assertFalse(controller.injectTouch(IVirtualDisplayController.ACTION_DOWN, 300f, 10f));
        assertEquals(0, host.injectCount);
        assertFalse(controller.isPressing());
    }

    /** 没按下就来的移动：丢弃（触摸不是从我们这里开始的）。 */
    @Test
    public void moveWithoutDownIsDropped() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(250, 130);

        assertFalse(controller.injectTouch(IVirtualDisplayController.ACTION_MOVE, 10f, 10f));
        assertEquals(0, host.injectCount);
    }

    /** 没按下就来的抬起：丢弃。 */
    @Test
    public void upWithoutDownIsDropped() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(250, 130);

        assertFalse(controller.injectTouch(IVirtualDisplayController.ACTION_UP, 10f, 10f));
        assertEquals(0, host.injectCount);
    }

    /** 手指拖到画面外才松手：沿用最后一次画面内的坐标，抬起仍然要送出去。 */
    @Test
    public void upOutsideViewUsesTheLastPointInside() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(250, 130);
        controller.injectTouch(IVirtualDisplayController.ACTION_DOWN, 100f, 50f);
        int[] inside = controller.touchPoint();

        assertTrue(controller.injectTouch(IVirtualDisplayController.ACTION_UP, 999f, 999f));

        assertArrayEquals("抬起要带最后一次画面内的点（否则对方的按钮会一直停在按下态）",
                inside, controller.touchPoint());
        assertEquals(2, host.injectCount);
    }

    /** 屏没建时注入一律 false（不往一块不存在的屏上打事件）。 */
    @Test
    public void injectBeforeEmbedReturnsFalse() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");

        assertFalse(controller.injectTouch(IVirtualDisplayController.ACTION_DOWN, 10f, 10f));
        assertEquals(0, host.injectCount);
    }

    /** 未知动作不注入。 */
    @Test
    public void unknownTouchActionIsRejected() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);
        controller.setViewSize(250, 130);

        assertFalse(controller.injectTouch(77, 10f, 10f));
        assertEquals(0, host.injectCount);
    }

    /** 视图尺寸还没量出来时注入一律失败（换算不了的坐标不许猜）。 */
    @Test
    public void injectWithoutViewSizeFails() {
        FakeHost host = new FakeHost();
        VirtualDisplayController controller = controllerAt(host, 26, "com.example.navi");
        controller.embed(500, 260);

        assertFalse(controller.injectTouch(IVirtualDisplayController.ACTION_DOWN, 10f, 10f));
        assertEquals(0, host.injectCount);
    }

    // ---------------- 工具 ----------------

    private static VirtualDisplayController controllerAt(FakeHost host, int sdk, String target) {
        return VirtualDisplayController.attach(host, CapabilityGate.forTest(sdk), target);
    }

    /** 假平台宿主：只记状态，不碰 DisplayManager / Surface。 */
    private static final class FakeHost implements IVirtualDisplayHost {
        boolean createSucceeds = true;
        boolean launchSucceeds = true;
        boolean releaseThrows;
        int createCount;
        int resizeCount;
        int launchCount;
        /** {@code release()} 被调到的次数（无论当时有没有屏）。 */
        int releaseCount;
        /** 其中真的拆掉了一块屏的次数（用来验幂等）。 */
        int activeReleaseCount;
        int injectCount;
        String launchedPackage;
        private int activeWidth;
        private int activeHeight;

        @Override
        public boolean create(String name, int width, int height) {
            if (!createSucceeds) {
                return false;
            }
            if (activeWidth > 0) {
                resizeCount++;
            } else {
                createCount++;
            }
            activeWidth = width;
            activeHeight = height;
            return true;
        }

        @Override
        public boolean launchAppOnDisplay(String packageName) {
            launchCount++;
            launchedPackage = packageName;
            return launchSucceeds;
        }

        @Override
        public boolean inject(int action, int x, int y) {
            injectCount++;
            return true;
        }

        /**
         * 与生产实现同口径：先把内部引用清掉再拆——真实
         * {@code AndroidVirtualDisplayHost#release()} 也是先 {@code display = null}
         * 再 {@code release()}，所以拆的过程中抛异常也不会让 {@code isActive()} 仍是 true。
         */
        @Override
        public void release() {
            releaseCount++;
            boolean hadDisplay = activeWidth > 0;
            activeWidth = 0;
            activeHeight = 0;
            if (hadDisplay) {
                activeReleaseCount++;
            }
            if (releaseThrows) {
                throw new IllegalStateException("假的释放失败");
            }
        }

        @Override
        public boolean isActive() {
            return activeWidth > 0;
        }

        @Override
        public String lastFailureReason() {
            return createSucceeds ? null : "假失败";
        }
    }
}
