package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 *
 * <p><b>它守的是什么</b>：{@link PolicyControlJournal} 把账记在四个固定名字的键上。
 * （{@code status_} 前缀），否则两半会互相覆盖账本——恢复时拿错本钱去还债，
 * 最坏的结果是状态栏或导航栏永久留着我们写过的值。
 *
 * <p>因此这里要钉住三件事：
 * <ol>
 *   <li><b>十个方法全都要前缀</b>（含 {@code remove}）——漏一个就有一次读或写落到别人的地盘；</li>
 *   <li><b>{@code putAll} 只落一次盘</b>——journal 靠「一组键一次 commit」防断电，
 *       这里若退化成逐个键转调，那个窗口就又回来了；</li>
 *   <li><b>委托为 null 时退化成空实现</b>——读返回默认值、写返回 false，
 *       绝不能静默当成成功（写不进去必须让调用方知道）。</li>
 * </ol>
 */
public class KeyPrefixedStoreTest {

    private static final String PREFIX = "status_";

    private InMemorySharedPreferences prefs;

    private ISettingsStore root;

    private KeyPrefixedStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        root = SettingsStores.adapt(new StorageRepository(prefs));
        store = new KeyPrefixedStore(root, PREFIX);
    }

    // ---------------- 1. 十个方法全都要前缀 ----------------

    @Test
    public void everyReadAndWriteLandsInThePrefixedNamespac() {
        assertTrue(store.putString("k_str", "v"));
        assertTrue(store.putBoolean("k_bool", true));
        assertTrue(store.putInt("k_int", 7));
        assertTrue(store.putLong("k_long", 11L));

        assertEquals("v", prefs.getString(PREFIX + "k_str", null));
        assertTrue(prefs.getBoolean(PREFIX + "k_bool", false));
        assertEquals(7, prefs.getInt(PREFIX + "k_int", 0));
        assertEquals(11L, prefs.getLong(PREFIX + "k_long", 0L));

        assertEquals("v", store.getString("k_str", null));
        assertTrue(store.getBoolean("k_bool", false));
        assertEquals(7, store.getInt("k_int", 0));
        assertEquals(11L, store.getLong("k_long", 0L));

        assertNull("没加前缀的同名键必须读不到（否则两个命名空间会串）",
                prefs.getString("k_str", null));
    }

    @Test
    public void removeIsPrefixedToo() {
        assertTrue(root.putString("k_str", "root-value"));
        assertTrue(store.putString("k_str", "namespaced-value"));

        assertTrue(store.remove("k_str"));

        assertNull("前缀命名空间里的那个键应被删掉", prefs.getString(PREFIX + "k_str", null));
        assertEquals("根命名空间里的同名键一个字都不许动", "root-value",
                prefs.getString("k_str", null));
    }

    @Test
    public void missingKeysReadTheCallersDefault() {
        assertEquals("d", store.getString("absent", "d"));
        assertEquals(3, store.getInt("absent", 3));
        assertFalse(store.getBoolean("absent", false));
        assertEquals(5L, store.getLong("absent", 5L));
    }

    /**
     * {@code clear()} 原样转发：出厂重置必须清到根存储整份，而不是只清我们这一段。
     *
     * <p>这条不是漏洞，是刻意的语义——「清空全部配置」这个动作的正确范围是整份设置。
     * 用一条断言把决定钉下来，免得将来有人以为它是前缀版而只清一半。
     */
    @Test
    public void clearForwardsToTheRootOnPurpose() {
        assertTrue(root.putString("other_key", "x"));
        assertTrue(store.putString("k_str", "v"));

        assertTrue(store.clear());

        assertNull(prefs.getString("other_key", null));
        assertNull(prefs.getString(PREFIX + "k_str", null));
    }

    // ---------------- 2. putAll 只落一次盘 ----------------

    /**
     * 一组键必须**一次** commit 写完。
     *
     * <p>{@link PolicyControlJournal#takeSnapshot()} 与 {@code clearPending()} 都靠这一点：
     * 分两次落盘，断电落在中间就留下半截账（原值有了、pending 没有），恢复读不到 pending
     * 就当没这回事，用户原值永久丢失。判据是**落盘批次**，不是读源码行号。
     */
    @Test
    public void putAllIsForwardedAsOneCommit() {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("k_a", "1");
        values.put("k_b", Boolean.TRUE);
        values.put("k_c", Integer.valueOf(2));

        int before = prefs.commitBatches().size();
        assertTrue(store.putAll(values));
        List<Set<String>> batches = prefs.commitBatches();

        assertEquals("三个键必须落在同一次落盘里（多一次 commit 就多一个断电窗口）",
                before + 1, batches.size());
        Set<String> written = batches.get(batches.size() - 1);
        assertTrue("键名必须带前缀", written.contains(PREFIX + "k_a"));
        assertTrue(written.contains(PREFIX + "k_b"));
        assertTrue(written.contains(PREFIX + "k_c"));
        assertFalse("不许有没加前缀的键漏进这一批", written.contains("k_a"));
    }

    @Test
    public void putAllWithNothingToWriteRefusesInsteadOfClaimingSuccess() {
        Map<String, Object> empty = new LinkedHashMap<String, Object>();
        assertFalse("空表不许报成功（journal 会据此当成账已落盘）", store.putAll(empty));
        assertFalse(store.putAll(null));
    }

    // ---------------- 3. 空实现的降级 ----------------

    @Test
    public void nullDelegateReadsDefaultsAndRefusesWrites() {
        KeyPrefixedStore bare = new KeyPrefixedStore(null, PREFIX);

        assertEquals("d", bare.getString("k", "d"));
        assertEquals(1, bare.getInt("k", 1));
        assertFalse(bare.getBoolean("k", false));
        assertEquals(2L, bare.getLong("k", 2L));

        assertFalse("没有下游时写必须失败，绝不能静默成功", bare.putString("k", "v"));
        assertFalse(bare.putBoolean("k", true));
        assertFalse(bare.putInt("k", 1));
        assertFalse(bare.putLong("k", 1L));
        assertFalse(bare.remove("k"));
        assertFalse(bare.clear());

        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("k", "v");
        assertFalse(bare.putAll(values));
    }

    @Test
    public void nullPrefixKeepsTheOriginalKeyNames() {
        KeyPrefixedStore plain = new KeyPrefixedStore(root, null);
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("k_a", "1");

        assertTrue(plain.putAll(values));
        assertEquals("1", prefs.getString("k_a", null));
    }

    @Test
    public void nullKeyIsNotTurnedIntoGarbageOnDisk() {
        // 传 null 键本来就是错的调用；拼接成 "status_null" 只会在盘上留一个谁也读不到的垃圾键
        assertFalse(store.putString(null, "v"));
        assertNull(prefs.getString(PREFIX + "null", null));
        assertNull(prefs.getString("null", null));
    }

    /**
     * 两个命名空间各写各的、互不可见——这就是「两本账」的最小证明。
     */
    @Test
    public void twoNamespacesDoNotSeeEachOther() {
        KeyPrefixedStore nav = new KeyPrefixedStore(root, "");
        KeyPrefixedStore status = new KeyPrefixedStore(root, PREFIX);

        nav.putString(PolicyControlJournal.KEY_PENDING, "nav-pending");
        status.putString(PolicyControlJournal.KEY_PENDING, "status-pending");

        assertEquals("nav-pending", nav.getString(PolicyControlJournal.KEY_PENDING, ""));
        assertEquals("status-pending", status.getString(PolicyControlJournal.KEY_PENDING, ""));
        assertEquals("两个命名空间必须落在不同的物理键上", "nav-pending",
                prefs.getString(PolicyControlJournal.KEY_PENDING, ""));
        assertEquals("status-pending",
                prefs.getString(PREFIX + PolicyControlJournal.KEY_PENDING, ""));
    }
}
