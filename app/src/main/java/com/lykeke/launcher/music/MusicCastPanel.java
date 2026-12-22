package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.dlna.DeviceDescription;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>三态</b>（派单 §2.2 的三条文案，逐字）：
 * <ul>
 *   <li><b>扫描中</b>：「正在找设备…」</li>
 *   <li><b>找到设备</b>：「找到 N 台」+ 设备列表</li>
 *   <li><b>没找到</b>：「没找到设备（确认在同一 WiFi）」</li>
 * </ul>
 *
 * <p><b>已连接</b>是第四个画面（不是第四个文案）：那一档显示「正在投到「<设备名>」」
 * + 一枚「停止投屏」按钮。<b>关掉浮层不停投屏</b>——收浮层只调
 * {@code stopDiscovery()}，已建立的会话不动。
 *
 * <p><b>零新增色值</b>：全部走 {@code sg_*} 双档令牌与既有的
 * {@code bg_music_library_row_*} 两族 drawable。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code dlna} 的公开类型
 * 与本包的 UI 类。
 */
public final class MusicCastPanel extends LinearLayout
        implements MusicCastHost.Listener, IThemeApplier.Listener {

    /** 面板要宿主做的事（关面板 / 选中设备 / 停止投屏）。 */
    public interface Host {

        /** 用户按了返回：收浮层（**不停投屏**）。 */
        void onClosed();

        /** 用户选中了一台设备。 */
        void onDevicePicked(DeviceDescription.Device device);

        /** 用户按了「停止投屏」。 */
        void onStopCast();
    }

    /** 标题。 */
    private final TextView title;

    /** 状态行（三态文案）。 */
    private final TextView status;

    /** 设备列表容器。 */
    private final LinearLayout deviceList;

    /** 「停止投屏」那一枚（只在已连接时显示）。 */
    private final TextView stopButton;

    /** 宿主出口。 */
    private final Host host;

    /** 投屏运行时。 */
    private final MusicCastHost castHost;

    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * @param context  宿主上下文
     * @param castHost 投屏运行时；null 时只显示错误态
     * @param host     出口；null 时面板只显示、不关
     */
    public MusicCastPanel(Context context, MusicCastHost castHost, Host host) {
        super(context);
        this.castHost = castHost;
        this.host = host;
        setOrientation(VERTICAL);
        setPadding(dp(16), dp(16), dp(16), dp(16));
        title = new TextView(context);
        title.setText(R.string.music_cast_devices_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setSingleLine(true);
        addView(title);
        status = buildStatus(context);
        addView(status);
        deviceList = new LinearLayout(context);
        deviceList.setOrientation(VERTICAL);
        addView(deviceList, listParams(dp(8)));
        stopButton = buildStopButton(context);
        addView(stopButton, listParams(dp(8)));
        applyLook();
    }

    /** 状态行（三态文案的那一行）。 */
    private static TextView buildStatus(Context context) {
        TextView view = new TextView(context);
        view.setText(R.string.music_cast_scanning);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        view.setSingleLine(true);
        return view;
    }

    /** 「停止投屏」那一枚。 */
    private TextView buildStopButton(Context context) {
        TextView view = new TextView(context);
        view.setText(R.string.music_cast_stop);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setFocusable(true);
        view.setVisibility(GONE);
        view.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MusicCastPanel.this.host != null) {
                    MusicCastPanel.this.host.onStopCast();
                }
            }
        });
        return view;
    }

    /** 一块容器的布局参数（顶距由入参给）。 */
    private static LinearLayout.LayoutParams listParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topDp;
        return lp;
    }

    /** 装上运行时（浮层开的时候才建，避免白建一个 socket）。 */
    void attach(MusicCastHost host) {
        if (host != null) {
            host.setListener(this);
        }
    }

    /** 摘掉运行时监听（浮层收掉时调）。 */
    void detach(MusicCastHost host) {
        if (host != null) {
            host.setListener(null);
        }
    }

    // ---------------- MusicCastHost.Listener ----------------

    @Override
    public void onDiscoveringChanged(boolean discovering) {
        if (discovering) {
            status.setText(R.string.music_cast_scanning);
        }
    }

    @Override
    public void onDevicesChanged(List<DeviceDescription.Device> devices) {
        int count = devices == null ? 0 : devices.size();
        status.setText(count > 0
                ? getContext().getString(R.string.music_cast_found, count)
                : getContext().getString(R.string.music_cast_none));
        renderDevices(devices);
        MusicGlassInk.adapt(this, night);
    }

    @Override
    public void onCastingChanged(boolean casting, DeviceDescription.Device device) {
        stopButton.setVisibility(casting ? VISIBLE : GONE);
        if (casting && device != null) {
            status.setText(getContext().getString(R.string.music_cast_connected,
                    nameOf(device)));
        }
    }

    @Override
    public void onError(String message) {
        if (message != null && !message.isEmpty()) {
            status.setText(getContext().getString(R.string.music_cast_failed, message));
        }
    }

    /** 铺设备列表（每台一行，可获焦可点）。 */
    private void renderDevices(List<DeviceDescription.Device> devices) {
        deviceList.removeAllViews();
        if (devices == null) {
            return;
        }
        List<DeviceDescription.Device> copy = new ArrayList<DeviceDescription.Device>(devices);
        for (final DeviceDescription.Device device : copy) {
            if (device == null) {
                continue;
            }
            deviceList.addView(deviceRow(device));
        }
        MusicGlassInk.adapt(this, night);
    }

    /** 一台设备那一行。 */
    private View deviceRow(final DeviceDescription.Device device) {
        TextView row = new TextView(getContext());
        row.setText(nameOf(device));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        row.setSingleLine(true);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(rowBackgroundRes());
        // 顺序是硬要求：先铺底、后设内缩（setBackgroundResource 会把 padding 清零）。
        row.setPadding(dp(12), 0, dp(12), 0);
        row.setClickable(true);
        row.setFocusable(true);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        rowLp.topMargin = dp(4);
        row.setLayoutParams(rowLp);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MusicCastPanel.this.host != null) {
                    MusicCastPanel.this.host.onDevicePicked(device);
                }
            }
        });
        return row;
    }

    /** 设备名（没有 friendlyName 时用 UDN 兜底；都没有就写「未知设备」）。 */
    private static String nameOf(DeviceDescription.Device device) {
        if (device == null) {
            return "";
        }
        String name = device.friendlyName();
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        String udn = device.udn();
        if (udn != null && !udn.trim().isEmpty()) {
            return udn.trim();
        }
        return "";
    }

    /** 按当前档刷一遍颜色。 */
    void applyLook() {
        int mode = night ? 1 : 0;
        title.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        status.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        stopButton.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        stopButton.setBackgroundResource(rowBackgroundRes());
        for (int i = 0; i < deviceList.getChildCount(); i++) {
            View row = deviceList.getChildAt(i);
            row.setBackgroundResource(rowBackgroundRes());
            if (row instanceof TextView) {
                ((TextView) row).setTextColor(SoftGlassScheme.color(getResources(),
                        SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
            }
        }
        MusicGlassInk.adapt(this, night);
    }

    /** 按日夜档刷一遍（切档时由宿主调）。 */
    void setNight(boolean isNight) {
        night = isNight;
        PageGlassSurface.applyFloating(this, night);
        applyLook();
    }

    @Override
    public void onThemeChanged(ThemeColors colors) {
        setNight(PageNightMode.isNight());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
        super.onDetachedFromWindow();
    }

    /** 当前档的行底 drawable（近透明三层 + 焦点框）。 */
    private int rowBackgroundRes() {
        return night ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day;
    }

    /** 收浮层（**不停投屏**）。 */
    void close() {
        if (host != null) {
            host.onClosed();
        }
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
