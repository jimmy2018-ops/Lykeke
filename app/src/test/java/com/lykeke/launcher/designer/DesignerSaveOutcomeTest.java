package com.lykeke.launcher.designer;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>为什么要专门测它</b>：车机上 {@code commit()} 会因闪存只读 / 空间不足失败，
 * 而状态条是用户唯一能看见「到底存没存进去」的地方。一律报成功就是谎报；
 * 反过来纯内存路径一律报失败，一进编辑态就标红，同样不能用。
 */
public class DesignerSaveOutcomeTest {

    private InMemorySharedPreferences prefs;
    private DesignerController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        controller = new DesignerController(new StorageRepository(prefs),
                CapabilityGate.forTest(19));
    }

    @Test
    public void freshControllerReportsSuccess() {
        // 还没写过的时候没有可失败的对象，报失败会让一进编辑态就标红
        assertTrue(controller.lastSaveSucceeded());
    }

    @Test
    public void successfulCommitReportsSuccess() {
        controller.enterEditMode();
        controller.toggleVisible(1);
        controller.exitEditMode(true);
        assertTrue("内存存储 commit 成功，结论必须是成功", controller.lastSaveSucceeded());
    }

    @Test
    public void rollbackDoesNotChangeTheConclusion() {
        controller.enterEditMode();
        controller.exitEditMode(false);
        // 放弃 = 没有写盘，不该因为「没写」而报失败
        assertTrue(controller.lastSaveSucceeded());
    }

    @Test
    public void memoryOnlyPathCountsAsSuccess() {
        DesignerController memoryOnly = new DesignerController(null, CapabilityGate.forTest(19));
        memoryOnly.enterEditMode();
        memoryOnly.toggleVisible(1);
        memoryOnly.exitEditMode(true);
        assertTrue("没有存储源时没有可失败的对象，报成功", memoryOnly.lastSaveSucceeded());
    }

    @Test
    public void writeFailureIsReported() {
        // 模拟闪存只读：commit 返回 false
        DesignerController failing = new DesignerController(
                new StorageRepository(new ReadOnlyPreferences()), CapabilityGate.forTest(19));

        failing.enterEditMode();
        failing.toggleVisible(1);
        failing.exitEditMode(true);
        assertFalse("闪存写不进时必须如实报失败", failing.lastSaveSucceeded());
    }

    /**
     * 只读存储：读写都正常，只有 {@code commit()} 恒返回 false——
     * 正是车机上「闪存只读 / 空间不足」的表现。
     */
    private static final class ReadOnlyPreferences extends InMemorySharedPreferences {

        @Override
        public Editor edit() {
            final Editor delegate = super.edit();
            return new CommitFails(delegate);
        }
    }

    /** 把一次编辑事务包起来，只让 commit 失败。 */
    private static final class CommitFails implements SharedPreferences.Editor {

        private final SharedPreferences.Editor delegate;

        CommitFails(SharedPreferences.Editor delegate) {
            this.delegate = delegate;
        }

        @Override
        public SharedPreferences.Editor putString(String key, String value) {
            delegate.putString(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putStringSet(String key, java.util.Set<String> values) {
            delegate.putStringSet(key, values);
            return this;
        }

        @Override
        public SharedPreferences.Editor putInt(String key, int value) {
            delegate.putInt(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putLong(String key, long value) {
            delegate.putLong(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putFloat(String key, float value) {
            delegate.putFloat(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putBoolean(String key, boolean value) {
            delegate.putBoolean(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor remove(String key) {
            delegate.remove(key);
            return this;
        }

        @Override
        public SharedPreferences.Editor clear() {
            delegate.clear();
            return this;
        }

        @Override
        public boolean commit() {
            return false;
        }

        @Override
        public void apply() {
            delegate.apply();
        }
    }
}
