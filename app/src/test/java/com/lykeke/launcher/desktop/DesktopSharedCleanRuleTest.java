package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 桌面快捷方式与底栏应用槽位共用同一份清理函数的对照单测（派单 §2 第 4 条）。
 *
 * <p>两处实现只在上限参数上分叉；上限之前的行为必须逐项一致，
 * 这就是「共用 {@link AppItems#clean(List, int)} 一个实现」的可观测证据。</p>
 */
public class DesktopSharedCleanRuleTest {

    @Test
    public void bothImplementationsShareTheSameCleanRule() {
        // 同一份输入：前 4 条结果必须逐项相同（上限之前的行为完全一致），
        // 第 5 条起才因上限不同而分叉——这正是「共用一份清理函数」的可观测证据。
        List<AppItem> input = list(
                app("b", "B"), app("a", "  "), app(null, "无包名"), app("b", "重复"),
                app("c", "C"), app("d", "D"), app("e", "E"));
        DockAppSlots dock = new DockAppSlots(null, null);
        DesktopShortcuts desktop = new DesktopShortcuts(null);

        List<AppItem> dockSaved = dock.saveSlots(input);
        List<AppItem> desktopSaved = desktop.saveShortcuts(input);

        assertEquals(Arrays.asList("b", "a", "c", "d"), packages(dockSaved));
        assertEquals(Arrays.asList("b", "a", "c", "d", "e"), packages(desktopSaved));
        assertEquals("前 4 条逐项相同", packages(dockSaved),
                packages(desktopSaved).subList(0, IDockAppSlots.MAX_APP_SLOTS));
    }

    @Test
    public void appItemsCleanIsTheSingleImplementation() {
        // 直接锁住共用函数本身：上限参数是唯一变量
        List<AppItem> input = many(12);

        assertEquals(4, AppItems.clean(input, IDockAppSlots.MAX_APP_SLOTS).size());
        assertEquals(8, AppItems.clean(input, IDesktopShortcuts.MAX_SHORTCUTS).size());
        assertEquals(0, AppItems.clean(input, 0).size());
        assertEquals(0, AppItems.clean(null, 8).size());
    }

    // ---------------- 工具 ----------------

    private static AppItem app(String pkg, String label) {
        return new AppItem(pkg, null, label);
    }

    private static List<AppItem> list(AppItem... apps) {
        return new ArrayList<AppItem>(Arrays.asList(apps));
    }

    /** 造 n 个互不相同的应用（pkg0 … pkg{n-1}）。 */
    private static List<AppItem> many(int n) {
        List<AppItem> result = new ArrayList<AppItem>();
        for (int i = 0; i < n; i++) {
            result.add(app("pkg" + i, "应用" + i));
        }
        return result;
    }

    private static List<String> packages(List<AppItem> items) {
        List<String> result = new ArrayList<String>();
        for (AppItem item : items) {
            result.add(item.getPackageName());
        }
        return result;
    }
}
