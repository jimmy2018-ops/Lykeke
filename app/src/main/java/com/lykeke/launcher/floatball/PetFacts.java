package com.lykeke.launcher.floatball;

import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import com.lykeke.launcher.pet.PetWiring;

/**
 *
 * <p><b>为什么单独一个类</b>：九个方法写成匿名内部类要占
 * {@code FloatBallService} 六十行，把它 482 行的读数直接顶穿单文件红线。
 * 本类只做转发——<b>服务那边于是只剩「new 一次」</b>，与 {@code FloatBallLocator} /
 * {@code FloatBallSwitch} 同一套拆法。
 *
 * <p><b>为什么不让服务直接实现 PetWiring.Host</b>：那样 {@code menuExpanded} /
 * {@code locator} / {@code added} 这些私有窗口状态就得开包级可见，界面细节会从服务漏到
 * {@code pet} 包。转发一层，服务仍是窗口状态的唯一持有者。
 */
final class PetFacts implements PetWiring.Host {

    private static final String TAG = "FloatBall";

    private final FloatBallService service;

    PetFacts(FloatBallService service) {
        this.service = service;
    }

    @Override
    public View windowRoot() {
        return service.ballRoot();
    }

    @Override
    public View bubble() {
        return service.bubbleView();
    }

    @Override
    public boolean isMenuExpanded() {
        return service.menuIsExpanded();
    }

    @Override
    public void expandMenu() {
        service.expandMenuForPet();
    }

    @Override
    public void moveBy(int dx, int dy) {
        service.moveBy(dx, dy);
    }

    @Override
    public float density() {
        return service.density();
    }

    @Override
    public void settlePosition() {
        service.settlePosition();
    }

    @Override
    public void requestFocus() {
        View root = service.ballRoot();
        if (root != null) {
            root.requestFocus();
        }
    }

    @Override
    public void reapplyWindow() {
        if (!service.windowAdded()) {
            return;
        }
        WindowManager wm = service.windowManagerRef();
        View root = service.ballRoot();
        WindowManager.LayoutParams params = service.windowParamsRef();
        if (wm == null || root == null || params == null) {
            return;
        }
        try {
            wm.updateViewLayout(root, params);
        } catch (RuntimeException e) {
            // 窗口已被系统摘掉（悬浮窗权限被撤）：不崩，下次挂窗自然重算
            Log.w(TAG, "reapply window failed", e);
        }
    }
}
