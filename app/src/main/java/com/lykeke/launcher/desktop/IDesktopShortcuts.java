package com.lykeke.launcher.desktop;

import java.util.List;

/**
 * 桌面快捷方式契约（domain 层，见 {@code docs/ARCHITECTURE.md} §2.2.2）。
 *
 * <p>与 {@link IDockAppSlots} 的差别只有两处：<b>上限不同</b>（桌面小卡行放得下更多）
 * 与<b>落盘 key 不同</b>。数据模型、清理规则、图标口径、回调机制完全复用 §2.2.1，
 * 不写第二套。
 *
 * <p>落盘只存 {@code packageName + label}，不存图标、不存 {@code Intent}、
 * 不存任何用户身份字段。图标在渲染时从 {@code PackageManager} 取。
 *
 * <p><b>空表合法</b>：桌面快捷方式出厂就是空的，用户清空后重启仍为空，
 * 不回落任何默认表（与底栏槽位不同——底栏有出厂四格，桌面没有）。
 */
public interface IDesktopShortcuts {

    /** 桌面快捷方式最多几个（磁贴行 + 小卡行的合计容量）。 */
    int MAX_SHORTCUTS = 8;

    /** 当前快捷方式清单，顺序即显示顺序；返回快照，调用方不得直接改。 */
    List<AppItem> getShortcuts();

    /**
     * 覆写清单并立即 commit() 落盘。
     *
     * <p>清理规则与 {@link IDockAppSlots#saveSlots} 完全一致（截断到 {@link #MAX_SHORTCUTS}、
     * 去重、丢空包名），实现复用同一个清理函数，不许各写一份。
     *
     * @return 实际落盘后的清单（已清理）
     */
    List<AppItem> saveShortcuts(List<AppItem> apps);

    /** 清空全部快捷方式并立即落盘；空表是合法状态。 */
    void clearAll();

    /** 注册变化回调，新注册者立刻拿到当前清单。 */
    void addListener(Listener l);

    void removeListener(Listener l);

    interface Listener {
        /** @param shortcuts 最新清单，可能是空表 */
        void onShortcutsChanged(List<AppItem> shortcuts);
    }
}
