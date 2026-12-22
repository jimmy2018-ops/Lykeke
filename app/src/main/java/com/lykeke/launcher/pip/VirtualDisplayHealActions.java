package com.lykeke.launcher.pip;

import android.view.Surface;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>一级（重拉）</b>：屏还在，只把画面重新接上——调
 * {@link AndroidVirtualDisplayHost#attachSurface(Surface)} 重设 surface。
 * 这是最轻的动作，里头的应用不用回到桌面。
 *
 * <p><b>二级（重建）</b>：承载面已经不可用，先 {@link VirtualDisplayController#release()}
 * 放掉屏，再按画面尺寸 {@link VirtualDisplayController#embed(int, int)} 重建，
 * 最后把同一个 surface 重新接上。代价是里头的应用回到自己的桌面，
 * 所以只在重拉之后仍判盲时才走。
 *
 * <p><b>本类不新写建屏 / 释放逻辑</b>：两个出口全部是既有方法，本类只做
 * 「从画面视图取 surface 与尺寸、按顺序调用」这一件事。
 */
final class VirtualDisplayHealActions implements PipSelfHeal.Actions {

    private static final String TAG = "PipHeal";

    private final AndroidVirtualDisplayHost host;
    private final VirtualDisplayController controller;
    private final VirtualDisplayView view;

    VirtualDisplayHealActions(AndroidVirtualDisplayHost host,
                              VirtualDisplayController controller,
                              VirtualDisplayView view) {
        this.host = host;
        this.controller = controller;
        this.view = view;
    }

    /** 一级：重设 surface，把画面重新接到还在的屏上。 */
    @Override
    public boolean reattach() {
        Surface surface = currentSurface();
        if (surface == null || host == null) {
            return false;
        }
        AppLog.w(TAG, "一级重拉：重设 surface");
        host.attachSurface(surface);
        return true;
    }

    /** 二级：放屏 → 按画面尺寸重建 → 重新接上 surface。 */
    @Override
    public boolean rebuild() {
        if (controller == null || host == null) {
            return false;
        }
        Surface surface = currentSurface();
        int width = view.getWidth();
        int height = view.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        controller.release();
        if (!controller.embed(width, height)) {
            AppLog.w(TAG, "重建承载面失败，等下一轮冷却后再试");
            return false;
        }
        AppLog.w(TAG, "二级重建：release + embed + attachSurface");
        if (surface != null) {
            host.attachSurface(surface);
        }
        return true;
    }

    /** 画面视图此刻的 surface；已失效或还没就绪时返回 null（不猜）。 */
    private Surface currentSurface() {
        Surface surface = view.getHolder().getSurface();
        return surface != null && surface.isValid() ? surface : null;
    }
}
