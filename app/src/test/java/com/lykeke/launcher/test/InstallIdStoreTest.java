package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.InstallIdStore;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 *
 * <p>守四件事：<b>首次生成后稳定</b>（同一个存储源读多少次都是同一个号）；
 * <b>跨实例稳定</b>（进程重启后从落盘值恢复，不会换号）；<b>形态合规</b>
 * （16 位小写十六进制）；<b>与车辆信息无关</b>（不含 VIN / 机型 / 坐标一类内容，
 * 也不把 VIN 当号存）。
 *
 * <p>纯 JVM：{@link InMemorySharedPreferences} 当存储源，不碰真实闪存。
 */
public class InstallIdStoreTest {

    /** 形状合法的假车架号，只在内存里用。 */
    private static final String FAKE_VIN = "LSVAA23B1C2100001";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    // ---------------- 首次生成与稳定性 ----------------

    @Test
    public void firstCallGeneratesAndPersistsAnId() {
        InstallIdStore store = new InstallIdStore(storage);
        String id = store.installId();
        assertNotNull(id);
        assertEquals("长度固定 16", InstallIdStore.LENGTH, id.length());
        assertEquals("首次调用必须落盘，否则进程重启就换号了",
                id, storage.getString(InstallIdStore.KEY_INSTALL_ID, null));
    }

    @Test
    public void idIsStableAcrossRepeatedCalls() {
        InstallIdStore store = new InstallIdStore(storage);
        String first = store.installId();
        for (int i = 0; i < 20; i++) {
            assertEquals("同一实例重复取值不许换号", first, store.installId());
        }
    }

    @Test
    public void idIsStableAcrossInstances() {
        String first = new InstallIdStore(storage).installId();
        String second = new InstallIdStore(storage).installId();
        assertEquals("换一个实例（模拟进程重启）也必须读到同一个号", first, second);
    }

    @Test
    public void idIsStableWhenTheStoredValueWasUpperCase() {
        storage.putString(InstallIdStore.KEY_INSTALL_ID, "0123456789ABCDEF");
        String id = new InstallIdStore(storage).installId();
        assertEquals("大小写归一化后再用，不重新生成", "0123456789abcdef", id);
    }

    // ---------------- 形态 ----------------

    @Test
    public void idIsLowercaseHexOfFixedLength() {
        String id = new InstallIdStore(storage).installId();
        assertEquals(InstallIdStore.LENGTH, id.length());
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            assertTrue("第 " + i + " 位不是小写十六进制：" + c, ok);
        }
    }

    @Test
    public void generatedIdsDifferAcrossFreshStores() {
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < 12; i++) {
            String id = new InstallIdStore(
                    new StorageRepository(new InMemorySharedPreferences())).installId();
            assertTrue("随机号撞号了，随机源有问题：" + id, seen.add(id));
        }
    }

    @Test
    public void randomHexIsAlwaysFullWidth() {
        // 高位补零不许省：短号会与别的号混淆。连续生成 200 个新号，长度必须恒定。
        for (int i = 0; i < 200; i++) {
            String id = new InstallIdStore(
                    new StorageRepository(new InMemorySharedPreferences())).installId();
            assertEquals("高位补零不许省（短号会与别的号混淆）",
                    InstallIdStore.LENGTH, id.length());
        }
    }

    // ---------------- 畸形落盘值 ----------------

    @Test
    public void malformedStoredValueIsRegenerated() {
        String[] bad = {"", "   ", "short", "0123456789abcdef0", "zzzzzzzzzzzzzzzz",
                "0123456789abcde-", "0123456789ABCG"};
        for (String value : bad) {
            InMemorySharedPreferences fresh = new InMemorySharedPreferences();
            StorageRepository repo = new StorageRepository(fresh);
            repo.putString(InstallIdStore.KEY_INSTALL_ID, value);
            String id = new InstallIdStore(repo).installId();
            assertEquals("畸形落盘值应触发重新生成：" + value,
                    InstallIdStore.LENGTH, id.length());
            assertNotEquals("重新生成后落盘值要更新：" + value, value, id);
        }
    }

    @Test
    public void normalizeRejectsEverythingButSixteenHexChars() {
        assertNull(InstallIdStore.normalize(null));
        assertNull(InstallIdStore.normalize(""));
        assertNull(InstallIdStore.normalize("0123456789abcde"));
        assertNull(InstallIdStore.normalize("0123456789abcdef0"));
        assertNull(InstallIdStore.normalize("0123456789abcdeg"));
        assertEquals("0123456789abcdef", InstallIdStore.normalize("0123456789ABCDEF"));
        assertEquals("两头空白要容忍（手改过的配置里常见）",
                "0123456789abcdef", InstallIdStore.normalize("  0123456789abcdef  "));
    }

    // ---------------- 与车辆信息无关 ----------------

    @Test
    public void idCarriesNoVehicleIdentity() {
        String id = new InstallIdStore(storage).installId();
        assertFalse("安装号里不许出现假车架号", id.toLowerCase().contains(FAKE_VIN.toLowerCase()));
        assertFalse("安装号只能是十六进制", id.contains("."));
        assertFalse("安装号里不许出现分隔符", id.contains("-"));
        assertFalse("安装号里不许出现机型串", id.toLowerCase().contains("lynkco"));
    }

    @Test
    public void storedValueIsNeverAVin() {
        new InstallIdStore(storage).installId();
        String stored = storage.getString(InstallIdStore.KEY_INSTALL_ID, null);
        assertNotNull(stored);
        assertFalse("落盘值不许是车架号", stored.toUpperCase().contains(FAKE_VIN));
        assertEquals("落盘值必须能被 normalize 认出来",
                stored, InstallIdStore.normalize(stored));
    }

    @Test
    public void storeWorksWithoutAStorageSource() {
        String id = new InstallIdStore(null).installId();
        assertEquals("没有存储源也要给出可用的号（本次进程内有效）",
                InstallIdStore.LENGTH, id.length());
    }
}
