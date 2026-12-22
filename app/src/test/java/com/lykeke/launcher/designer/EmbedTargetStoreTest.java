package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>覆盖：没配过是空串（不编造默认包名）、写一次立刻能读回、空白值等于清空（删键，
 * 不在闪存里留一条空值）、无存储源时退化成纯内存态不崩、以及<b>落盘键只有一个</b>
 * （不许顺手写到底栏 / 桌面快捷方式的清单里）。
 */
public class EmbedTargetStoreTest {

    private InMemorySharedPreferences prefs;
    private EmbedTargetStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = new EmbedTargetStore(SettingsStores.adapt(new StorageRepository(prefs)));
    }

    @Test
    public void emptyByDefault() {
        assertEquals("没配过就是空串，不替用户挑一个应用", "", store.packageName());
        assertNull("没配过不该在闪存里留键", prefs.getString(EmbedTargetStore.KEY_EMBED_TARGET, null));
    }

    @Test
    public void commitThenRead() {
        assertTrue(store.commit("com.lynkco.music"));

        assertEquals("com.lynkco.music", store.packageName());
        assertEquals("落盘 key 必须是 embed_target_pkg",
                "com.lynkco.music",
                prefs.getString(EmbedTargetStore.KEY_EMBED_TARGET, null));
    }

    @Test
    public void whitespaceIsTrimmed() {
        store.commit("  com.example.navi  ");

        assertEquals("包名两头的空白不该进闪存", "com.example.navi", store.packageName());
    }

    @Test
    public void blankClearsTheKey() {
        store.commit("com.lynkco.music");
        store.commit("");

        assertEquals("清掉之后是空串", "", store.packageName());
        assertNull("清空要删键，不能留一条空值", prefs.getString(EmbedTargetStore.KEY_EMBED_TARGET, null));
    }

    @Test
    public void nullClearsTheKey() {
        store.commit("com.lynkco.music");
        store.commit(null);

        assertEquals("", store.packageName());
        assertNull(prefs.getString(EmbedTargetStore.KEY_EMBED_TARGET, null));
    }

    @Test
    public void storageLessStoreStaysMemoryOnly() {
        EmbedTargetStore memoryOnly = new EmbedTargetStore(null);
        memoryOnly.commit("com.lynkco.music");

        assertEquals("没有存储源时不留值也不崩", "", memoryOnly.packageName());
        assertFalse("没有存储源时写盘返回 false", memoryOnly.commit("com.lynkco.music"));
    }

    @Test
    public void readIsNeverNull() {
        // 存储层返回 null（键被别的进程清掉）时也要给空串，不把 null 漏给调用方
        assertNotNull(store.packageName());
        assertEquals("", store.packageName());
    }

    @Test
    public void onlyOneKeyIsWritten() {
        store.commit("com.lynkco.music");

        // 底栏应用 / 桌面快捷方式 / 设计器磁贴串都不许被这条路径碰到
        assertNull(prefs.getString("dock_app_slots", null));
        assertNull(prefs.getString("desktop_shortcuts", null));
        assertNull(prefs.getString(DesignerController.KEY_TILES_PREFIX + 1, null));
    }
}
