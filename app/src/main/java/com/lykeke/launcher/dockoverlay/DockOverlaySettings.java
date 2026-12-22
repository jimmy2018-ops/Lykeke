package com.lykeke.launcher.dockoverlay;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 * 悬浮 Dock 栏的落盘配置（业务领域层，只依赖 {@link ISettingsStore} 契约，零 android import）。
 *
 * <p><b>两个键，各存一件事</b>：要不要这条 Dock、底样式三档。
 * 写一律走 {@link ISettingsStore}（底层 {@code commit()} 同步落盘，熄火即断电不丢）。
 *
 * <p><b>自动收回时长不落盘、不提供写入口</b>：派单定死 5 秒
 * （{@link DockOverlayStyle#AUTO_COLLAPSE_DEFAULT_MS}），界面上没有任何入口能改它。
 * 既然没人能写，就不该留一个只有单测会调用的写入口——那是「看起来可配、其实配不了」
 * 旧库残留的脏值要靠它夹回合法区间。
 *
 * <p><b>默认关</b>：这是新增的、会盖在别的应用上的东西，用户没开过就不该自己冒出来——
 * 与悬浮球（默认开，因为它是整站隐藏系统栏后唯一的返回入口）不是同一类东西。
 *
 * <p><b>为什么读出来的值还要再夹一次</b>：落盘值可能来自旧版本、也可能被手改过。
 * 夹取规则只有一处（{@link DockOverlayStyle}），本类不复制第二套判断，只负责「读」与「写」。
 */
public final class DockOverlaySettings {

    /** 落盘键：用户是否要这条悬浮 Dock。 */
    public static final String KEY_ENABLED = "dock_overlay_enabled";

    /** 落盘键：底样式三档，取值见 {@link DockOverlayStyle} 的三个 {@code STYLE_*}。 */
    public static final String KEY_STYLE = "dock_overlay_style";

    /** 出厂档：默认关。 */
    public static final boolean DEFAULT_ENABLED = false;

    /**
     * 落盘键：展开后无操作自动收回的毫秒数（<b>私有</b>）。
     *
     * <p>没有 {@code setAutoCollapseMs} 与之配对：5 秒是派单写死的常数，界面上没有任何入口
     * 能改它，也没有人写这个键。键名留着只为一种情况——<b>旧版本</b>或手改过的库里
     * 残留这个键时，{@link #autoCollapseMs()} 仍要把它读出来并夹回合法区间，
     * 不能让一个脏值把展开态变成「立刻收掉」。目录外不得直接读写。
     */
    private static final String KEY_AUTO_COLLAPSE_MS = "dock_overlay_auto_collapse_ms";

    /**
     * 落盘键：用户拖拽后的 Dock 底边距（像素，派单 #345 A组拖拽位）。
     *
     * <p>尚未接线：UI 层（{@code DockOverlayWindow}）按本键读写 {@code params.y}；
     * 写入口 {@link #setPositionY(int)} 由窗口的拖拽手势调用，读入口 {@link #positionY()}
     * 由 {@code params(context)} 初始化时调用。负值视为未拖拽（走默认 {@code dock_overlay_bottom_gap}）。
     */
    public static final String KEY_POSITION_Y = "dock_overlay_position_y";

    /** 没有拖拽记录时的 Y 占位符（走默认底边距）。 */
    public static final int POSITION_UNSET = -1;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；为 null 时退化为纯内存默认值（单测 / 无 Context 场景）
     */
    public DockOverlaySettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 用户是否开着这条 Dock。 */
    public boolean isEnabled() {
        return storage == null ? DEFAULT_ENABLED
                : storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下用户的选择并同步落盘。
     *
     * @param enabled true 表示以后都要这条 Dock
     */
    public void setEnabled(boolean enabled) {
        if (storage != null) {
            storage.putBoolean(KEY_ENABLED, enabled);
        }
    }

    /** 当前底样式档位，已夹到三档之内。 */
    public int style() {
        int raw = storage == null ? DockOverlayStyle.DEFAULT_STYLE
                : storage.getInt(KEY_STYLE, DockOverlayStyle.DEFAULT_STYLE);
        return DockOverlayStyle.clampStyle(raw);
    }

    /**
     * 换一档底样式并落盘；越界值按 {@link DockOverlayStyle#DEFAULT_STYLE} 存。
     *
     * @return 实际存下的档位
     */
    public int setStyle(int style) {
        int clamped = DockOverlayStyle.clampStyle(style);
        if (storage != null) {
            storage.putInt(KEY_STYLE, clamped);
        }
        return clamped;
    }

    /**
     * 当前自动收回时长（毫秒）。
     *
     * <p>只读不写：5 秒是派单写死的常数，界面上没有任何入口能改（见类注释）。
     *
     * @return 一定落在允许区间内，见 {@link DockOverlayStyle#clampAutoCollapseMs(long)}
     */
    public long autoCollapseMs() {
        long raw = storage == null ? DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS
                : storage.getLong(KEY_AUTO_COLLAPSE_MS, DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS);
        return DockOverlayStyle.clampAutoCollapseMs(raw);
    }

    /**
     * 拖拽后落盘的 Y 轴底边距（像素）；{@link #POSITION_UNSET} 表示未拖拽过，
     * 由 UI 层改用 {@code R.dimen.dock_overlay_bottom_gap} 默认值。
     *
     * <p>派单 #345 A组：UI 层（{@code DockOverlayWindow}）的拖拽手势
     * 写入本键（{@link #setPositionY(int)}），每次 {@code attach} 时读出并赋给 {@code params.y}。
     */
    public int positionY() {
        return storage == null ? POSITION_UNSET
                : storage.getInt(KEY_POSITION_Y, POSITION_UNSET);
    }

    /**
     * 记录用户拖拽后的 Y 轴底边距并落盘（熄火不丢）。
     *
     * @param y 底边距像素；传 {@link #POSITION_UNSET} 重置到默认底边距
     */
    public void setPositionY(int y) {
        if (storage != null) {
            storage.putInt(KEY_POSITION_Y, y);
        }
    }
}
