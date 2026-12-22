package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.NaviClientFactory;
import com.lykeke.launcher.navi.INaviCommander;
import com.lykeke.launcher.navi.NaviCommand;

/**
 * 导航快捷接线点（desktop 层）：过能力门、把 UI 回调翻成 Commander 调用、失败提示。
 *
 * <p>为什么要有这一层：{@code LauncherActivity} 只剩 1 行预算，4 个动作的装配、
 * 能力门判定与失败提示不能塞回 Activity；{@link QuickMenuView} 只负责「报事件」，
 * 不判能力、不认识 Commander。
 *
 * <p><b>能力门只判一次</b>：{@link #attach(QuickMenuView)} 里问
 * {@code gate.can(FEATURE_NAVI_BINDER)}。不过时 4 个入口整组 {@code GONE}（不是置灰），
 * 并且<b>不建 Commander</b>——点击路径根本不存在，不会出现死按钮。
 *
 * <p><b>本类不 import 任何 data 实现</b>：构造走 domain 层 {@link NaviClientFactory}（与 {@code DoorHost} /
 * {@code MileageHost} 同范式）：{@link QuickMenuView} 与 {@code LauncherActivity}
 * 都只认 {@link INaviCommander} 接口与 {@link NaviCommand} 枚举。
 *
 * <p><b>不拼 action 字符串</b>、不 {@code sendBroadcast}、不判 {@code SDK_INT}：
 * OEM 专有标识只在 data 层实现一处。
 *
 * <p><b>无回执</b>：Commander 返回 false 才提示「未能调起导航」，成功路径不打扰用户；
 * 界面不显示「已静音」之类状态——没有依据就不显示。
 */
final class NaviQuickHost implements QuickMenuView.OnNaviAction {

    private final Activity activity;
    private final ICapabilityGate gate;

    /** 能力门通过后才建；未通过时为 null，{@link #onNaviAction(NaviCommand)} 空判返回。 */
    private INaviCommander commander;

    NaviQuickHost(Activity activity, ICapabilityGate gate) {
        this.activity = activity;
        this.gate = gate;
    }

    /**
     * 装配到快捷菜单：能力门通过 → 建 Commander、显示 4 个入口、接回调；
     * 不通过 → 整组隐藏，不建 Commander。
     *
     * @param menu 快捷菜单；null 时什么也不做（视图还没 inflate 的调用方不该炸）
     */
    void attach(QuickMenuView menu) {
        if (menu == null) {
            return;
        }
        boolean usable = canUseNavi(gate);
        commander = usable ? NaviClientFactory.naviCommander(activity) : null;
        menu.setNaviEnabled(usable);
        menu.setOnNaviAction(usable ? this : null);
    }

    @Override
    public void onNaviAction(NaviCommand command) {
        if (commander == null) {
            return;
        }
        if (!dispatch(commander, command)) {
            Toast.makeText(activity, R.string.navi_quick_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 能力门判定：gate 未注入时按「不支持」处理（宁可隐藏也不误放行）。
     * 抽成静态纯函数，便于在 JVM 上锁住「null 门不放行」这条口径。
     */
    static boolean canUseNavi(ICapabilityGate gate) {
        return gate != null && gate.can(ICapabilityGate.FEATURE_NAVI_BINDER);
    }

    /**
     * 枚举 → Commander 方法的分发。返回 Commander 的结果，false 由调用方提示。
     *
     * <p>Commander 或动作缺失时返回 false 且不调用任何方法——能力门不过时
     * {@code commander == null}，这里就是唯一的兜底。
     */
    static boolean dispatch(INaviCommander commander, NaviCommand command) {
        if (commander == null || command == null) {
            return false;
        }
        switch (command) {
            case GO_HOME:
                return commander.goHome();
            case GO_COMPANY:
                return commander.goCompany();
            case STOP_NAVI:
                return commander.stopNavi();
            case TOGGLE_MUTE:
                return commander.toggleMute();
            default:
                return false;
        }
    }
}
