package com.lykeke.launcher.desktop;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 桌面快捷方式实现（domain 层，契约见 {@link IDesktopShortcuts}）。
 *
 * <p>与 {@link DockAppSlots} 是同一套结构的两个落盘点：清单上限不同、落盘 key 不同、
 * <b>出厂态不同</b>（底栏有出厂四格，桌面快捷方式出厂就是空的），其余全部复用——
 * 清理规则、JSON 口径、快照复制都在 {@link AppItems} 里只写一份。
 *
 * <p><b>落盘口径</b>：只写 {@code packageName + label}，key 为 {@link #KEY_SHORTCUTS}
 * （与底栏的 {@code dock_app_slots} 严格分开，清桌面不会把底栏一起清掉）。
 * 不存图标、不存 {@code Intent}、不存任何定位 / 车架号 / 账号字段。
 *
 * <p><b>空表合法且是出厂态</b>：键缺失、JSON 坏掉、用户清空，三种情况一律是空表。
 * 这里<b>没有</b>默认表——凭空给用户塞 8 个格子是派单 §2 第 5 条明令禁止的。
 *
 * <p><b>断电安全</b>：每次写都走 {@link ISettingsStore#putString}，底层 {@code commit()} 同步落盘。
 *
 * <p><b>卸载的应用</b>：{@link #saveShortcuts} 不校验应用是否真装着（卸载后快捷方式不清空，
 * 渲染时置灰，用户可再挑掉），这样重装回来自动恢复。
 */
public final class DesktopShortcuts implements IDesktopShortcuts {

    /** 落盘 key：桌面快捷方式清单（JSON 数组，只含 packageName / label）。 */
    public static final String KEY_SHORTCUTS = "desktop_shortcuts";

    private static volatile DesktopShortcuts instance;

    /** 同一个落盘口上的显示开关单例（与清单共享同一个 {@link ISettingsStore}）。 */
    private static volatile DesktopShortcutVisibility visibility;

    /** 落盘出口；为 null 时退化为纯内存态（单测 / 无 Context 场景）。 */
    private final ISettingsStore storage;

    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /** 当前清单快照，长度 0 ~ {@link IDesktopShortcuts#MAX_SHORTCUTS}。 */
    private List<AppItem> shortcuts;

    /**
     * 便于单测与替换依赖的构造。
     *
     * @param storage 落盘出口，可为 null（纯内存）
     */
    public DesktopShortcuts(ISettingsStore storage) {
        this.storage = storage;
        this.shortcuts = restore();
    }

    /**
     * 进程内单例：桌面快捷方式在弹层与桌面之间必须是同一份。
     *
     * @param context 为空时退化为纯内存态（不落盘）
     */
    public static DesktopShortcuts getInstance(Context context) {
        if (instance == null) {
            synchronized (DesktopShortcuts.class) {
                if (instance == null) {
                    instance = new DesktopShortcuts(
                            context != null ? SettingsStores.get(context) : null);
                }
            }
        }
        return instance;
    }

    /**
     * 进程内单例：壁纸模式「显示桌面快捷方式」开关。
     *
     * <p><b>为什么要与清单同一个单例入口</b>：设置页写的是同一个落盘键，桌面读的也必须是它；
     * 两处各造一个实例就会出现「设置里开了、桌面还是收着」（缓存与落盘不同步）。
     *
     * @param context 为空时退化为纯内存态（不落盘，读回出厂档「隐藏」）
     */
    public static DesktopShortcutVisibility visibilityInstance(Context context) {
        if (visibility == null) {
            synchronized (DesktopShortcuts.class) {
                if (visibility == null) {
                    visibility = new DesktopShortcutVisibility(
                            context != null ? SettingsStores.get(context) : null);
                }
            }
        }
        return visibility;
    }

    // ---------------- IDesktopShortcuts 读 ----------------

    @Override
    public List<AppItem> getShortcuts() {
        return AppItems.copyOf(shortcuts);
    }

    @Override
    public void addListener(Listener l) {
        if (l == null || listeners.contains(l)) {
            return;
        }
        listeners.add(l);
        // 新注册者立刻拿到当前清单；同样走安全调用，坏回调不许打断注册
        safeNotify(l, getShortcuts());
    }

    @Override
    public void removeListener(Listener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    // ---------------- IDesktopShortcuts 写 ----------------

    @Override
    public List<AppItem> saveShortcuts(List<AppItem> apps) {
        List<AppItem> cleaned = AppItems.clean(apps, MAX_SHORTCUTS);
        synchronized (this) {
            shortcuts = cleaned;
            persist();
        }
        List<AppItem> snapshot = AppItems.copyOf(cleaned);
        notifyChanged(snapshot);
        return snapshot;
    }

    @Override
    public void clearAll() {
        synchronized (this) {
            shortcuts = Collections.emptyList();
            persist();
        }
        notifyChanged(Collections.<AppItem>emptyList());
    }

    // ---------------- 内部实现 ----------------

    /** 通知全部回调；单个回调抛异常不影响其余回调（界面崩了不该拖垮数据）。 */
    private void notifyChanged(List<AppItem> snapshot) {
        for (Listener listener : listeners) {
            safeNotify(listener, snapshot);
        }
    }

    /** 单个回调的安全调用：每次给一份独立快照，回调之间互不影响。 */
    private static void safeNotify(Listener listener, List<AppItem> snapshot) {
        try {
            listener.onShortcutsChanged(AppItems.copyOf(snapshot));
        } catch (RuntimeException ignored) {
            // 回调是 UI 层的事：数据已落盘，界面下次读盘自会纠正
        }
    }

    /** 同步写盘；存储缺失（纯内存态）时直接跳过。 */
    private void persist() {
        if (storage != null) {
            storage.putString(KEY_SHORTCUTS, AppItems.toJson(shortcuts));
        }
    }

    /**
     * 启动时恢复清单。
     *
     * <p>三种情况一律空表：键缺失（没配过）、JSON 坏掉 / 不是数组（坏配置）、
     * 解析成功但本身就是空数组（用户清空过）。桌面快捷方式没有「出厂默认」这一说。
     */
    private List<AppItem> restore() {
        String raw = storage != null ? storage.getString(KEY_SHORTCUTS, null) : null;
        if (raw == null) {
            return Collections.emptyList();
        }
        List<AppItem> parsed = AppItems.fromJson(raw);
        if (parsed == null) {
            return Collections.emptyList();
        }
        return AppItems.clean(parsed, MAX_SHORTCUTS);
    }
}
