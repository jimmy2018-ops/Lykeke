package com.lykeke.launcher.data;

import com.lykeke.launcher.dashboard.LaneCastInfo;
import com.lykeke.launcher.dashboard.NaviCastInfo;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * 把本工程的值对象包成仪表接口要求的动态代理。
 *
 * 破了 500 行门槛。切法按「一件事」切：本文件只管<b>构造载体</b>（{@code INavigationInfo} /
 * {@code ILaneInfo[]} 的代理与 getter 分派），{@code DimCastClient} 只管<b>连上去 + 调方法</b>。
 * 两者没有共享状态，切开不产生来回调用。
 *
 * <p><b>代理为什么必须动态</b>：载体是 OEM 的接口类，本工程不能 import 它们（不打包厂商 SDK）。
 * {@code Proxy} 按接口名生成实现，getter 按<b>方法名</b>分派——这是全工程唯一一处把值对象
 * 翻成 {@code com.ecarx.*} 形态的地方。
 *
 * <p><b>未知 getter 的返回值</b>：引用类型返 null，基本类型返 0 / false。为什么不一律返 null：
 * 载体接口里可能还有 int 方法，返回 null 会在自动拆箱时 NPE，那是最难定位的一类崩溃。
 *
 * <p><b>不抛异常</b>：构造失败只记日志并返回 null（{@code INavigationInfo} 返 null 等同
 * 「未导航」，{@code ILaneInfo[]} 返 null 等同「清空车道」）。
 *
 * <p><b>线程</b>：只在主线程调用；不落盘、不开线程。
 */
final class DimCastCarriers {

    private static final String TAG = "DimCast";

    /** {@code INavigationInfo} 的整包 getter（有数据来源的七个）。 */
    private static final String G_STATUS = "getNavigationStatus";
    private static final String G_TURN_ID = "getNavigationTurnId";
    private static final String G_TURN_SVG = "getNavigationTurnSVG";
    private static final String G_NEXT_NAME = "getNextGuidancePointName";
    private static final String G_DIST_NEXT = "getDistanceToNextGuidancePoint";
    private static final String G_DIST_DEST = "getDistanceToDestination";
    private static final String G_ETA = "getETA";

    /** {@code ILaneInfo} 的 getter（调研只观察到这三个）。 */
    private static final String G_LANE_NUMBER = "getLaneNumber";
    private static final String G_LANE_ICON_ID = "getLaneBackIconId";

    /** {@code INavigationInfo} 载体接口；null 时 {@link #naviInfo} 恒返 null。 */
    private final Class<?> infoClass;

    /** {@code ILaneInfo} 载体接口；null 时 {@link #laneArray} 恒返 null。 */
    private final Class<?> laneClass;

    /**
     * @param infoClass {@code INavigationInfo} 接口类；可为 null（本机不支持投屏）
     * @param laneClass {@code ILaneInfo} 接口类；可为 null
     */
    DimCastCarriers(Class<?> infoClass, Class<?> laneClass) {
        this.infoClass = infoClass;
        this.laneClass = laneClass;
    }

    /**
     * {@code INavigationInfo} 接口类——{@link DimCastClient} 查
     * {@code updateNavigationInfo} 的方法签名时要用它。
     *
     * @return 载体接口类；本机不支持投屏时为 null
     */
    Class<?> infoClass() {
        return infoClass;
    }

    /**
     * 把值对象包成 {@code INavigationInfo} 代理。
     *
     * @param info 导航信息；调用方已把 null 归一成 {@link NaviCastInfo#idle()}
     * @return 代理对象；本机无载体接口或构造失败时返回 null（等同「未导航」）
     */
    Object naviInfo(NaviCastInfo info) {
        if (infoClass == null) {
            return null;
        }
        try {
            return Proxy.newProxyInstance(infoClass.getClassLoader(),
                    new Class<?>[]{infoClass}, new InfoHandler(info));
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏载体构造失败: " + typeOf(t));
            return null;
        }
    }

    /**
     * 把值对象数组包成 {@code ILaneInfo[]}。
     *
     * @param lanes 车道；null 或空数组返回 null（契约语义 = 清空车道）
     * @return 代理数组；本机无载体接口或构造失败时返回 null（宁可按清空处理，不推半截数组）
     */
    Object laneArray(LaneCastInfo[] lanes) {
        if (lanes == null || lanes.length == 0 || laneClass == null) {
            return null;
        }
        try {
            Object array = Array.newInstance(laneClass, lanes.length);
            for (int i = 0; i < lanes.length; i++) {
                LaneCastInfo value = lanes[i] != null ? lanes[i] : new LaneCastInfo(i + 1, 0, 0);
                Array.set(array, i, Proxy.newProxyInstance(laneClass.getClassLoader(),
                        new Class<?>[]{laneClass}, new LaneHandler(value)));
            }
            return array;
        } catch (Throwable t) {
            // 半截数组（含 null 元素）不推给仪表，宁可按「清空车道」处理
            AppLog.w(TAG, "投屏车道构造失败: " + typeOf(t));
            return null;
        }
    }

    /**
     * 未知 getter 的返回值：引用类型返 null，基本类型返 0 / false。
     *
     * <p>为什么不一律返 null：载体接口里可能还有 {@code Parcelable} 之类的 int 方法，
     * 返回 null 会在自动拆箱时 NPE，那是最难定位的一类崩溃。
     */
    private static Object defaultValue(Class<?> returnType) {
        if (!returnType.isPrimitive()) {
            return null;
        }
        if (returnType == boolean.class) {
            return Boolean.FALSE;
        }
        if (returnType == long.class) {
            return Long.valueOf(0L);
        }
        if (returnType == double.class) {
            return Double.valueOf(0d);
        }
        if (returnType == float.class) {
            return Float.valueOf(0f);
        }
        if (returnType == void.class) {
            return null;
        }
        return Integer.valueOf(0);
    }

    /**
     * 三个 {@code Object} 方法（{@code hashCode} / {@code equals} / {@code toString}）的实现。
     *
     * <p>返回值恒不为 null——名字不是这三者时也返回非 null 哨兵会污染 getter 分派，
     * 所以这里用 {@code null} 表示「不是这三个方法」，由调用方继续按 getter 名分派。
     */
    private static Object objectMethod(Object proxy, Method method, Object[] args, String label) {
        String name = method.getName();
        if ("hashCode".equals(name)) {
            return Integer.valueOf(System.identityHashCode(proxy));
        }
        if ("equals".equals(name)) {
            return Boolean.valueOf(args != null && args.length == 1 && proxy == args[0]);
        }
        if ("toString".equals(name)) {
            return label;
        }
        return null;
    }

    /**
     * 异常类型名：{@link InvocationTargetException} 的真实原因在 {@code getCause()} 里
     * （如 {@code SecurityException}），日志只记类型名，不记路名、距离、坐标。
     */
    private static String typeOf(Throwable t) {
        Throwable cause = t instanceof InvocationTargetException
                ? ((InvocationTargetException) t).getCause() : t;
        return cause != null ? cause.getClass().getSimpleName() : t.getClass().getSimpleName();
    }

    /** {@code INavigationInfo} 代理：按 getter 名返回 {@link NaviCastInfo} 的字段。 */
    private static final class InfoHandler implements InvocationHandler {

        private static final String LABEL = "NaviCastInfoProxy";

        private final NaviCastInfo info;

        InfoHandler(NaviCastInfo info) {
            this.info = info;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            Object object = objectMethod(proxy, method, args, LABEL);
            if (object != null) {
                return object;
            }
            Object value = infoValue(method.getName());
            return value != null ? value : defaultValue(method.getReturnType());
        }

        /** 七个有数据来源的 getter；其余（车道、高速出口、服务区、摄像头、方向、静音）返 null。 */
        private Object infoValue(String name) {
            if (G_STATUS.equals(name)) {
                return Integer.valueOf(info.status);
            }
            if (G_TURN_ID.equals(name)) {
                return Integer.valueOf(info.turnId);
            }
            if (G_TURN_SVG.equals(name)) {
                return info.turnSvg;
            }
            if (G_NEXT_NAME.equals(name)) {
                return info.nextRoadName;
            }
            if (G_DIST_NEXT.equals(name)) {
                return Long.valueOf(info.distToNext);
            }
            if (G_DIST_DEST.equals(name)) {
                return Long.valueOf(info.distToDest);
            }
            if (G_ETA.equals(name)) {
                return Long.valueOf(info.eta);
            }
            return null;
        }
    }

    /** {@code ILaneInfo} 代理：只实现调研观察到的三个 getter。 */
    private static final class LaneHandler implements InvocationHandler {

        private static final String LABEL = "LaneCastInfoProxy";

        private final LaneCastInfo lane;

        LaneHandler(LaneCastInfo lane) {
            this.lane = lane;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            Object object = objectMethod(proxy, method, args, LABEL);
            if (object != null) {
                return object;
            }
            if (G_LANE_NUMBER.equals(name)) {
                return Integer.valueOf(lane.laneNumber);
            }
            if (G_LANE_ICON_ID.equals(name)) {
                // 图标 id 属厂商资源，本工程造不出来，返 0 让仪表走缺省样式
                return Integer.valueOf(0);
            }
            return defaultValue(method.getReturnType());
        }
    }
}
