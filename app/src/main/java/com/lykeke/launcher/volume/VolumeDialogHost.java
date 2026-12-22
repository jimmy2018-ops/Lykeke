package com.lykeke.launcher.volume;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.lykeke.launcher.storage.StorageRepository;

/**
 *
 * <p><b>为什么是 {@code Dialog} 而不是 {@code WindowManager} 悬浮窗</b>：车机的
 * 悬浮窗有两条硬约束，都和本功能冲突——①悬浮窗必须申请
 * {@code SYSTEM_ALERT_WINDOW}，用户不授权就弹不出来；②悬浮窗会盖在别人的界面上，
 * 而音量是「在桌面里调」的动作，不该飘在导航上面。{@code Dialog} 挂在宿主 Activity 上，
 * 生命周期随桌面走，关掉即彻底消失，不残留任何窗口。
 *
 * <p><b>不会把设置页 / 设计器顶掉</b>：面板是桌面 Activity 的 Dialog，桌面的
 * 其它叠加层（快捷菜单 / 抽屉 / 设计器 / 全屏页）都盖在 {@code rootLayout} 的不同层，
 * Dialog 只盖住自己的宿主 Activity，<b>不会清掉任何一个视图的状态</b>；关掉之后
 * 底下那几层原样还在（它们从未被销毁）。本类也不改任何窗口标志位。
 *
 * <p><b>焦点回归</b>：{@link VolumePanel#close()} 返回「该回到哪儿」，本类据此在
 * 弹窗收起后把焦点请求回打开前的入口视图。入口为 null 时什么都不做（不硬抢焦点）。
 *
 * <p><b>打开入口</b>：底栏音量键<b>长按</b>调出（单击仍是原来的静音开关）。
 * 理由：单击那一路是既有行为（用户已形成肌肉记忆，且它只动媒体流，最快）；
 * 音量弹窗是「要细调三路」的重操作，长按是车机上「同键扩展功能」的既有口径
 * （Dock 空调格长按弹面板、壁纸长按换图都是这样），不需要新增按钮、也不需要改槽位表。
 */
public final class VolumeDialogHost {

    private final Activity activity;

    /** 打开前的入口视图：关闭时焦点回到它身上。 */
    private View opener;

    private Dialog dialog;
    private VolumePanel panel;

    /**
     * @param activity 宿主桌面；null 时 {@link #show(View)} 一律返回 false（不崩）
     */
    public VolumeDialogHost(Activity activity) {
        this.activity = activity;
    }

    /** 弹窗当前是否显示。 */
    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    /**
     * 打开音量弹窗；已打开时只重置焦点行，不重复建窗口。
     *
     * @param opener 触发它的入口视图（关闭后焦点回到这里）；可为 null
     * @return true 表示弹窗已显示
     */
    public boolean show(View opener) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        if (isShowing()) {
            return true;
        }
        this.opener = opener;
        this.panel = new VolumePanel(new AudioVolumePort(activity),
                new VolumeMemory(StorageRepository.getInstance(activity)));
        final VolumePanelView view = new VolumePanelView(activity, panel);
        view.setOnClose(new VolumePanelView.OnClose() {
            @Override
            public void onCloseRequested() {
                dismiss();
            }
        });
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        dialog.setCancelable(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                finish();
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                dialog = null;
            }
        });
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            window.setLayout(dp(360), FrameLayout.LayoutParams.WRAP_CONTENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
        }
        dialog.show();
        boolean focused = opener != null && opener.hasWindowFocus();
        panel.open(focused);
        view.requestFocus();
        return true;
    }

    /**
     * 收起弹窗。
     *
     * <p>先问状态机要「焦点该回到哪儿」，再关窗口，最后还焦点：顺序反了会先拿到
     * 「窗口已经没了」的状态，焦点还回去的那一帧底下还没重绘。
     */
    public void dismiss() {
        if (dialog == null) {
            return;
        }
        finish();
        dialog.dismiss();
        dialog = null;
    }

    /** 状态机收尾 + 焦点回归。 */
    private void finish() {
        if (panel == null) {
            return;
        }
        int focus = panel.close();
        panel = null;
        if (focus == VolumePanel.FOCUS_RESTORE_PREVIOUS && opener != null) {
            focusBack(opener);
        }
    }

    /**
     * 把焦点请求回入口视图；入口已被移除时静默跳过（不抛、不硬抢）。
     *
     * 入口多半是可点条目（比如 Dock 上一格、桌面磁贴），补 touchFocus 之后手指第一下
     * 只会抢焦点、performClick 被跳过（framework：{@code View.onTouchEvent} 的
     * focusTaken 分支），弹窗关掉后那一下点就白点了。
     * {@code requestFocusFromTouch()} 先退出 touch mode 再请求，效果相同但不污染属性。
     */
    private static void focusBack(View target) {
        if (target.getParent() == null) {
            return;
        }
        target.requestFocusFromTouch();
    }

    /**
     * 承载弹窗的按键出口（宿主 BACK 路由用）。
     *
     * <p>方向键与确认键<b>不在这里解释</b>：它们由 {@link VolumePanelView} 自己收
     * （Dialog 的视图树先拿到按键）。本类只留 BACK 这一条，因为桌面 Activity 的
     * BACK 策略在 {@code LauncherBackRouter} 里统一裁决，必须能被宿主问到。
     *
     * @return true 表示这次 BACK 被弹窗消费（弹窗已收起）
     */
    public boolean handleBack() {
        if (!isShowing()) {
            return false;
        }
        dismiss();
        return true;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
