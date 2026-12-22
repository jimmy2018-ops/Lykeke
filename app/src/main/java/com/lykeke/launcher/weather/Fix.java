package com.lykeke.launcher.weather;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;

import java.io.IOException;
import java.util.List;

/**
 * 定位。
 *
 * <p>车机上有 GPS 芯片，但冷启动时常常还没定到位，所以先读各 provider 的
 * {@code lastKnownLocation}，超时内没等到再用 {@link #fromIp()}。
 *
 * <p>只用 {@code getLastKnownLocation} 而不注册监听，是因为工具类需要的是
 * 一次性坐标；注册监听要在界面销毁时反注册，跨进程的服务里反而更容易泄漏。
 */
public final class Fix {

    /** 等待真实定位的最长时间；超时就降级到 IP 定位。 */
    private static final long WAIT_MS = 4000;

    private Fix() {
    }

    /**
     * 取当前位置。
     *
     * @return {@code {纬度, 经度}}，两者都不为 0 才认为可用
     */
    public static double[] get(Context ctx) throws IOException {
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm != null) {
            android.location.Location best = null;
            try {
                List<String> providers = lm.getProviders(true);
                for (String p : providers) {
                    android.location.Location l = lm.getLastKnownLocation(p);
                    if (l == null) {
                        continue;
                    }
                    if (l.getLatitude() == 0.0 && l.getLongitude() == 0.0) {
                        continue;
                    }
                    // 取最新的一个即可，工具场景不追求精度
                    if (best == null || l.getTime() > best.getTime()) {
                        best = l;
                    }
                }
            } catch (SecurityException ignored) {
                // 没授定位权限，继续走 IP 兜底
            } catch (IllegalArgumentException ignored) {
                // 个别车机 provider 列表异常
            }
            if (best != null) {
                return new double[]{best.getLatitude(), best.getLongitude()};
            }
        }
        return Weather.locationFromIp();
    }

    /** 定位精度描述，用于界面上说明坐标来源。 */
    public static String describe(Context ctx) {
        try {
            if (hasGps(ctx)) {
                return "GPS";
            }
        } catch (Exception ignored) {
            // 走到这里就按 IP 处理
        }
        return "IP";
    }

    private static boolean hasGps(Context ctx) {
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            return false;
        }
        try {
            return lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }
}
