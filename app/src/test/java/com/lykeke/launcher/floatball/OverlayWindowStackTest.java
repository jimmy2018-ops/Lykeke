package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>为什么状态机要单独测</b>：多窗口最容易出的错不是「窗口画不出来」，而是
 * 「状态互相矛盾」——界面上画了三个、栈里只剩两个；关掉中间那个之后「我刚才置顶的」
 * 突然不是最前面的了；开满之后再开一个把用户原来那个顶掉了。
 * 这些都不是渲染问题，是状态机问题，用 JUnit 跑一遍就能全挡住。
 *
 * <p><b>层序的口径</b>：{@link OverlayWindowStack.Window#z()} 单调递增，越大越靠前；
 * {@link OverlayWindowStack#windows()} 按 z 从大到小返回。关掉别的窗口<b>不改变</b>
 * 幸存者的 z——这条是本组用例的核心断言。
 */
public class OverlayWindowStackTest {

    private OverlayWindowStack stack;

    @Before
    public void setUp() {
        stack = new OverlayWindowStack();
    }

    // ---------------- 1. 开窗 ----------------

    /** 开一个窗口：进栈、有 id、尺寸对。 */
    @Test
    public void openAddsAWindow() {
        OverlayWindowStack.Result result = stack.open("导航", 10, 20, 200, 120);

        assertTrue(result.isOpened());
        assertEquals("", result.reason);
        assertEquals(1, stack.size());
        assertNotNull(result.window.id);
        assertEquals("导航", result.window.title);
        assertArrayEquals(new int[]{10, 20, 200, 120}, result.window.bounds());
    }

    /** 标题为空时用 id 顶替：界面上不许出现空标题的窗口。 */
    @Test
    public void blankTitleFallsBackToId() {
        OverlayWindowStack.Result result = stack.open("  ", 0, 0, 100, 100);

        assertTrue(result.isOpened());
        assertEquals(result.window.id, result.window.title);
    }

    /** 尺寸非正：不开窗，给一句人话。 */
    @Test
    public void nonPositiveSizeIsRejected() {
        OverlayWindowStack.Result zero = stack.open("x", 0, 0, 0, 100);
        assertFalse(zero.isOpened());
        assertFalse(zero.reason.isEmpty());
        assertEquals(0, stack.size());

        assertFalse(stack.open("x", 0, 0, 100, -1).isOpened());
        assertEquals(0, stack.size());
    }

    /** 两个窗口的 id 不重复。 */
    @Test
    public void idsAreUnique() {
        OverlayWindowStack.Window first = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window second = stack.open("b", 0, 0, 100, 100).window;

        assertFalse("两个窗口不许共用 id", first.id.equals(second.id));
    }

    // ---------------- 2. 上限 ----------------

    /** 上限之内都能开。 */
    @Test
    public void opensUpToTheLimit() {
        for (int i = 0; i < OverlayWindowStack.MAX_WINDOWS; i++) {
            assertTrue("第 " + (i + 1) + " 个窗口应当开得出来",
                    stack.open("w" + i, 0, 0, 100, 100).isOpened());
        }
        assertTrue(stack.isFull());
        assertEquals(OverlayWindowStack.MAX_WINDOWS, stack.size());
    }

    /** 超上限：拒绝，且<b>不挤掉已有窗口</b>（用户开着的东西不该被悄悄关掉）。 */
    @Test
    public void overLimitIsRejectedWithoutClosingExisting() {
        for (int i = 0; i < OverlayWindowStack.MAX_WINDOWS; i++) {
            stack.open("w" + i, 0, 0, 100, 100);
        }
        OverlayWindowStack.Window survivor = stack.top();

        OverlayWindowStack.Result denied = stack.open("overflow", 0, 0, 100, 100);

        assertFalse(denied.isOpened());
        assertFalse("超上限要给能贴到界面上的理由", denied.reason.trim().isEmpty());
        assertTrue("理由里要写清最多几个", denied.reason.contains(
                String.valueOf(OverlayWindowStack.MAX_WINDOWS)));
        assertEquals("已有窗口一个都不许少", OverlayWindowStack.MAX_WINDOWS, stack.size());
        assertTrue("原来最前面那个必须还在最前", stack.isTop(survivor.id));
    }

    /** 关掉一个之后又能开了（上限不是永久的锁）。 */
    @Test
    public void closingOneFreesASlot() {
        for (int i = 0; i < OverlayWindowStack.MAX_WINDOWS; i++) {
            stack.open("w" + i, 0, 0, 100, 100);
        }
        String victim = stack.windows().get(0).id;

        assertTrue(stack.close(victim));

        assertFalse(stack.isFull());
        assertTrue(stack.open("again", 0, 0, 100, 100).isOpened());
    }

    // ---------------- 3. 置顶 ----------------

    /** 后开的默认在最前。 */
    @Test
    public void lastOpenedIsOnTop() {
        OverlayWindowStack.Window first = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window second = stack.open("b", 0, 0, 100, 100).window;

        assertTrue(stack.isTop(second.id));
        assertFalse(stack.isTop(first.id));
        assertEquals(second.id, stack.top().id);
    }

    /** 置顶一个在下面的窗口：它到最前，另一个退后。 */
    @Test
    public void bringToFrontMovesTheWindowUp() {
        OverlayWindowStack.Window first = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window second = stack.open("b", 0, 0, 100, 100).window;

        assertTrue("在下面才需要置顶，应当返回 true", stack.bringToFront(first.id));

        assertTrue(stack.isTop(first.id));
        assertFalse(stack.isTop(second.id));
        assertTrue("被让位那个的 z 不许变（层序只升不降）",
                second.z() < first.z());
    }

    /** 已经在最前面的窗口再置顶：返回 false（不重复刷新 z，避免无意义的抖动）。 */
    @Test
    public void bringToFrontOnTopWindowIsANoOp() {
        OverlayWindowStack.Window only = stack.open("a", 0, 0, 100, 100).window;
        int zBefore = only.z();

        assertFalse(stack.bringToFront(only.id));

        assertEquals("已经在前面的窗口不该刷新层序", zBefore, only.z());
    }

    /** 置顶不存在的 id：返回 false，不改状态。 */
    @Test
    public void bringUnknownToFrontIsSafe() {
        stack.open("a", 0, 0, 100, 100);

        assertFalse(stack.bringToFront("no-such-window"));
        assertFalse(stack.bringToFront(null));
        assertEquals(1, stack.size());
    }

    /** 三层里置顶最底那个：另外两个的相对顺序不许被打乱。 */
    @Test
    public void bringBottomToFrontKeepsTheRestStable() {
        OverlayWindowStack.Window a = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window b = stack.open("b", 0, 0, 100, 100).window;
        OverlayWindowStack.Window c = stack.open("c", 0, 0, 100, 100).window;

        stack.bringToFront(a.id);

        List<OverlayWindowStack.Window> ordered = stack.windows();
        assertEquals("置顶的必须在第一个", a.id, ordered.get(0).id);
        assertEquals("原来最前的退到第二", c.id, ordered.get(1).id);
        assertEquals("原来中间的退到第三", b.id, ordered.get(2).id);
    }

    // ---------------- 4. 层序列表 ----------------

    /** {@code windows()} 按 z 从大到小排（第一个就是最前面的）。 */
    @Test
    public void windowsAreOrderedFrontToBack() {
        OverlayWindowStack.Window a = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window b = stack.open("b", 0, 0, 100, 100).window;
        OverlayWindowStack.Window c = stack.open("c", 0, 0, 100, 100).window;

        List<OverlayWindowStack.Window> ordered = stack.windows();

        assertEquals(3, ordered.size());
        assertEquals(c.id, ordered.get(0).id);
        assertEquals(b.id, ordered.get(1).id);
        assertEquals(a.id, ordered.get(2).id);
        for (int i = 1; i < ordered.size(); i++) {
            assertTrue("层序必须递减", ordered.get(i - 1).z() > ordered.get(i).z());
        }
    }

    /** 返回的列表是副本：外部改它不影响栈。 */
    @Test
    public void returnedListIsACopy() {
        stack.open("a", 0, 0, 100, 100);

        List<OverlayWindowStack.Window> listed = stack.windows();
        listed.clear();

        assertEquals("外部清空列表不该影响栈", 1, stack.size());
    }

    /** 返回的矩形是副本：外部改它不影响栈里那份。 */
    @Test
    public void returnedBoundsAreACopy() {
        OverlayWindowStack.Window window = stack.open("a", 10, 20, 100, 100).window;

        int[] copy = window.bounds();
        copy[0] = 999;

        assertEquals("外部改矩形不该影响栈", 10, window.x());
    }

    // ---------------- 5. 关闭 ----------------

    /** 关掉中间那个：另外两个的相对顺序不变。 */
    @Test
    public void closingMiddleKeepsTheOthersOrdered() {
        OverlayWindowStack.Window a = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window b = stack.open("b", 0, 0, 100, 100).window;
        OverlayWindowStack.Window c = stack.open("c", 0, 0, 100, 100).window;

        assertTrue(stack.close(b.id));

        assertEquals(2, stack.size());
        assertEquals(c.id, stack.windows().get(0).id);
        assertEquals(a.id, stack.windows().get(1).id);
        assertTrue("幸存者的 z 不许因为别人被关而改变", a.z() < c.z());
    }

    /** 关掉最前面那个：第二个自动变成最前。 */
    @Test
    public void closingTopPromotesTheNextOne() {
        stack.open("a", 0, 0, 100, 100);
        OverlayWindowStack.Window b = stack.open("b", 0, 0, 100, 100).window;
        OverlayWindowStack.Window c = stack.open("c", 0, 0, 100, 100).window;

        stack.close(c.id);

        assertEquals(b.id, stack.top().id);
    }

    /** 关不存在的 id：返回 false，不抛。 */
    @Test
    public void closingUnknownIsSafe() {
        stack.open("a", 0, 0, 100, 100);

        assertFalse(stack.close("no-such-window"));
        assertFalse(stack.close(null));
        assertEquals(1, stack.size());
    }

    /** 关到空：top() 返回 null，不再是「还指着一个已经不在的窗口」。 */
    @Test
    public void closingEverythingEmptiesTheStack() {
        OverlayWindowStack.Window a = stack.open("a", 0, 0, 100, 100).window;
        stack.close(a.id);

        assertTrue(stack.isEmpty());
        assertNull(stack.top());
        assertFalse(stack.isTop(a.id));
        assertNull(stack.find(a.id));
    }

    /** clear 返回清掉的个数，之后栈空。 */
    @Test
    public void clearReportsHowManyWereClosed() {
        stack.open("a", 0, 0, 100, 100);
        stack.open("b", 0, 0, 100, 100);

        assertEquals(2, stack.clear());
        assertTrue(stack.isEmpty());
    }

    // ---------------- 6. 移动 ----------------

    /** 挪动改位置不改层序。 */
    @Test
    public void moveChangesBoundsNotOrder() {
        OverlayWindowStack.Window a = stack.open("a", 0, 0, 100, 100).window;
        OverlayWindowStack.Window b = stack.open("b", 0, 0, 100, 100).window;
        int zBefore = a.z();

        assertTrue(stack.moveTo(a.id, 40, 50, 220, 140));

        assertArrayEquals(new int[]{40, 50, 220, 140}, a.bounds());
        assertEquals("挪位置不该改层序", zBefore, a.z());
        assertTrue("挪位置不该改「谁在最前」", stack.isTop(b.id));
    }

    /** 挪不存在的窗口 / 非法尺寸：返回 false。 */
    @Test
    public void moveRejectsUnknownAndBadSize() {
        OverlayWindowStack.Window a = stack.open("a", 0, 0, 100, 100).window;

        assertFalse(stack.moveTo("no-such-window", 0, 0, 100, 100));
        assertFalse(stack.moveTo(a.id, 0, 0, 0, 100));
        assertArrayEquals("非法调用不该改到窗口", new int[]{0, 0, 100, 100}, a.bounds());
    }
}
