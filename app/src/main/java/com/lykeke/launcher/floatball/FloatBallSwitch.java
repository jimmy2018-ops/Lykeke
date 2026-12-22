package com.lykeke.launcher.floatball;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 悬浮球的用户开关（数据编排层，不碰窗口、不碰触摸）。
 *
 * 「应用级常驻」——桌面与工具箱的 {@code onCreate} 都会拉起它。这就带来一个新问题：
 * 用户<b>显式关了球</b>（开放服务的隐藏 / 切换广播），下次进工具箱时那句
 * {@code start()} 会把球又拉起来，等于用户的关闭意图被页面切换吃掉了。
 *
 * <p>所以「要不要有球」必须有<b>一份独立于页面生命周期的落盘真相</b>：默认开，
 * 用户显式关就记 {@code false}，两个 Activity 的自动拉起一律先问这一句；
 * 只有用户显式打开（或开放服务的显示 / 切换广播）才把记录改回 {@code true}。
 *
 * <p><b>落盘只走既有出口</b>：{@link ISettingsStore} + {@link SettingsStores}（domain 层），
 * 不自己开 {@code SharedPreferences}；写入实现内部是 {@code commit()}，熄火即断电不丢。
 *
 * <p><b>只存一个布尔</b>：不存时间、不存来源、不做「多久没开就自动开回来」这种自作主张的
 * 逻辑——用户关掉就是关掉，直到他自己再打开。
 */
public final class FloatBallSwitch {

    private static final String TAG = "FloatBallSwitch";

    /** 落盘键：用户是否要这颗球。 */
    static final String KEY_ENABLED = "float_ball_enabled";

    private static final boolean DEFAULT_ENABLED = true;

    private FloatBallSwitch() {
    }

    /**
     * 页面 {@code onCreate} 的自动拉起：用户开着球就拉，关着就什么都不做。
     *
     * <p><b>为什么放这里而不是留在 {@code FloatBallService.start}</b>：服务类已顶在
     * 500 行门槛上，这层「先问开关、再决定启停」的编排又自带两段注释，
     * 留在服务里必然超行；而它本来就是「开关 → 启停」这一件事，归本类最顺。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    static void startIfWanted(Context context) {
        if (context == null || !isEnabled(context)) {
            return;
        }
        try {
            context.startService(new Intent(context, FloatBallService.class));
        } catch (Exception e) {
            Log.w(TAG, "start failed", e);
        }
    }

    /**
     *
     * <p><b>为什么需要它</b>：用户点「去授权」跳到系统设置，授权完按返回回到桌面。
     * 那时 {@link FloatBallService} 早就因为没权限自杀过了，<b>没有任何一处会再叫它</b>——
     * 用户授权完看到的仍是「球没了」，会以为授权没用。这里补的就是这一次重新拉起。
     *
     * <p><b>为什么要先判授权</b>：没授权就 {@code startService} 会让服务起来、判到无权限、
     * 再自杀一次，白跑一个服务生命周期（日志里还会多一条 {@code no overlay permission}）。
     * 判一下再起，代价是一次 {@code Settings.canDrawOverlays}。
     *
     * <p><b>幂等</b>：已在屏时 {@code startService} 只是把服务再叫一遍
     * （{@code onStartCommand} 直接返回），不会多出第二个窗口。用户关着球时什么都不做。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    public static void restartAfterGrant(Context context) {
        if (context == null || !isEnabled(context)) {
            return;
        }
        if (!OverlayPermission.canDrawOverlays(context)) {
            return;
        }
        startIfWanted(context);
    }

    /**
     * 用户显式开关球：先落盘用户的选择，再启停服务。
     *
     * <p><b>顺序不能反</b>：熄火即断电，若先启停再落盘，中途断电会丢掉「用户关掉了」这件事，
     * 下次进页面球又冒出来。
     *
     * @param context 任意 Context；null 时什么都不做
     * @param enabled true 表示以后都要球；false 表示以后都不要
     */
    static void apply(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        setEnabled(context, enabled);
        Intent intent = new Intent(context, FloatBallService.class);
        try {
            if (enabled) {
                // 已在屏时 startService 是幂等的，不会多出第二个窗口
                context.startService(intent);
            } else {
                context.stopService(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, enabled ? "start failed" : "stop failed", e);
        }
    }

    /**
     * 用户此刻是否要这颗球。
     *
     * @param context 任意 Context；为 null 时按默认（开）处理，不崩溃
     * @return true 表示可以拉起；用户显式关过则为 false
     */
    static boolean isEnabled(Context context) {
        if (context == null) {
            return DEFAULT_ENABLED;
        }
        ISettingsStore store = SettingsStores.get(context);
        return store == null ? DEFAULT_ENABLED : store.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下用户的选择并同步落盘。
     *
     * @param context 任意 Context；为 null 时什么都不做
     * @param enabled true 表示以后都要球，false 表示以后都不要
     */
    static void setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        ISettingsStore store = SettingsStores.get(context);
        if (store != null) {
            store.putBoolean(KEY_ENABLED, enabled);
        }
    }
}
