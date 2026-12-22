package com.lykeke.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.IKeyCaptureSource;
import com.lykeke.launcher.domain.KeyCaptureSourceRegistry;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.IdentityHashMap;

/**
 * 820A 厂商方控通道（优先档）：反射 {@code ecarx.car.ECarXCarHardKeyManager}。
 *
 * <p><b>为什么新增而不是替换</b>：{@code EcarxKeyCaptureSource}（{@code com.ecarx.xui.adaptapi.input.Input}）
 * 是 XUI 层入口，本类走 {@code ECarXCar} 车控层入口；后者优先级更高（cookie=1000），
 * 能接管 ECARX_HARDKEY_MAP 里的所有键。二者都失败再降到无障碍。
 *
 * <p><b>接入方式</b>：用 {@code ServiceManager.getService("ecarxcar_service")} 拿 IBinder，
 * 直接 {@code new ECarXCarHardKeyManager(context, binder)}——这是同步路径，
 * 不需要等待 {@code createCar} 的异步 ServiceConnection 回调，与现有
 * {@code available()} 同步探测规范一致。
 *
 * <p><b>合规</b>：只 {@code Class.forName} + {@code Method.invoke} + {@code Proxy}，
 * 不 import {@code ecarx.car.*}，不打包 vendor jar/aar。类名与方法名是厂商接口的
 * 公开签名事实，已存档的接口实读记录已登记（B 类样本 ecarx.car.apk / ecarx.car.jar）。
 *
 * <p><b>能力门</b>：{@code ServiceManager} 类不在（非 820A 机器）或 Binder 拿不到，
 * {@code available()} 即刻返回 false，不影响模拟器与非 820A 机型。
 *
 * <p><b>键码集合</b>：与 {@link EcarxKeyCaptureSource#DIAGNOSTIC_KEYS} 相同，
 * 只登记诊断关心的键。
 */
public final class EcarxHardKeyManagerSource implements IKeyCaptureSource,
        KeyCaptureSourceRegistry.Health {

    /** 车控层 ECarXCar 服务名（来源：ECarXCar.SERVICE_NAME = "ecarxcar_service"）。 */
    static final String SERVICE_NAME = "ecarxcar_service";

    /** ECarXCar 主类（用于反射 getCarManager）。 */
    static final String CLS_ECARX_CAR = "ecarx.car.ECarXCar";

    /** HardKey Manager 类。 */
    static final String CLS_HARDKEY_MGR = "ecarx.car.ECarXCarHardKeyManager";

    /** 键事件回调接口。 */
    static final String CLS_KEY_LISTENER = "ecarx.car.IKeyEventListener";

    /** ServiceManager 类（隐藏 API，反射获取）。 */
    static final String CLS_SERVICE_MANAGER = "android.os.ServiceManager";

    static final String METHOD_GET_SERVICE = "getService";
    static final String METHOD_REQUEST = "requestHardKeyEvent";
    static final String METHOD_ABANDON = "abandonHardKeyEvent";
    static final String METHOD_PRESSED = "onKeyPressed";
    static final String METHOD_RELEASED = "onKeyReleased";

    /** 第三方 app cookie（COOKIE_3rdAPP=1000）。 */
    static final int COOKIE_3RD_APP = 1000;

    /** 诊断关心的键集合，与 EcarxKeyCaptureSource 对齐。 */
    static final int[] DIAGNOSTIC_KEYS = {
            87, 88, 85, 91, 164, 231, 219,
            200087, 200088, 200231, 400001
    };

    /**
     * 键回调接口（对应 IKeyEventListener 签名）：
     * {@code onKeyPressed(int): boolean} / {@code onKeyReleased(int): boolean}。
     */
    interface Callback {
        /** 返回 true 表示已消费（本实现均返回 false，不拦截给系统继续分发）。 */
        boolean onKeyPressed(int keyCode);

        boolean onKeyReleased(int keyCode);
    }

    /**
     * 反射接缝：生产实现走 ServiceManager + 反射；单测注入假桥。
     */
    interface VendorBridge {
        /** 探测：所有类与方法都在且 Binder 连通？只做检查，不接管。 */
        boolean load();

        /** 注册键接管，返回 true 表示至少接管 1 个键。 */
        boolean request(int[] keys, Callback callback);

        /** 交还接管，callback 为 null 或未注册时不抛。 */
        void abandon(Callback callback);
    }

    private final VendorBridge bridge;
    private final Handler handler;

    private Boolean loaded;
    private Callback proxy;
    private IKeyCaptureSource.Listener listener;
    private boolean capturing;

    /** 生产构造。 */
    public EcarxHardKeyManagerSource(Context context) {
        this(new ReflectionBridge(context), new Handler(Looper.getMainLooper()));
    }

    /** 便于单测注入假桥。 */
    EcarxHardKeyManagerSource(VendorBridge bridge, Handler handler) {
        this.bridge = bridge;
        this.handler = handler;
    }

    @Override
    public boolean available() {
        Boolean cached = loaded;
        if (cached != null) {
            return cached.booleanValue();
        }
        boolean ok;
        try {
            ok = bridge != null && bridge.load();
        } catch (Throwable t) {
            ok = false;
        }
        loaded = Boolean.valueOf(ok);
        return ok;
    }

    @Override
    public void start(IKeyCaptureSource.Listener listener) {
        if (listener == null) {
            stop();
            return;
        }
        if (capturing && this.listener == listener) {
            return;
        }
        stop();
        if (!available()) {
            return;
        }
        Callback callback = newCallback();
        boolean accepted;
        try {
            accepted = bridge.request(DIAGNOSTIC_KEYS, callback);
        } catch (Throwable t) {
            accepted = false;
        }
        if (!accepted) {
            abandon(callback);
            return;
        }
        this.listener = listener;
        proxy = callback;
        capturing = true;
    }

    @Override
    public void stop() {
        Callback callback = proxy;
        proxy = null;
        listener = null;
        capturing = false;
        abandon(callback);
    }

    @Override
    public boolean capturing() {
        return capturing;
    }

    // ---- 内部 ----

    private Callback newCallback() {
        return new Callback() {
            @Override
            public boolean onKeyPressed(int keyCode) {
                post(keyCode);
                return false;   // 不消费：让系统继续分发
            }

            @Override
            public boolean onKeyReleased(int keyCode) {
                return false;   // 抬起丢弃
            }
        };
    }

    private void post(final int keyCode) {
        final IKeyCaptureSource.Listener target = listener;
        if (target == null) {
            return;
        }
        if (handler == null || Looper.myLooper() == Looper.getMainLooper()) {
            target.onKey(keyCode);
            return;
        }
        handler.post(new Runnable() {
            @Override
            public void run() {
                IKeyCaptureSource.Listener current = listener;
                if (current != null) {
                    current.onKey(keyCode);
                }
            }
        });
    }

    private void abandon(Callback callback) {
        if (callback == null || bridge == null) {
            return;
        }
        try {
            bridge.abandon(callback);
        } catch (Throwable ignored) {
        }
    }

    // ---- 生产反射桥 ----

    /**
     * 通过 ServiceManager 拿 Binder，直接构造 ECarXCarHardKeyManager。
     *
     * <p>反射链：
     * <ol>
     *   <li>{@code ServiceManager.getService("ecarxcar_service")} → IBinder</li>
     *   <li>{@code ECarXCarHardKeyManager.<init>(Context, IBinder)}</li>
     *   <li>{@code requestHardKeyEvent(int[], IKeyEventListener, int)} → int[]</li>
     *   <li>{@code abandonHardKeyEvent(IKeyEventListener, int)}</li>
     * </ol>
     *
     * <p>代理实例与 {@link EcarxKeyCaptureSource.ReflectionBridge} 同一范式：
     * 按 {@link Callback} 身份缓存，接管与放弃用同一个对象。
     */
    static final class ReflectionBridge implements VendorBridge {

        private final Context context;

        private Method requestMethod;
        private Method abandonMethod;
        private Class<?> listenerClass;
        private Object manager;
        private final IdentityHashMap<Callback, Object> proxies =
                new IdentityHashMap<Callback, Object>();

        ReflectionBridge(Context context) {
            this.context = context;
        }

        @Override
        public boolean load() {
            if (context == null) {
                return false;
            }
            try {
                // 1. 拿 IBinder
                Class<?> smClass = Class.forName(CLS_SERVICE_MANAGER);
                Method getService = smClass.getMethod(METHOD_GET_SERVICE, String.class);
                Object binder = getService.invoke(null, SERVICE_NAME);
                if (binder == null) {
                    return false;   // 服务未运行（非 820A 机型或服务未启动）
                }
                // 2. 构造 HardKeyManager
                Class<?> mgrClass = Class.forName(CLS_HARDKEY_MGR);
                listenerClass = Class.forName(CLS_KEY_LISTENER);
                java.lang.reflect.Constructor<?> ctor = mgrClass.getConstructor(
                        Context.class, android.os.IBinder.class);
                manager = ctor.newInstance(context, binder);
                // 3. 拿方法
                requestMethod = mgrClass.getMethod(METHOD_REQUEST,
                        int[].class, listenerClass, int.class);
                abandonMethod = mgrClass.getMethod(METHOD_ABANDON,
                        listenerClass, int.class);
                return manager != null && requestMethod != null && abandonMethod != null;
            } catch (Throwable t) {
                manager = null;
                requestMethod = null;
                abandonMethod = null;
                listenerClass = null;
                return false;
            }
        }

        @Override
        public boolean request(int[] keys, Callback callback) {
            Object mgr = manager;
            Object proxy = proxyOf(callback);
            if (mgr == null || proxy == null || requestMethod == null) {
                return false;
            }
            try {
                Object result = requestMethod.invoke(mgr, keys, proxy, COOKIE_3RD_APP);
                return result instanceof int[] && ((int[]) result).length > 0;
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public void abandon(Callback callback) {
            Object proxy = callback == null ? null : proxies.remove(callback);
            Object mgr = manager;
            if (proxy == null || mgr == null || abandonMethod == null) {
                return;
            }
            try {
                abandonMethod.invoke(mgr, proxy, COOKIE_3RD_APP);
            } catch (Throwable ignored) {
            }
        }

        private Object proxyOf(Callback callback) {
            if (callback == null || listenerClass == null) {
                return null;
            }
            Object cached = proxies.get(callback);
            if (cached != null) {
                return cached;
            }
            try {
                Object created = Proxy.newProxyInstance(
                        listenerClass.getClassLoader(),
                        new Class<?>[]{listenerClass},
                        handlerOf(callback));
                proxies.put(callback, created);
                return created;
            } catch (Throwable t) {
                return null;
            }
        }

        private static InvocationHandler handlerOf(final Callback callback) {
            return new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) {
                    String name = method == null ? null : method.getName();
                    int code = args != null && args.length > 0 && args[0] instanceof Integer
                            ? ((Integer) args[0]).intValue() : 0;
                    if (METHOD_PRESSED.equals(name)) {
                        return Boolean.valueOf(callback.onKeyPressed(code));
                    }
                    if (METHOD_RELEASED.equals(name)) {
                        return Boolean.valueOf(callback.onKeyReleased(code));
                    }
                    return defaultValue(method == null ? null : method.getReturnType());
                }
            };
        }

        private static Object defaultValue(Class<?> type) {
            if (type == null || !type.isPrimitive() || type == void.class) {
                return null;
            }
            if (type == boolean.class) {
                return Boolean.FALSE;
            }
            if (type == char.class) {
                return Character.valueOf('\0');
            }
            if (type == long.class) {
                return Long.valueOf(0L);
            }
            if (type == float.class) {
                return Float.valueOf(0f);
            }
            if (type == double.class) {
                return Double.valueOf(0d);
            }
            if (type == byte.class) {
                return Byte.valueOf((byte) 0);
            }
            if (type == short.class) {
                return Short.valueOf((short) 0);
            }
            return Integer.valueOf(0);
        }
    }
}
