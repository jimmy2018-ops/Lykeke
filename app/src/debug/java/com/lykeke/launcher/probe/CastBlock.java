package com.lykeke.launcher.probe;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.dlna.DeviceDescription;
import com.lykeke.launcher.dlna.DlnaController;
import com.lykeke.launcher.dlna.DlnaMediaHost;
import com.lykeke.launcher.dlna.DlnaMediaServer;
import com.lykeke.launcher.dlna.DlnaPlatform;
import com.lykeke.launcher.dlna.MediaSink;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * 自检页第三块：**投屏**（仅 debug 源集）。
 *
 * <p><b>只列「发现了几台 + 每台的 friendlyName」</b>——不投屏。
 * 投屏要真的把一首歌推出去，而自检页<b>没有当前曲</b>；
 * 更重要的是：**自检页只读，不该在车机上放声**。
 *
 * <p><b>点一下才扫</b>（派单 §3.3）：SSDP 发现是<b>组播</b>——
 * 一次扫描会让本机在网段里喊一圈。自动扫等于「打开这一页就在网段里喊」，
 * 那既不礼貌（隐私）也费电。所以 {@link #onAction()} 之外一个请求都不发。
 *
 * <p><b>复用 {@link DlnaController}</b>：发现、解析设备描述、那张时间表
 * 全在既有实现里，本块只把它架起来、读它的设备列表。
 * 控制器用 {@link DlnaPlatform} 建真的 SSDP / SOAP（不是假件）——
 * 自检页要验的正是「这台车能不能在网段里发现设备」。
 *
 * <p><b>媒体服务不启动</b>：{@link DlnaController#cast} 才会用它；
 * 自检页不投屏，所以给一个「空实现」的 {@link MediaSink} 即可，
 * 省掉一个端口占用（车机端口不多）。
 */
final class CastBlock extends SelfCheckBlock {

    /** 宿主上下文。 */
    private final Context context;

    /** 投屏控制器（构造时建，socket 起不来就是 null）。 */
    private final DlnaController controller;

    /** 主线程转发（发现回调跑在它自己的线程上）。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 最近一次发现到的设备（可能是空表）。 */
    private volatile List<DeviceDescription.Device> devices =
            java.util.Collections.emptyList();

    /** 正在扫描。 */
    private volatile boolean scanning;

    /** 出错信息（一句人话）；空串 = 没有错。 */
    private volatile String error = "";

    /** 设备名列表（每台一行）。 */
    private final java.util.List<String> names = new java.util.ArrayList<String>();

    /**
     * @param context 任意 Context
     */
    CastBlock(Context context) {
        this.context = context;
        this.controller = newController();
    }

    /** 建控制器（socket 起不来就返回 null，界面据此说「这台车机起不来」）。 */
    private DlnaController newController() {
        try {
            DlnaMediaHost host = new DlnaMediaServer(new MediaSink() {
                @Override
                public long size() {
                    return -1L;
                }

                @Override
                public String mimeType() {
                    return "application/octet-stream";
                }

                @Override
                public void writeRange(long start, long end, java.io.OutputStream out)
                        throws java.io.IOException {
                    // 自检页不投屏：媒体服务没有内容可吐（也不会被启动）
                }
            });
            return new DlnaController(DlnaPlatform.newSsdpTransport(),
                    DlnaPlatform.newSoapPoster(), host, new DlnaController.Listener() {
                @Override
                public void onDiscoveringChanged(boolean discovering) {
                    scanning = discovering;
                    postRefresh();
                }

                @Override
                public void onDevicesChanged(List<DeviceDescription.Device> found) {
                    devices = found == null
                            ? java.util.Collections.<DeviceDescription.Device>emptyList() : found;
                    collectNames();
                    postRefresh();
                }

                @Override
                public void onCastingChanged(boolean casting, DeviceDescription.Device device) {
                    // 自检页不投屏，这一路不会来
                }

                @Override
                public void onError(String message) {
                    error = message == null ? "" : message;
                    postRefresh();
                }
            });
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 把设备名收进一张表（friendlyName 优先，UDN 兜底，都没有就留空）。 */
    private void collectNames() {
        names.clear();
        for (DeviceDescription.Device device : devices) {
            if (device == null) {
                continue;
            }
            String name = device.friendlyName();
            if (name == null || name.trim().isEmpty()) {
                name = device.udn();
            }
            names.add(name == null ? "" : name.trim());
        }
    }

    @Override
    String title() {
        return "③ 投屏";
    }

    @Override
    String actionLabel() {
        return "扫描设备（点一下才扫）";
    }

    @Override
    void onAction() {
        error = "";
        names.clear();
        if (controller == null) {
            error = "这台车机起不来投屏（组播 socket 建不出）";
            notifyChanged();
            return;
        }
        controller.startDiscovery();
        notifyChanged();
    }

    /** 系统线程 → 主线程。 */
    private void postRefresh() {
        main.post(new Runnable() {
            @Override
            public void run() {
                notifyChanged();
            }
        });
    }

    @Override
    String report() {
        StringBuilder sb = new StringBuilder(160);
        sb.append("状态：").append(controller == null ? "起不来" : "就绪").append('\n');
        sb.append("发现设备：").append(names.size()).append(" 台").append('\n');
        for (String name : names) {
            sb.append("  · ").append(name.isEmpty() ? "（没有名字）" : name).append('\n');
        }
        if (scanning) {
            sb.append("（正在扫…）").append('\n');
        }
        if (!error.isEmpty()) {
            sb.append("出错：").append(error).append('\n');
        }
        return sb.toString();
    }

    /** 页面关闭时调：停发现 + 关 socket（不留在后台占着组播端口）。 */
    void release() {
        if (controller != null) {
            controller.release();
        }
    }
}
