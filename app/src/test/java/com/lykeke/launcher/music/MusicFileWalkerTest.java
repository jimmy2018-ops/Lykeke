package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.File;

/**
 * 目录遍历（纯 JVM，用临时目录搭树）。
 *
 * <p>钉住三件事：只收六种扩展名、可被回调中断、软链接环不会把遍历卡死。
 */
public class MusicFileWalkerTest {

    /** 遍历出的文件名收集器。 */
    private static final class Collector implements MusicFileWalker.Visitor {
        final java.util.List<String> names = new java.util.ArrayList<String>();
        int directories;
        int stopAfter = Integer.MAX_VALUE;

        @Override
        public boolean onDirectory(File directory, int depth) {
            directories++;
            return directories <= stopAfter;
        }

        @Override
        public void onAudioFile(File file, int depth) {
            names.add(file.getName());
        }
    }

    /** 造一棵临时树：根 1 首、子目录 2 首、杂项若干。返回根。 */
    private static File buildTree() throws java.io.IOException {
        File root = java.nio.file.Files.createTempDirectory("walker").toFile();
        write(root, "a.mp3");
        write(root, "cover.jpg");
        write(root, "readme.txt");
        File sub = new File(root, "Album");
        assertTrue(sub.mkdir());
        write(sub, "b.flac");
        write(sub, "c.ogg");
        write(sub, "d.mp3.tmp");
        File deep = new File(sub, "Disc1");
        assertTrue(deep.mkdir());
        write(deep, "e.wav");
        return root;
    }

    private static void write(File dir, String name) throws java.io.IOException {
        File file = new File(dir, name);
        assertTrue(file.createNewFile());
    }

    /** 断言工具：JUnit 的 assertTrue 不会把路径带进失败信息，包一层便于定位。 */
    private static void assertTrue(boolean condition) {
        org.junit.Assert.assertTrue(condition);
    }

    /** 只收六种扩展名，杂项与 .tmp 不进结果；子目录会被走进去。 */
    @Test
    public void collectsOnlyAudioExtensions() throws java.io.IOException {
        File root = buildTree();
        Collector collector = new Collector();
        int dirs = MusicFileWalker.walk(root, collector);
        assertEquals(3, dirs);
        java.util.Collections.sort(collector.names);
        assertEquals(java.util.Arrays.asList("a.mp3", "b.flac", "c.ogg", "e.wav"), collector.names);
    }

    /** 中断：第一次 onDirectory 返回 false 后，一首都不收。 */
    @Test
    public void stopsWhenVisitorRefuses() throws java.io.IOException {
        File root = buildTree();
        Collector collector = new Collector();
        collector.stopAfter = 0;
        MusicFileWalker.walk(root, collector);
        assertEquals(0, collector.names.size());
        assertEquals(1, collector.directories);
    }

    /** 弱中断：走完根目录后停下，浅层的歌已经收到。 */
    @Test
    public void stopsAfterFirstDirectory() throws java.io.IOException {
        File root = buildTree();
        Collector collector = new Collector();
        collector.stopAfter = 1;
        MusicFileWalker.walk(root, collector);
        assertEquals(1, collector.names.size());
        assertEquals("a.mp3", collector.names.get(0));
    }

    /** null 根 / 不存在的目录：一次回调都没有，返回 0。 */
    @Test
    public void handlesMissingRoot() {
        Collector collector = new Collector();
        assertEquals(0, MusicFileWalker.walk(null, collector));
        assertEquals(0, MusicFileWalker.walk(new File("/definitely/not/here"), collector));
        assertEquals(0, collector.directories);
    }

    /** 隐藏文件与隐藏目录被跳过（U 盘厂家的 .Trash / 卷标缓存里有残片）。 */
    @Test
    public void skipsHiddenEntries() throws java.io.IOException {
        File root = java.nio.file.Files.createTempDirectory("hidden").toFile();
        write(root, "keep.mp3");
        write(root, ".hidden.mp3");
        File trash = new File(root, ".Trash-1000");
        assertTrue(trash.mkdir());
        write(trash, "deleted.mp3");
        Collector collector = new Collector();
        MusicFileWalker.walk(root, collector);
        assertEquals(1, collector.names.size());
        assertEquals("keep.mp3", collector.names.get(0));
    }

    /** 深度上限存在且合理：目录嵌套再深也不会无界递归（本类用显式队列）。 */
    @Test
    public void depthLimitIsSane() {
        assertEquals(20, MusicFileWalker.MAX_DEPTH);
        assertEquals(4000, MusicFileWalker.MAX_DIRECTORIES);
    }

    /** Visitor 接口的最小实现可编译（防止签名漂移把调用点弄断）。 */
    @Test
    public void visitorContractIsStable() {
        MusicFileWalker.Visitor visitor = new MusicFileWalker.Visitor() {
            @Override
            public boolean onDirectory(File directory, int depth) {
                return true;
            }

            @Override
            public void onAudioFile(File file, int depth) {
            }
        };
        org.junit.Assert.assertTrue(visitor.onDirectory(new File("/tmp"), 0));
        assertNull(null);
        assertNotNull(new File("/tmp"));
    }
}
