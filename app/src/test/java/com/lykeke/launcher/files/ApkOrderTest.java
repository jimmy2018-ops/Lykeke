package com.lykeke.launcher.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>守三件事：<b>默认最新在前</b>（用户刚传进来的那个排第一）、<b>三种档位各自成立</b>、
 * <b>排序不改入参</b>（界面手里那份是「当前清单」，排坏了要能回退）。
 * 另外钉住「同值必须有第二键」——没有它，同一秒拷进去的几个包顺序由底层算法决定，
 * 用户每次打开看到的顺序可能都不一样。
 */
public class ApkOrderTest {

    // ---------------- 1. 默认档：按修改时间倒序 ----------------

    @Test
    public void defaultModePutsNewestFirst() {
        ApkEntry old = entry("old.apk", 10L, 100L);
        ApkEntry newest = entry("newest.apk", 20L, 300L);
        ApkEntry middle = entry("middle.apk", 20L, 200L);

        List<ApkEntry> sorted = ApkOrder.sorted(Arrays.asList(old, newest, middle),
                ApkOrder.BY_TIME);

        assertEquals("最新传进来的排第一", "newest.apk", sorted.get(0).name());
        assertEquals("middle.apk", sorted.get(1).name());
        assertEquals("old.apk", sorted.get(2).name());
    }

    // ---------------- 2. 按名称：忽略大小写升序 ----------------

    @Test
    public void nameModeIsCaseInsensitive() {
        List<ApkEntry> sorted = ApkOrder.sorted(Arrays.asList(
                entry("b.apk", 0L, 1L), entry("A.apk", 0L, 1L), entry("c.apk", 0L, 1L)),
                ApkOrder.BY_NAME);

        assertEquals("A.apk", sorted.get(0).name());
        assertEquals("b.apk", sorted.get(1).name());
        assertEquals("c.apk", sorted.get(2).name());
    }

    // ---------------- 3. 按大小：从大到小 ----------------

    @Test
    public void sizeModeIsLargestFirst() {
        List<ApkEntry> sorted = ApkOrder.sorted(Arrays.asList(
                entry("small.apk", 0L, 10L), entry("big.apk", 0L, 900L),
                entry("mid.apk", 0L, 100L)), ApkOrder.BY_SIZE);

        assertEquals("big.apk", sorted.get(0).name());
        assertEquals("mid.apk", sorted.get(1).name());
        assertEquals("small.apk", sorted.get(2).name());
    }

    // ---------------- 4. 同值必须有序（第二键 = 文件名） ----------------

    @Test
    public void tiesAreBrokenByNameSoOrderIsStable() {
        ApkEntry a = entry("b.apk", 0L, 500L);
        ApkEntry b = entry("a.apk", 0L, 500L);

        List<ApkEntry> bySize = ApkOrder.sorted(Arrays.asList(a, b), ApkOrder.BY_SIZE);
        assertEquals("体积相同按名字升序", "a.apk", bySize.get(0).name());

        ApkEntry c = entry("c.apk", 7L, 1L);
        ApkEntry d = entry("d.apk", 7L, 1L);
        List<ApkEntry> byTime = ApkOrder.sorted(Arrays.asList(d, c), ApkOrder.BY_TIME);
        assertEquals("时间相同也按名字升序", "c.apk", byTime.get(0).name());
    }

    // ---------------- 5. 不改入参 ----------------

    @Test
    public void sortingNeverMutatesTheInputList() {
        List<ApkEntry> source = new ArrayList<ApkEntry>(Arrays.asList(
                entry("z.apk", 1L, 1L), entry("a.apk", 2L, 2L)));
        List<ApkEntry> sorted = ApkOrder.sorted(source, ApkOrder.BY_NAME);

        assertNotSame("返回的是新表", source, sorted);
        assertEquals("原表第一个还是 z.apk", "z.apk", source.get(0).name());
        assertEquals("排好的表里是 a.apk 在前", "a.apk", sorted.get(0).name());
    }

    // ---------------- 6. 未登记档位不抛，按时间处理 ----------------

    @Test
    public void unknownModeFallsBackToTimeInsteadOfThrowing() {
        assertFalse(ApkOrder.isValid(99));
        List<ApkEntry> sorted = ApkOrder.sorted(Arrays.asList(
                entry("old.apk", 1L, 1L), entry("new.apk", 9L, 1L)), 99);
        assertEquals("未登记档位按时间倒序", "new.apk", sorted.get(0).name());
    }

    @Test
    public void modesAreExactlyThreeAndAllValid() {
        int[] modes = ApkOrder.modes();
        assertEquals(3, modes.length);
        for (int mode : modes) {
            assertTrue("登记过的档位必须 isValid：" + mode, ApkOrder.isValid(mode));
        }
        modes[0] = 99;
        assertTrue("modes() 返回副本，改它不影响判定", ApkOrder.isValid(ApkOrder.BY_TIME));
    }

    // ---------------- 7. 空表 / null 不抛 ----------------

    @Test
    public void emptyInputsReturnEmptyLists() {
        assertEquals(0, ApkOrder.sorted(null, ApkOrder.BY_TIME).size());
        assertEquals(0, ApkOrder.sorted(new ArrayList<ApkEntry>(), ApkOrder.BY_SIZE).size());
        assertEquals(0, ApkOrder.filtered(null, "x").size());
    }

    // ---------------- 8. 关键字筛选 ----------------

    @Test
    public void filterIsCaseInsensitiveAndEmptyKeepsEverything() {
        List<ApkEntry> source = Arrays.asList(
                entry("微信.apk", 0L, 1L), entry("WeChat.apk", 0L, 1L), entry("other.apk", 0L, 1L));

        assertEquals("空关键字不筛掉任何东西", 3, ApkOrder.filtered(source, "").size());
        assertEquals("null 关键字同上", 3, ApkOrder.filtered(source, null).size());
        assertEquals("大小写不敏感", 1, ApkOrder.filtered(source, "wechat").size());
        assertEquals("中文按码位匹配", 1, ApkOrder.filtered(source, "微信").size());
        assertEquals("筛不到就是空表", 0, ApkOrder.filtered(source, "zzz").size());
    }

    // ---------------- 工具 ----------------

    private static ApkEntry entry(String name, long bytes, long modifiedAtMs) {
        return new ApkEntry("/data/x/" + name, name, bytes, modifiedAtMs,
                "com.example.app", "1.0", 1L);
    }
}
