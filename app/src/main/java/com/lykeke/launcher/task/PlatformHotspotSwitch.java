package com.lykeke.launcher.task;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * WiFi 热点的平台实现（data/平台层，P7）。
 *
 * <p>走 {@link WifiManager} 的两个反射方法：
 * <ul>
 *   <li>{@code isWifiApEnabled()} 读当前热点状态；</li>
 *   <li>{@code setWifiApEnabled(WifiConfiguration, boolean)} 开关热点。</li>
 * </ul>
 * 这两个方法在 API 19 ~ API 25 的车机上存在（AOSP 里是 @hide，反射可用，
 * 不需要平台签名）；API 26 起被 {@code ConnectivityManager.startTethering} 取代，
 * 反射会拿不到方法——此时直接返回 false，由 {@link HotspotExecutor} 的能力门
 * 提前拦下并给用户降级提示，不做「看起来成功其实没开」的假成功。
 *
 * <p>为什么用反射而不是直接调用：直接调用在 compileSdk 34 上编译不过（方法已被移除），
 * 而本工程要同时编译到 34 又能跑在 19 上。反射是本场景唯一不破坏 minSdk 19 的写法。
 *
 * <p>分层：只碰系统服务，不碰 View、不碰 SharedPreferences。拿不到 WifiManager
 * （车机没有 WiFi 模块）时一律按「不支持」处理，不抛异常。
 */
public final class PlatformHotspotSwitch implements IHotspotSwitch {

    private static final String TAG = "HotspotSwitch";

    /** WifiManager 上读热点状态的方法名。 */
    private static final String METHOD_IS_AP_ENABLED = "isWifiApEnabled";

    /** WifiManager 上改热点状态的方法名。 */
    private static final String METHOD_SET_AP_ENABLED = "setWifiApEnabled";

    private final Context appContext;

    public PlatformHotspotSwitch(Context context) {
        Context app = context != null ? context.getApplicationContext() : null;
        this.appContext = app != null ? app : context;
    }

    @Override
    public boolean isEnabled() {
        WifiManager wifi = wifiManager();
        if (wifi == null) {
            return false;
        }
        try {
            Method method = WifiManager.class.getMethod(METHOD_IS_AP_ENABLED);
            Object result = method.invoke(wifi);
            return result instanceof Boolean && ((Boolean) result).booleanValue();
        } catch (Exception e) {
            // API 26+ 没有这个方法，或者厂商裁剪了热点能力：按「未开」处理
            return false;
        }
    }

    @Override
    public boolean setEnabled(boolean on) {
        WifiManager wifi = wifiManager();
        if (wifi == null) {
            Log.w(TAG, "本机没有 WiFi 服务，无法开关热点");
            return false;
        }
        try {
            Method method = WifiManager.class.getMethod(METHOD_SET_AP_ENABLED,
                    WifiConfiguration.class, boolean.class);
            // 传 null 配置表示沿用系统当前的热点配置（SSID / 密码不动）
            Object result = method.invoke(wifi, null, Boolean.valueOf(on));
            return result instanceof Boolean && ((Boolean) result).booleanValue();
        } catch (Exception e) {
            Log.w(TAG, "系统拒绝了热点开关请求");
            return false;
        }
    }

    private WifiManager wifiManager() {
        if (appContext == null) {
            return null;
        }
        try {
            Object service = appContext.getSystemService(Context.WIFI_SERVICE);
            return service instanceof WifiManager ? (WifiManager) service : null;
        } catch (Exception e) {
            return null;
        }
    }
}
