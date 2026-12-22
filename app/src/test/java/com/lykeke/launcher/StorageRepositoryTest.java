package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 老车机即时落盘存储源单元测试。
 * 验证所有写入必须同步执行 commit()，防止熄火瞬间断电丢配置。
 */
public class StorageRepositoryTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);
    }

    @Test
    public void putAndGetStringCallsCommit() {
        int initialCommits = prefs.getCommitCount();
        boolean success = repository.putString("test_str", "lynkco_value");
        assertTrue(success);
        assertEquals(initialCommits + 1, prefs.getCommitCount());
        assertEquals("lynkco_value", repository.getString("test_str", "default"));
    }

    @Test
    public void putAndGetIntCallsCommit() {
        int initialCommits = prefs.getCommitCount();
        boolean success = repository.putInt("test_int", 1093);
        assertTrue(success);
        assertEquals(initialCommits + 1, prefs.getCommitCount());
        assertEquals(1093, repository.getInt("test_int", 0));
    }

    @Test
    public void putAndGetBooleanCallsCommit() {
        int initialCommits = prefs.getCommitCount();
        boolean success = repository.putBoolean("test_bool", true);
        assertTrue(success);
        assertEquals(initialCommits + 1, prefs.getCommitCount());
        assertTrue(repository.getBoolean("test_bool", false));
    }

    @Test
    public void putAndGetLongCallsCommit() {
        int initialCommits = prefs.getCommitCount();
        boolean success = repository.putLong("test_long", 999999999L);
        assertTrue(success);
        assertEquals(initialCommits + 1, prefs.getCommitCount());
        assertEquals(999999999L, repository.getLong("test_long", 0L));
    }

    @Test
    public void removeAndClearCallsCommit() {
        repository.putString("k1", "v1");
        repository.putString("k2", "v2");
        int commitBeforeRemove = prefs.getCommitCount();

        boolean removeOk = repository.remove("k1");
        assertTrue(removeOk);
        assertEquals(commitBeforeRemove + 1, prefs.getCommitCount());
        assertEquals("default", repository.getString("k1", "default"));

        boolean clearOk = repository.clear();
        assertTrue(clearOk);
        assertEquals(commitBeforeRemove + 2, prefs.getCommitCount());
        assertEquals("default", repository.getString("k2", "default"));
    }

    @Test
    public void nullKeyHandling() {
        assertFalse(repository.putString(null, "val"));
        assertFalse(repository.putInt(null, 1));
        assertFalse(repository.putBoolean(null, true));
        assertFalse(repository.putLong(null, 100L));
        assertFalse(repository.remove(null));
        assertEquals("fallback", repository.getString(null, "fallback"));
        assertEquals(42, repository.getInt(null, 42));
    }
}
