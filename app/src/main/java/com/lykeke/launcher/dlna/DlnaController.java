package com.lykeke.launcher.dlna;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DLNA 投屏控制端的编排：发现设备 → 建会话 → 投屏 → 停。
 *
 * <p><b>会话化</b>：发现与投屏都是「开始-结束」会话，本类自己持有状态，
 * 不依赖界面生命周期。SSDP 只在用户点「投屏」时由 {@link #startDiscovery()} 开启，
 * 页面走就调 {@link #stopDiscovery()}，绝不挂在首屏。
 *
 * <p><b>切歌清旧会话</b>：{@link #cast} 时若已有投屏，先对旧设备发 {@code Stop} 并停掉旧媒体服务，
 * 再为新歌开新会话——旧会话不残留。
 *
 * <p><b>关发现 ≠ 关投屏</b>：{@link #stopDiscovery()} 只停发现、清设备列表，
 * 已建立的投屏（{@code casting} 与媒体服务）一律不动；要停投屏走 {@link #stopCast()}。
 *
 * <p>网络全在接口后面：SSDP 走 {@link SsdpTransport}、SOAP 走 {@link SoapPoster}、
 * 字节走 {@link DlnaMediaHost}（内部用 {@link MediaSink}）。测试注入假实现即可，
 * 本类不碰任何具体 socket 类型，也零 {@code android.*}。
 */
public final class DlnaController {

    /** 状态回调。所有方法都可能在后台线程被调，实现方需自行处理线程切换。 */
    public interface Listener {

        /** 发现开关变化。 */
        void onDiscoveringChanged(boolean discovering);

        /** 设备列表变化（发现结束时、或停止发现清空时）。 */
        void onDevicesChanged(List<DeviceDescription.Device> devices);

        /** 投屏状态变化；{@code device} 为 {@code null} 表示已停。 */
        void onCastingChanged(boolean casting, DeviceDescription.Device device);

        /** 出错信息（发现失败、投屏失败等）。 */
        void onError(String message);
    }

    private static final String INSTANCE_ID = SoapAction.INSTANCE_ID;

    private static final String AV_URN = SoapAction.AV_TRANSPORT_URN;

    private final SsdpTransport ssdp;

    private final SoapPoster soap;

    private final DlnaMediaHost media;

    private final Listener listener;

    private final Executor executor;

    private final boolean ownsExecutor;

    private final List<DeviceDescription.Device> devices =
            new ArrayList<DeviceDescription.Device>();

    private final AtomicInteger discoveryGeneration = new AtomicInteger();

    private volatile boolean discovering;

    private volatile boolean casting;

    private volatile DeviceDescription.Device castingDevice;

    /**
     * 默认自带一个单线程执行器，{@link #release()} 时一并关掉。
     *
     * <p>线程是<b>守护线程</b>：发现是短会话，万一页面走了没调 {@code release()}，
     * 也不许一条非守护线程把老车机的进程钉住不退。
     */
    public DlnaController(SsdpTransport ssdp, SoapPoster soap, DlnaMediaHost media,
                         Listener listener) {
        this(ssdp, soap, media, listener, newDaemonExecutor(), true);
    }

    /** 建一个守护线程的单线程执行器（全工程只此一处）。 */
    private static Executor newDaemonExecutor() {
        return Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "dlna-discovery");
                thread.setDaemon(true);
                return thread;
            }
        });
    }

    /** 注入执行器（测试用同步执行器，可让发现立刻跑完）。 */
    public DlnaController(SsdpTransport ssdp, SoapPoster soap, DlnaMediaHost media,
                         Listener listener, Executor executor) {
        this(ssdp, soap, media, listener, executor, false);
    }

    private DlnaController(SsdpTransport ssdp, SoapPoster soap, DlnaMediaHost media,
                           Listener listener, Executor executor, boolean ownsExecutor) {
        this.ssdp = ssdp;
        this.soap = soap;
        this.media = media;
        this.listener = listener;
        this.executor = executor;
        this.ownsExecutor = ownsExecutor;
    }

    public boolean isDiscovering() {
        return discovering;
    }

    public boolean isCasting() {
        return casting;
    }

    public List<DeviceDescription.Device> devices() {
        return Collections.unmodifiableList(devices);
    }

    public DeviceDescription.Device castingDevice() {
        return castingDevice;
    }

    /**
     * 开启 SSDP 发现。只在用户点「投屏」时调；重复调用无副作用。
     *
     * <p>搜索用 {@link SsdpMessage#MX_SECONDS} 秒应答时限、最多等
     * {@link SsdpMessage#TIMEOUT_MILLIS} 毫秒收包。
     */
    public void startDiscovery() {
        if (discovering) {
            return;
        }
        final int generation = discoveryGeneration.incrementAndGet();
        discovering = true;
        notifyDiscovering(true);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                runDiscovery(generation);
            }
        });
    }

    /**
     * 停止发现并清空设备列表。
     *
     * <p><b>不碰已建立的投屏</b>——这是「关发现 ≠ 关投屏」的落点。
     */
    public void stopDiscovery() {
        discoveryGeneration.incrementAndGet();
        discovering = false;
        devices.clear();
        notifyDiscovering(false);
        notifyDevices(devices);
    }

    private void runDiscovery(int generation) {
        List<DeviceDescription.Device> found = new ArrayList<DeviceDescription.Device>();
        try {
            List<String> responses = ssdp.search(SsdpMessage.mSearch(),
                    SsdpMessage.TIMEOUT_MILLIS);
            for (String raw : responses) {
                DeviceDescription.Device device = resolve(raw);
                if (device != null) {
                    found.add(device);
                }
            }
        } catch (IOException e) {
            notifyError("SSDP 发现失败：" + messageOf(e));
        } finally {
            if (generation == discoveryGeneration.get()) {
                devices.clear();
                devices.addAll(found);
                discovering = false;
                notifyDiscovering(false);
                notifyDevices(devices);
            }
        }
    }

    /** 把一条 SSDP 响应解析成设备；非 UPnP、缺描述、缺 AVTransport 的一律跳过。 */
    private DeviceDescription.Device resolve(String raw) {
        SsdpMessage.Response response = SsdpMessage.parse(raw);
        if (response == null || !response.isUpnp() || response.location() == null) {
            return null;
        }
        try {
            DeviceDescription.Device device =
                    DeviceDescription.parse(soap.get(response.location()));
            if (device == null || device.avTransportControlUrl() == null) {
                return null;
            }
            return device;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 把一首歌投给指定设备。
     *
     * <p>先清掉旧会话（切歌），再起本机媒体服务、发 {@code SetAVTransportURI} + {@code Play}。
     * 拉取地址指向本机媒体服务的带 token 路径，只服务当前这一首。
     *
     * @param device 目标设备（须带 AVTransport 控制地址）
     * @param track  歌曲元数据；其 {@code uri} 会被替换成本机媒体服务地址
     */
    public void cast(DeviceDescription.Device device, DidlLite.Track track) {
        if (device == null || track == null || device.avTransportControlUrl() == null) {
            return;
        }
        if (casting) {
            stopCastInternal();
        }
        String token = newToken();
        try {
            media.start(token);
        } catch (IOException e) {
            notifyError("投屏媒体服务启动失败：" + messageOf(e));
            return;
        }
        String uri = media.baseUrl() + DlnaMediaServer.tokenPath(token);
        try {
            String didl = DidlLite.render(track.withUri(uri));
            post(device.avTransportControlUrl(), "SetAVTransportURI",
                    SoapAction.setAvTransportUri(INSTANCE_ID, uri, didl));
            post(device.avTransportControlUrl(), "Play", SoapAction.play(INSTANCE_ID));
        } catch (IOException e) {
            media.stop();
            notifyError("投屏失败：" + messageOf(e));
            return;
        }
        casting = true;
        castingDevice = device;
        notifyCasting(true, device);
    }

    /** 对当前投屏设备发 {@code Play}。 */
    public void play() {
        control("Play", SoapAction.play(INSTANCE_ID));
    }

    /** 对当前投屏设备发 {@code Pause}。 */
    public void pause() {
        control("Pause", SoapAction.pause(INSTANCE_ID));
    }

    /** 停掉当前投屏（发 {@code Stop} 并关媒体服务）；不影响发现。 */
    public void stopCast() {
        stopCastInternal();
    }

    /**
     * 对当前投屏设备跳转。
     *
     * @param seconds 目标秒数；用 {@code REL_TIME} 的 {@code HH:MM:SS} 表达
     */
    public void seek(long seconds) {
        control("Seek", SoapAction.seek(INSTANCE_ID, SoapAction.UNIT_REL_TIME,
                DidlLite.formatDuration(seconds)));
    }

    /** 读回当前投屏的进度，返回服务端响应原文；未在投屏或失败返回 {@code null}。 */
    public String positionInfo() {
        if (!casting || castingDevice == null) {
            return null;
        }
        try {
            return post(castingDevice.avTransportControlUrl(), "GetPositionInfo",
                    SoapAction.getPositionInfo(INSTANCE_ID));
        } catch (IOException e) {
            notifyError("读取投屏进度失败：" + messageOf(e));
            return null;
        }
    }

    /** 彻底释放：停投屏、停发现，并关掉自带的执行器。 */
    public void release() {
        stopCastInternal();
        stopDiscovery();
        if (ownsExecutor && executor instanceof ExecutorService) {
            ((ExecutorService) executor).shutdownNow();
        }
    }

    /** 停掉当前投屏：发 Stop、关媒体服务、清状态。发现不受影响。 */
    private void stopCastInternal() {
        if (!casting) {
            return;
        }
        DeviceDescription.Device device = castingDevice;
        casting = false;
        castingDevice = null;
        if (device != null && device.avTransportControlUrl() != null) {
            try {
                post(device.avTransportControlUrl(), "Stop", SoapAction.stop(INSTANCE_ID));
            } catch (IOException e) {
                // 停投屏失败也要清状态，否则界面永远显示「正在投屏」。
            }
        }
        media.stop();
        notifyCasting(false, null);
    }

    private void control(String action, String body) {
        if (!casting || castingDevice == null) {
            return;
        }
        try {
            post(castingDevice.avTransportControlUrl(), action, body);
        } catch (IOException e) {
            notifyError("投屏控制失败：" + messageOf(e));
        }
    }

    private String post(String url, String action, String body) throws IOException {
        return soap.post(url, SoapAction.soapAction(AV_URN, action), body);
    }

    private static String newToken() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String messageOf(IOException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private void notifyDiscovering(boolean value) {
        if (listener != null) {
            listener.onDiscoveringChanged(value);
        }
    }

    private void notifyDevices(List<DeviceDescription.Device> value) {
        if (listener != null) {
            listener.onDevicesChanged(value);
        }
    }

    private void notifyCasting(boolean value, DeviceDescription.Device device) {
        if (listener != null) {
            listener.onCastingChanged(value, device);
        }
    }

    private void notifyError(String message) {
        if (listener != null) {
            listener.onError(message);
        }
    }
}
