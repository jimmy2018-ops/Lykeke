package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Test;

/**
 *
 * <p>为什么单独测这条判据：它写错的表现是「装完应用 Dock 不出现」或「系统升一个无关包
 * Dock 闪一下」，两种现象在界面上都看不出是哪条规则没命中。
 *
 * <p>被测的是 {@link PackageChangeWatcher#concerns(String, String, String[])}——
 * 它只认 action 字符串与包名，不碰 {@code Uri}（本工程 JVM 单测是
 * {@code returnDefaultValues} 档，{@code Uri} 是空桩，拿去 assert 只会测到桩自己）。
 */
public class PackageChangeWatcherTest {

    private static final String[] WATCHED = {"com.gone.app", "com.music.app"};

    @Test
    public void packageAddedForWatchedAppIsReported() {
        assertTrue(PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                "com.gone.app", WATCHED));
    }

    @Test
    public void packageRemovedForWatchedAppIsReported() {
        assertTrue(PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_REMOVED,
                "com.music.app", WATCHED));
    }

    @Test
    public void packageReplacedForWatchedAppIsReported() {
        assertTrue("覆盖安装也要刷一次（版本换了图标可能就变了）",
                PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_REPLACED,
                        "com.gone.app", WATCHED));
    }

    @Test
    public void unrelatedPackageIsIgnored() {
        assertFalse("系统升一个无关包不该刷 Dock（防抖动）",
                PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                        "android.system.ota", WATCHED));
    }

    @Test
    public void otherActionsAreIgnored() {
        assertFalse(PackageChangeWatcher.concerns(Intent.ACTION_TIME_CHANGED,
                "com.gone.app", WATCHED));
        assertFalse("null 动作按『不相干』处理",
                PackageChangeWatcher.concerns(null, "com.gone.app", WATCHED));
    }

    @Test
    public void missingPackageNameIsIgnored() {
        assertFalse(PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                null, WATCHED));
        assertFalse(PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                "   ", WATCHED));
    }

    @Test
    public void emptyWatchListReportsNothing() {
        assertFalse("Dock 没配应用时不订阅任何包",
                PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                        "com.gone.app", null));
        assertFalse(PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                "com.gone.app", new String[0]));
    }

    @Test
    public void onlyTheThreePackageActionsAreWatched() {
        assertTrue(PackageChangeWatcher.isWatchedAction(Intent.ACTION_PACKAGE_ADDED));
        assertTrue(PackageChangeWatcher.isWatchedAction(Intent.ACTION_PACKAGE_REMOVED));
        assertTrue(PackageChangeWatcher.isWatchedAction(Intent.ACTION_PACKAGE_REPLACED));
        assertFalse("小部件选择器关心 CHANGED，Dock 不关心（装没装没变）",
                PackageChangeWatcher.isWatchedAction(Intent.ACTION_PACKAGE_CHANGED));
        assertFalse(PackageChangeWatcher.isWatchedAction(null));
    }

    /** 包名两侧空白按同一份处理，避免「配置里带空格 → 永远匹配不上」。 */
    @Test
    public void surroundingWhitespaceIsTolerated() {
        assertTrue(PackageChangeWatcher.concerns(Intent.ACTION_PACKAGE_ADDED,
                "  com.gone.app  ", WATCHED));
        assertEquals("比较用的是 trim 后的值", true, " com.gone.app ".trim().equals(WATCHED[0]));
    }

    /** 三条动作的字符串常量各不相干：动作集合必须逐条列，不能靠前缀猜。 */
    @Test
    public void actionConstantsAreDistinct() {
        assertFalse(Intent.ACTION_PACKAGE_ADDED.equals(Intent.ACTION_PACKAGE_REMOVED));
        assertFalse(Intent.ACTION_PACKAGE_REMOVED.equals(Intent.ACTION_PACKAGE_REPLACED));
    }
}
