package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;

/**
 * 桌面长按上下文菜单的条目口径（纯函数，可单测）。
 *
 * <b>空白桌面长按弹的是设置面板，不是直接进编辑</b>。编辑态由「卡片长按起拖」
 * 进入，与「空白处长按」是两条路。本工程照此拆开：
 * 空白处长按弹本菜单，菜单里的「编辑布局」再进编辑态。
 *
 * <p>只描述「第几项是什么动作、文案取哪条资源」：视图 {@link DesktopContextMenu} 负责弹窗与渲染，
 * 宿主负责把动作接到已有出口。条目顺序是菜单唯一真相，加项只改这里。
 *
 * <p>全部文案为本项目自拟中文，不取用任何外部字符串。
 */
final class DesktopContextActions {

    /** 取消项：只关菜单，不派发任何动作。 */
    static final int ACTION_NONE = -1;

    /** 编辑布局：进当前模式的磁贴编辑态（原长按行为，现在退一层进菜单）。 */
    static final int ACTION_EDIT_LAYOUT = 0;

    /** 更换壁纸：打开壁纸选择页。 */
    static final int ACTION_WALLPAPER = 1;

    /** 桌面设置：打开本应用的工具箱（系统设置是它里面的二级入口）。 */
    static final int ACTION_SETTINGS = 2;

    private static final int[] LABEL_RES = {
            R.string.ctx_menu_edit_layout,
            R.string.ctx_menu_wallpaper,
            R.string.ctx_menu_settings,
            R.string.app_action_cancel,
    };

    private static final int[] ACTIONS = {
            ACTION_EDIT_LAYOUT,
            ACTION_WALLPAPER,
            ACTION_SETTINGS,
            ACTION_NONE,
    };

    private DesktopContextActions() {
    }

    /** 菜单项数。 */
    static int count() {
        return LABEL_RES.length;
    }

    /** 第 {@code index} 项的文案资源 id；越界回落取消项，菜单不会出现空白行。 */
    static int labelResAt(int index) {
        if (index < 0 || index >= LABEL_RES.length) {
            return R.string.app_action_cancel;
        }
        return LABEL_RES[index];
    }

    /** 第 {@code index} 项的动作；越界回落 {@link #ACTION_NONE}。 */
    static int actionOf(int index) {
        if (index < 0 || index >= ACTIONS.length) {
            return ACTION_NONE;
        }
        return ACTIONS[index];
    }
}
