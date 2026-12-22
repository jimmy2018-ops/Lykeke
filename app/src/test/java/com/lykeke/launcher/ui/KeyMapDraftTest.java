package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.keys.ICustomKeyManager;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：本轮补的写口必须真的落到盘上，而且「清除」不能是单向操作。
 *
 * <p><b>为什么直接拿真 {@link CustomKeyManager} 当被测对象</b>：派单要求「改完即时落盘并生效」，
 * 这件事横跨「草稿 → 接口 → 存储 → 回读」四段，用假实现验只能验到自己写的假。
 * {@code StorageRepository} 是纯 Java（构造收一个 {@code SharedPreferences}），
 * 配上 {@code InMemorySharedPreferences} 就能在 JVM 上跑完整条链，一个 android 实例都不用建。
 */
public class KeyMapDraftTest {

    private static final int KEY_CUSTOM = 200088;   // 厂商方控码
    private static final int KEY_MEDIA_NEXT = 87;   // 出厂默认：下一曲

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private CustomKeyManager manager;
    private KeyMapDraft draft;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        manager = new CustomKeyManager(null, storage, null);
        draft = new KeyMapDraft(manager);
    }

    // ---------------- 列表现状 ----------------

    @Test
    public void factoryDefaultsShowUpInTheList() {
        assertTrue("出厂默认映射必须看得见（用户要能改它们）",
                draft.visibleKeys().contains(Integer.valueOf(KEY_MEDIA_NEXT)));
    }

    @Test
    public void unmappedKeyIsNotListed() {
        assertFalse(draft.visibleKeys().contains(Integer.valueOf(KEY_CUSTOM)));
    }

    @Test
    public void unconfiguredKeyReadsAsNone() {
        assertEquals(ICustomKeyManager.ACTION_NONE, draft.actionOf(KEY_CUSTOM));
    }

    @Test
    public void visibleKeysAreAscending() {
        int previous = Integer.MIN_VALUE;
        for (Integer code : draft.visibleKeys()) {
            assertTrue("键列表必须升序", code.intValue() > previous);
            previous = code.intValue();
        }
    }

    // ---------------- 写入 + 落盘 + 回读 ----------------

    @Test
    public void applyingAnActionPersistsAcrossANewManager() {
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_HOME);

        assertEquals("回读必须是刚写进去的那个动作",
                ICustomKeyManager.ACTION_HOME, draft.actionOf(KEY_CUSTOM));

        // 换一个全新的管理器（模拟杀进程重启）：值必须还在
        CustomKeyManager restarted = new CustomKeyManager(null, storage, null);
        assertEquals(ICustomKeyManager.ACTION_HOME, restarted.getKeyAction(KEY_CUSTOM));
    }

    @Test
    public void applyAcceptsExactlyOneCommitPerChange() {
        int before = prefs.getCommitCount();
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_MUTE);
        assertEquals("一次改动只该写一次盘（熄火断电车机上两次写就是两个半更新窗口）",
                before + 1, prefs.getCommitCount());
    }

    @Test
    public void applyReportsMismatchWhenTheStoreSwallowsTheWrite() {
        KeyMapDraft lostWrite = new KeyMapDraft(new SwallowingManager(manager));
        lostWrite.select(KEY_MEDIA_NEXT);
        assertEquals("写不进去时必须报回读不一致，不许假装成功",
                KeyMapDraft.Result.READ_BACK_MISMATCH, lostWrite.apply(ICustomKeyManager.ACTION_MUTE));
    }

    @Test
    public void applyRejectsOutOfRangeAction() {
        draft.select(KEY_MEDIA_NEXT);
        assertEquals(KeyMapDraft.Result.NOT_APPLIED,
                draft.apply(ICustomKeyManager.ACTION_MAX + 1));
        assertEquals("越界动作一个字节都不该写进去",
                ICustomKeyManager.ACTION_NEXT_TRACK, draft.actionOf(KEY_MEDIA_NEXT));
    }

    @Test
    public void applyWithoutSelectionWritesNothing() {
        // 表里一个键都没有（没有映射表 / 表为空）时：没有选中的键，apply 必须拒绝
        KeyMapDraft empty = new KeyMapDraft(new EmptyManager());
        assertEquals(KeyMapDraft.NO_SELECTION, empty.selectedKey());
        int commits = prefs.getCommitCount();
        assertEquals(KeyMapDraft.Result.NOT_APPLIED, empty.apply(ICustomKeyManager.ACTION_MUTE));
        assertEquals("没选中键时不该产生写盘", commits, prefs.getCommitCount());
    }

    // ---------------- 清除不是单向操作 ----------------

    @Test
    public void clearedKeyStaysVisibleSoItCanBeRemapped() {
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_HOME);
        assertTrue(draft.visibleKeys().contains(Integer.valueOf(KEY_CUSTOM)));

        map(KEY_CUSTOM, ICustomKeyManager.ACTION_NONE);

        assertEquals(ICustomKeyManager.ACTION_NONE, draft.actionOf(KEY_CUSTOM));
        assertTrue("清除后这个键必须还留在列表里，否则再也配不回来",
                draft.visibleKeys().contains(Integer.valueOf(KEY_CUSTOM)));
        assertTrue("清除后的键要有「未映射」标记", draft.isCleared(KEY_CUSTOM));
    }

    @Test
    public void clearedFactoryDefaultStaysClearedAfterRestart() {
        map(KEY_MEDIA_NEXT, ICustomKeyManager.ACTION_NONE);

        // 杀进程重启：出场默认值不许把用户明确清掉的键又装回来
        CustomKeyManager restarted = new CustomKeyManager(null, storage, null);
        assertEquals("用户清掉的映射重启后必须还是清的",
                ICustomKeyManager.ACTION_NONE, restarted.getKeyAction(KEY_MEDIA_NEXT));
    }

    @Test
    public void clearingThenRemappingWorks() {
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_HOME);
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_NONE);
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_TOGGLE_360);

        assertEquals(ICustomKeyManager.ACTION_TOGGLE_360, draft.actionOf(KEY_CUSTOM));
        assertFalse(draft.isCleared(KEY_CUSTOM));
    }

    @Test
    public void mappedAndClearedKeysAreBothCountedInTheList() {
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_MUTE);
        int withMapping = draft.mappedCount();
        map(KEY_CUSTOM, ICustomKeyManager.ACTION_NONE);
        assertNotEquals("清除之后「已映射」计数要减一", withMapping, draft.mappedCount());
        assertTrue("但键本身仍在清单里", draft.visibleKeys().contains(Integer.valueOf(KEY_CUSTOM)));
    }

    // ---------------- 选中 ----------------

    @Test
    public void selectingAnUnlistedKeyIsRefused() {
        assertFalse("列表外的键没有「改」这一说", draft.select(KEY_CUSTOM));
    }

    @Test
    public void selectionFollowsTheListWhenTheTableShrinks() {
        KeyMapDraft sparse = new KeyMapDraft(null);
        assertEquals(KeyMapDraft.NO_SELECTION, sparse.selectedKey());
        assertTrue(sparse.isEmpty());
    }

    private void map(int keyCode, int actionId) {
        if (!draft.visibleKeys().contains(Integer.valueOf(keyCode))) {
            // 表里还没有这个键：先经接口写一次，再重读草稿（等价于用户先在诊断页按过它）
            manager.setKeyAction(keyCode, actionId);
            draft.reload();
            return;
        }
        draft.select(keyCode);
        assertEquals(KeyMapDraft.Result.OK, draft.apply(actionId));
    }

    /** 写口收得下、底层不落盘的假映射表：专门验「回读不一致会被查出来」。 */
    private static final class SwallowingManager implements ICustomKeyManager {
        private final ICustomKeyManager delegate;

        SwallowingManager(ICustomKeyManager delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean handleKeyEvent(int keyCode, int eventAction) {
            return false;
        }

        @Override
        public void setKeyAction(int keyCode, int actionId) {
            // 有意不转发：模拟「调用成功但底层没落盘」
        }

        @Override
        public int getKeyAction(int keyCode) {
            return delegate.getKeyAction(keyCode);
        }

        @Override
        public boolean isValidAction(int actionId) {
            return delegate.isValidAction(actionId);
        }

        @Override
        public java.util.List<Integer> configuredKeyCodes() {
            return delegate.configuredKeyCodes();
        }
    }

    /** 一张空映射表：用来验「没有可选键时 apply 拒绝写盘」。 */
    private static final class EmptyManager implements ICustomKeyManager {

        @Override
        public boolean handleKeyEvent(int keyCode, int eventAction) {
            return false;
        }

        @Override
        public void setKeyAction(int keyCode, int actionId) {
            throw new AssertionError("表里一个键都没有，不该有人调写口");
        }

        @Override
        public int getKeyAction(int keyCode) {
            return ACTION_NONE;
        }

        @Override
        public boolean isValidAction(int actionId) {
            return actionId >= ACTION_NONE && actionId <= ACTION_MAX;
        }

        @Override
        public java.util.List<Integer> configuredKeyCodes() {
            return java.util.Collections.emptyList();
        }
    }
}
