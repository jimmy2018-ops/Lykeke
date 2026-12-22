package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
 * 底栏应用槽位单测（P1-1，契约见 {@link IDockAppSlots}）。
 *
 * <p>覆盖派单要求的三类纯逻辑：清理（截断到 4 / 去重 / 去空包名）、
 * 空表合法与坏 JSON 回落默认、回调触发时机；外加落盘格式与断电语义。
 * 全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。
 */
public class DockAppSlotsTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DockAppSlots slots;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        slots = new DockAppSlots(SettingsStores.adapt(storage), defaultTable());
    }

    /** 默认表：高德 / 音乐 / 360 / 设置（与 LauncherManager 的默认四格同口径）。 */
    private static DockAppSlots.Defaults defaultTable() {
        return new DockAppSlots.Defaults() {
            @Override
            public List<AppItem> build() {
                List<AppItem> list = new ArrayList<AppItem>();
                list.add(app("com.autonavi.amapauto", "高德地图"));
                list.add(app("com.tencent.qqmusic", "音乐"));
                list.add(app("com.ecarx.avm", "360环视"));
                list.add(app("com.android.settings", "设置"));
                return list;
            }
        };
    }

    private static AppItem app(String pkg, String label) {
        return new AppItem(pkg, null, label);
    }

    private static List<AppItem> list(AppItem... apps) {
        return new ArrayList<AppItem>(Arrays.asList(apps));
    }

    private DockAppSlots restored() {
        return new DockAppSlots(SettingsStores.adapt(storage), defaultTable());
    }

    private static List<String> packages(List<AppItem> items) {
        List<String> result = new ArrayList<String>();
        for (AppItem item : items) {
            result.add(item.getPackageName());
        }
        return result;
    }

    // ---------------- 1. 默认表与首次启动 ----------------

    @Test
    public void freshInstallStartsWithTheDefaultFour() {
        assertEquals(4, slots.getSlots().size());
        assertEquals(Arrays.asList("com.autonavi.amapauto", "com.tencent.qqmusic",
                "com.ecarx.avm", "com.android.settings"), packages(slots.getSlots()));
    }

    @Test
    public void readingDefaultsDoesNotWriteFlash() {
        // 只读启动不写盘：每次冷启动都白写一次闪存，在老车机上是要付代价的
        assertEquals(0, prefs.getCommitCount());
    }

    @Test
    public void defaultTableIsTruncatedToMaxSlots() {
        final List<AppItem> five = list(app("a", "A"), app("b", "B"), app("c", "C"),
                app("d", "D"), app("e", "E"));
        DockAppSlots many = new DockAppSlots(null, new DockAppSlots.Defaults() {
            @Override
            public List<AppItem> build() {
                return five;
            }
        });

        assertEquals(IDockAppSlots.MAX_APP_SLOTS, many.getSlots().size());
        assertEquals(Arrays.asList("a", "b", "c", "d"), packages(many.getSlots()));
    }

    @Test
    public void maxSlotsIsFour() {
        assertEquals(4, IDockAppSlots.MAX_APP_SLOTS);
    }

    // ---------------- 2. 清理：截断 / 去重 / 去空 ----------------

    @Test
    public void saveTruncatesToMaxSlots() {
        List<AppItem> saved = slots.saveSlots(list(
                app("a", "A"), app("b", "B"), app("c", "C"), app("d", "D"), app("e", "E")));

        assertEquals(4, saved.size());
        assertEquals(Arrays.asList("a", "b", "c", "d"), packages(saved));
        assertEquals("落盘的必须是清理后的清单", 4, restored().getSlots().size());
    }

    @Test
    public void saveDropsDuplicatePackageNamesKeepingTheFirst() {
        List<AppItem> saved = slots.saveSlots(list(
                app("a", "第一个"), app("b", "B"), app("a", "第二个")));

        assertEquals(2, saved.size());
        assertEquals(Arrays.asList("a", "b"), packages(saved));
        assertEquals("重复包名保留第一次出现的名称", "第一个", saved.get(0).getLabel());
    }

    @Test
    public void saveDropsBlankAndNullPackageNames() {
        List<AppItem> saved = slots.saveSlots(list(
                app(null, "无包名"), app("", "空包名"), app("   ", "全空格"),
                null, app("keep", "保留")));

        assertEquals(1, saved.size());
        assertEquals("keep", saved.get(0).getPackageName());
    }

    @Test
    public void saveTrimsPackageNameAndFallsBackToPackageAsLabel() {
        List<AppItem> saved = slots.saveSlots(list(app("  pkg.name  ", "   ")));

        assertEquals(1, saved.size());
        assertEquals("pkg.name", saved.get(0).getPackageName());
        assertEquals("名称空白时用包名兜底，界面不留空标签", "pkg.name", saved.get(0).getLabel());
    }

    @Test
    public void saveKeepsTheUserOrder() {
        List<AppItem> saved = slots.saveSlots(list(app("z", "Z"), app("a", "A"), app("m", "M")));

        assertEquals(Arrays.asList("z", "a", "m"), packages(saved));
    }

    // ---------------- 3. 空表合法 ----------------

    @Test
    public void emptyListIsLegalAndStaysEmptyAfterRestart() {
        List<AppItem> saved = slots.saveSlots(new ArrayList<AppItem>());

        assertTrue("全删光是合法操作", saved.isEmpty());
        assertTrue("重启后仍是空表，不回落默认", restored().getSlots().isEmpty());
    }

    @Test
    public void emptyListIsPersistedAsAnEmptyJsonArray() {
        slots.saveSlots(new ArrayList<AppItem>());

        assertEquals("[]", prefs.getString(DockAppSlots.KEY_APP_SLOTS, null));
    }

    @Test
    public void nullListIsTreatedAsEmpty() {
        assertTrue(slots.saveSlots(null).isEmpty());
        assertTrue(restored().getSlots().isEmpty());
    }

    // ---------------- 4. 坏 JSON 回落默认 ----------------

    @Test
    public void corruptedJsonFallsBackToDefault() {
        String[] broken = {
                "", "   ", "not json", "{}", "{\"packageName\":\"a\"}", "[1,2,3]",
                "[{\"packageName\":", "null",
        };
        for (String raw : broken) {
            prefs.edit().putString(DockAppSlots.KEY_APP_SLOTS, raw).commit();
            List<AppItem> restoredSlots = restored().getSlots();
            assertEquals("坏配置应回落默认表: " + raw, 4, restoredSlots.size());
            assertEquals("com.autonavi.amapauto", restoredSlots.get(0).getPackageName());
        }
    }

    @Test
    public void parsedEntriesAreCleanedOnRestore() {
        prefs.edit().putString(DockAppSlots.KEY_APP_SLOTS,
                "[{\"packageName\":\"a\"},{\"packageName\":\"a\"},{\"packageName\":\" \"},"
                        + "{\"packageName\":\"b\"},{\"packageName\":\"c\"},{\"packageName\":\"d\"}]")
                .commit();

        assertEquals(Arrays.asList("a", "b", "c", "d"), packages(restored().getSlots()));
    }

    @Test
    public void missingLabelOnRestoreFallsBackToPackageName() {
        prefs.edit().putString(DockAppSlots.KEY_APP_SLOTS, "[{\"packageName\":\"a\"}]").commit();

        List<AppItem> restoredSlots = restored().getSlots();
        assertEquals(1, restoredSlots.size());
        assertEquals("a", restoredSlots.get(0).getLabel());
    }

    @Test
    public void savedSlotsAreRestoredInOrder() {
        slots.saveSlots(list(app("x", "X"), app("y", "Y")));

        List<AppItem> restoredSlots = restored().getSlots();
        assertEquals(Arrays.asList("x", "y"), packages(restoredSlots));
        assertEquals("X", restoredSlots.get(0).getLabel());
    }

    // ---------------- 5. 落盘口径 ----------------

    @Test
    public void persistUsesCommitNotApply() {
        int before = prefs.getCommitCount();
        slots.saveSlots(list(app("a", "A")));

        assertTrue("车机熄火即断电，必须同步 commit", prefs.getCommitCount() > before);
    }

    @Test
    public void persistUsesItsOwnKeySeparateFromActionSlots() {
        slots.saveSlots(list(app("a", "A")));

        assertNotNull(prefs.getString(DockAppSlots.KEY_APP_SLOTS, null));
        assertEquals("应用槽位与动作槽位分 key 落盘", "dock_app_slots", DockAppSlots.KEY_APP_SLOTS);
        assertEquals(null, prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void persistStoresOnlyPackageNameAndLabel() {
        slots.saveSlots(list(app("com.example.app", "示例")));

        String json = prefs.getString(DockAppSlots.KEY_APP_SLOTS, null);
        assertNotNull(json);
        assertTrue(json.contains("com.example.app"));
        assertTrue(json.contains("示例"));
        assertFalse("图标不落盘", json.contains("icon"));
        assertFalse("Intent 不落盘", json.contains("Intent"));
        assertFalse("不存任何用户身份字段", json.contains("vin") || json.contains("account"));
    }

    @Test
    public void uninstalledAppsAreNotValidatedOnSave() {
        // 保存前不校验是否真装着：卸载后槽位不清空，重装回来自动恢复
        List<AppItem> saved = slots.saveSlots(list(app("com.not.installed", "没装")));

        assertEquals(1, saved.size());
        assertEquals(1, restored().getSlots().size());
    }

    // ---------------- 6. 恢复默认 ----------------

    @Test
    public void resetToDefaultRestoresTableAndPersists() {
        slots.saveSlots(list(app("only", "唯一")));
        int before = prefs.getCommitCount();

        slots.resetToDefault();

        assertTrue(prefs.getCommitCount() > before);
        assertEquals(4, slots.getSlots().size());
        assertEquals("com.autonavi.amapauto", slots.getSlots().get(0).getPackageName());
        assertEquals("重置也必须落盘", 4, restored().getSlots().size());
    }

    @Test
    public void resetToDefaultWithoutDefaultsLeavesEmptyTable() {
        DockAppSlots noDefaults = new DockAppSlots(SettingsStores.adapt(storage), null);
        noDefaults.saveSlots(list(app("a", "A")));

        noDefaults.resetToDefault();

        assertTrue(noDefaults.getSlots().isEmpty());
    }

    // ---------------- 7. 回调 ----------------

    @Test
    public void newListenerImmediatelyReceivesCurrentSlots() {
        final List<AppItem> received = new ArrayList<AppItem>();
        slots.addListener(new IDockAppSlots.Listener() {
            @Override
            public void onSlotsChanged(List<AppItem> current) {
                received.addAll(current);
            }
        });

        assertEquals("新注册者立刻拿到当前清单", 4, received.size());
    }

    @Test
    public void saveNotifiesEveryListener() {
        final int[] calls = new int[2];
        slots.addListener(new Counting(calls, 0));
        slots.addListener(new Counting(calls, 1));
        // 注册时已各收到一次「当前清单」，这里只数 save 触发的次数
        calls[0] = 0;
        calls[1] = 0;

        slots.saveSlots(list(app("a", "A")));

        assertEquals("两个监听都要收到", 1, calls[0]);
        assertEquals(1, calls[1]);
    }

    @Test
    public void listenerSeesTheCleanedListNotTheRawInput() {
        final List<AppItem> received = new ArrayList<AppItem>();
        slots.addListener(new IDockAppSlots.Listener() {
            @Override
            public void onSlotsChanged(List<AppItem> current) {
                received.clear();
                received.addAll(current);
            }
        });

        slots.saveSlots(list(app("a", "A"), app("a", "重复"), app("b", "B")));

        assertEquals("回调收到的是清理后的清单", 2, received.size());
        assertEquals(Arrays.asList("a", "b"), packages(received));
    }

    @Test
    public void removedListenerStopsReceiving() {
        final int[] calls = new int[1];
        Counting listener = new Counting(calls, 0);
        slots.addListener(listener);
        slots.removeListener(listener);
        calls[0] = 0;

        slots.saveSlots(list(app("a", "A")));

        assertEquals("摘掉之后不再回调", 0, calls[0]);
    }

    @Test
    public void resetToDefaultAlsoNotifies() {
        final int[] calls = new int[1];
        slots.addListener(new Counting(calls, 0));
        calls[0] = 0;

        slots.resetToDefault();

        assertEquals(1, calls[0]);
    }

    @Test
    public void aThrowingListenerDoesNotStopTheOthers() {
        final int[] calls = new int[1];
        slots.addListener(new ExplodingListener());
        slots.addListener(new Counting(calls, 0));
        calls[0] = 0;

        slots.saveSlots(list(app("a", "A")));

        assertEquals("一个回调崩了不该拖垮其余回调", 1, calls[0]);
    }

    @Test
    public void addingTheSameListenerTwiceKeepsOneRegistration() {
        final int[] calls = new int[1];
        Counting listener = new Counting(calls, 0);
        slots.addListener(listener);
        slots.addListener(listener);
        calls[0] = 0;

        slots.saveSlots(list(app("a", "A")));

        assertEquals("重复注册不叠加回调", 1, calls[0]);
    }

    @Test
    public void nullListenerIsIgnored() {
        slots.addListener(null);
        slots.removeListener(null);
        slots.saveSlots(list(app("a", "A")));

        assertEquals(1, slots.getSlots().size());
    }

    // ---------------- 8. 快照隔离与依赖缺失 ----------------

    @Test
    public void getSlotsReturnsASnapshotCallersCannotMutate() {
        List<AppItem> snapshot = slots.getSlots();
        snapshot.clear();

        assertEquals("调用方改快照不能影响内部状态", 4, slots.getSlots().size());
    }

    @Test
    public void saveSlotsReturnsItsOwnCopy() {
        List<AppItem> saved = slots.saveSlots(list(app("a", "A")));
        saved.clear();

        assertEquals(1, slots.getSlots().size());
    }

    @Test
    public void missingStorageStillWorksInMemory() {
        DockAppSlots memoryOnly = new DockAppSlots(null, defaultTable());
        assertEquals(4, memoryOnly.getSlots().size());

        memoryOnly.saveSlots(list(app("a", "A")));

        assertEquals(1, memoryOnly.getSlots().size());
    }

    @Test
    public void missingDefaultsAndStorageYieldsEmptyTable() {
        DockAppSlots bare = new DockAppSlots(null, null);

        assertTrue(bare.getSlots().isEmpty());
        bare.resetToDefault();
        assertTrue(bare.getSlots().isEmpty());
    }

    /** 与生产同一条构造路径：从设置存取口恢复，确保 key 真的对得上。 */
    @Test
    public void restoreReadsThroughTheSettingsStoreContract() {
        slots.saveSlots(list(app("p1", "P1"), app("p2", "P2")));

        List<AppItem> restoredSlots = restored().getSlots();

        assertEquals(Arrays.asList("p1", "p2"), packages(restoredSlots));
        assertEquals("P1", restoredSlots.get(0).getLabel());
    }

    private static final class Counting implements IDockAppSlots.Listener {
        private final int[] calls;
        private final int index;

        Counting(int[] calls, int index) {
            this.calls = calls;
            this.index = index;
        }

        @Override
        public void onSlotsChanged(List<AppItem> slots) {
            calls[index]++;
        }
    }

    /** 故意炸的回调：验证「一个界面回调崩了不该拖垮数据层」。 */
    private static final class ExplodingListener implements IDockAppSlots.Listener {
        @Override
        public void onSlotsChanged(List<AppItem> slots) {
            throw new IllegalStateException("界面回调炸了");
        }
    }
}
