package com.lykeke.launcher.probe;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.lykeke.launcher.music.source.JsonFetcher;
import com.lykeke.launcher.music.source.SourceConfig;
import com.lykeke.launcher.music.source.SourceLibrary;
import com.lykeke.launcher.music.source.SourceProbe;
import com.lykeke.launcher.music.source.SourceUrl;
import com.lykeke.launcher.net.HttpFetcher;
import com.lykeke.launcher.task.IHotspotSwitch;
import com.lykeke.launcher.task.PlatformHotspotSwitch;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * 自检页第二块：**网络**（仅 debug 源集）。
 *
 * <p><b>四件事</b>：WiFi 开没开 / 连的哪个 SSID（脱敏）/ 热点开没开 / 局域网 IP，
 * 外加「各音乐来源的测试连接结果」。
 *
 * <p><b>为什么热点状态走 {@link HotspotExecutor} 那一族</b>：
 * 热点的读法在 {@code task/PlatformHotspotSwitch}（反射 {@code isWifiApEnabled()}），
 * 本块**只问不动**——自检页不该有「开关热点」的副作用。
 * 读法复用 {@code task/IHotspotSwitch} 的公开接口，不重写反射。
 *
 * <p><b>SSID 脱敏</b>：只留前 3 字符 + {@code ***}（见 {@link SelfCheckText#ssid}）。
 * SSID 是「车连了哪个 WiFi」——是隐私位（本工程 §3 红线：日志绝对脱敏）。
 *
 * <p><b>「测试连接」走既有那条路</b>：{@link SourceUrl#ping} 拼地址 +
 * {@link SourceProbe#parse} 翻人话，与「添加来源」页那一枚按钮<b>同一条链路</b>
 * （`music/MusicSourcesProbe`）。于是自检页看到的成功 / 失败，
 * 与用户在正式页面点「测试连接」看到的<b>完全一致</b>——这才是验收要的东西。
 * 复用既有链路的另一层好处：**不新增一个网络出口**（超时 / 体积 / 重定向三道闸门只在一处）。
 */
final class NetworkBlock extends SelfCheckBlock {

    /** 局域网 IP 找不到时的占位。 */
    private static final String NO_IP = SelfCheckText.NONE;

    /** 宿主上下文。 */
    private final Context context;

    /** 来源门面（取已配的来源清单）。 */
    private final SourceLibrary library;

    /** 热点状态读法（只读，不开关）。 */
    private final IHotspotSwitch hotspot;

    /** 各来源的测试连接结果（来源身份键 → 一句话）；null = 还没测。 */
    private final java.util.Map<String, String> probeResults =
            new java.util.LinkedHashMap<String, String>();

    /**
     * @param context  任意 Context
     * @param library 来源门面；可为 null（本机没有落盘源）
     */
    NetworkBlock(Context context, SourceLibrary library) {
        this.context = context;
        this.library = library;
        this.hotspot = new PlatformHotspotSwitch(context);
    }

    @Override
    String title() {
        return "② 网络";
    }

    @Override
    String actionLabel() {
        return "测试各来源连接（点一下才发）";
    }

    @Override
    void onAction() {
        probeResults.clear();
        List<SourceConfig> sources = configuredSources();
        if (sources.isEmpty()) {
            notifyChanged();
            return;
        }
        for (final SourceConfig config : sources) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String text = probeOne(config);
                    postResult(config, text);
                }
            }, "lykeke-selfcheck-net").start();
        }
        notifyChanged();
    }

    /** 已配的来源清单（没配就是空表）。 */
    private List<SourceConfig> configuredSources() {
        if (library == null) {
            return Collections.emptyList();
        }
        return library.store().all();
    }

    /** 测一条来源（**跑在后台线程**）。 */
    private String probeOne(SourceConfig config) {
        try {
            String url = SourceUrl.ping(config);
            if (url.isEmpty()) {
                return "地址没填全";
            }
            JsonFetcher.Reply reply = new HttpFetcher().get(url, SourceUrl.pingHeaders(config));
            return describe(SourceProbe.parse(config, reply));
        } catch (Throwable t) {
            return "探测异常：" + t.getClass().getSimpleName();
        }
    }

    /** 探测结果 → 一句话。 */
    private static String describe(SourceProbe.Result result) {
        if (result == null) {
            return "没有收到任何回应";
        }
        if (result.ok()) {
            String said = result.message();
            return said.isEmpty() ? "通" : "通：" + said;
        }
        int code = result.code();
        if (code > 0) {
            String plain = SourceProbe.subsonicCodeText(code);
            if (!plain.isEmpty()) {
                return plain + "（" + code + "）";
            }
        }
        return result.message();
    }

    /** 结果回到主线程。 */
    private void postResult(final SourceConfig config, final String text) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                probeResults.put(config.identity(), config.name() + "：" + text);
                notifyChanged();
            }
        });
    }

    @Override
    String report() {
        StringBuilder sb = new StringBuilder(320);
        sb.append("WiFi：").append(wifiState()).append('\n');
        sb.append("SSID：").append(SelfCheckText.ssid(ssid())).append('\n');
        sb.append("热点：").append(hotspotState()).append('\n');
        sb.append("局域网 IP：").append(localAddress()).append('\n');
        sb.append("音乐来源测试连接：").append('\n');
        if (probeResults.isEmpty()) {
            sb.append("  ").append(configuredSources().isEmpty()
                    ? "（还没配任何来源）" : "（还没点「测试各来源连接」）").append('\n');
        } else {
            for (String line : probeResults.values()) {
                sb.append("  · ").append(line).append('\n');
            }
        }
        return sb.toString();
    }

    /** WiFi 开没开。 */
    private String wifiState() {
        WifiManager wifi = wifiManager();
        if (wifi == null) {
            return "本机没有 WiFi 服务";
        }
        try {
            return wifi.isWifiEnabled() ? "开着" : "关着";
        } catch (Exception e) {
            return "读不到（系统异常）";
        }
    }

    /** 当前 SSID（**未脱敏**，脱敏在 {@link #report()} 里做）。 */
    private String ssid() {
        WifiManager wifi = wifiManager();
        if (wifi == null) {
            return null;
        }
        try {
            WifiInfo info = wifi.getConnectionInfo();
            return info == null ? null : info.getSSID();
        } catch (Exception e) {
            return null;
        }
    }

    /** 热点开没开（只读）。 */
    private String hotspotState() {
        try {
            return hotspot.isEnabled() ? "开着" : "关着";
        } catch (RuntimeException e) {
            return "读不到（这台车机不支持热点）";
        }
    }

    /** 局域网 IP（非回环的 IPv4）。 */
    private String localAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return NO_IP;
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface one = interfaces.nextElement();
                if (one == null || one.isLoopback() || !one.isUp()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = one.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            return NO_IP;
        }
        return NO_IP;
    }

    /** WiFi 服务（拿不到就是 null）。 */
    private WifiManager wifiManager() {
        try {
            Object service = context.getSystemService(Context.WIFI_SERVICE);
            return service instanceof WifiManager ? (WifiManager) service : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 网络连没连（读系统连通性；这一句只是给个上下文）。 */
    boolean connected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) context
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return false;
            }
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return false;
        }
    }
}
