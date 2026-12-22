package com.lykeke.launcher.desktop;

import java.util.List;

/**
 * 底栏应用槽位契约（domain 层，见 {@code docs/ARCHITECTURE.md} §2.2.1）。
 *
 * <p>与 {@link INavBarController} 的动作槽位<b>并存</b>：动作槽位绑 7 个固定 token，
 * 本接口绑任意已安装应用；两者各自独立落盘 key，互不覆盖，旧接口一行不改。
 *
 * <p>落盘只存 {@code packageName + label}，不存图标、不存 {@code Intent}、
 * 不存任何用户身份字段。图标在渲染时从 {@code PackageManager} 取。
 */
public interface IDockAppSlots {

    /** 应用槽位最多几格（含动作槽位后底栏总宽仍放得下）。 */
    int MAX_APP_SLOTS = 4;

    /** 当前应用槽位清单，顺序即显示顺序；返回快照，调用方不得直接改。 */
    List<AppItem> getSlots();

    /**
     * 覆写应用槽位清单并立即 commit() 落盘。
     *
     * <p>超长截断到 {@link #MAX_APP_SLOTS}、去掉重复包名、丢掉包名空白的条目；
     * 保存前不校验应用是否真的装了（卸载后槽位不清空，渲染时置灰，用户可再挑掉）。
     *
     * @return 实际落盘后的清单（已清理）
     */
    List<AppItem> saveSlots(List<AppItem> apps);

    /** 恢复默认槽位（高德 / 音乐 / 360 / 设置），立即落盘。 */
    void resetToDefault();

    /** 注册变化回调，新注册者立刻拿到当前清单。 */
    void addListener(Listener l);

    void removeListener(Listener l);

    interface Listener {
        /** @param slots 最新清单，可能是空表（表示底栏不显示应用槽位） */
        void onSlotsChanged(List<AppItem> slots);
    }
}
