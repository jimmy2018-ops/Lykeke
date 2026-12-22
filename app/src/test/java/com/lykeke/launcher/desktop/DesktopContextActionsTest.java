package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

/**
 * {@link DesktopContextActions} 单测：长按上下文菜单的条目口径。
 *
 * 条目顺序一旦与 {@link DesktopContextMenu} 的渲染错位，用户点「更换壁纸」会进编辑态，
 * 而且这种错位<b>只在装机后才看得见</b>（编译期两个数组各自合法）。
 *
 * <p>断言三条：①顺序与动作一一对应；②越界回落取消项而不是抛异常或空行；
 * ③三项动作常量互不相同（防止复制粘贴后两项都变成同一个动作）。
 */
public class DesktopContextActionsTest {

    @Test
    public void orderIsEditThenWallpaperThenSettingsThenCancel() {
        assertEquals(DesktopContextActions.ACTION_EDIT_LAYOUT,
                DesktopContextActions.actionOf(0));
        assertEquals(DesktopContextActions.ACTION_WALLPAPER,
                DesktopContextActions.actionOf(1));
        assertEquals(DesktopContextActions.ACTION_SETTINGS,
                DesktopContextActions.actionOf(2));
        assertEquals("取消项固定最后：车机菜单里「取消」压在动作项中间会让方向键误触",
                DesktopContextActions.ACTION_NONE, DesktopContextActions.actionOf(3));
    }

    @Test
    public void everyItemHasItsOwnLabel() {
        assertEquals(4, DesktopContextActions.count());
        assertEquals(R.string.ctx_menu_edit_layout, DesktopContextActions.labelResAt(0));
        assertEquals(R.string.ctx_menu_wallpaper, DesktopContextActions.labelResAt(1));
        assertEquals(R.string.ctx_menu_settings, DesktopContextActions.labelResAt(2));
        assertEquals(R.string.app_action_cancel, DesktopContextActions.labelResAt(3));
    }

    @Test
    public void actionsAreDistinct() {
        int edit = DesktopContextActions.actionOf(0);
        int wallpaper = DesktopContextActions.actionOf(1);
        int settings = DesktopContextActions.actionOf(2);
        assertNotEquals("编辑布局与更换壁纸必须是两个动作", edit, wallpaper);
        assertNotEquals(wallpaper, settings);
        assertNotEquals(edit, settings);
    }

    @Test
    public void outOfRangeFallsBackToCancel() {
        assertEquals(DesktopContextActions.ACTION_NONE, DesktopContextActions.actionOf(-1));
        assertEquals(DesktopContextActions.ACTION_NONE, DesktopContextActions.actionOf(4));
        assertEquals("越界文案回落取消项，不会出现空白行",
                R.string.app_action_cancel, DesktopContextActions.labelResAt(99));
        assertEquals(R.string.app_action_cancel, DesktopContextActions.labelResAt(-3));
    }

    @Test
    public void cancelIsNotARealAction() {
        assertFalse("取消项不能被执行，宿主侧据此过滤",
                DesktopContextActions.actionOf(DesktopContextActions.count() - 1) != DesktopContextActions.ACTION_NONE);
        assertTrue(DesktopContextActions.ACTION_EDIT_LAYOUT >= 0);
    }
}
