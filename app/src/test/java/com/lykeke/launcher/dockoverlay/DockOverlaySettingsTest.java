package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：默认必须<b>关</b>——这是会盖在别的应用上的新东西，
 * 用户没开过就不该自己冒出来。落盘键名是契约的一部分，改名等于老配置失效。
 * 读出来的脏值必须被夹到合法区间，且写进去的也得是夹过的值（否则下一次读又要夹一次，
 * 而两次夹取的口径迟早分叉）。
 */
public class DockOverlaySettingsTest {

    /**
     * 自动收回时长的落盘键：生产代码里是 <b>private</b>（只为读旧库残留值），
     * 单测要造脏值只能自己拿字面量。这里抄一份并断言它与生产侧一致，
     * 免得两边各写一个字符串而悄悄分叉。
     */
    private static final String AUTO_COLLAPSE_KEY = "dock_overlay_auto_collapse_ms";

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;
    private ISettingsStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);
        store = SettingsStores.adapt(repository);
    }

    private DockOverlaySettings settings() {
        return new DockOverlaySettings(store);
    }

    // ---------------- 开关 ----------------

    @Test
    public void defaultsToDisabled() {
        assertFalse("出厂必须是关的", settings().isEnabled());
        assertFalse(DockOverlaySettings.DEFAULT_ENABLED);
    }

    @Test
    public void enabledRoundTripsThroughStorage() {
        settings().setEnabled(true);
        assertTrue("开了之后读回来必须还是开", settings().isEnabled());

        settings().setEnabled(false);
        assertFalse(settings().isEnabled());
    }

    @Test
    public void enabledKeyIsTheOneWeRead() {
        settings().setEnabled(true);

        assertTrue("写与读必须是同一个键", prefs.getBoolean(DockOverlaySettings.KEY_ENABLED, false));
        assertEquals("键名是落盘契约的一部分", "dock_overlay_enabled",
                DockOverlaySettings.KEY_ENABLED);
    }

    // ---------------- 样式 ----------------

    @Test
    public void styleDefaultsToSemiTransparent() {
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, settings().style());
        assertEquals(DockOverlayStyle.STYLE_SEMI, DockOverlayStyle.DEFAULT_STYLE);
    }

    @Test
    public void styleRoundTripsAndIsClampedOnWrite() {
        assertEquals(DockOverlayStyle.STYLE_GRADIENT, settings().setStyle(
                DockOverlayStyle.STYLE_GRADIENT));
        assertEquals(DockOverlayStyle.STYLE_GRADIENT, settings().style());

        assertEquals("越界值写进去必须夹过", DockOverlayStyle.DEFAULT_STYLE, settings().setStyle(42));
        assertEquals(DockOverlayStyle.DEFAULT_STYLE,
                prefs.getInt(DockOverlaySettings.KEY_STYLE, -1));
    }

    /** 手改过的脏值读出来也得落在三档之内，不许把越界值交给绘制代码。 */
    @Test
    public void styleReadFromDirtyStorageIsClamped() {
        store.putInt(DockOverlaySettings.KEY_STYLE, -5);
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, settings().style());

        store.putInt(DockOverlaySettings.KEY_STYLE, 77);
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, settings().style());
    }

    // ---------------- 自动收回时长 ----------------

    @Test
    public void autoCollapseDefaultsToFiveSeconds() {
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS, settings().autoCollapseMs());
    }

    /**
     * 库里残留的脏值读出来必须夹回合法区间。
     *
     * <p>本轮删掉了写入口 {@code setAutoCollapseMs}（没人能调它），但<b>读侧夹取不能删</b>：
     * 旧版本 / 手改过的库里可能留下 {@code 0} 或 {@code -42}，直接喂给 {@code postDelayed}
     * 就是「展开后立刻被收掉」。这条测试钉的就是这条读侧夹取。
     */
    @Test
    public void autoCollapseFromDirtyStorageIsClamped() {
        store.putLong(AUTO_COLLAPSE_KEY, 0L);
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS, settings().autoCollapseMs());

        store.putLong(AUTO_COLLAPSE_KEY, -42L);
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS, settings().autoCollapseMs());

        store.putLong(AUTO_COLLAPSE_KEY, Long.MAX_VALUE);
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_MAX_MS, settings().autoCollapseMs());

        store.putLong(AUTO_COLLAPSE_KEY, DockOverlayStyle.AUTO_COLLAPSE_MIN_MS);
        assertEquals("合法值原样读回", DockOverlayStyle.AUTO_COLLAPSE_MIN_MS,
                settings().autoCollapseMs());
    }

    /** 存储缺失（纯内存 / 无 Context）：读默认值、写静默失败，绝不抛。 */
    @Test
    public void missingStorageFallsBackToDefaults() {
        DockOverlaySettings bare = new DockOverlaySettings(null);

        assertFalse(bare.isEnabled());
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, bare.style());
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS, bare.autoCollapseMs());

        bare.setEnabled(true);
        bare.setStyle(DockOverlayStyle.STYLE_GRADIENT);

        assertFalse("没有存储就写不下去，读回来仍是默认", bare.isEnabled());
    }

    /** 每次写都是 {@code commit()} 同步落盘（车机熄火即断电）。 */
    @Test
    public void everyWriteCommitsToDisk() {
        int before = prefs.getCommitCount();

        settings().setEnabled(true);
        settings().setStyle(DockOverlayStyle.STYLE_GRADIENT);

        assertEquals("两次写 = 两次 commit", before + 2, prefs.getCommitCount());
    }
}
