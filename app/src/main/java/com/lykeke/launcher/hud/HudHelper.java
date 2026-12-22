package com.lykeke.launcher.hud;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cover.CoverService;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.ThemedSpinner;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * HUD 车道图合成、设备管理与蓝牙/本地推送辅助类。
 * 负责车道条带的缩放压缩、SPP 蓝牙链路交互与本地广播落盘。
 */
public class HudHelper {

    /** 状态行三档色：弱文字 / 警示 / 正常（全部复用既有色板令牌，不另造颜色）。 */
    private static final int COLOR_RES_MUTED = R.color.muted_fg;
    private static final int COLOR_RES_WARN = R.color.warn;
    private static final int COLOR_RES_OK = R.color.accent;

    private final Context context;
    private final ExecutorService io;
    private final Handler main;
    /** 记住用户选的设备：推送成功后把地址写进配置，桌面据此自动连。 */
    private final IHudSettings settings;

    private final Button btnHud;
    private final TextView tvHud;
    private final ImageView ivHud;
    private final Spinner spHudDevice;
    private ThemedSpinner.Adapter hudAdapter;
    private final Button btnHudPush;

    private final List<HudDevice> hudDevices = new ArrayList<HudDevice>();
    private HudChannel hudChannel;
    private byte[] lastHudJpeg;

    public HudHelper(Context context, ExecutorService io, Handler main,
                     Button btnHud, TextView tvHud, ImageView ivHud,
                     Spinner spHudDevice, Button btnHudPush) {
        this(context, io, main, btnHud, tvHud, ivHud, spHudDevice, btnHudPush,
                HudSettingsStore.create(context));
    }

    /** 便于单测注入配置契约：推送成功后写哪个地址由它决定。 */
    HudHelper(Context context, ExecutorService io, Handler main,
              Button btnHud, TextView tvHud, ImageView ivHud,
              Spinner spHudDevice, Button btnHudPush, IHudSettings settings) {
        this.context = context;
        this.io = io;
        this.main = main;
        this.btnHud = btnHud;
        this.tvHud = tvHud;
        this.ivHud = ivHud;
        this.spHudDevice = spHudDevice;
        this.btnHudPush = btnHudPush;
        this.settings = settings;
    }

    /** 生成 HUD 车道条带预览。 */
    public void buildHud() {
        btnHud.setEnabled(false);
        tvHud.setText(R.string.hud_building);
        io.execute(this::generateAndDeliverHud);
    }

    private void generateAndDeliverHud() {
        final int lanes = 3;
        final int w = 200;
        final int h = 80;
        final List<Bitmap> list = new ArrayList<Bitmap>(lanes);
        try {
            HudPalette palette = HudPalette.from(context);
            for (int i = 0; i < lanes; i++) {
                list.add(Lane.placeholder(w, h, palette));
            }
            final byte[] jpeg = Lane.buildJpeg(list, Lane.TARGET_H, Lane.MAX_JPEG_KB);
            for (Bitmap b : list) {
                b.recycle();
            }
            lastHudJpeg = jpeg;
            notifyCoverService(jpeg);
            main.post(() -> onBuildSuccess(jpeg));
        } catch (final Throwable t) {
            main.post(() -> onBuildFailed(String.valueOf(t.getMessage())));
        }
    }

    private void notifyCoverService(byte[] jpeg) {
        CoverService svc = CoverService.running();
        if (svc != null) {
            svc.updateCover(jpeg);
        }
    }

    private void onBuildSuccess(byte[] jpeg) {
        btnHud.setEnabled(true);
        tvHud.setText(context.getString(R.string.hud_done, jpeg.length / 1024.0f, Lane.MAX_JPEG_KB));
        tvHud.setTextColor(color(COLOR_RES_OK));
        Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (bmp != null) {
            ivHud.setImageBitmap(bmp);
            ivHud.setVisibility(View.VISIBLE);
        }
    }

    private void onBuildFailed(String error) {
        btnHud.setEnabled(true);
        tvHud.setText(context.getString(R.string.hud_failed, error));
        tvHud.setTextColor(color(COLOR_RES_WARN));
    }

    /** 读取已配对的蓝牙设备，填进 HUD 设备下拉框。 */
    // WrongConstant：此处刻意比较 0（!= PackageManager.PERMISSION_GRANTED），
    // 运行时正确，lint 对 checkCallingOrSelfPermission 的返回常量识别不到字面量 0。
    @SuppressWarnings("WrongConstant")
    public void loadHudDevices() {
        if (context.checkCallingOrSelfPermission("android.permission.BLUETOOTH") != 0) {
            toast(R.string.hud_no_device);
            return;
        }
        hudDevices.clear();
        hudDevices.addAll(HudDevice.bonded());
        if (hudDevices.isEmpty()) {
            toast(R.string.hud_no_device);
            return;
        }
        List<String> names = new ArrayList<String>();
        for (HudDevice device : hudDevices) {
            names.add(device.toString());
        }
        // ThemedSpinner——行视图自己就是当档字色，不再「装完再补刷一次」。
        hudAdapter = ThemedSpinner.adapter(context, ThemedSpinner.ofLabels(names),
                PageNightMode.mode());
        spHudDevice.setAdapter(hudAdapter);
    }

    /** 把最近合成的车道条带推给选中的 HUD。 */
    public void pushHud() {
        if (lastHudJpeg == null) {
            toast(R.string.hud_building);
            return;
        }
        int pos = spHudDevice.getSelectedItemPosition();
        if (pos < 0 || pos >= hudDevices.size()) {
            toast(R.string.hud_no_device);
            return;
        }
        final HudDevice target = hudDevices.get(pos);
        final byte[] jpeg = lastHudJpeg;
        close();
        startSppPush(target, jpeg);
    }

    private void startSppPush(final HudDevice target, final byte[] jpeg) {
        final SppHudChannel ch = new SppHudChannel();
        hudChannel = ch;
        btnHudPush.setEnabled(false);
        tvHud.setTextColor(color(COLOR_RES_MUTED));
        tvHud.setText(context.getString(R.string.hud_connecting, target.toString()));

        ch.connect(target.address, new HudChannel.Listener() {
            @Override
            public void onState(HudChannel.State state, String detail) {
                handleChannelState(ch, state, detail, jpeg, target.address);
            }
        });
    }

    private void handleChannelState(final SppHudChannel ch, HudChannel.State state,
                                    String detail, final byte[] jpeg, final String address) {
        if (state != HudChannel.State.READY) {
            if (state == HudChannel.State.FAILED || state == HudChannel.State.UNAVAILABLE) {
                postPushFailed(detail);
            }
            return;
        }
        tvHud.setText(context.getString(R.string.hud_connected, detail));
        sendJpegFrames(ch, jpeg, address);
    }

    private void sendJpegFrames(final SppHudChannel ch, final byte[] jpeg, final String address) {
        io.execute(() -> {
            try {
                final int frames = ch.send(jpeg);
                main.post(() -> {
                    // 推送成功才记住这台设备：判定与写入全在 rememberPushedDevice，本类不自己拼配置
                    HudSettingsStore.rememberPushedDevice(settings, address);
                    tvHud.setTextColor(color(COLOR_RES_OK));
                    tvHud.setText(context.getString(R.string.hud_push_done,
                            frames, jpeg.length / 1024.0f, context.getString(R.string.hud_channel_spp)));
                    btnHudPush.setEnabled(true);
                });
            } catch (final Exception e) {
                postPushFailed(String.valueOf(e.getMessage()));
            }
        });
    }

    private void postPushFailed(final String error) {
        main.post(() -> {
            tvHud.setTextColor(color(COLOR_RES_WARN));
            tvHud.setText(context.getString(R.string.hud_push_failed, error));
            btnHudPush.setEnabled(true);
        });
    }

    /** 下发到本机目录，供 HUD 端主动来取。 */
    public void pushHudLocal(final String action) {
        if (lastHudJpeg == null) {
            toast(R.string.hud_building);
            return;
        }
        final byte[] jpeg = lastHudJpeg;
        final File dir = HudDelivery.defaultDir(context);
        io.execute(() -> deliverLocal(jpeg, dir, action));
    }

    private void deliverLocal(byte[] jpeg, File dir, String action) {
        final HudDelivery.Result r = HudDelivery.deliver(context, jpeg, dir, action);
        main.post(() -> {
            if (!r.saved) {
                tvHud.setTextColor(color(COLOR_RES_WARN));
                tvHud.setText(context.getString(R.string.hud_local_failed, r.error));
                return;
            }
            tvHud.setTextColor(color(COLOR_RES_OK));
            tvHud.setText(context.getString(R.string.hud_local_done,
                    r.path, r.bytes, r.broadcast ? context.getString(R.string.hud_local_broadcast) : ""));
        });
    }

    private void toast(int resId) {
        Toast.makeText(context, resId, Toast.LENGTH_SHORT).show();
    }

    /** 资源 id → ARGB：状态行上色不再出现裸色值字面量。本类方法少，单开一个即可。 */
    private int color(int colorRes) {
        return context.getResources().getColor(colorRes);
    }

    public void close() {
        if (hudChannel != null) {
            hudChannel.close();
            hudChannel = null;
        }
    }
}
