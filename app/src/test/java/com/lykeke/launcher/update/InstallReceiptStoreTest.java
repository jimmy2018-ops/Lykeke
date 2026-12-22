package com.lykeke.launcher.update;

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
 * <p><b>它为什么重要</b>：本包里唯一的「安装成功」系统信号是
 * {@code ACTION_MY_PACKAGE_REPLACED}，而它只在新版本已经跑起来之后才到——
 * 那一刻更新页已经是最新版了。所以「装上了」这件事只能记在盘上，
 * 下次打开页面读出来。这也就意味着：<b>这一笔写坏了，用户就永远看不到
 * 「上次更新装好了」这句话</b>。
 *
 * <p>守四条：①写进去能读回来；②空版本号不许写（不记假成功）；
 * ③读不到时返回空/0 而不是编造；④清账之后回到未记录态。
 */
public class InstallReceiptStoreTest {

    private static final String VERSION = "0.2.0";
    private static final long STAMP = 1_700_000_000_000L;

    private InMemorySharedPreferences prefs;
    private InstallReceiptStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        ISettingsStore settings = SettingsStores.adapt(new StorageRepository(prefs));
        store = new InstallReceiptStore(settings);
    }

    // ---------------- 1. 记账与回读 ----------------

    /** 出厂态没有任何记录。 */
    @Test
    public void freshInstallHasNoReceipt() {
        assertFalse(store.hasReceipt());
        assertEquals(InstallReceiptStore.NONE, store.installedVersion());
        assertEquals(0L, store.installedAtMs());
    }

    /** 记一笔之后三项都对得上。 */
    @Test
    public void markingInstalledLandsBothTheVersionAndTheStamp() {
        assertTrue(store.markInstalled(VERSION, STAMP));
        assertTrue(store.hasReceipt());
        assertEquals(VERSION, store.installedVersion());
        assertEquals(STAMP, store.installedAtMs());
    }

    /** 落在盘上而不是实例里：另取一个存储口读同一份 prefs 也能读到。 */
    @Test
    public void theReceiptSurvivesASecondStoreOverTheSamePrefs() {
        store.markInstalled(VERSION, STAMP);
        InstallReceiptStore reopened =
                new InstallReceiptStore(SettingsStores.adapt(new StorageRepository(prefs)));
        assertEquals(VERSION, reopened.installedVersion());
        assertEquals(STAMP, reopened.installedAtMs());
    }

    /** 再装一个新版本会覆盖旧记录：留下的永远是最近一次。 */
    @Test
    public void aNewerInstallOverwritesTheOldReceipt() {
        store.markInstalled("0.2.0", STAMP);
        store.markInstalled("0.3.0", STAMP + 1000L);
        assertEquals("0.3.0", store.installedVersion());
        assertEquals(STAMP + 1000L, store.installedAtMs());
    }

    /** 版本号前后空白会被裁掉：免得「0.2.0 」与「0.2.0」在比对时对不上。 */
    @Test
    public void versionNameIsTrimmed() {
        store.markInstalled("  0.2.0  ", STAMP);
        assertEquals(VERSION, store.installedVersion());
    }

    // ---------------- 2. 不许记假成功 ----------------

    /**
     * <b>空版本号不许写。</b>
     *
     * <p>读不到版本名时（包管理器被裁过），记一条空记录等于记下「装上了但不知道是什么」——
     * 下次页面读到它只会无从判断。宁可不记。
     */
    @Test
    public void emptyVersionNameIsRejected() {
        assertFalse(store.markInstalled(null, STAMP));
        assertFalse(store.markInstalled("", STAMP));
        assertFalse(store.markInstalled("   ", STAMP));
        assertFalse("被拒的写不该留下任何记录", store.hasReceipt());
        assertEquals(0L, store.installedAtMs());
    }

    /** 存储口缺席（null）时读空、写失败，不抛。 */
    @Test
    public void missingStorageDegradesQuietly() {
        InstallReceiptStore blind = new InstallReceiptStore(SettingsStores.adapt(null));
        assertFalse(blind.hasReceipt());
        assertEquals(InstallReceiptStore.NONE, blind.installedVersion());
        assertEquals(0L, blind.installedAtMs());
        assertFalse(blind.markInstalled(VERSION, STAMP));
    }

    // ---------------- 3. 清账 ----------------

    /** 清账之后回到未记录态。 */
    @Test
    public void clearReturnsToNoReceipt() {
        store.markInstalled(VERSION, STAMP);
        assertTrue(store.clear());
        assertFalse(store.hasReceipt());
        assertEquals(InstallReceiptStore.NONE, store.installedVersion());
        assertEquals(0L, store.installedAtMs());
    }

    /** 清一个本来就没有的记录也不崩。 */
    @Test
    public void clearingAnEmptyReceiptIsHarmless() {
        store.clear();
        assertFalse(store.hasReceipt());
    }

    // ---------------- 4. 键名 ----------------

    /**
     * 两个落盘键的名字必须稳定。
     *
     * <p>它们是跨版本兼容的地基：改名等于旧版本记的账全丢，用户看到的
     * 「上次更新已装好」会突然消失。这条钉住名字不再变。
     */
    @Test
    public void storageKeysAreStable() {
        assertEquals("update.installed_version", InstallReceiptStore.KEY_INSTALLED_VERSION);
        assertEquals("update.installed_at", InstallReceiptStore.KEY_INSTALLED_AT);
    }

    /** 两个键互不相同：写一个不该覆盖另一个。 */
    @Test
    public void theTwoKeysAreDistinct() {
        assertFalse(InstallReceiptStore.KEY_INSTALLED_VERSION
                .equals(InstallReceiptStore.KEY_INSTALLED_AT));
    }
}
