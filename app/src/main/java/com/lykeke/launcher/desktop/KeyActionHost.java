package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.content.Context;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IFloatBallMenu;
import com.lykeke.launcher.domain.INaviCastSwitch;
import com.lykeke.launcher.floatball.FloatBallService;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.keys.GlobalKeyRouter;
import com.lykeke.launcher.keys.MediaCapabilityFactory;
import com.lykeke.launcher.keys.MediaKeyRelay;
/**
 * 方控「需要外部执行器」的动作接线（UI 表现层调度）。
 *
 * <p><b>为什么单独一个类</b>：{@code keys/CustomKeyManager} 是进程级单例，它自己不该去 new
 * 一个需要 Activity 的执行器——keys 层不碰窗口。于是把「谁给单例注入哪个执行器、界面销毁时
 * 怎么撤销」收在这里，{@code LauncherActivity} 只留一行调用。桌面类已到单文件 500 行上限，
 * 这段不能再往里塞。
 *
 * <p><b>顺带把投屏编排的装配也收进来</b>：{@link DashboardCastHost} 的构造 + {@code attach()}
 * 原本直接写在桌面 {@code setupEvents()} 里，而它的生命周期与本类的注入点完全一致
 * （先 attach 编排，再注入执行器），拆成两处只会让「谁先谁后」看不出来。
 *
 * <p><b>为什么必须撤销</b>：注入的是 {@link DashboardCastHost}，它握着 Activity 与广播总线。
 * 桌面被切走后不撤销，进程级单例就会钉住一个已经销毁的界面。因此 {@link #detach} 与
 * {@link #attach} 成对出现。
 *
 * 它只压暗本应用窗口，切到导航 / 音乐就自动恢复，解决不了「整车熄火」与
 * 「夜间停车要整块屏黑」任何一个真实场景，用户已否决该功能。现在这里只剩投屏一条执行器，
 * {@link #attach} 不再需要返回任何东西给调用方保管，{@link #detach} 也就只剩撤销注入。
 */
final class KeyActionHost {

    private KeyActionHost() {
    }

    /**
     * 装配投屏编排 + 把投屏开关注入方控单例。
     *
     * （同一个 {@link DashboardCastHost} 实例）——两处各建一个会让「方控开着的投屏」
     * 与「三指开着的投屏」各记一份 {@code casting}，互相覆盖。
     *
     * @param activity   持有投屏编排宿主的桌面
     * @param keyManager 方控单例；null 时只装配投屏编排，不注入
     * @param bridge     高德广播总线，供投屏编排订阅引导数据
     * @param gate       能力门，供投屏编排判平台能力
     * @return 投屏开关出口（三指手势用）；调用方不保存也可以，不会因此泄漏
     */
    static INaviCastSwitch attach(Activity activity, CustomKeyManager keyManager,
                                  AmapBridge bridge, ICapabilityGate gate) {
        DashboardCastHost castHost = new DashboardCastHost(activity, bridge, gate);
        castHost.attach();
        if (keyManager != null) {
            bindCast(keyManager, castHost);
            keyManager.bindFloatBallMenu(floatBallMenuOf(activity));
        }
        attachMedia(activity, gate);
        return castHost;
    }

    /**
     *
     * <p><b>为什么在这里建、而不是让 {@code FloatBallService} 自己注册</b>：
     * 服务里注册会引入「进程级静态字段持有 UI 服务」的第四个豁免，而
     * {@code 项目约定.md} §4 只批给 Framework 实例化的三类服务，{@code FloatBallService}
     * 是本应用自己起的，不在其列。装配点放在这里，与投屏开关、媒体键转发同一个范式。
     *
     * <p><b>持的是应用上下文</b>：{@code showMenu} 只做「取服务实例 → 判在屏 → 转发」，
     * 从不使用这个 Context 做 UI 操作，所以即使用 Activity 也不会泄漏；这里再转一次
     * 应用上下文是双保险——桌面销毁后这个对象仍可能被单例短暂持有。
     *
     * @param activity 桌面（只用来取应用上下文）
     * @return 永不为 null 的出口
     */
    private static IFloatBallMenu floatBallMenuOf(Activity activity) {
        final Context app = activity == null ? null : activity.getApplicationContext();
        return new IFloatBallMenu() {
            @Override
            public boolean toggleMenu() {
                return FloatBallService.showMenu(app);
            }
        };
    }

    /**
     *
     * <p>两条都是「有就用、没有就静默」的锦上添花能力，所以这里不做任何界面提示、
     * 不弹窗、不加设置项——降级路径必须是<b>零可见变化</b>，否则在没这能力的车机上
     * 用户会看到一条莫名其妙的提示。
     *
     * <p><b>为什么这里判两次 isSupported</b>：能力门是「系统版本够不够」，
     * {@code isSupported()} 是「厂商类在不在」。两者任一不成立都不接线，
     * 但判断依据不同，不能合成一次。
     *
     * @param activity 桌面（已转入的 Context 由各工厂取应用上下文，不被钉住）
     * @param gate     能力门
     */
    private static void attachMedia(Activity activity, ICapabilityGate gate) {
        MediaKeyRelay relay = mediaRelay(activity, gate);
        GlobalKeyRouter.bindMediaKeyRelay(relay);
        mediaCast = DashboardMediaCastHost.create(activity);
    }

    /**
     * 建媒体键转发器：能力门不过 / 会话不可查就返回 null（= 全部放行）。
     *
     * @param activity 任意 Context
     * @param gate     能力门
     * @return 转发器；本机不支持时 null
     */
    private static MediaKeyRelay mediaRelay(Activity activity, ICapabilityGate gate) {
        MediaKeyRelay.SessionLink link = MediaCapabilityFactory.mediaKeyRelay(activity, gate);
        if (link == null) {
            return null;
        }
        return new MediaKeyRelay(link);
    }

    /**
     *
     * <p>与 {@link #detach(CustomKeyManager)} 成对；分开一个方法是因为它不依赖 keyManager，
     * 桌面在两种销毁路径上都能安全调一次。
     */
    static void detachMedia() {
        GlobalKeyRouter.bindMediaKeyRelay(null);
        if (mediaCast != null) {
            mediaCast.detach();
            mediaCast = null;
        }
    }

    private static DashboardMediaCastHost mediaCast;


    /**
     * 撤销注入：把投屏开关绑回 null，单例不再握着一个已销毁的桌面。
     *
     * @param keyManager 方控单例；null 时什么都不做
     */
    static void detach(CustomKeyManager keyManager) {
        if (keyManager != null) {
            bindCast(keyManager, null);
            keyManager.bindFloatBallMenu(null);   // 早期迭代：成对撤销
        }
    }

    /** 投屏开关注入（null 撤销）。抽一个私有转发，是为了让两处注入点同名同形。 */
    private static void bindCast(CustomKeyManager keyManager, INaviCastSwitch castSwitch) {
        keyManager.bindNaviCastSwitch(castSwitch);
    }
}
