package com.lykeke.launcher.desktop;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 底栏应用槽位实现（domain 层，契约见 {@link IDockAppSlots}）。
 *
 * <p>职责只有三件：维护最多 {@link #MAX_APP_SLOTS} 格的应用清单、把清单写进
 * {@link ISettingsStore}、把变化通知出去。本类<b>不 import 任何 android.view / android.widget
 * 类型</b>，也不持有 View，因此可以在 JVM 单测里用内存 SharedPreferences 跑通。
 * 单槽位渲染归 ui 层的 {@link DockAppSlotView}，图标解析归 {@link AppIcons}。
 *
 * <p><b>落盘口径</b>：只写 {@code packageName + label} 两个字段，key 为
 * {@link #KEY_APP_SLOTS}（与动作槽位的 {@code nav_bar_slots} 分开，互不覆盖）。
 * 不存图标、不存 {@code Intent}、不存任何定位 / 车架号 / 账号字段。
 *
 * <p><b>空表合法</b>：用户可以把槽位全删光，此时落盘的是空数组 {@code []}，
 * 下次启动仍是空表（底栏退化为纯动作槽位），不会被当成「没配过」而回落默认。
 * 只有<b>键缺失</b>或<b>JSON 坏掉</b>才回落默认——这两件事用户没做过，等于没配过。
 *
 * <p><b>断电安全</b>：每次写都走 {@link ISettingsStore#putString}，底层 {@code commit()} 同步落盘。
 *
 * <p><b>卸载的应用</b>：{@link #saveSlots} 不校验应用是否真装着（卸载后槽位不清空，
 * 渲染时置灰、点击提示「应用未安装」并由用户自己挑掉），这样重装回来自动恢复。
 *
 * <p><b>清理口径与桌面快捷方式共用一份</b>：规则本体在 {@link AppItems}，
 * 本类只钉自己的上限（{@link IDockAppSlots#MAX_APP_SLOTS}）。
 */
public final class DockAppSlots implements IDockAppSlots {

    /** 落盘 key：应用槽位清单（JSON 数组，只含 packageName / label）。 */
    public static final String KEY_APP_SLOTS = "dock_app_slots";

    private static volatile DockAppSlots instance;

    /** 默认槽位来源：生产实现读 {@link LauncherManager#buildDefaultDockApps()}，单测直接喂表。 */
    public interface Defaults {
        List<AppItem> build();
    }

    /** 落盘出口；为 null 时退化为纯内存态（单测 / 无 Context 场景）。 */
    private final ISettingsStore storage;

    /** 默认槽位来源；为 null 时默认表为空（底栏只有动作槽位）。 */
    private final Defaults defaults;

    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /** 当前清单快照，长度 0 ~ {@link IDockAppSlots#MAX_APP_SLOTS}。 */
    private List<AppItem> slots;

    /**
     * 便于单测与替换依赖的构造。
     *
     * @param storage  落盘出口，可为 null（纯内存）
     * @param defaults 默认槽位来源，可为 null（默认空表）
     */
    public DockAppSlots(ISettingsStore storage, Defaults defaults) {
        this.storage = storage;
        this.defaults = defaults;
        this.slots = restore();
    }

    /**
     * 进程内单例：应用槽位在多入口之间必须是同一份。
     *
     * @param context 为空时退化为纯内存态（不落盘）
     */
    public static DockAppSlots getInstance(Context context) {
        if (instance == null) {
            synchronized (DockAppSlots.class) {
                if (instance == null) {
                    final LauncherManager manager =
                            context != null ? LauncherManager.getInstance(context) : null;
                    instance = new DockAppSlots(
                            context != null ? SettingsStores.get(context) : null,
                            manager == null ? null : new Defaults() {
                                @Override
                                public List<AppItem> build() {
                                    return manager.buildDefaultDockApps();
                                }
                            });
                }
            }
        }
        return instance;
    }

    // ---------------- IDockAppSlots 读 ----------------

    @Override
    public List<AppItem> getSlots() {
        return AppItems.copyOf(slots);
    }

    @Override
    public void addListener(Listener l) {
        if (l == null || listeners.contains(l)) {
            return;
        }
        listeners.add(l);
        // 新注册者立刻拿到当前清单；同样走安全调用，坏回调不许打断注册
        safeNotify(l, getSlots());
    }

    @Override
    public void removeListener(Listener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    // ---------------- IDockAppSlots 写 ----------------

    @Override
    public List<AppItem> saveSlots(List<AppItem> apps) {
        List<AppItem> cleaned = clean(apps);
        synchronized (this) {
            slots = cleaned;
            persist();
        }
        List<AppItem> snapshot = AppItems.copyOf(cleaned);
        notifyChanged(snapshot);
        return snapshot;
    }

    @Override
    public void resetToDefault() {
        List<AppItem> restored = clean(defaults != null ? defaults.build() : null);
        synchronized (this) {
            slots = restored;
            persist();
        }
        notifyChanged(AppItems.copyOf(restored));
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
            listener.onSlotsChanged(AppItems.copyOf(snapshot));
        } catch (RuntimeException ignored) {
            // 回调是 UI 层的事：数据已落盘，界面下次读盘自会纠正
        }
    }

    /** 同步写盘；存储缺失（纯内存态）时直接跳过。 */
    private void persist() {
        if (storage != null) {
            storage.putString(KEY_APP_SLOTS, AppItems.toJson(slots));
        }
    }

    /**
     * 启动时恢复清单。
     *
     * <p>三种情况分开处理：键缺失 → 默认表；JSON 坏掉 / 不是数组 → 默认表；
     * 解析成功（含空数组）→ 就用它，只做清理不做补全——空表是用户的合法选择。
     */
    private List<AppItem> restore() {
        String raw = storage != null ? storage.getString(KEY_APP_SLOTS, null) : null;
        if (raw == null) {
            return clean(defaults != null ? defaults.build() : null);
        }
        List<AppItem> parsed = AppItems.fromJson(raw);
        if (parsed == null) {
            return clean(defaults != null ? defaults.build() : null);
        }
        return clean(backfillActivityName(parsed));
    }

    /**
     *
     * <p>旧版 {@code AppItems.toJson} 不写 {@code activityName}，所以本机已有的
     * 存档里「工具箱」那一格缺入口类名——补不回来的话，即使新版本代码对了，
     * 用户点它依旧拉回 Launcher 自己。
     *
     * <p><b>只补不新增</b>：只在同一包名在默认表里恰好有一个带名入口时补上；
     * 用户自己选的、默认表里没有的应用一律不动。
     */
    private List<AppItem> backfillActivityName(List<AppItem> parsed) {
        if (parsed == null || parsed.isEmpty() || defaults == null) {
            return parsed;
        }
        List<AppItem> preset = defaults.build();
        if (preset == null || preset.isEmpty()) {
            return parsed;
        }
        List<AppItem> fixed = new ArrayList<AppItem>(parsed.size());
        for (AppItem one : parsed) {
            if (one == null) {
                fixed.add(null);
                continue;
            }
            String activity = one.getActivityName();
            if (activity == null || activity.trim().isEmpty()) {
                activity = activityNameInPreset(preset, one.getPackageName());
            }
            fixed.add(new AppItem(one.getPackageName(), activity, one.getLabel()));
            fixed.get(fixed.size() - 1).setDock(one.isDock());
            fixed.get(fixed.size() - 1).setOrder(one.getOrder());
        }
        return fixed;
    }

    /** 默认表里同包名的唯一入口类名；没找到或找到多个（歧义）一律返回 null。 */
    private static String activityNameInPreset(List<AppItem> preset, String pkg) {
        if (pkg == null) {
            return null;
        }
        String found = null;
        for (AppItem p : preset) {
            if (p == null || !pkg.equals(p.getPackageName())) {
                continue;
            }
            String activity = p.getActivityName();
            if (activity == null || activity.trim().isEmpty()) {
                continue;
            }
            if (found != null && !found.equals(activity)) {
                return null;         // 多个不同入口类：歧义，不乱猜
            }
            found = activity;
        }
        return found;
    }

    /**
     * 清理到本清单的上限。
     *
     * <p>规则本体在 {@link AppItems#clean}，与桌面快捷方式共用同一份实现
     * （派单 §2 第 4 条：清理逻辑只许一份），本方法只钉上限。
     */
    private static List<AppItem> clean(List<AppItem> apps) {
        return AppItems.clean(apps, IDockAppSlots.MAX_APP_SLOTS);
    }
}
