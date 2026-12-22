package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.FactoryResetPlan;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>本类钉住四件事：
 * <ol>
 *   <li><b>未二次确认 → 零改动</b>（第 2 条）：这里用 {@code perform()} 不被调用来表达；
 *       界面侧的「点按钮只弹框」由 {@code ui/FactoryResetPageTest} 断言；</li>
 *   <li><b>确认后清单内键全回默认、清单外键一个不动</b>（第 3 条）：构造一组<b>真实键值</b>
 *       （含云盘凭据、音乐库索引、安全模式计数、陌生键），逐键核对；</li>
 *   <li><b>模拟中途断电 → 下次启动能识别未完成状态</b>（第 4 条）：只写标记不删数据，
 *       再验 {@code pending()} 为真、{@code finishPending()} 能补完；</li>
 *   <li><b>重置后应用能正常进入首屏</b>（第 5 条）：用「不等价于清空一切」的方式验——
 *       重置之后云盘凭据仍在（云盘页照旧可用）、安全模式计数仍在（不会误触发安全模式）、
 *       清单外键仍在（别的功能读得到自己的默认值），而版式类键已经回到「读不到」，
 *       于是各单例走「读不到就回出厂」那条早已存在的路径。</li>
 * </ol>
 */
public class FactoryResetRunnerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;
    private ISettingsStore store;
    private FactoryResetRunner runner;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);
        store = SettingsStores.adapt(repository);
        runner = new FactoryResetRunner(store, new FactoryResetRunner.KeyLister() {
            @Override
            public List<String> all() {
                return repository.keys();
            }
        });
    }

    // ---------------- 第 2 条：未确认 → 零改动 ----------------

    /**
     * <b>没有调用 {@code perform()} 就什么都不会变</b>——这是「未二次确认 → 零改动」的执行侧表达：
     * 执行器不提供「顺手清一下」的旁路，唯一的改动入口是 {@code perform()} / {@code finishPending()}。
     */
    @Test
    public void nothingChangesUntilPerformIsCalled() {
        seedRealisticValues();
        int commitsBefore = prefs.getCommitCount();

        // 只问状态、只读结论，不执行
        assertFalse("出厂态不该有未完成标记", runner.pending());
        assertEquals("读状态不该写盘", commitsBefore, prefs.getCommitCount());
        assertEquals("版式键该原样还在", "weather:1:3",
                store.getString("designer_tiles_wallpaper", null));
        assertEquals("云盘地址该原样还在", "https://nas.local:5006/dav",
                store.getString("cloud_webdav_url", null));
    }

    // ---------------- 第 3 条：清单内全回默认、清单外一个不动 ----------------

    @Test
    public void performResetsEveryListedKeyAndLeavesOthersUntouched() {
        seedRealisticValues();
        FactoryResetRunner.Report report = runner.perform();

        assertTrue("这次重置该成功", report.completed());
        assertTrue("至少该删掉十几项，实际 " + report.removed, report.removed >= 15);
        assertEquals("不该有删不掉的键", 0, report.failed);
        assertFalse("成功后标记必须清掉", runner.pending());

        // 清单内：读不到即「回默认」，且键真的被移除了
        for (String key : new String[]{
                "designer_tiles_wallpaper", "designer_span_wallpaper", "designer_rows_vehicle",
                "wallpaper_kind", "wallpaper_index", "theme_palette_index",
                "scheduled_tasks", "custom_key_action_88", "custom_key_global_enabled",
                "dock_app_slots", "desktop_shortcuts", "launcher_mode", "car_model_tier"}) {
            assertNull("清单内键该被删掉：" + key, store.getString(key, null));
            assertEquals("清单内键该回 0：" + key, 0, store.getInt(key, 0));
        }

        // 清单外：逐类核对一个都不能动
        assertEquals("云盘地址被误删", "https://nas.local:5006/dav",
                store.getString("cloud_webdav_url", null));
        assertEquals("云盘用户名被误删", "carowner", store.getString("cloud_webdav_user", null));
        assertEquals("云盘密码被误删", "cipher-blob", store.getString("cloud_webdav_secret", null));
        assertEquals("音乐库索引被误删", "songA|songB",
                store.getString("music_library_index", null));
        assertEquals("安全模式计数被误删", 2, store.getInt("safety_crash_streak", 0));
        assertEquals("更新回执被误删", "1.0.9", store.getString("update.dismissed_version", null));
        assertEquals("陌生键被误删", "keep-me", store.getString("third_party_flag", null));
    }

    /** 前缀族要按前缀整族清掉（条数随用户操作增长，枚举不完）。 */
    @Test
    public void prefixFamiliesAreClearedAsAFamily() {
        store.putInt("custom_key_action_3", 7);
        store.putInt("custom_key_action_88", 9);
        store.putInt("custom_key_action_404", 11);
        store.putInt("overlay_window_music_x", 100);

        runner.perform();

        assertNull(store.getString("custom_key_action_3", null));
        assertEquals(0, store.getInt("custom_key_action_88", 0));
        assertEquals(0, store.getInt("custom_key_action_404", 0));
        assertEquals(0, store.getInt("overlay_window_music_x", 0));
    }

    // ---------------- 第 4 条：模拟中途断电 ----------------

    /**
     * 只写标记、不删数据 —— 正是「写标记之后、删之前」断电的那一格。
     *
     * <p>下次启动必须能<b>认出来</b>（{@code pending()} 为真），并且 {@code finishPending()}
     * 能把剩下的清完。若认不出来，用户看到的是一个既不是出厂也不是他配置的桌面，
     * 而且再点一次「恢复出厂」才会好——车主根本不知道该点。
     */
    @Test
    public void interruptedResetIsDetectedOnNextStartAndCanBeFinished() {
        seedRealisticValues();
        // 模拟断电：只有标记，没有删除
        store.putBoolean(FactoryResetPlan.MARKER_KEY, true);

        assertTrue("上次没做完必须能被认出来", runner.pending());

        // 下次启动的补清入口
        boolean finished = runner.finishPending();
        assertTrue("补清该成功", finished);
        assertFalse("补清之后标记该清掉", runner.pending());
        assertNull("补清也要真的把版式删掉",
                store.getString("designer_tiles_wallpaper", null));
        assertEquals("补清仍然不许碰云盘", "https://nas.local:5006/dav",
                store.getString("cloud_webdav_url", null));
    }

    /** 没有未完成状态时 {@code finishPending()} 是空操作，一次写盘都不该有。 */
    @Test
    public void finishPendingIsNoOpWhenNothingPending() {
        seedRealisticValues();
        int commitsBefore = prefs.getCommitCount();
        assertFalse(runner.finishPending());
        assertEquals("没有待办时不该写盘", commitsBefore, prefs.getCommitCount());
        assertNotNull(store.getString("designer_tiles_wallpaper", null));
    }

    /** 有键删不掉时标记必须保留：下次启动接着清，而不是从此以为已完成。 */
    @Test
    public void markerStaysWhenSomeKeysCannotBeRemoved() {
        seedRealisticValues();
        // 让 remove 失败：包一层永远返回 false 的实现
        ISettingsStore failing = new FailingRemove(store);
        FactoryResetRunner stubborn = new FactoryResetRunner(failing,
                new FactoryResetRunner.KeyLister() {
                    @Override
                    public List<String> all() {
                        return repository.keys();
                    }
                });

        FactoryResetRunner.Report report = stubborn.perform();

        assertTrue("标记该写上", report.started);
        assertFalse("有失败项时不能算完整成功", report.completed());
        assertTrue("失败数该大于 0", report.failed > 0);
        assertTrue("失败时标记必须保留", stubborn.pending());
    }

    /** 标记都写不上时一步都不许删（否则断电后无从判断删到了哪里）。 */
    @Test
    public void noChangesWhenMarkerCannotBeWritten() {
        seedRealisticValues();
        ISettingsStore noMarker = new NoMarkerStore(store);
        FactoryResetRunner blocked = new FactoryResetRunner(noMarker,
                new FactoryResetRunner.KeyLister() {
                    @Override
                    public List<String> all() {
                        return repository.keys();
                    }
                });

        FactoryResetRunner.Report report = blocked.perform();

        assertFalse("标记写不上就不该开始", report.started);
        assertEquals("一步都不该删", 0, report.removed);
        assertNotNull("版式键必须原样还在",
                store.getString("designer_tiles_wallpaper", null));
    }

    /** 装配缺失（存储口为 null）时如实报「没开始」，不崩。 */
    @Test
    public void nullStorageReportsNotStartedInsteadOfCrashing() {
        FactoryResetRunner broken = new FactoryResetRunner(null, null);
        assertFalse(broken.pending());
        FactoryResetRunner.Report report = broken.perform();
        assertNotNull(report);
        assertFalse(report.started);
        assertEquals(0, report.removed);
    }

    // ---------------- 第 5 条：重置后应用照常可用 ----------------

    /**
     * 「能正常进入首屏」用<b>不等价于清空一切</b>的方式验：
     * 重置之后这个存储仍是可用的一份配置，且<b>保护项与清单外项都还在</b>。
     *
     * <p>为什么这样验才算数：如果实现是 {@code clear()}，那么断言「云盘凭据仍在」会立刻失败。
     * 「清空一切」也能让首屏进来（各单例都有读不到的兜底），但那不是本功能要的行为——
     * 用户丢了云盘密码才是真正的灾难。所以这里把「首屏可用的必要残留」逐项验一遍：
     * 安全模式计数在（不会误判安全模式）、窗口宿主 id 之外的内部记账在、
     * 而版式类读不到（各单例回出厂版式）。
     */
    @Test
    public void resetLeavesTheAppInAUsableNonClearedState() {
        seedRealisticValues();
        runner.perform();

        // 保护项：云盘、音乐库、安全模式、更新回执都在
        assertNotNull("云盘配置没了，用户要重新填地址与密码",
                store.getString("cloud_webdav_url", null));
        assertNotNull("音乐库索引没了，下次要重扫整卷",
                store.getString("music_library_index", null));
        assertEquals("安全模式计数没了，崩溃循环会失去熔断依据",
                2, store.getInt("safety_crash_streak", 0));

        // 清单内的键读不到 —— 这正是各单例「回出厂」的既有入口
        assertNull(store.getString("wallpaper_kind", null));
        assertNull(store.getString("launcher_mode", null));

        // 存储本身仍然可用（首屏各页面会继续通过它读写）
        assertTrue("重置之后存储仍必须可写", store.putString("post_reset_probe", "ok"));
        assertEquals("ok", store.getString("post_reset_probe", null));
    }

    // ---------------- 工具 ----------------

    /** 造一组「真实使用过一段时间」的键值：清单内 + 受保护 + 陌生键各若干。 */
    private void seedRealisticValues() {
        // 清单内（版式 / 壁纸 / 任务 / 快捷键 / 底栏 / 启动偏好）
        store.putString("designer_tiles_wallpaper", "weather:1:3");
        store.putString("designer_span_wallpaper", "weather:2");
        store.putInt("designer_rows_vehicle", 1);
        store.putInt("wallpaper_kind", 2);
        store.putInt("wallpaper_index", 5);
        store.putInt("theme_palette_index", 3);
        store.putString("scheduled_tasks", "{\"tasks\":[]}");
        store.putInt("custom_key_action_88", 9);
        store.putBoolean("custom_key_global_enabled", true);
        store.putString("dock_app_slots", "a,b,c");
        store.putString("desktop_shortcuts", "x,y");
        store.putInt("launcher_mode", 1);
        store.putString("car_model_tier", "e03");
        store.putBoolean("blur_enabled", true);
        store.putInt("hud_brightness", 70);
        store.putInt("screen_brightness_percent", 55);
        store.putBoolean("first_run_guide_seen", true);
        // 受保护（云盘 / 音乐库 / 安全模式 / 更新回执 / 安装标识）
        store.putString("cloud_webdav_url", "https://nas.local:5006/dav");
        store.putString("cloud_webdav_user", "carowner");
        store.putString("cloud_webdav_secret", "cipher-blob");
        store.putInt("cloud_cache_limit_mb", 512);
        store.putString("music_library_index", "songA|songB");
        store.putInt("safety_crash_streak", 2);
        store.putString("update.dismissed_version", "1.0.9");
        store.putString("diagnostic_install_id", "install-abc");
        // 清单外的陌生键（模拟别的模块自己的键）
        store.putString("third_party_flag", "keep-me");
    }

    /** {@code remove} 永远失败的存储口：模拟写闪存失败。 */
    private static final class FailingRemove implements ISettingsStore {

        private final ISettingsStore delegate;

        FailingRemove(ISettingsStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean putString(String key, String value) {
            return delegate.putString(key, value);
        }

        @Override
        public String getString(String key, String defaultValue) {
            return delegate.getString(key, defaultValue);
        }

        @Override
        public boolean putInt(String key, int value) {
            return delegate.putInt(key, value);
        }

        @Override
        public int getInt(String key, int defaultValue) {
            return delegate.getInt(key, defaultValue);
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            return delegate.putBoolean(key, value);
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return delegate.getBoolean(key, defaultValue);
        }

        @Override
        public boolean putLong(String key, long value) {
            return delegate.putLong(key, value);
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return delegate.getLong(key, defaultValue);
        }

        @Override
        public boolean remove(String key) {
            return false;
        }

        @Override
        public boolean clear() {
            return false;
        }
    }

    /** 标记键永远写不上：模拟存储不可写。 */
    private static final class NoMarkerStore implements ISettingsStore {

        private final ISettingsStore delegate;

        NoMarkerStore(ISettingsStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean putString(String key, String value) {
            return delegate.putString(key, value);
        }

        @Override
        public String getString(String key, String defaultValue) {
            return delegate.getString(key, defaultValue);
        }

        @Override
        public boolean putInt(String key, int value) {
            return delegate.putInt(key, value);
        }

        @Override
        public int getInt(String key, int defaultValue) {
            return delegate.getInt(key, defaultValue);
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            return FactoryResetPlan.MARKER_KEY.equals(key) ? false
                    : delegate.putBoolean(key, value);
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return delegate.getBoolean(key, defaultValue);
        }

        @Override
        public boolean putLong(String key, long value) {
            return delegate.putLong(key, value);
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return delegate.getLong(key, defaultValue);
        }

        @Override
        public boolean remove(String key) {
            return delegate.remove(key);
        }

        @Override
        public boolean clear() {
            return delegate.clear();
        }
    }

    /** 只为让 {@link ArrayList} 的 import 有意义（断言里用到集合的构造）。 */
    @SuppressWarnings("unused")
    private static List<String> emptyList() {
        return new ArrayList<String>();
    }
}