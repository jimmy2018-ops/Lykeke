package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Handler;

import com.lykeke.launcher.domain.KeyCodeFormatter;
import com.lykeke.launcher.keys.ICustomKeyManager;

import org.junit.Before;
import org.junit.Test;

/**
 * {@link KeyCapturePage} 记录逻辑单测（F13）。
 *
 * <p>android 框架类在 JVM 上是桩实现（{@code returnDefaultValues = true}），
 * 所以这里传 null context 不加载布局、Handler 传桩、时钟传假，
 * 断言全部读页面自己记的状态——照 {@code WallpaperDimOverlayTest} 成例。
 *
 * <p>不在单测里 {@code Thread.sleep(10s)}：定时行为靠直接触发 {@code showIdleHintIfDue()} 验证，
 * 真机定时归架构文档 §9 U3。
 */
public class KeyCapturePageTest {

    private static final int KEY_MEDIA_NEXT = 87;
    private static final int KEY_MEDIA_PREVIOUS = 88;
    private static final int KEY_VENDOR = 200087;
    private static final int KEY_BACK = 4;
    private static final int KEY_DPAD_CENTER = 23;

    /** 假时钟：手动推进，测试不睡觉。 */
    private static final class FakeClock implements KeyCapturePage.Clock {
        private long now;

        @Override
        public long nowMs() {
            return now;
        }

        void advance(long deltaMs) {
            now += deltaMs;
        }
    }

    /** 假映射表：记录读写次数，用来断言「诊断页只读」。 */
    private static final class FakeKeyManager implements ICustomKeyManager {
        private final java.util.Map<Integer, Integer> actions = new java.util.HashMap<Integer, Integer>();
        int readCount;
        int writeCount;

        @Override
        public boolean handleKeyEvent(int keyCode, int eventAction) {
            return false;
        }

        @Override
        public void setKeyAction(int keyCode, int actionId) {
            writeCount++;
            actions.put(Integer.valueOf(keyCode), Integer.valueOf(actionId));
        }

        @Override
        public int getKeyAction(int keyCode) {
            readCount++;
            Integer action = actions.get(Integer.valueOf(keyCode));
            return action != null ? action.intValue() : ACTION_NONE;
        }

        @Override
        public boolean isValidAction(int actionId) {
            return actionId >= ACTION_NONE && actionId <= ACTION_MAX;
        }

        @Override
        public java.util.List<Integer> configuredKeyCodes() {
            java.util.List<Integer> codes =
                    new java.util.ArrayList<Integer>(actions.keySet());
            java.util.Collections.sort(codes);
            return java.util.Collections.unmodifiableList(codes);
        }
    }

    private FakeClock clock;
    private FakeKeyManager keyManager;
    private KeyCapturePage page;

    @Before
    public void setUp() {
        clock = new FakeClock();
        keyManager = new FakeKeyManager();
        keyManager.actions.put(Integer.valueOf(KEY_MEDIA_NEXT), Integer.valueOf(ICustomKeyManager.ACTION_NEXT_TRACK));
        // null context：JVM 上不加载布局；Handler 传 null：不排真实延时任务
        page = new KeyCapturePage(null, keyManager, null, (Handler) null, clock);
    }

    @Test
    public void startsEmptyAndWithoutIdleHint() {
        assertEquals(0, page.recordCount());
        assertFalse("刚进页面不该先报系统接管", page.isIdleHintShown());
        assertEquals("", page.recordsText());
    }

    @Test
    public void recordsThreeKeysNewestFirst() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        clock.advance(1200);
        page.handleKeyDown(KEY_MEDIA_PREVIOUS);
        clock.advance(300);
        page.handleKeyDown(KEY_VENDOR);

        assertEquals(3, page.recordCount());
        assertEquals("最新一条置顶", KEY_VENDOR, page.recordAt(0).keyCode);
        assertEquals(KEY_MEDIA_PREVIOUS, page.recordAt(1).keyCode);
        assertEquals("最旧的沉底", KEY_MEDIA_NEXT, page.recordAt(2).keyCode);
    }

    @Test
    public void recordCarriesNameOffsetAndMapping() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        KeyCapturePage.CaptureRecord record = page.recordAt(0);
        assertNotNull(record);
        assertEquals("KEYCODE_MEDIA_NEXT", record.name);
        assertEquals(0L, record.offsetMs);
        assertEquals("映射是只读查出来的", ICustomKeyManager.ACTION_NEXT_TRACK, record.actionId);

        clock.advance(2500);
        page.handleKeyDown(KEY_VENDOR);
        assertEquals(2500L, page.recordAt(0).offsetMs);
        assertEquals("KEYCODE_200087", page.recordAt(0).name);
        assertEquals("未映射的键显示无", ICustomKeyManager.ACTION_NONE, page.recordAt(0).actionId);
    }

    @Test
    public void backIsNotSwallowedAndNotRecorded() {
        assertFalse("BACK 必须交还 Dialog，否则弹层关不掉", page.handleKeyDown(KEY_BACK));
        assertEquals("BACK 不是诊断对象，不占记录位", 0, page.recordCount());
    }

    @Test
    public void navigationKeysAreRecordedButReleased() {
        assertFalse("确认键要放行，否则按不到复制/清空", page.handleKeyDown(KEY_DPAD_CENTER));
        assertEquals("放行也照样记录，用户要能看到码值", 1, page.recordCount());

        assertTrue("媒体键是诊断对象，消费掉不派发", page.handleKeyDown(KEY_MEDIA_NEXT));
        assertEquals(2, page.recordCount());
    }

    @Test
    public void capsRecordsAtMaxAndDropsOldest() {
        for (int i = 0; i < KeyCodeFormatter.MAX_RECORDS + 5; i++) {
            clock.advance(10);
            page.handleKeyDown(1000 + i);
        }
        assertEquals(KeyCodeFormatter.MAX_RECORDS, page.recordCount());
        assertEquals("最新一条在最前", 1024, page.recordAt(0).keyCode);
        assertEquals("最旧的 5 条被丢掉", 1005, page.recordAt(KeyCodeFormatter.MAX_RECORDS - 1).keyCode);
    }

    @Test
    public void idleHintAppearsOnlyAfterTenSeconds() {
        clock.advance(9999);
        page.showIdleHintIfDue();
        assertFalse("9.999 秒不该提示", page.isIdleHintShown());

        clock.advance(1);
        page.showIdleHintIfDue();
        assertTrue("到 10 秒必须提示", page.isIdleHintShown());
    }

    @Test
    public void keyPressResetsIdleTimer() {
        clock.advance(9000);
        page.handleKeyDown(KEY_MEDIA_NEXT);

        clock.advance(9000);
        page.showIdleHintIfDue();
        assertFalse("按键后重新计时，9 秒还不提示", page.isIdleHintShown());

        clock.advance(1000);
        page.showIdleHintIfDue();
        assertTrue(page.isIdleHintShown());
    }

    @Test
    public void idleHintDoesNotExitOrClearRecords() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        clock.advance(KeyCodeFormatter.IDLE_TIMEOUT_MS + 5000);
        page.showIdleHintIfDue();

        assertTrue(page.isIdleHintShown());
        assertEquals("提示只提示，不清列表也不退出", 1, page.recordCount());
    }

    @Test
    public void clearResetsRecordsAndIdleState() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        clock.advance(KeyCodeFormatter.IDLE_TIMEOUT_MS + 1);
        page.showIdleHintIfDue();
        assertTrue(page.isIdleHintShown());

        page.clearRecords();
        assertEquals(0, page.recordCount());
        assertFalse("清空后重新开始计时", page.isIdleHintShown());
        assertEquals("", page.recordsText());
    }

    @Test
    public void neverWritesBackToKeyManager() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        page.handleKeyDown(KEY_MEDIA_PREVIOUS);
        page.handleKeyDown(KEY_VENDOR);
        clock.advance(KeyCodeFormatter.IDLE_TIMEOUT_MS + 1);
        page.showIdleHintIfDue();
        page.clearRecords();

        assertEquals("诊断页是只读的，一次都不许写映射表", 0, keyManager.writeCount);
        assertTrue("只读查询确实发生过", keyManager.readCount > 0);
    }

    @Test
    public void clipboardTextListsRecordsNewestFirst() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        clock.advance(1200);
        page.handleKeyDown(KEY_VENDOR);

        String text = page.clipboardText();
        String[] lines = text.split("\n");
        assertEquals("首行说明 + 2 条", 3, lines.length);
        assertTrue("最新一条排在前面", lines[1].contains("200087"));
        assertTrue("厂商码有标注", lines[1].contains("厂商自定义码"));
        assertTrue(lines[2].contains("KEYCODE_MEDIA_NEXT"));
    }

    @Test
    public void clipboardTextIsExplicitWhenEmpty() {
        assertEquals(KeyCodeFormatter.CLIPBOARD_EMPTY, page.clipboardText());
    }

    @Test
    public void nullKeyManagerStillRecordsWithNoMapping() {
        KeyCapturePage bare = new KeyCapturePage(null, null, null, (Handler) null, clock);
        bare.handleKeyDown(KEY_MEDIA_NEXT);
        assertEquals(1, bare.recordCount());
        assertEquals(ICustomKeyManager.ACTION_NONE, bare.recordAt(0).actionId);
        assertNull("越界下标返回 null，不抛", bare.recordAt(5));
    }

    @Test
    public void recordTextCarriesEveryField() {
        page.handleKeyDown(KEY_MEDIA_NEXT);
        String text = page.recordsText();
        assertTrue(text.contains("87"));
        assertTrue(text.contains("KEYCODE_MEDIA_NEXT"));
        assertTrue(text.contains("0.0s"));
        assertTrue(text.contains("下一曲"));
    }
}
