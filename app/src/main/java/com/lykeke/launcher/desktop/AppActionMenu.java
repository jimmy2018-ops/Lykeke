package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;

/**
 * 应用长按菜单的条目口径（纯函数，可单测）。
 *
 * <p>只描述「第几项是什么动作、文案取哪条资源」：视图负责弹窗与渲染，
 * 宿主负责把动作接到系统卸载器 / 系统设置 / 改名页。条目顺序是菜单唯一真相，
 * 加项只改这里，{@link AppDrawerView} 与 {@link AppDrawerHost} 不用跟着改。
 */
final class AppActionMenu {

    /** 取消项：只关菜单，不派发任何动作。 */
    static final int ACTION_NONE = -1;

    /** 卸载：交给系统卸载器确认。 */
    static final int ACTION_UNINSTALL = 0;

    /** 应用信息：跳系统应用详情页。 */
    static final int ACTION_INFO = 1;

    /** 重命名：打开改名输入页，只改本桌面显示的别名，不动应用本身。 */
    static final int ACTION_RENAME = 2;

    private static final int[] LABEL_RES = {
            R.string.app_action_uninstall,
            R.string.app_action_info,
            R.string.app_action_rename,
            R.string.app_action_cancel,
    };

    private static final int[] ACTIONS = {
            ACTION_UNINSTALL,
            ACTION_INFO,
            ACTION_RENAME,
            ACTION_NONE,
    };

    private AppActionMenu() {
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
