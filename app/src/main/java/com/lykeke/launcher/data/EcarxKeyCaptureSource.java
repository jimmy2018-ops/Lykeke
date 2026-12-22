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
 * 820A 厂商方控抓取来源（data 层）：反射 ECARX 输入拦截接口。
 *
 * <p><b>为什么值得做</b>：ECARX 平台的方向盘按键同时存在标准码与厂商自定义码
 * （87/200087、88/200088、231/200231、400001），且部分键在系统层就被消费。
 * 厂商通道是唯一能拿到这类码的可靠路径——而「拿到码值」正是诊断工具存在的理由。
 *
 * <p><b>合规口径（{@code 架构文档 §9}）</b>：只 {@code Class.forName} + {@code Method.invoke}
 * + {@code Proxy}，<b>不 import {@code com.ecarx.*}、不打包 vendor jar/aar</b>，
 * 因此本工程无需自备厂商 SDK 就能编译。类名与方法名是厂商接口的公开签名事实，
 * 登记在已存档的接口实读记录里。
 *
 * <p><b>探测短路</b>：类不存在即刻返回 {@code available()} false，不给 CS11 / E01 / E03
 * 增加任何启动开销；探测结果缓存，不在每次按键时重试。
 *
 * <p><b>异常全吞</b>：反射链上任何 {@code Throwable} 一律转「不可用」，与
 * {@link PlatformProbeImpl} 同一范式，绝不因探测把诊断页弄崩。
 *
 * <p><b>为什么用动态代理</b>：{@code IKeyCallback} 的 {@code Class} 对象只能运行时
 * {@code Class.forName} 拿到，编译期无法 {@code implements}；
 * {@code Proxy.newProxyInstance(loader, new Class[]{iface}, handler)} 是唯一不 import
 * 厂商类的接法。
 */
public final class EcarxKeyCaptureSource implements IKeyCaptureSource,
        KeyCaptureSourceRegistry.Health {

    /** 厂商输入接口入口类（820A / ECARX 平台）。生产构造把它交给反射桥，单测可换成自造类名。 */
    static final String CLS_INPUT = "com.ecarx.xui.adaptapi.input.Input";

    /** 键回调接口：方法 {@code onKeyPressed(int)} / {@code onKeyReleased(int)}。 */
    static final String CLS_CALLBACK = "com.ecarx.xui.adaptapi.input.IKeyCallback";

    static final String METHOD_CREATE = "create";
    static final String METHOD_REQUEST = "requestKeysInterception";
    static final String METHOD_ABANDON = "abandonKeysInterception";

    /** 回调方法名：由本工程的 {@link Callback} 契约定义，与厂商接口同名。 */
    static final String METHOD_PRESSED = "onKeyPressed";
    static final String METHOD_RELEASED = "onKeyReleased";

    /**
     * 只登记诊断关心的键，不整表接管：接管范围越大，对用户日常使用的干扰越大。
     * 标准码 {87, 88, 85, 91, 164, 231, 219} + 厂商码 {200087, 200088, 200231, 400001}。
     */
    static final int[] DIAGNOSTIC_KEYS = {
            87, 88, 85, 91, 164, 231, 219,
            200087, 200088, 200231, 400001
    };

    /** 厂商回调的形态（{@code IKeyCallback} 的公开签名）：只关心按下与抬起。 */
    interface Callback {
        void onKeyPressed(int keyCode);

        void onKeyReleased(int keyCode);
    }

    /**
     * 反射接缝：把「厂商类怎么调」收在一处，单测注入假桥即可覆盖降级路径。
     *
     * <p>生产实现 {@link ReflectionBridge} 用 {@code Class.forName} + {@code Proxy}；
     * 单测实现直接返回可控结果，不需要厂商 jar。
     */
    interface VendorBridge {
        /** 类与两个方法都在？只做探测，不真正接管。 */
        boolean load();

        /**
         * 登记要接管的键。
         *
         * @return true 表示至少接管 1 个键
         */
        boolean request(int[] keys, Callback callback);

        /** 交还按键控制权；未接管过时调用不抛。 */
        void abandon(Callback callback);
    }

    private final VendorBridge bridge;
    private final Handler handler;

    private Boolean loaded;
    private Callback proxy;
    private IKeyCaptureSource.Listener listener;
    private boolean capturing;

    /** 生产构造：反射桥 + 主线程 Handler。 */
    public EcarxKeyCaptureSource(Context context) {
        this(new ReflectionBridge(context, CLS_INPUT, CLS_CALLBACK,
                METHOD_CREATE, METHOD_REQUEST, METHOD_ABANDON), new Handler(Looper.getMainLooper()));
    }

    /** 便于单测注入假桥与直通 Handler；{@code handler} 为 null 时退化为同步回调。 */
    EcarxKeyCaptureSource(VendorBridge bridge, Handler handler) {
        this.bridge = bridge;
        this.handler = handler;
    }

    /** 惰性探测一次并缓存：类缺失即刻 false，之后不再重试。 */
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

    /**
     * 登记接管。{@code requestKeysInterception} 返回空数组视为失败：
     * 不进回调态，由 {@link KeyCaptureSourceRegistry} 降级到下一来源。
     *
     * <p><b>listener 只在真正接管成功后挂上</b>：探测失败就提前返回，
     * 此时若已把 listener 存进来，会出现「没在收码却挂着页面引用」的残留。
     */
    @Override
    public void start(IKeyCaptureSource.Listener listener) {
        if (listener == null) {
            stop();
            return;
        }
        if (capturing && this.listener == listener) {
            return;                     // 幂等：同一个 listener 重复 start 不重登记接管，避免闪断
        }
        stop();
        if (!available()) {
            return;                     // 不可用：listener 保持 null，不留残余引用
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
            return;                     // 接管失败：同上，listener 保持 null
        }
        this.listener = listener;
        proxy = callback;
        capturing = true;
    }

    /** 交还控制权。未 start 过时调用不抛，可重复调用。 */
    @Override
    public void stop() {
        Callback callback = proxy;
        proxy = null;
        listener = null;
        capturing = false;
        abandon(callback);
    }

    /** {@link KeyCaptureSourceRegistry.Health}：真的接管到了键才算在收码。 */
    @Override
    public boolean capturing() {
        return capturing;
    }

    // ---------------- 内部 ----------------

    /** 造厂商回调：按下只记一次，抬起丢弃（与无障碍链路对齐）。 */
    private Callback newCallback() {
        return new Callback() {
            @Override
            public void onKeyPressed(int keyCode) {
                post(keyCode);
            }

            @Override
            public void onKeyReleased(int keyCode) {
                // 抬起丢弃：诊断只看「按了哪个键」，抬起会让列表出现成对重复行
            }
        };
    }

    /** 厂商 binder 线程 → 主线程 → 页面 listener。 */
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
            // 撤销失败也不能抛：按键控制权在系统侧，下次接管会覆盖
        }
    }

    // ---------------- 生产反射桥 ----------------

    /**
     * 生产反射桥：{@code Class.forName} 拿厂商类，{@code Proxy} 造回调。
     *
     * <p>本类里出现的厂商字符串只有类名与方法名（接口签名事实），没有厂商实现代码。
     *
     * <p><b>厂商类名与方法名是构造参数</b>：生产构造传 820A 的真名（见 {@link #CLS_INPUT} 等），
     * 单测传本地自造接口的类名，于是「代理实例必须复用」这条路径在无厂商 jar 时也能被用例锁住。
     * 若把它们写死成 {@code static final}，{@code Class.forName} 在开发机上必失败，
     * {@code callbackClass} 恒为 null，代理身份缓存就成了没有护栏的死代码。
     *
     * <p><b>代理实例必须复用</b>：厂商侧按对象身份登记接管，
     * {@code abandonKeysInterception} 收到另一个代理对象是撤不掉的。
     * 故这里按 {@link Callback} 身份缓存代理实例，接管与放弃用的是同一个对象。
     */
    static final class ReflectionBridge implements VendorBridge {

        private final Context context;
        private final String inputClassName;
        private final String callbackClassName;
        private final String createMethodName;
        private final String requestMethodName;
        private final String abandonMethodName;
        private final IdentityHashMap<Callback, Object> proxies =
                new IdentityHashMap<Callback, Object>();

        private Method createMethod;
        private Method requestMethod;
        private Method abandonMethod;
        private Class<?> callbackClass;
        private Object input;

        /**
         * @param inputClassName    厂商入口类全限定名
         * @param callbackClassName 厂商回调接口全限定名
         * @param createMethodName  静态工厂方法名（{@code Context} → 实例）
         * @param requestMethodName 登记接管方法名（{@code int[], callback} → {@code int[]}）
         * @param abandonMethodName 交还控制权方法名（{@code callback} → void）
         */
        ReflectionBridge(Context context, String inputClassName, String callbackClassName,
                         String createMethodName, String requestMethodName,
                         String abandonMethodName) {
            this.context = context;
            this.inputClassName = inputClassName;
            this.callbackClassName = callbackClassName;
            this.createMethodName = createMethodName;
            this.requestMethodName = requestMethodName;
            this.abandonMethodName = abandonMethodName;
        }

        @Override
        public boolean load() {
            if (inputClassName == null || callbackClassName == null) {
                return false;
            }
            try {
                Class<?> inputClass = Class.forName(inputClassName);
                callbackClass = Class.forName(callbackClassName);
                createMethod = inputClass.getMethod(createMethodName, Context.class);
                requestMethod = inputClass.getMethod(requestMethodName, int[].class, callbackClass);
                abandonMethod = inputClass.getMethod(abandonMethodName, callbackClass);
                return createMethod != null && requestMethod != null && abandonMethod != null;
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public boolean request(int[] keys, Callback callback) {
            Object target = newInput();
            Object proxy = proxyOf(callback);
            if (target == null || proxy == null || requestMethod == null) {
                return false;
            }
            try {
                Object accepted = requestMethod.invoke(target, keys, proxy);
                return accepted instanceof int[] && ((int[]) accepted).length > 0;
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public void abandon(Callback callback) {
            Object proxy = callback == null ? null : proxies.remove(callback);
            Object target = input;
            if (proxy == null || target == null || abandonMethod == null) {
                return;
            }
            try {
                abandonMethod.invoke(target, proxy);
            } catch (Throwable ignored) {
                // 交还失败不崩：下次接管会覆盖，页面关闭不影响系统
            }
        }

        /** {@code Input.create(context)} 只调一次并缓存；拿不到实例（类不在 / 无签名）返回 null。 */
        private Object newInput() {
            if (input != null) {
                return input;
            }
            if (context == null || createMethod == null) {
                return null;
            }
            try {
                input = createMethod.invoke(null, context);
                return input;
            } catch (Throwable t) {
                return null;
            }
        }

        /** 同一个 {@link Callback} 只造一个代理，接管与放弃共用。 */
        private Object proxyOf(Callback callback) {
            if (callback == null || callbackClass == null) {
                return null;
            }
            Object cached = proxies.get(callback);
            if (cached != null) {
                return cached;
            }
            try {
                Object created = Proxy.newProxyInstance(callbackClass.getClassLoader(),
                        new Class<?>[]{callbackClass}, handlerOf(callback));
                proxies.put(callback, created);
                return created;
            } catch (Throwable t) {
                return null;
            }
        }

        /** 把厂商回调接口的方法派发到 {@link Callback}；其余方法（toString 等）给默认值。 */
        private static InvocationHandler handlerOf(final Callback callback) {
            return new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) {
                    String name = method == null ? null : method.getName();
                    int code = args != null && args.length > 0 && args[0] instanceof Integer
                            ? ((Integer) args[0]).intValue() : 0;
                    if (METHOD_PRESSED.equals(name)) {
                        callback.onKeyPressed(code);
                        return null;
                    }
                    if (METHOD_RELEASED.equals(name)) {
                        callback.onKeyReleased(code);
                        return null;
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
