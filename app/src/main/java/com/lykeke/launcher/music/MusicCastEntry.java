package com.lykeke.launcher.music;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.dlna.DeviceDescription;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.List;

/**
 *
 * <p><b>入口在音乐页</b>（不是曲库页）：投屏是「正在播的歌推出去」，属播放域——
 * 用户在音乐页按「投屏」，推出去的就是**此刻正在放的那一首**。
 *
 * <p><b>浮层三态</b>（派单 §2.2）：
 * 「正在找设备…」/「找到 N 台」/「没找到设备（确认在同一 WiFi）」；
 * 选中一台即投屏，投屏中那一屏写「正在投到「设备名」」。
 *
 * <p><b>关掉浮层不停投屏</b>：浮层收掉时只调
 * {@code stopDiscovery()}——**不调 {@code stopCast()}**。
 * 已建立的投屏会话（{@code casting} 与媒体服务）由 {@link MusicCastHost} 持有，
 * 与浮层的生死无关。要停投屏走浮层里那一枚「停止投屏」或再点一次设备。
 *
 * <p><b>投屏中的标识</b>：音乐页那枚「投屏」按钮本身改成「投屏中」并带强调底，
 * 用户一眼看得出「声音是从那边出来的」，不会以为本机在放。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code dlna} 的公开类型
 * 与本包 / {@code ui} 的 UI 类。
 */
final class MusicCastEntry implements MusicCastHost.Listener {

    /** 浮层宽度占屏宽的比例。 */
    private static final float WIDTH_RATIO = 0.62f;

    /** 音乐页（按钮与当前曲从那儿取）。 */
    private final MusicPageView page;

    /** 投屏运行时。 */
    private final MusicCastHost castHost;

    /** 设备浮层。 */
    private MusicCastPanel panel;

    /** 浮层那个 Dialog。 */
    private Dialog dialog;

    /** 「投屏」按钮（投屏中改文案 + 强调底）。 */
    private View button;

    /**
     * @param page     音乐页
     * @param castHost 投屏运行时
     */
    MusicCastEntry(MusicPageView page, MusicCastHost castHost) {
        this.page = page;
        this.castHost = castHost;
    }

    /** 装上「投屏」按钮（接点击）。 */
    void bind() {
        View found = page.actionRailItem(MusicPageActionRail.ITEM_CAST);
        button = found;
        if (button == null) {
            return;
        }
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPanel();
            }
        });
        applyButtonLook(false);
    }

    /** 释放（音乐页关掉时调）：收浮层 + 停发现 + 停投屏。 */
    void release() {
        closePanel();
        if (castHost != null) {
            castHost.release();
        }
    }

    /** 开浮层并开始找设备。 */
    void openPanel() {
        Activity activity = asActivity(page.getContext());
        if (activity == null) {
            return;
        }
        if (dialog != null && dialog.isShowing()) {
            return;
        }
        if (castHost == null) {
            return;
        }
        panel = new MusicCastPanel(activity, castHost, new MusicCastPanel.Host() {
            @Override
            public void onClosed() {
                closePanel();
            }

            @Override
            public void onDevicePicked(DeviceDescription.Device device) {
                castHost.select(device, page.currentSong());
            }

            @Override
            public void onStopCast() {
                castHost.stopCast();
            }
        });
        panel.attach(castHost);
        panel.setNight(PageNightMode.mode() == 1);
        showDialog(activity, panel);
        castHost.startDiscovery();
    }

    /** 收浮层（**不停投屏**：只停发现）。 */
    void closePanel() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (panel != null) {
            panel.detach(castHost);
            panel = null;
        }
        if (castHost != null) {
            castHost.stopDiscovery();
        }
    }

    /** 浮层是否开着。 */
    boolean isPanelOpen() {
        return dialog != null && dialog.isShowing();
    }

    // ---------------- MusicCastHost.Listener ----------------

    @Override
    public void onDiscoveringChanged(boolean discovering) {
        if (panel != null) {
            panel.onDiscoveringChanged(discovering);
        }
    }

    @Override
    public void onDevicesChanged(List<DeviceDescription.Device> devices) {
        if (panel != null) {
            panel.onDevicesChanged(devices);
        }
    }

    @Override
    public void onCastingChanged(boolean casting, DeviceDescription.Device device) {
        applyButtonLook(casting);
        if (panel != null) {
            panel.onCastingChanged(casting, device);
        }
    }

    @Override
    public void onError(String message) {
        if (panel != null) {
            panel.onError(message);
        }
    }

    /**
     * 「投屏」按钮那一枚的外观（常态 / 投屏中）。
     *
     * <p><b>投屏中要用强调底</b>（{@code sg_accent_soft_*}）：它要让用户一眼看出
     * 「声音是从那边出来的」——光改文案不够，字还是那一支墨色。
     *
     * 不是 TextView 了——所以底刷在**整项**上，文案与字色刷在里面的文字块上。
     */
    private void applyButtonLook(boolean casting) {
        if (button == null) {
            return;
        }
        int mode = PageNightMode.mode();
        button.setBackgroundResource(casting
                ? SoftGlassScheme.accentSoftRes(mode)
                : (mode == 1 ? R.drawable.bg_music_btn_night : R.drawable.bg_music_btn_day));
        TextView label = page.actionRailLabel(MusicPageActionRail.ITEM_CAST);
        if (label == null) {
            return;
        }
        label.setText(casting ? R.string.music_cast_stop : R.string.music_cast_action);
        label.setTextColor(SoftGlassScheme.color(page.getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
    }

    /** 浮层那个 Dialog（自绘玻璃，§12A 二级窗口那一档）。 */
    private void showDialog(Activity activity, final View content) {
        boolean night = PageNightMode.mode() == 1;
        FrameLayout shell = new FrameLayout(activity);
        shell.setBackgroundColor(Color.TRANSPARENT);
        // 卡片宽是屏宽的 62%，拿卡片自己的宽高当视口去 centerCrop 会取到另一块（放大 1.6 倍）。
        PageGlassSurface.applyFloating(content, night);
        shell.addView(dimBehind(activity), dimParams());
        shell.addView(content, contentParams());

        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(shell);
        dialog.setCancelable(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                closePanel();
            }
        });
        // BACK 走取消（与系统对话框同一语义）：关浮层 = 只停发现，**不停投屏**。
        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface d, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    closePanel();
                    return true;
                }
                return false;
            }
        });
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.30f);
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Color.TRANSPARENT));
        }
        dialog.show();
    }

    /** 浮层背后那一层的遮罩（只压浮层底下那块，不铺满整屏）。 */
    private View dimBehind(Activity activity) {
        View dim = new View(activity);
        int base = activity.getResources().getColor(R.color.overlay_scrim);
        dim.setBackgroundColor(CardGlassBackdrop.withAlpha(base, (base >>> 24) / 2));
        dim.setFocusable(false);
        dim.setFocusableInTouchMode(false);
        dim.setClickable(false);
        return dim;
    }

    /** 遮罩与浮层卡片同尺寸同位置。 */
    private FrameLayout.LayoutParams dimParams() {
        FrameLayout.LayoutParams cardLp = contentParams();
        return new FrameLayout.LayoutParams(cardLp.width, cardLp.height, Gravity.CENTER);
    }

    /** 浮层卡片的尺寸（宽 = 屏宽 × {@link #WIDTH_RATIO}，高自适应）。 */
    private FrameLayout.LayoutParams contentParams() {
        int width = Math.round(page.getResources().getDisplayMetrics().widthPixels
                * WIDTH_RATIO);
        return new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
    }

    /** 顺着 {@link ContextWrapper} 往上找 Activity（浮层的宿主）。 */
    private static Activity asActivity(Context context) {
        if (context instanceof Activity) {
            return (Activity) context;
        }
        Context current = context;
        while (current instanceof ContextWrapper) {
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == current) {
                break;
            }
            if (base instanceof Activity) {
                return (Activity) base;
            }
            current = base;
        }
        return null;
    }
}
