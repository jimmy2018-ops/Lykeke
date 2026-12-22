package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.weather.OemWeatherSource;
import com.lykeke.launcher.weather.Weather;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 *
 * <p><b>为什么要有它</b>：天气此前只走公网（open-meteo）。车机熄火再点火后常常还没联网，
 * 请求整个失败，卡片只能干等。目标车机的 820A 平台自带一套厂商天气服务，能直接问到
 * 「车机当前所在地的实况」，不依赖公网。本类就是这条兜底通路。</p>
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>：真机上没有这套库是常态（模拟器与 CS11 都是），
 * 硬引用会 {@code NoClassDefFoundError} 直接崩。类名、方法名、字段名全部以字符串常量出现在
 * 本文件里——按项目红线，OEM 标识符只允许出现在 {@code data/} 这一层。</p>
 *
 * <p><b>调用形状</b>（照目标车机的 SDK 口径）：
 * <pre>
 *   工厂：类上找静态方法 createWeatherAPI(Context) 或 create(Context)，invoke(null, context)
 *   查询：实例上找 getWeatherByLocation(...)，参数里浮点型按顺序填经度、纬度，
 *         接口型参数填本类动态代理生成的桩
 *   取值：回调对象上按 getter 名取（天气现象 / 温度 / 城市），见 {@link OemWeatherReply}
 * </pre>
 *
 * <p><b>超时 4 秒</b>：回调是异步的，到点就走，返回 null 交给调用方走网络。
 *
 * <p><b>探测即执行</b>：{@link #available()} 与 {@link #query} 共用 {@link #findFactory}
 * 这一个查找出口，不存在「探测说支持、调用却失败」的两套判据。</p>
 */
public final class EcarxWeatherSource implements OemWeatherSource {

    /** 厂商天气 SDK 的入口类；反射持有，不 import。 */
    private static final String CLS_WEATHER_API = "com.ecarx.sdk.weather.WeatherAPI";

    /** 工厂方法候选名（按优先级）。 */
    private static final String[] FACTORY_NAMES = {"createWeatherAPI", "create"};

    /** 查询方法名：按经纬度取实况。 */
    private static final String METHOD_QUERY = "getWeatherByLocation";

    /**
     * 车机接口的等待上界。
     *
     * <p>4 秒：短于用户开始怀疑「是不是卡了」的时间，又长于厂商服务冷启动的一次 binder 往返。
     * 到点就走网络兜底，不叠加等待。
     */
    static final long TIMEOUT_MS = 4_000L;

    private final Context context;

    /**
     * @param context 任意 Context（取应用上下文用于反射传参）
     */
    public EcarxWeatherSource(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
    }

    @Override
    public boolean available() {
        return context != null && findFactory() != null;
    }

    @Override
    public Weather query(double latitude, double longitude) {
        if (context == null) {
            return null;
        }
        Method factory = findFactory();
        if (factory == null) {
            return null;
        }
        Object api = invokeFactory(factory);
        if (api == null) {
            return null;
        }
        Method query = findQuery(api.getClass());
        if (query == null) {
            return null;
        }
        OemWeatherReply reply = new OemWeatherReply();
        Object[] args = buildArgs(query, latitude, longitude, reply);
        if (args == null) {
            return null;
        }
        invokeQuery(api, query, args);
        // 4 秒内没有回调就是「没拿到」，调用方继续走公网与缓存
        return reply.await(TIMEOUT_MS);
    }

    // ---------------- 反射查找（探测与调用共用） ----------------

    /**
     * 找工厂方法：类上静态、名字在 {@link #FACTORY_NAMES} 里、参数只有一个 Context。
     *
     * @return 找到的方法；类不存在 / 没有匹配方法时返回 null（不抛）
     */
    private static Method findFactory() {
        Class<?> api;
        try {
            api = Class.forName(CLS_WEATHER_API);
        } catch (Throwable ignored) {
            // 真机上没有这套库是常态：返回 null，调用方继续走网络与缓存
            return null;
        }
        Method[] methods;
        try {
            methods = api.getMethods();
        } catch (Throwable ignored) {
            return null;
        }
        for (String name : FACTORY_NAMES) {
            for (Method method : methods) {
                if (matchesFactory(method, name)) {
                    return method;
                }
            }
        }
        return null;
    }

    /** 是不是我们要的那个工厂方法：静态、同名、参数表恰好一个 Context。 */
    private static boolean matchesFactory(Method method, String name) {
        if (method == null || !method.getName().equals(name)) {
            return false;
        }
        if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
            return false;
        }
        Class<?>[] types = method.getParameterTypes();
        return types.length == 1 && Context.class.isAssignableFrom(types[0]);
    }

    /** 调工厂拿 API 实例；任何失败返回 null。 */
    private Object invokeFactory(Method factory) {
        try {
            return factory.invoke(null, context);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 实例上找查询方法：同名且参数个数 ≥ 2。 */
    private static Method findQuery(Class<?> type) {
        try {
            for (Method method : type.getMethods()) {
                if (method.getName().equals(METHOD_QUERY)
                        && method.getParameterTypes().length >= 2) {
                    return method;
                }
            }
        } catch (Throwable ignored) {
            // 拿不到方法就等于这条路不通
        }
        return null;
    }

    // ---------------- 参数与调用 ----------------

    /**
     * 按参数类型填参：浮点型按顺序填经度、纬度，接口型填回调桩，其余给默认值。
     *
     * <p>经纬度顺序照 SDK 口径是「先经度后纬度」——<b>这一点与公网 API 相反</b>，
     * 填错不会报错，只会拿到另一个城市的天气。所以顺序只在这里写一次。</p>
     *
     * @return 实参数组；查询方法一个参数都没有时返回 null
     */
    private static Object[] buildArgs(Method query, double latitude, double longitude,
                                      OemWeatherReply reply) {
        Class<?>[] types = query.getParameterTypes();
        if (types.length == 0) {
            return null;
        }
        Object[] args = new Object[types.length];
        int coordinateIndex = 0;
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i];
            if (isCoordinate(type)) {
                // 第一个浮点参数是经度，第二个是纬度
                args[i] = Double.valueOf(coordinateIndex == 0 ? longitude : latitude);
                coordinateIndex++;
            } else if (type.isInterface()) {
                args[i] = callbackProxy(type, reply);
            } else if (type.isPrimitive()) {
                args[i] = defaultPrimitive(type);
            } else {
                args[i] = null;
            }
        }
        return args;
    }

    /** 是不是浮点形参（Double / double / Float / float 都算坐标位）。 */
    private static boolean isCoordinate(Class<?> type) {
        return type == Double.class || type == Double.TYPE
                || type == Float.class || type == Float.TYPE;
    }

    /** 原生类型的默认值；引用类型一律给 null（厂商实现自己判空）。 */
    private static Object defaultPrimitive(Class<?> type) {
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (type == short.class) {
            return Short.valueOf((short) 0);
        }
        if (type == int.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == char.class) {
            return Character.valueOf((char) 0);
        }
        if (type == float.class) {
            return Float.valueOf(0f);
        }
        return Double.valueOf(0d);
    }

    /**
     * 回调桩：把厂商回调的参数交回 {@link OemWeatherReply}。
     *
     * <p>回调接口长什么样完全由厂商决定（可能 {@code onSuccess(Object)}，也可能
     * {@code onError(int, String)}），所以这里<b>不认方法名</b>：只要参数里带了对象，
     * 就把它当数据候选，由 {@link OemWeatherReply#parse} 靠 getter 有没有读数决定收不收。
     * 换一版 SDK 也不用改代理。</p>
     */
    private static Object callbackProxy(Class<?> callbackType, OemWeatherReply reply) {
        try {
            return Proxy.newProxyInstance(callbackType.getClassLoader(),
                    new Class<?>[]{callbackType}, new CallbackHandler(reply));
        } catch (Throwable ignored) {
            // 代理造不出来（接口不可见等）：填 null，厂商实现自己会判
            return null;
        }
    }

    /** 调一次查询；异常吞掉（随后 await 拿不到数据就是 null）。 */
    private static void invokeQuery(Object api, Method query, Object[] args) {
        try {
            query.invoke(api, args);
        } catch (Throwable ignored) {
            // 厂商实现内部抛错不影响我们自己：拿不到数据走下一级兜底
        }
    }

    /** 回调桩的处理器：把带对象的回调参数交给结果收集器。 */
    private static final class CallbackHandler implements InvocationHandler {

        private final OemWeatherReply reply;

        CallbackHandler(OemWeatherReply reply) {
            this.reply = reply;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            collect(args);
            // Object 的方法（toString / equals / hashCode）在代理上被调用时给个稳定回值
            return returnsBoolean(method) ? Boolean.FALSE : null;
        }

        /** 参数里的对象逐个试：数字与字符串是状态码 / 文案，不当数据候选。 */
        private void collect(Object[] args) {
            if (args == null) {
                return;
            }
            for (Object arg : args) {
                if (arg == null || arg instanceof Number || arg instanceof CharSequence) {
                    continue;
                }
                reply.offer(arg);
            }
        }

        private static boolean returnsBoolean(Method method) {
            return method != null && method.getReturnType() == boolean.class;
        }
    }
}
