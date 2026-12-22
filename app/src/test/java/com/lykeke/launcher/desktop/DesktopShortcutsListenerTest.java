package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 桌面快捷方式单测（回调面）。
 *
 * <p>覆盖：注册即回灌当前清单、保存与清空都通知、回调收到的是清理后的清单、
 * 摘除后不再回调、一个回调炸了不拖垮其余回调、重复注册只算一次、空监听被忽略、
 * 每次回调拿到各自独立的快照。</p>
 */
public class DesktopShortcutsListenerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DesktopShortcuts shortcuts;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        shortcuts = new DesktopShortcuts(SettingsStores.adapt(storage));
    }

    @Test
    public void newListenerImmediatelyReceivesCurrentShortcuts() {
        shortcuts.saveShortcuts(many(2));
        final List<AppItem> received = new ArrayList<AppItem>();
        shortcuts.addListener(new IDesktopShortcuts.Listener() {
            @Override
            public void onShortcutsChanged(List<AppItem> current) {
                received.addAll(current);
            }
        });

        assertEquals("新注册者立刻拿到当前清单", 2, received.size());
    }

    @Test
    public void saveNotifiesEveryListener() {
        final int[] calls = new int[2];
        shortcuts.addListener(new Counting(calls, 0));
        shortcuts.addListener(new Counting(calls, 1));
        calls[0] = 0;
        calls[1] = 0;

        shortcuts.saveShortcuts(list(app("a", "A")));

        assertEquals("两个监听都要收到", 1, calls[0]);
        assertEquals(1, calls[1]);
    }

    @Test
    public void clearAllAlsoNotifies() {
        final int[] calls = new int[1];
        shortcuts.addListener(new Counting(calls, 0));
        calls[0] = 0;

        shortcuts.clearAll();

        assertEquals(1, calls[0]);
    }

    @Test
    public void listenerSeesTheCleanedListNotTheRawInput() {
        final List<AppItem> received = new ArrayList<AppItem>();
        shortcuts.addListener(new IDesktopShortcuts.Listener() {
            @Override
            public void onShortcutsChanged(List<AppItem> current) {
                received.clear();
                received.addAll(current);
            }
        });

        shortcuts.saveShortcuts(list(app("a", "A"), app("a", "重复"), app("b", "B")));

        assertEquals("回调收到的是清理后的清单", 2, received.size());
        assertEquals(Arrays.asList("a", "b"), packages(received));
    }

    @Test
    public void removedListenerStopsReceiving() {
        final int[] calls = new int[1];
        Counting listener = new Counting(calls, 0);
        shortcuts.addListener(listener);
        shortcuts.removeListener(listener);
        calls[0] = 0;

        shortcuts.saveShortcuts(list(app("a", "A")));

        assertEquals("摘掉之后不再回调", 0, calls[0]);
    }

    @Test
    public void aThrowingListenerDoesNotStopTheOthers() {
        final int[] calls = new int[1];
        shortcuts.addListener(new ExplodingListener());
        shortcuts.addListener(new Counting(calls, 0));
        calls[0] = 0;

        shortcuts.saveShortcuts(list(app("a", "A")));

        assertEquals("一个回调崩了不该拖垮其余回调", 1, calls[0]);
    }

    @Test
    public void aThrowingListenerDoesNotBreakClearAll() {
        shortcuts.addListener(new ExplodingListener());
        shortcuts.saveShortcuts(many(2));

        shortcuts.clearAll();

        assertTrue(shortcuts.getShortcuts().isEmpty());
        assertTrue(new DesktopShortcuts(SettingsStores.adapt(storage))
                .getShortcuts().isEmpty());
    }

    @Test
    public void addingTheSameListenerTwiceKeepsOneRegistration() {
        final int[] calls = new int[1];
        Counting listener = new Counting(calls, 0);
        shortcuts.addListener(listener);
        shortcuts.addListener(listener);
        calls[0] = 0;

        shortcuts.saveShortcuts(list(app("a", "A")));

        assertEquals("重复注册不叠加回调", 1, calls[0]);
    }

    @Test
    public void nullListenerIsIgnored() {
        shortcuts.addListener(null);
        shortcuts.removeListener(null);
        shortcuts.saveShortcuts(list(app("a", "A")));

        assertEquals(1, shortcuts.getShortcuts().size());
    }

    @Test
    public void callbacksGetIndependentSnapshots() {
        final List<List<AppItem>> seen = new ArrayList<List<AppItem>>();
        shortcuts.addListener(new IDesktopShortcuts.Listener() {
            @Override
            public void onShortcutsChanged(List<AppItem> current) {
                seen.add(current);
            }
        });

        shortcuts.saveShortcuts(many(2));

        seen.get(0).clear();
        assertEquals("回调改自己的快照不能影响数据层", 2, shortcuts.getShortcuts().size());
    }

    // ---------------- 工具 ----------------

    private static AppItem app(String pkg, String label) {
        return new AppItem(pkg, null, label);
    }

    private static List<AppItem> list(AppItem... apps) {
        return new ArrayList<AppItem>(Arrays.asList(apps));
    }

    /** 造 n 个互不相同的应用（pkg0 … pkg{n-1}）。 */
    private static List<AppItem> many(int n) {
        List<AppItem> result = new ArrayList<AppItem>();
        for (int i = 0; i < n; i++) {
            result.add(app("pkg" + i, "应用" + i));
        }
        return result;
    }

    private static List<String> packages(List<AppItem> items) {
        List<String> result = new ArrayList<String>();
        for (AppItem item : items) {
            result.add(item.getPackageName());
        }
        return result;
    }

    private static final class Counting implements IDesktopShortcuts.Listener {
        private final int[] calls;
        private final int index;

        Counting(int[] calls, int index) {
            this.calls = calls;
            this.index = index;
        }

        @Override
        public void onShortcutsChanged(List<AppItem> shortcuts) {
            calls[index]++;
        }
    }

    /** 故意炸的回调：验证「一个界面回调崩了不该拖垮数据层」。 */
    private static final class ExplodingListener implements IDesktopShortcuts.Listener {
        @Override
        public void onShortcutsChanged(List<AppItem> shortcuts) {
            throw new IllegalStateException("界面回调炸了");
        }
    }
}
