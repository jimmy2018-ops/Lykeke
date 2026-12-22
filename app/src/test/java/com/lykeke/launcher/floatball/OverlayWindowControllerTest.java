package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>它比纯粹的状态机多验什么</b>：
 * <ol>
 *   <li>平台加窗失败时<b>栈里不许留这个窗口</b>（否则界面上会有一个画不出来的空壳）；</li>
 *   <li>「置顶」必须真的让平台<b>重挂</b>一次（{@code updateViewLayout} 改不了叠放顺序）；</li>
 *   <li>已经在最前时<b>不许</b>重挂（会闪一下）；</li>
 *   <li>位置落盘：熄火即断电，拖完必须立刻写进去，下次开同类窗口回到原处。</li>
 * </ol>
 *
 * <p>假宿主 {@link FakeHost} 实现 {@link IOverlayWindowHost}——那个接口上一个 Android
 * 类型都没有，所以 JVM 上能直接跑。
 */
public class OverlayWindowControllerTest {

    private FakeHost host;
    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private OverlayWindowController controller;

    @Before
    public void setUp() {
        host = new FakeHost();
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new OverlayWindowController(host, storage, 26);
    }

    // ---------------- 1. 开窗 ----------------

    /** 开一个：平台收到 add，栈里有它。 */
    @Test
    public void openAddsBothToStackAndHost() {
        OverlayWindowStack.Result result = controller.open("nav", "导航", 10, 20, 200, 120);

        assertTrue(result.isOpened());
        assertEquals(1, controller.count());
        assertEquals(1, host.addCount);
        assertTrue(host.isAttached(result.window.id));
    }

    /** 平台加窗失败：栈里也不留（不许有画不出来的空壳）。 */
    @Test
    public void hostAddFailureLeavesNoGhostInTheStack() {
        host.addSucceeds = false;

        OverlayWindowStack.Result result = controller.open("nav", "导航", 10, 20, 200, 120);

        assertFalse(result.isOpened());
        assertEquals(OverlayWindowController.REASON_ADD_FAILED, result.reason);
        assertEquals("平台没挂上，栈里就必须是空的", 0, controller.count());
    }

    /** 宿主没注入：一律判失败，不假装成功。 */
    @Test
    public void missingHostRefusesToOpen() {
        OverlayWindowController bare = new OverlayWindowController(null, storage, 26);

        OverlayWindowStack.Result result = bare.open("nav", "导航", 0, 0, 200, 120);

        assertFalse(result.isOpened());
        assertEquals(OverlayWindowController.REASON_ADD_FAILED, result.reason);
        assertEquals(0, bare.count());
    }

    /** 上限由控制器透出（界面据此给提示），且与状态机同一个数。 */
    @Test
    public void limitMatchesTheStack() {
        assertEquals(OverlayWindowStack.MAX_WINDOWS, controller.limit());
        for (int i = 0; i < controller.limit(); i++) {
            assertTrue(controller.open("nav" + i, null, 0, 0, 200, 120).isOpened());
        }
        assertTrue(controller.isFull());
        assertFalse(controller.open("overflow", null, 0, 0, 200, 120).isOpened());
    }

    // ---------------- 2. 层序 ----------------

    /** 点一个窗口把它置顶：栈的顺序变、平台收到一次重挂。 */
    @Test
    public void bringToFrontRestacksOnTheHost() {
        OverlayWindowStack.Window first = controller.open("a", "a", 0, 0, 200, 120).window;
        controller.open("b", "b", 0, 0, 200, 120);

        assertTrue(controller.bringToFront(first.id));

        assertEquals("置顶的那个必须在最前", first.id, controller.top().id);
        assertEquals("必须真的让平台重挂一次（updateViewLayout 改不了叠放顺序）",
                1, host.restackCount);
    }

    /** 已经在最前：不重挂（重挂会闪一下）。 */
    @Test
    public void bringingTopToFrontDoesNotRestack() {
        controller.open("a", "a", 0, 0, 200, 120);
        OverlayWindowStack.Window top = controller.top();

        assertTrue("已经在前也算成功", controller.bringToFront(top.id));
        assertEquals("不该重挂", 0, host.restackCount);
    }

    /** 置顶不存在的窗口：返回 false，不重挂。 */
    @Test
    public void bringUnknownToFrontIsSafe() {
        controller.open("a", "a", 0, 0, 200, 120);

        assertFalse(controller.bringToFront("no-such-window"));
        assertEquals(0, host.restackCount);
    }

    /**
     * 方向键在窗口之间走：到头停住，不循环。
     *
     * <p>不循环是刻意的：按一圈回到原点会让用户不知道自己在哪一层；
     * 停住才有「这里已经是最前面了」的确定感。
     */
    @Test
    public void keyboardNeighbourStopsAtBothEnds() {
        OverlayWindowStack.Window a = controller.open("a", "a", 0, 0, 200, 120).window;
        OverlayWindowStack.Window b = controller.open("b", "b", 0, 0, 200, 120).window;
        OverlayWindowStack.Window c = controller.open("c", "c", 0, 0, 200, 120).window;

        // 列表从前到后是 c, b, a
        assertEquals("从 c 往更靠前走：到头停住", c.id, controller.neighbour(c.id, true).id);
        assertEquals(b.id, controller.neighbour(c.id, false).id);
        assertEquals(c.id, controller.neighbour(b.id, true).id);
        assertEquals(a.id, controller.neighbour(b.id, false).id);
        assertEquals("从 a 往更靠后走：到底停住", a.id, controller.neighbour(a.id, false).id);
    }

    /** 没有当前窗口时给出最前那个；栈空时 null。 */
    @Test
    public void keyboardNeighbourHandlesEmptyAndNull() {
        assertNull(controller.neighbour(null, true));

        controller.open("a", "a", 0, 0, 200, 120);
        assertNotNull(controller.neighbour(null, true));
        assertEquals(controller.top().id, controller.neighbour(null, true).id);
    }

    /** 当前 id 已经不在栈里：回落到最前那个（不返回 null 让焦点丢掉）。 */
    @Test
    public void keyboardNeighbourFallsBackWhenCurrentIsGone() {
        controller.open("a", "a", 0, 0, 200, 120);

        assertEquals(controller.top().id, controller.neighbour("gone", true).id);
    }

    // ---------------- 3. 关闭 ----------------

    /** 关一个：平台摘窗、栈里出栈、位置落盘。 */
    @Test
    public void closeRemovesFromBothAndPersistsPosition() {
        OverlayWindowStack.Window window = controller.open("nav", "导航", 30, 40, 200, 120).window;

        assertTrue(controller.close(window.id));

        assertEquals(0, controller.count());
        assertFalse(host.isAttached(window.id));
        assertEquals("位置必须落盘（熄火即断电）", 30,
                storage.getInt(OverlayWindowController.KEY_PREFIX + "nav_x", -1));
        assertEquals(40, storage.getInt(OverlayWindowController.KEY_PREFIX + "nav_y", -1));
    }

    /** 关不存在的：返回 false，不抛。 */
    @Test
    public void closingUnknownIsSafe() {
        assertFalse(controller.close("no-such-window"));
        assertFalse(controller.close(null));
    }

    /** closeAll 清空全部（服务销毁时调）。 */
    @Test
    public void closeAllEmptiesEverything() {
        controller.open("a", "a", 0, 0, 200, 120);
        controller.open("b", "b", 0, 0, 200, 120);

        controller.closeAll();

        assertEquals(0, controller.count());
        assertEquals(0, host.attachedCount());
    }

    /** 关掉中间那个之后，剩下的还能正常置顶。 */
    @Test
    public void stackStillWorksAfterClosingTheMiddle() {
        OverlayWindowStack.Window a = controller.open("a", "a", 0, 0, 200, 120).window;
        OverlayWindowStack.Window b = controller.open("b", "b", 0, 0, 200, 120).window;
        controller.open("c", "c", 0, 0, 200, 120);

        controller.close(b.id);

        assertTrue(controller.bringToFront(a.id));
        assertEquals(a.id, controller.top().id);
    }

    // ---------------- 4. 位置 ----------------

    /** 拖动：栈更新、平台收到 update、位置落盘。 */
    @Test
    public void moveUpdatesStackHostAndStorage() {
        OverlayWindowStack.Window window = controller.open("nav", "导航", 0, 0, 200, 120).window;

        assertTrue(controller.moveTo(window.id, 60, 70, 220, 140));

        assertArrayEquals(new int[]{60, 70, 220, 140}, window.bounds());
        assertEquals(1, host.updateCount);
        assertEquals(60, storage.getInt(OverlayWindowController.KEY_PREFIX + "nav_x", -1));
        assertEquals(70, storage.getInt(OverlayWindowController.KEY_PREFIX + "nav_y", -1));
    }

    /** 传负数坐标表示「用上次摆的位置」：下次开同类窗口回到原处。 */
    @Test
    public void reopenUsesTheRememberedPosition() {
        OverlayWindowStack.Window first = controller.open("nav", "导航", 88, 99, 200, 120).window;
        controller.close(first.id);

        OverlayWindowStack.Result again = controller.open("nav", "导航", -1, -1, 200, 120);

        assertTrue(again.isOpened());
        assertEquals("应当回到上次摆的位置", 88, again.window.x());
        assertEquals(99, again.window.y());
    }

    /** 不同类别各记各的位置（导航的位置不该被音乐窗口覆盖）。 */
    @Test
    public void differentKindsKeepSeparatePositions() {
        OverlayWindowStack.Window nav = controller.open("nav", "导航", 10, 20, 200, 120).window;
        controller.close(nav.id);
        OverlayWindowStack.Window music = controller.open("music", "音乐", 300, 400, 200, 120).window;
        controller.close(music.id);

        assertEquals(10, storage.getInt(OverlayWindowController.KEY_PREFIX + "nav_x", -1));
        assertEquals(300, storage.getInt(OverlayWindowController.KEY_PREFIX + "music_x", -1));
    }

    /** 没有存储源时一切照常（只是不记忆位置）。 */
    @Test
    public void worksWithoutStorage() {
        OverlayWindowController bare = new OverlayWindowController(host, null, 19);

        assertTrue(bare.open("nav", "导航", 10, 20, 200, 120).isOpened());
        assertEquals(1, bare.count());
    }

    // ---------------- 5. 窗口类型 ----------------

    /**
     *
     * <p>本类自己不写 {@code TYPE_*}：那条红线由 {@code OverlayWindowTypeGuardTest}
     * 扫全仓源码钉着。这里只验「转发没走样」。
     */
    @Test
    public void windowTypeComesFromTheSingleSource() {
        assertEquals(OverlayWindowType.of(19), new OverlayWindowController(host, storage, 19)
                .windowType());
        assertEquals(OverlayWindowType.of(26), controller.windowType());
        assertEquals(OverlayWindowType.of(34), new OverlayWindowController(host, storage, 34)
                .windowType());
    }

    // ---------------- 6. 层序常量 ----------------

    /** 层级序号随栈位递增，且间隔固定（插新窗时不必挪已有窗口）。 */
    @Test
    public void layerGrowsWithTheStackPosition() {
        int bottom = OverlayLayer.layerFor(0);
        int middle = OverlayLayer.layerFor(1);
        int top = OverlayLayer.layerFor(2);

        assertTrue(bottom < middle);
        assertTrue(middle < top);
        assertEquals(OverlayLayer.LAYER_STEP, middle - bottom);
        assertEquals(OverlayLayer.LAYER_STEP, top - middle);
    }

    /** 负数栈位按 0 处理，不返回比基数更小的值。 */
    @Test
    public void negativeIndexFallsBackToTheBaseLayer() {
        assertEquals(OverlayLayer.layerFor(0), OverlayLayer.layerFor(-5));
    }

    // ---------------- 假宿主 ----------------

    /** 只记状态的假平台宿主。 */
    private static final class FakeHost implements IOverlayWindowHost {
        boolean addSucceeds = true;
        int addCount;
        int restackCount;
        int updateCount;
        final List<String> attached = new ArrayList<String>();

        @Override
        public boolean add(String id, String title, int[] bounds, int layer) {
            if (!addSucceeds) {
                return false;
            }
            addCount++;
            attached.add(id);
            return true;
        }

        @Override
        public void remove(String id) {
            attached.remove(id);
        }

        @Override
        public void update(String id, int[] bounds) {
            updateCount++;
        }

        @Override
        public boolean restack(String id, int[] bounds, int layer) {
            restackCount++;
            return attached.contains(id);
        }

        @Override
        public boolean isAttached(String id) {
            return attached.contains(id);
        }

        int attachedCount() {
            return attached.size();
        }
    }
}
