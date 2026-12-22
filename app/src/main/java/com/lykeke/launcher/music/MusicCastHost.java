package com.lykeke.launcher.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.dlna.DeviceDescription;
import com.lykeke.launcher.dlna.DidlLite;
import com.lykeke.launcher.dlna.DlnaController;
import com.lykeke.launcher.dlna.DlnaMediaHost;
import com.lykeke.launcher.dlna.DlnaMediaServer;
import com.lykeke.launcher.dlna.DlnaPlatform;

import java.io.File;
import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：音乐页守着 500 行纯代码门槛，而「建一个
 * {@link DlnaController}、把当前这一首喂给它、把回调翻成界面状态」是一段
 * 与播放编排无关的话。搬出来之后页面只剩「那枚『投屏』按钮点一下开浮层」。
 *
 * <p><b>本类就是控制器的监听者</b>：控制器的回调先到本类，
 * 再由本类翻成界面那四件事——界面那层不认识 {@code dlna} 包里的类型。
 *
 * <b>只调 {@link #stopDiscovery()}</b>，**不调 {@link #stopCast()}**——
 * 已建立的投屏会话（{@code casting} 与媒体服务）一律不动。
 * 要停投屏走浮层里那一枚「停止投屏」或再点一次设备。
 *
 * <p><b>投屏中的歌从哪来</b>：只有<b>本机文件</b>能投（远端流没有本地字节可喂
 * 媒体服务）。当前那一首若是云盘条目或远端曲目，本类如实报「这一首投不出去」，
 * 不假装投出去了。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code dlna} 的公开类型
 * 与本包的 UI 类。
 */
public final class MusicCastHost implements DlnaController.Listener {

    /** 界面要知道的四件事（全部在主线程回调）。 */
    public interface Listener {

        /** 发现状态变了（true = 正在扫描）。 */
        void onDiscoveringChanged(boolean discovering);

        /** 设备列表变了。 */
        void onDevicesChanged(List<DeviceDescription.Device> devices);

        /** 投屏状态变了（{@code device} 为 null 表示已停）。 */
        void onCastingChanged(boolean casting, DeviceDescription.Device device);

        /** 出错（一句人话）。 */
        void onError(String message);
    }

    /** 投屏编排（发现 → 投 → 停）；null = 这台车机起不来（socket 建不出）。 */
    private final DlnaController controller;

    /** 当前这一首的字节来源（换歌时只换这一个字段，媒体服务不重建）。 */
    private final MusicCastSink sink = new MusicCastSink();

    /** 界面监听；null 时界面那几件事没人接（回调照旧发生，只是没人收）。 */
    private Listener listener;

    /** 主线程转发（DLNA 的回调跑在它自己的线程上）。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 当前投到哪一台（null = 没在投）。 */
    private DeviceDescription.Device castingDevice;

    /** 是否正在扫描。 */
    private boolean discovering;

    /**
     * @param context  任意 Context
     * @param listener 界面监听；可为 null
     */
    public MusicCastHost(Context context, Listener listener) {
        this.listener = listener;
        this.controller = newController();
    }

    /**
     * 造控制器（真实 socket + 媒体服务）。
     *
     * <p><b>为什么在这里造而不是在 {@link #startDiscovery()} 那一下</b>：
     * SSDP 组播 socket 起来要一点时间；本对象是音乐页开着的产物，
     * 构造期就起 socket 等于「开音乐页就起一个组播 socket」。
     * 造不出来（固件裁了组播）时返回 null，界面据此显示「投屏起不来」。
     */
    private DlnaController newController() {
        try {
            DlnaMediaHost host = new DlnaMediaServer(sink);
            return new DlnaController(DlnaPlatform.newSsdpTransport(),
                    DlnaPlatform.newSoapPoster(), host, this);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 换界面监听（音乐页重建时用）。 */
    void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 开始找设备（用户点了「投屏」那一下）。 */
    public void startDiscovery() {
        if (controller == null) {
            notifyError("投屏起不来：这台车机不支持");
            return;
        }
        controller.startDiscovery();
    }

    /** 停掉发现并清空设备列表（**不碰已建立的投屏**）。 */
    public void stopDiscovery() {
        if (controller != null) {
            controller.stopDiscovery();
        }
    }

    /**
     * 选中一台：正在投就停，正在投别的就换过去。
     *
     * @param device 目标设备
     * @param song   当前这一首（只有本机文件能投）
     */
    public void select(DeviceDescription.Device device, LocalSong song) {
        if (controller == null || device == null) {
            return;
        }
        if (controller.isCasting()) {
            controller.stopCast();
            castingDevice = null;
            postCasting(false, null);
            return;
        }
        if (song == null || song.path == null || !new File(song.path).isFile()) {
            notifyError("这一首投不出去：它不是本机文件");
            return;
        }
        sink.setTrack(song.path);
        controller.cast(device, trackOf(song));
    }

    /** 停掉投屏（浮层里那一枚「停止投屏」）。 */
    public void stopCast() {
        if (controller != null) {
            controller.stopCast();
        }
    }

    /** 当前是否在投屏。 */
    public boolean isCasting() {
        return controller != null && controller.isCasting();
    }

    /** 当前投到哪一台（null = 没在投）。 */
    public DeviceDescription.Device castingDevice() {
        return castingDevice;
    }

    /** 当前是否正在扫描。 */
    public boolean isDiscovering() {
        return discovering;
    }

    /** 释放（音乐页关掉时调）：停投屏 + 停发现 + 关 socket。 */
    public void release() {
        if (controller != null) {
            controller.release();
        }
        castingDevice = null;
    }

    /** 当前这一首的投屏元数据。 */
    private static DidlLite.Track trackOf(LocalSong song) {
        return new DidlLite.Track(song.title, song.artist, song.album, "",
                MusicCastSink.mimeOf(song.path), song.durationSec());
    }

    // ---------------- DlnaController.Listener ----------------

    @Override
    public void onDiscoveringChanged(final boolean value) {
        discovering = value;
        post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onDiscoveringChanged(value);
                }
            }
        });
    }

    @Override
    public void onDevicesChanged(final List<DeviceDescription.Device> devices) {
        post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onDevicesChanged(devices);
                }
            }
        });
    }

    @Override
    public void onCastingChanged(final boolean casting, final DeviceDescription.Device device) {
        castingDevice = casting ? device : null;
        postCasting(casting, device);
    }

    @Override
    public void onError(final String message) {
        post(new Runnable() {
            @Override
            public void run() {
                notifyError(message);
            }
        });
    }

    /** 投屏状态转发到主线程。 */
    private void postCasting(final boolean casting, final DeviceDescription.Device device) {
        post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onCastingChanged(casting, device);
                }
            }
        });
    }

    /** 报错转发到主线程。 */
    private void notifyError(String message) {
        if (listener != null) {
            listener.onError(message);
        }
    }

    /** 投递到主线程。 */
    private void post(Runnable task) {
        main.post(task);
    }
}
