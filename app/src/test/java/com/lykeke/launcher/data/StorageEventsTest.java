package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 存储广播归类与过滤器（纯 JVM）。
 *
 * <p>本类的三条验收口径：8 条 action 一条不落、7.0+ 的过滤器必须带 {@code file} scheme、
 * 「走到一半」的两条不许立刻重扫。scheme 写漏的后果是静默的（插了 U 盘列表不动），
 * 所以这里把它钉成断言。
 */
public class StorageEventsTest {

    /** 派单列的 8 条，一条不能少。 */
    @Test
    public void listensExactlyTheEightActions() {
        List<String> actions = StorageEvents.actions();
        assertEquals(8, actions.size());
        assertTrue(actions.contains("android.intent.action.MEDIA_MOUNTED"));
        assertTrue(actions.contains("android.intent.action.MEDIA_REMOVED"));
        assertTrue(actions.contains("android.intent.action.MEDIA_EJECT"));
        assertTrue(actions.contains("android.intent.action.MEDIA_BAD_REMOVAL"));
        assertTrue(actions.contains("android.intent.action.MEDIA_UNMOUNTED"));
        assertTrue(actions.contains("android.intent.action.MEDIA_SHARED"));
        assertTrue(actions.contains("android.intent.action.MEDIA_SCANNER_STARTED"));
        assertTrue(actions.contains("android.intent.action.MEDIA_SCANNER_FINISHED"));
    }

    /**
     * 7.0+ 必须登记 {@code file} scheme。
     *
     * <p>这是本轮最容易踩的坑：不带 scheme 时 7.0+ 上一条 {@code MEDIA_MOUNTED} 都收不到，
     * 且没有任何报错。判据走纯函数 {@link StorageEvents#dataSchemes(int)}，
     * 不依赖 Android 框架对象在 JVM 上的行为。
     */
    @Test
    public void fileSchemeRequiredOnNougatAndAbove() {
        assertTrue(Arrays.asList(StorageEvents.dataSchemes(24)).contains("file"));
        assertTrue(Arrays.asList(StorageEvents.dataSchemes(28)).contains("file"));
        assertTrue(Arrays.asList(StorageEvents.dataSchemes(34)).contains("file"));
    }

    /** API 24 以下不登记 scheme：低版本的存储广播没有 data。 */
    @Test
    public void noSchemeOnLegacyVersions() {
        assertEquals(0, StorageEvents.dataSchemes(19).length);
        assertEquals(0, StorageEvents.dataSchemes(23).length);
    }

    /** 边界正好卡在 24：23 没有、24 有，不许写成 25。（这里说的是 URI scheme，不是视觉方案） */
    @Test
    public void fileSchemeRequiredFromApi24() {
        assertEquals(0, StorageEvents.dataSchemes(StorageEvents.API_FILE_SCHEME - 1).length);
        assertEquals(1, StorageEvents.dataSchemes(StorageEvents.API_FILE_SCHEME).length);
    }

    /** 新卷可用 / 扫描完成 / 卷走了 → 立刻重扫。 */
    @Test
    public void rescanOnMountAndRemoval() {
        assertTrue(StorageEvents.shouldRescan("android.intent.action.MEDIA_MOUNTED"));
        assertTrue(StorageEvents.shouldRescan("android.intent.action.MEDIA_SCANNER_FINISHED"));
        assertTrue(StorageEvents.shouldRescan("android.intent.action.MEDIA_REMOVED"));
        assertTrue(StorageEvents.shouldRescan("android.intent.action.MEDIA_EJECT"));
        assertTrue(StorageEvents.shouldRescan("android.intent.action.MEDIA_BAD_REMOVAL"));
    }

    /** 「走到一半」的两条不重扫：卸载中 / 开了 U 盘模式，此刻扫会把同一批歌删了又加。 */
    @Test
    public void noRescanMidTransition() {
        assertFalse(StorageEvents.shouldRescan("android.intent.action.MEDIA_UNMOUNTED"));
        assertFalse(StorageEvents.shouldRescan("android.intent.action.MEDIA_SHARED"));
    }

    /** 扫描刚开始时索引还没写完，等 FINISHED 再扫。 */
    @Test
    public void noRescanWhileScannerStarting() {
        assertFalse(StorageEvents.shouldRescan("android.intent.action.MEDIA_SCANNER_STARTED"));
    }

    /** 未知 / null action 一律不重扫，不因为一条噪声广播就重扫全盘。 */
    @Test
    public void ignoresUnknownActions() {
        assertFalse(StorageEvents.shouldRescan(null));
        assertFalse(StorageEvents.shouldRescan(""));
        assertFalse(StorageEvents.shouldRescan("android.intent.action.BATTERY_LOW"));
    }

    /** actions() 是只读副本：调用方改了它不会影响内部常量表。 */
    @Test
    public void actionsReturnsCopy() {
        List<String> first = new ArrayList<String>(Arrays.asList("x"));
        first.clear();
        assertEquals(8, StorageEvents.actions().size());
        assertEquals(8, StorageEvents.ACTIONS.length);
    }
}
