package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

/**
 * 应用长按菜单的条目口径单测。
 *
 * <p>菜单项顺序是「界面第几行 → 执行什么动作」的唯一真相：错位会让「卸载」变成
 * 「应用信息」。本测试锁死 {@link AppActionMenu} 的下标映射，并校验越界不落空白行、
 * 取消项不派发动作。纯 JVM 测试，不实例化 AlertDialog（API 19 没有 Robolectric）。
 */
public class AppActionMenuTest {

    /**
     * 四项顺序：卸载 / 应用信息 / 重命名 / 取消。
     *
     * 名字不为了一轮改名而动——派单只允许改数字与下标，不许动测试方法本身。
     */
    @Test
    public void menuHasUninstallInfoCancelInOrder() {
        assertEquals(4, AppActionMenu.count());
        assertEquals(R.string.app_action_uninstall, AppActionMenu.labelResAt(0));
        assertEquals(R.string.app_action_info, AppActionMenu.labelResAt(1));
        assertEquals(R.string.app_action_rename, AppActionMenu.labelResAt(2));
        assertEquals(R.string.app_action_cancel, AppActionMenu.labelResAt(3));

        assertEquals(AppActionMenu.ACTION_UNINSTALL, AppActionMenu.actionOf(0));
        assertEquals(AppActionMenu.ACTION_INFO, AppActionMenu.actionOf(1));
        assertEquals(AppActionMenu.ACTION_RENAME, AppActionMenu.actionOf(2));
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(3));
    }

    /** 卸载与应用信息必须是两个不同动作，否则菜单点了没区别。 */
    @Test
    public void uninstallAndInfoAreDistinctActions() {
        assertNotEquals(AppActionMenu.actionOf(0), AppActionMenu.actionOf(1));
    }

    @Test
    public void renameIsDistinctFromTheOtherActions() {
        int rename = AppActionMenu.actionOf(2);
        assertEquals(AppActionMenu.ACTION_RENAME, rename);
        assertNotEquals("重命名与卸载撞码", AppActionMenu.actionOf(0), rename);
        assertNotEquals("重命名与应用信息撞码", AppActionMenu.actionOf(1), rename);
        assertNotEquals("重命名与取消撞码", AppActionMenu.ACTION_NONE, rename);
    }

    /** 取消项仍在最后一项：多一项之后取消项没被挤到中间去，BACK 语义才有明确落点。 */
    @Test
    public void cancelStaysLast() {
        int last = AppActionMenu.count() - 1;
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(last));
        assertEquals(R.string.app_action_cancel, AppActionMenu.labelResAt(last));
        assertNotEquals("取消项不许跑到第 0 项", AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(0));
    }

    /** 取消项不派发任何动作：宿主拿不到回调就不该拉起系统页。 */
    @Test
    public void cancelDispatchesNothing() {
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(3));
        assertTrue(AppActionMenu.ACTION_NONE != AppActionMenu.ACTION_UNINSTALL);
        assertTrue(AppActionMenu.ACTION_NONE != AppActionMenu.ACTION_INFO);
        assertTrue(AppActionMenu.ACTION_NONE != AppActionMenu.ACTION_RENAME);
    }

    /** 越界下标（老系统偶发回调错位）回落取消项，不抛异常、不出空白行。 */
    @Test
    public void outOfRangeFallsBackToCancel() {
        assertEquals(R.string.app_action_cancel, AppActionMenu.labelResAt(-1));
        assertEquals(R.string.app_action_cancel, AppActionMenu.labelResAt(AppActionMenu.count()));
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(-1));
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(AppActionMenu.count()));
    }
}
