package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.AppAliasStore;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>守三件事：<b>落盘格式是契约</b>（{@code 包名=别名}，{@code \n} 分隔，不转义，
 * 含保留字符的条目一律丢弃）；<b>null 语义</b>（无别名返回 null 而不是空串，
 * 存储源为 null 时一个方法都不崩）；<b>每次改动都即时落盘</b>（车机熄火即断电）。
 *
 * <p>纯 JVM：{@link InMemorySharedPreferences} 当存储源，跑起来不需要模拟器。
 */
public class AppAliasStoreTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    // ---------------- 读写基本盘 ----------------

    @Test
    public void aliasOfReturnsNullWhenAbsent() {
        AppAliasStore store = new AppAliasStore(storage);
        assertNull("没有别名必须是 null，不能是空串", store.aliasOf("com.example.none"));
        assertNull(store.aliasOf(null));
        assertNull(store.aliasOf("   "));
    }

    @Test
    public void setAliasThenAliasOfReadsItBack() {
        AppAliasStore store = new AppAliasStore(storage);
        assertTrue(store.setAlias("com.example.app", "我的导航"));
        assertEquals("我的导航", store.aliasOf("com.example.app"));
    }

    @Test
    public void setAliasPersistsWithCommitOnEveryCall() {
        AppAliasStore store = new AppAliasStore(storage);
        int before = prefs.getCommitCount();
        store.setAlias("com.example.app", "导航");
        assertEquals("一次改名必须落一次盘", before + 1, prefs.getCommitCount());
        assertEquals("com.example.app=导航",
                storage.getString(AppAliasStore.KEY_ALIASES, null));
    }

    @Test
    public void aliasesSurviveARestart() {
        new AppAliasStore(storage).setAlias("com.example.app", "导航");
        // 新实例从同一份存储源重建，等价于「熄火重启后再读」
        AppAliasStore reopened = new AppAliasStore(storage);
        assertEquals("导航", reopened.aliasOf("com.example.app"));
    }

    // ---------------- 拒收与截断 ----------------

    @Test
    public void blankOrNullArgumentsAreRejectedWithoutPersisting() {
        AppAliasStore store = new AppAliasStore(storage);
        int before = prefs.getCommitCount();
        assertFalse(store.setAlias(null, "名字"));
        assertFalse(store.setAlias("com.example.app", null));
        assertFalse(store.setAlias("  ", "名字"));
        assertFalse(store.setAlias("com.example.app", "   "));
        assertEquals("拒收的写不许落盘", before, prefs.getCommitCount());
        assertNull(store.aliasOf("com.example.app"));
    }

    @Test
    public void tooLongAliasIsTruncatedNotRejected() {
        AppAliasStore store = new AppAliasStore(storage);
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            longName.append('A');
        }
        assertTrue("超长是截断，不该整次拒绝", store.setAlias("com.example.app", longName.toString()));
        String saved = store.aliasOf("com.example.app");
        assertEquals(AppAliasStore.MAX_ALIAS_LENGTH, saved.length());
        assertEquals(24, AppAliasStore.MAX_ALIAS_LENGTH);
    }

    @Test
    public void exactlyMaxLengthAliasIsKeptAsIs() {
        StringBuilder exact = new StringBuilder();
        for (int i = 0; i < AppAliasStore.MAX_ALIAS_LENGTH; i++) {
            exact.append('B');
        }
        AppAliasStore store = new AppAliasStore(storage);
        assertTrue(store.setAlias("com.example.app", exact.toString()));
        assertEquals(exact.toString(), store.aliasOf("com.example.app"));
    }

    @Test
    public void aliasWithReservedCharactersIsDropped() {
        AppAliasStore store = new AppAliasStore(storage);
        int before = prefs.getCommitCount();
        assertFalse("别名含 = 无法表示", store.setAlias("com.example.app", "a=b"));
        assertFalse("别名含换行无法表示", store.setAlias("com.example.app", "a\nb"));
        assertFalse("包名含 = 也无法表示", store.setAlias("com=example", "名字"));
        assertFalse("包名含换行也无法表示", store.setAlias("com\nexample", "名字"));
        assertEquals("丢弃的条目不许落盘", before, prefs.getCommitCount());
        assertNull(store.aliasOf("com.example.app"));
    }

    @Test
    public void droppedEntryDoesNotDisturbExistingEntries() {
        AppAliasStore store = new AppAliasStore(storage);
        store.setAlias("com.example.keep", "保留");
        assertFalse(store.setAlias("com.example.keep", "坏=名字"));
        assertEquals("一次被拒的写不许把已有别名改掉", "保留", store.aliasOf("com.example.keep"));
    }

    // ---------------- 清除（幂等） ----------------

    @Test
    public void clearAliasRestoresTheOriginalName() {
        AppAliasStore store = new AppAliasStore(storage);
        store.setAlias("com.example.app", "导航");
        assertTrue(store.clearAlias("com.example.app"));
        assertNull(store.aliasOf("com.example.app"));
        assertNull("删空后落盘键也要消失，不留空串",
                storage.getString(AppAliasStore.KEY_ALIASES, null));
    }

    @Test
    public void clearAliasIsIdempotent() {
        AppAliasStore store = new AppAliasStore(storage);
        assertTrue("本来就没有该别名也返回 true", store.clearAlias("com.example.none"));
        assertTrue(store.clearAlias(null));
        assertTrue(store.clearAlias(""));
        assertNull(store.aliasOf("com.example.none"));
    }

    @Test
    public void clearingOneAliasKeepsTheOthers() {
        AppAliasStore store = new AppAliasStore(storage);
        store.setAlias("com.a", "甲");
        store.setAlias("com.b", "乙");
        store.clearAlias("com.a");
        assertNull(store.aliasOf("com.a"));
        assertEquals("乙", store.aliasOf("com.b"));
    }

    // ---------------- 序列化往返 ----------------

    @Test
    public void serializeUsesTheContractFormatAndRoundTrips() {
        AppAliasStore store = new AppAliasStore(storage);
        store.setAlias("com.a", "甲");
        store.setAlias("com.b", "乙");
        String raw = store.serialize();
        assertEquals("com.a=甲\ncom.b=乙", raw);

        AppAliasStore restored = new AppAliasStore(null);
        restored.reload(raw);
        assertEquals("甲", restored.aliasOf("com.a"));
        assertEquals("乙", restored.aliasOf("com.b"));
        assertEquals(raw, restored.serialize());
    }

    @Test
    public void emptyTableSerializesToEmptyStringNotNull() {
        AppAliasStore store = new AppAliasStore(null);
        assertEquals("", store.serialize());
        store.setAlias("com.a", "甲");
        store.clearAlias("com.a");
        assertEquals("", store.serialize());
    }

    @Test
    public void badLinesAreSkippedInsteadOfKillingTheTable() {
        AppAliasStore store = new AppAliasStore(null);
        store.reload("com.good=好\n"
                + "这行没有分隔符\n"
                + "=只有值没有键\n"
                + "com.novalue=\n"
                + "\n"
                + "com.good2=也好");
        assertEquals("好", store.aliasOf("com.good"));
        assertEquals("也好", store.aliasOf("com.good2"));
        assertEquals("坏行不许留在表里", "com.good=好\ncom.good2=也好", store.serialize());
    }

    @Test
    public void reloadReplacesInsteadOfMerging() {
        AppAliasStore store = new AppAliasStore(storage);
        store.setAlias("com.a", "旧");
        store.reload("com.b=新");
        assertNull("reload 是整表重建，旧条目必须消失", store.aliasOf("com.a"));
        assertEquals("新", store.aliasOf("com.b"));
    }

    @Test
    public void reloadToleratesNullAndEmpty() {
        AppAliasStore store = new AppAliasStore(null);
        store.reload(null);
        assertEquals("", store.serialize());
        store.setAlias("com.a", "甲");
        store.reload("");
        assertNull(store.aliasOf("com.a"));
    }

    @Test
    public void entryWithTwoSeparatorsIsSkippedOnReload() {
        AppAliasStore store = new AppAliasStore(null);
        // 别名里再出现 = ：按契约无法表示，整行跳过，不做二次切分猜测
        store.reload("com.a=甲=乙");
        assertNull("含第二个等号的行按契约整行丢弃", store.aliasOf("com.a"));
        assertEquals("", store.serialize());
    }

    // ---------------- 显示名回落 ----------------

    @Test
    public void displayNamePrefersTheAliasAndFallsBackToTheLabel() {
        AppAliasStore store = new AppAliasStore(storage);
        assertEquals("系统名", store.displayName("com.example.app", "系统名"));
        store.setAlias("com.example.app", "我的名字");
        assertEquals("我的名字", store.displayName("com.example.app", "系统名"));
        assertEquals("我的名字", store.displayName("com.example.app", null));
    }

    @Test
    public void displayNameReturnsTheFallbackVerbatimIncludingNull() {
        AppAliasStore store = new AppAliasStore(null);
        assertNull("没有别名也没有系统名时如实返回 null", store.displayName("com.none", null));
        assertEquals("", store.displayName("com.none", ""));
    }

    // ---------------- 存储源为 null（纯内存模式） ----------------

    @Test
    public void nullStorageDegradesToAnInMemoryTableWithoutThrowing() {
        AppAliasStore store = new AppAliasStore(null);
        assertNull(store.aliasOf("com.a"));
        assertTrue(store.setAlias("com.a", "甲"));
        assertEquals("甲", store.aliasOf("com.a"));
        assertEquals("com.a=甲", store.serialize());
        assertTrue(store.clearAlias("com.a"));
        assertNull(store.aliasOf("com.a"));
        assertFalse(store.setAlias(null, null));
    }

    @Test
    public void storeReadsBackWhatIsAlreadyOnDiskOnConstruction() {
        storage.putString(AppAliasStore.KEY_ALIASES, "com.a=甲\ncom.b=乙");
        AppAliasStore store = new AppAliasStore(storage);
        assertEquals("甲", store.aliasOf("com.a"));
        assertEquals("乙", store.aliasOf("com.b"));
    }
}
