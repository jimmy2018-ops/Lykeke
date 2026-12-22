package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 存储根归一化（纯 JVM）：把 {@code /Android/data/<pkg>/files} 与
 * {@code /storage/emulated/0} 两种写法归到同一个「卷根」口径上。
 *
 * <p>不直接调 {@link StorageRoots#discover}——那一步要 Context 与真实挂载信息，
 * 只能在设备上验；这里钉住的是它内部那条纯计算。
 */
public class StorageRootsTest {

    /** 应用私有目录剥成卷根。 */
    @Test
    public void stripsAppPrivateSuffix() {
        assertEquals("/storage/1A2B-3C4D",
                StorageRoots.volumeRootOf("/storage/1A2B-3C4D/Android/data/com.lykeke.launcher/files"));
        assertEquals("/storage/emulated/0",
                StorageRoots.volumeRootOf("/storage/emulated/0/Android/data/com.lykeke.launcher/files/Music"));
    }

    /** 本来就是卷根：原样返回，只削末尾斜杠。 */
    @Test
    public void keepsPlainRoots() {
        assertEquals("/storage/emulated/0", StorageRoots.volumeRootOf("/storage/emulated/0"));
        assertEquals("/storage/udisk", StorageRoots.volumeRootOf("/storage/udisk/"));
        assertEquals("/sdcard", StorageRoots.volumeRootOf("/sdcard"));
    }

    /** 反斜杠与空白被归一。 */
    @Test
    public void normalizesSeparatorsAndWhitespace() {
        assertEquals("/storage/udisk",
                StorageRoots.volumeRootOf("  /storage\\udisk  "));
    }

    /** null / 空 / 全是空白：返回 null，让调用方跳过。 */
    @Test
    public void rejectsDegenerateInput() {
        assertEquals(null, StorageRoots.volumeRootOf(null));
        assertEquals(null, StorageRoots.volumeRootOf(""));
        assertEquals(null, StorageRoots.volumeRootOf("   "));
    }

    /** 归一化清单：去重、保序、剔除根目录与非绝对路径。 */
    @Test
    public void normalizeDeduplicatesAndKeepsOrder() {
        List<String> candidates = Arrays.asList(
                "/storage/emulated/0",
                "/storage/1A2B-3C4D/Android/data/com.lykeke.launcher/files",
                "/storage/emulated/0/",
                "/storage/1A2B-3C4D",
                "/",
                "relative/path",
                null,
                "");
        List<String> roots = StorageRoots.normalize(candidates);
        assertEquals(2, roots.size());
        assertEquals("/storage/emulated/0", roots.get(0));
        assertEquals("/storage/1A2B-3C4D", roots.get(1));
    }

    /** 空入参返回空表，不返回 null。 */
    @Test
    public void normalizeHandlesNull() {
        assertTrue(StorageRoots.normalize(null).isEmpty());
        assertTrue(StorageRoots.normalize(new ArrayList<String>()).isEmpty());
    }

    /** 两个卷只差大小写时算同一个根（FAT32 卷标大小写不敏感）。 */
    @Test
    public void caseVariantsCollapseOnlyByExactText() {
        List<String> roots = StorageRoots.normalize(Arrays.asList(
                "/storage/1A2B-3C4D", "/storage/1a2b-3c4d"));
        assertEquals(2, roots.size());
    }
}
