package com.lykeke.launcher.files;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 *
 * <p>{@code data/ApkRootPicker#volumeRootOf} 是那边唯一能在 JVM 上直跑的判定：
 * 它决定「U 盘根」到底是什么。判错了会在扫描清单里多出一层
 * {@code /storage/XXXX/Android/data/com.lykeke.launcher/files} 这种用户
 * 永远看不懂的路径，或者把整个卷根当成目录再列一遍。
 *
 * <p>这里只验「剥后缀」这一条几何事实，不碰 {@code Context}——
 * 真正的根目录选择在 {@code data/ApkRootPicker} 里，它的输入是系统给的路径。
 */
public class VolumeRootTest {

    @Test
    public void stripsTheAppPrivateSuffix() {
        assertEquals("/storage/1A2B-3C4D",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf(
                        "/storage/1A2B-3C4D/Android/data/com.lykeke.launcher/files"));
        assertEquals("/storage/1A2B-3C4D",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf(
                        "/storage/1A2B-3C4D/Android/data/com.lykeke.launcher/files/"));
    }

    @Test
    public void leavesOrdinaryPathsAlone() {
        assertEquals("/sdcard/Download",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf("/sdcard/Download"));
        assertEquals("/storage/1A2B-3C4D",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf("/storage/1A2B-3C4D/"));
    }

    @Test
    public void normalizesSlashesAndBlanks() {
        assertEquals("/sdcard/Download",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf("  /sdcard\\Download  "));
        assertEquals("空白按根处理（调用方会剔掉）", "/",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf("   "));
        assertEquals("/", com.lykeke.launcher.data.ApkRootPicker.volumeRootOf(null));
    }

    @Test
    public void keepsTheRootItself() {
        assertEquals("/", com.lykeke.launcher.data.ApkRootPicker.volumeRootOf("/"));
        assertEquals("/storage/1A2B-3C4D",
                com.lykeke.launcher.data.ApkRootPicker.volumeRootOf(
                        "/storage/1A2B-3C4D/Android/data/com.x/files"));
    }
}
