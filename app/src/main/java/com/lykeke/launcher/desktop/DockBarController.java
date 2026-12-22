package com.lykeke.launcher.desktop;

import android.app.Activity;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 * Dock 系统栏沉浸式控制器（domain 层实现，对应差距表 §2.3 的 P0 项）。
 *
 * <p>职责只有三件：过能力门、记录当前是否已隐藏、把窗口操作交给
 * {@link WindowApplier}。本类<b>不 import 任何 android.view 类型</b>，也不读系统服务，
 * 因此可以在 JVM 单测里用假实现跑通。
 *
 * <p>为什么窗口操作要绕一层 {@link WindowApplier}：{@code setSystemUiVisibility} /
 * {@code WindowInsetsController} 都是 ui 层的事，domain 直接写会穿透分层；
 * 反过来让 ui 层实现本类声明的接口，依赖方向仍是 ui → domain，符合
 * docs/ARCHITECTURE.md §1.2 的跨层规则。
 *
 * <p>分档：沉浸式属 {@link ICapabilityGate#FEATURE_BASE}，API 19 起全档通用。
 * 高版本（API 30+）的 {@code WindowInsetsController} 需要在本层再判一次系统版本，
 * 而架构禁止 UI 层/业务层自己比 {@code Build.VERSION.SDK_INT}，且能力门没有对应常量；
 * 旧标志位在 API 34 上仍然生效，因此统一走 {@code SYSTEM_UI_FLAG_IMMERSIVE_STICKY}，
 * 不为高版本另开分支。
 *
 * <p>状态不落盘：系统栏标志位属于窗口瞬时态，熄火重启后窗口重建，落盘只会误导。
 * 需要「下次启动也沉浸」时应由设置项（DockBarSettings）负责，不归本类。
 */
public final class DockBarController implements IDockBarController {

    /**
     * 真正操作窗口的出口（ui 层实现）。
     *
     * <p>用接口而不是直接调 {@code Activity#getWindow()}，是为了让 domain 层不碰
     * {@code android.view}，同时让单测能替换成假实现。
     */
    public interface WindowApplier {

        /**
         * 隐藏系统状态栏与导航栏。
         *
         * @param activity 目标窗口所属 Activity，实现方需容忍 null
         * @return true 表示标志位确实写进了窗口
         */
        boolean hideSystemBars(Activity activity);

        /**
         * 恢复系统状态栏与导航栏。
         *
         * @param activity 目标窗口所属 Activity，实现方需容忍 null
         */
        void showSystemBars(Activity activity);
    }

    private final ICapabilityGate gate;
    private final WindowApplier applier;

    /** 最近一次窗口操作的结果；窗口标志位会被系统在切走应用时清掉，故可重复调用。 */
    private volatile boolean applied;

    /** 便于单测与替换能力门 / 窗口实现。 */
    public DockBarController(ICapabilityGate gate, WindowApplier applier) {
        this.gate = gate;
        this.applier = applier;
    }

    /** 生产构造：能力门取进程内单例，窗口实现由 ui 层注入。 */
    public DockBarController(WindowApplier applier) {
        this(CapabilityGate.getInstance(), applier);
    }

    @Override
    public void applyImmersive(Activity activity) {
        if (activity == null) {
            return;
        }
        if (!canImmersive()) {
            applied = false;
            return;
        }
        applied = applier != null && applier.hideSystemBars(activity);
    }

    @Override
    public void clearImmersive(Activity activity) {
        if (activity == null) {
            return;
        }
        if (applier != null) {
            applier.showSystemBars(activity);
        }
        applied = false;
    }

    @Override
    public boolean isApplied() {
        return applied;
    }

    /** 沉浸式属基础能力：能力门缺失时一律不放行，宁可露出系统栏也不误判。 */
    private boolean canImmersive() {
        return canHideSystemBars(gate);
    }

    /**
     * 「本机能不能收起系统栏」的<b>唯一</b>判定，供所有贴沉浸式的窗口共用。
     *
     * {@code ui/PageOverlay} 的弹层是<b>独立的 Dialog 窗口</b>，它获得焦点后系统按它的标志位
     * 决定两条栏的可见性，它不贴，弹层一开系统三键就回来。弹层走的仍是这一条判定，
     * 不自己写第二份「API 19 全档可用」的判断。
     *
     * <p>能力门为 null 一律不放行（与 {@link #applyImmersive} 同口径）：
     * 注入缺失时宁可露出系统栏，也不误判成本机支持。
     *
     * @param gate 能力门；可为 null
     * @return true 表示本机具备隐藏系统栏的能力
     */
    public static boolean canHideSystemBars(ICapabilityGate gate) {
        return gate != null && gate.can(ICapabilityGate.FEATURE_BASE);
    }
}
