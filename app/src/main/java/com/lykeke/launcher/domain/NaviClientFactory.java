package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.dashboard.IDashboardCast;
import com.lykeke.launcher.data.DimCastClient;
import com.lykeke.launcher.navi.INaviCommander;
import com.lykeke.launcher.data.EcarxNaviCommander;

/**
 * 导航与投屏客户端工厂（domain 层）：UI 侧拿到这两类实现的唯一出口。
 *
 * <p><b>为什么要有这一层</b>：架构文档 §1.2 禁止 UI 直接 new data 类。
 * {@code DashboardCastHost} 原来直接 {@code new DimCastClient(context)}、
 * {@code NaviQuickHost} 原来直接 {@code new EcarxNaviCommander(activity)}，
 * 等于 UI 层直连数据层。本类把「建哪个实现、传什么」收进一处，
 * 两个 Host 只认 {@link IDashboardCast} 与 {@link INaviCommander} 接口。
 *
 * <p><b>只做构造，不做生命周期</b>：能力门判定与「支持才注册监听」仍归调用方——
 * 那是编排，不是选实现。本类返回的客户端是否可用，由调用方问
 * {@link IDashboardCast#isSupported()}。
 *
 * <p><b>反射细节不外溢</b>：{@link DimCastClient} 内部的 {@code Class.forName}
 * 与 {@link EcarxNaviCommander} 的 OEM action 字符串都留在 data 层，本类只转发构造参数。
 */
public final class NaviClientFactory {

    private NaviClientFactory() {
    }

    /**
     * 仪表投屏客户端。
     *
     * @param context 任意 Context，内部只取应用上下文
     * @return 客户端；是否真正支持由 {@link IDashboardCast#isSupported()} 回答
     */
    public static IDashboardCast dashboardCast(Context context) {
        return new DimCastClient(context);
    }

    /**
     * 导航快捷指令下发器。
     *
     * @param context 发起方上下文（OEM binder 需要）
     * @return 下发器；调用失败由 {@link INaviCommander} 各方法返回 false 表达
     */
    public static INaviCommander naviCommander(Context context) {
        return new EcarxNaviCommander(context);
    }
}
