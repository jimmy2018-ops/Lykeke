package com.lykeke.launcher.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>四档这一段守的是什么</b>：用户拒绝授权之后最常见的坏结果是「一片空白」——
 * 页面不知道说「这里没有安装包」还是「我没权限看一眼」。
 * 所以「能不能读」与「读不到时说什么」必须由同一处判定，且四档各有各的下一步。
 *
 * <p><b>勾选簿那一段守的是什么</b>：勾选按路径记（不按条目对象），排序一变
 * 不会丢勾；重扫之后作废掉已经不存在的那些，否则「删除勾选的（3）」会去删
 * 三个不存在的文件，用户点了什么也没发生。
 */
public class StorageAccessTest {

    // ---------------- 1. 低版本恒视为已授权 ----------------

    @Test
    public void legacyPlatformWithoutRuntimePermissionIsGranted() {
        assertEquals("API 19 是安装时授权，装上即在",
                StorageAccess.GRANTED, StorageAccess.stateOf(19, false, false, false));
        assertEquals(StorageAccess.GRANTED,
                StorageAccess.stateOf(StorageAccess.API_RUNTIME_PERMISSION - 1,
                        false, false, false));
        assertFalse("低版本不弹框", StorageAccess.shouldRequest(
                StorageAccess.stateOf(19, false, false, false)));
    }

    // ---------------- 2. 已授权就是已授权，不看其它入参 ----------------

    @Test
    public void grantedWinsOverEveryOtherFlag() {
        assertEquals(StorageAccess.GRANTED,
                StorageAccess.stateOf(28, true, true, false));
        assertEquals(StorageAccess.GRANTED,
                StorageAccess.stateOf(28, true, false, false));
        assertFalse(StorageAccess.sharedStorageBlocked(StorageAccess.GRANTED));
    }

    // ---------------- 3. 没问过 → 主动申请 ----------------

    @Test
    public void neverAskedMeansAskNow() {
        int state = StorageAccess.stateOf(23, false, false, false);
        assertEquals(StorageAccess.NEED_ASK, state);
        assertTrue("没问过就该弹一次", StorageAccess.shouldRequest(state));
        assertTrue("此时共享存储读不全", StorageAccess.sharedStorageBlocked(state));
    }

    // ---------------- 4. 问过还能再问 → 给「重新申请」 ----------------

    @Test
    public void deniedButStillAskableOffersRetry() {
        int state = StorageAccess.stateOf(28, false, true, true);
        assertEquals(StorageAccess.DENIED_ONCE, state);
        assertTrue(StorageAccess.shouldRequest(state));
        assertTrue(StorageAccess.sharedStorageBlocked(state));
    }

    // ---------------- 5. 永久拒绝 → 只能去设置 ----------------

    @Test
    public void permanentlyDeniedPointsAtSettings() {
        int state = StorageAccess.stateOf(28, false, true, false);
        assertEquals(StorageAccess.DENIED_FOREVER, state);
        assertFalse("这一档弹框系统会直接吞掉，不能再弹", StorageAccess.shouldRequest(state));
        assertTrue(StorageAccess.sharedStorageBlocked(state));
    }

    // ---------------- 6. 四档互不相等 ----------------

    @Test
    public void fourStatesAreDistinct() {
        int[] states = {
                StorageAccess.GRANTED, StorageAccess.NEED_ASK,
                StorageAccess.DENIED_FOREVER, StorageAccess.DENIED_ONCE
        };
        for (int i = 0; i < states.length; i++) {
            for (int j = i + 1; j < states.length; j++) {
                assertFalse("两档不能撞号", states[i] == states[j]);
            }
        }
    }

    // ---------------- 勾选簿 ----------------

    @Test
    public void checkedPathsAreKeyedByPathNotByObject() {
        CheckedPaths book = new CheckedPaths();
        assertTrue(book.toggle("/a/x.apk"));
        assertTrue(book.contains("/a/x.apk"));
        assertEquals(1, book.size());
        assertFalse("再翻一次就取消", book.toggle("/a/x.apk"));
        assertEquals(0, book.size());
        assertFalse("null 路径忽略", book.toggle(null));
        assertFalse("空串忽略", book.toggle("   "));
    }

    @Test
    public void retainOnlyDropsPathsThatLeftTheList() {
        CheckedPaths book = new CheckedPaths();
        book.toggle("/a/1.apk");
        book.toggle("/a/2.apk");
        book.toggle("/a/3.apk");

        int dropped = book.retainOnly(Arrays.asList("/a/1.apk", "/a/3.apk"));

        assertEquals("2.apk 已经不在了，要作废", 1, dropped);
        assertEquals(2, book.size());
        assertFalse(book.contains("/a/2.apk"));
        assertTrue(book.contains("/a/1.apk"));
    }

    @Test
    public void filesInOnlyReturnsCheckedAndExistingEntries() {
        CheckedPaths book = new CheckedPaths();
        book.toggle("/a/1.apk");
        book.toggle("/a/gone.apk");

        List<ApkEntry> entries = new ArrayList<ApkEntry>(Arrays.asList(
                new ApkEntry("/a/1.apk", "1.apk", 1L, 0L, "p", "1", 1L),
                new ApkEntry("/a/2.apk", "2.apk", 1L, 0L, "p", "1", 1L)));

        List<File> files = book.filesIn(entries);

        assertEquals("只收勾上且还在清单里的那一个", 1, files.size());
        assertEquals("/a/1.apk", files.get(0).getPath().replace('\\', '/'));
    }

    @Test
    public void clearingEmptiesTheBook() {
        CheckedPaths book = new CheckedPaths();
        book.toggle("/a/1.apk");
        assertFalse(book.isEmpty());
        book.clear();
        assertTrue(book.isEmpty());
        assertEquals(0, book.all().size());
        assertEquals("null 清单返回空表", 0, book.filesIn(null).size());
    }

    @Test
    public void allIsACopySoCallersCannotMutateTheBook() {
        CheckedPaths book = new CheckedPaths();
        book.toggle("/a/1.apk");
        List<String> snapshot = book.all();
        snapshot.clear();
        assertEquals("外部清空快照不影响勾选簿", 1, book.size());
    }
}
