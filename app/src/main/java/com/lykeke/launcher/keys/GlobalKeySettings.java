package com.lykeke.launcher.keys;

import android.content.Context;
import android.content.SharedPreferences;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 全局方控开关的唯一读写处（业务领域层）。
 *
 * <p><b>默认关</b>：接管全系统按键是「用户明确要求才做」的能力，出厂一律关闭。
 * 落盘 key 固定 {@code custom_key_global_enabled}，与方控映射表同一个存储源。
 *
 * <p><b>为什么给接收器留一条轻量读法</b>：{@link #isEnabledFast(Context)} 直接读
 * {@code SharedPreferences}，不经 {@code StorageRepository} 单例、不建其它对象。
 * 全局方控接收器在<b>每次按键</b>时都要问一句「开着吗」，而它可能把整个应用进程
 * 从零唤醒——那条路径上多初始化一个存储仓库，就是给冷启动加一次白费的磁盘访问。
 * 轻量读法只多一次同一份 SharedPreferences 的 {@code getBoolean}。
 *
 * <p><b>掉电不丢</b>：写走 {@link ISettingsStore#putBoolean}，实现层同步 {@code commit()}。
 * 车机熄火即断电，开关状态必须在用户点下的一瞬间落盘。
 */
public final class GlobalKeySettings {

    /**
     *
     * <p>为什么要有它：设置页需要「点一下翻转、再点一下翻回来」这条交互能在没有
     * {@code SharedPreferences} 的 JVM 单测里验完；生产实现只有 {@link #real(Context)} 一处，
     * 测试实现只在 {@code app/src/test} 里。
     */
    public interface Store {
        /** 读到当前开关。 */
        boolean isEnabled();

        /** 写开关并同步落盘；返回是否成功。 */
        boolean setEnabled(boolean enabled);
    }

    /** 落盘 key：全局方控开关。 */
    public static final String KEY_GLOBAL_ENABLED = "custom_key_global_enabled";

    /** 出厂默认：关。 */
    public static final boolean DEFAULT_ENABLED = false;

    /**
     * 轻量读法用的 prefs 文件名。
     *
     * <p>必须与 {@code storage/StorageRepository.PREF_NAME} 一字不差——两处读的必须是
     * 同一份文件，否则「设置页打开、接收器读不到」会表现为「开关怎么按都没用」。
     * 该常量由单测 {@code GlobalKeySettingsTest} 从 {@code StorageRepository} 源码里
     * 反查比对，写错了会直接变红。
     *
     * <p><b>刻意保留旧名</b>：这是内部存储标识、用户看不到，改名会丢掉车上已有的
     * 按键映射配置。理由与裁决见 {@link com.lykeke.launcher.storage.StorageRepository}
     */
    static final String PREF_NAME = "lynkco_tool_prefs";

    private GlobalKeySettings() {
    }

    /**
     * 读开关（标准通法，走存储接口）。
     *
     * @param context 任意 Context；null 时返回默认值
     * @return 当前开关；没落过盘返回 {@link #DEFAULT_ENABLED}
     */
    public static boolean isEnabled(Context context) {
        if (context == null) {
            return DEFAULT_ENABLED;
        }
        return store(context).getBoolean(KEY_GLOBAL_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 写开关并同步落盘。
     *
     * @param context 任意 Context；null 时什么也不做
     * @param enabled 目标状态
     * @return true 表示写盘成功
     */
    public static boolean setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return false;
        }
        return store(context).putBoolean(KEY_GLOBAL_ENABLED, enabled);
    }

    /** 取反并落盘，返回写入后的状态（写失败返回写入前的状态，界面据此回弹）。 */
    public static boolean toggle(Context context) {
        boolean target = !isEnabled(context);
        return setEnabled(context, target) ? target : !target;
    }

    /**
     * 轻量读法：给 manifest 接收器用，只碰一份 SharedPreferences。
     *
     * @param context 任意 Context；null 返回默认值
     * @return 当前开关
     */
    public static boolean isEnabledFast(Context context) {
        if (context == null) {
            return DEFAULT_ENABLED;
        }
        try {
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            return prefs.getBoolean(KEY_GLOBAL_ENABLED, DEFAULT_ENABLED);
        } catch (RuntimeException unreadable) {
            // 存储不可读：按默认关处理，绝不因为读配置失败就开始接管系统按键
            return DEFAULT_ENABLED;
        }
    }

    private static ISettingsStore store(Context context) {
        return SettingsStores.get(context);
    }

    /**
     * 生产用的 {@link Store} 实现：绑一个 Context，读写走上面同一份 {@link #isEnabled} /
     * {@link #setEnabled}。设置页只认这个接口，不直接碰存储。
     *
     * @param context 任意 Context；null 时读返回默认值、写恒失败
     * @return 永不为 null
     */
    public static Store real(final Context context) {
        final Context app = context == null ? null : context.getApplicationContext();
        return new Store() {
            @Override
            public boolean isEnabled() {
                return GlobalKeySettings.isEnabled(app);
            }

            @Override
            public boolean setEnabled(boolean enabled) {
                return app != null && GlobalKeySettings.setEnabled(app, enabled);
            }
        };
    }
}
