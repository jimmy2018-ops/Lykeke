package com.lykeke.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.drive.DriveSceneWriter;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 *
 * <p><b>它解决什么问题</b>：{@code drive/DriveModeController} 原来只维护一个本地开关
 * （改 {@code MotionGate} 的动画上限），<b>一行都没碰车控</b>——用户点「驾驶模式」以为
 * 改了车，其实只有本应用的动画变慢了。本类把那条真的车控写通路接上：
 * 调 ECARX 的车机场景模式，{@code setIntProperty} 真下发到车机上。
 *
 * <ol>
 *   <li>{@code android.os.ServiceManager.getService("ecarxcar_service")} → IBinder；</li>
 *   <li>{@code new ECarXCarSetManager(IBinder, Context, Handler)} —— 这是
 *       {@code ECarXCar.createCarManager("car_publicattribute", binder)} 构造的那个 manager；</li>
 *   <li>{@code getECarXCarScenemodManager()} → {@code ECarXCarScenemodManager}；</li>
 *   <li>{@code CB_SCEMOD_SceneModSeld(int)} → 令 {@code ApiResult}（内部
 *       {@code setIntProperty(0x8225, 1, val)}）；</li>
 *   <li>返回值的 {@code name()}：{@code SUCCEED} 表示真写成了。</li>
 * </ol>
 *
 * <p><b>不 import 任何 ecarx.* 类</b>，全反射（同 {@code EcarxSystemSettingWriter} 的范式），
 * 防止非 820A 上 {@code ClassNotFoundError}。所有异常 {@code catch Throwable}，绝不崩。
 *
 * <p><b>日志脱敏</b>：只写场景号与成功失败，不写车辆标识。
 */
public final class EcarxScenemodWriter implements DriveSceneWriter {

    private static final String TAG = "EcarxScenemod";

    /** 车控 binder 服务名（{@code ECarXCar.SERVICE_NAME}）。 */
    static final String SERVICE_NAME = "ecarxcar_service";

    static final String CLS_SERVICE_MANAGER = "android.os.ServiceManager";
    static final String CLS_SET_MANAGER = "ecarx.car.hardware.vehicle.ECarXCarSetManager";
    static final String CLS_SCENEMOD_MANAGER =
            "ecarx.car.hardware.vehicle.ECarXCarScenemodManager";

    static final String METHOD_GET_SERVICE = "getService";
    static final String METHOD_GET_SCENEMOD = "getECarXCarScenemodManager";
    static final String METHOD_SCENEMOD_SELD = "CB_SCEMOD_SceneModSeld";

    /** 反射接缝：JVM 单测注入假桥，不靠造 {@code ServiceManager} 的替身。 */
    interface SceneBridge {

        /** 是否拿到场景 manager 与写方法。 */
        boolean load();

        /**
         * 写一次场景。
         *
         * @param value {@code PatSeld} 场景号
         * @return 车控回的 ApiResult 名字（{@code "SUCCEED"} 算成功）；调不通返回 null
         */
        String write(int value);
    }

    private final SceneBridge bridge;
    private volatile Boolean loaded;

    /** 生产构造：延迟到首次探测才反射（不在构造期碰系统服务）。 */
    public EcarxScenemodWriter(Context context) {
        this(new ReflectionBridge(context));
    }

    /** 包私有构造：注入假桥（单测用）。 */
    EcarxScenemodWriter(SceneBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public boolean isAvailable() {
        Boolean cached = loaded;
        if (cached != null) {
            return cached.booleanValue();
        }
        boolean ok = false;
        try {
            ok = bridge != null && bridge.load();
        } catch (Throwable ignored) {
            ok = false;
        }
        loaded = Boolean.valueOf(ok);
        return ok;
    }

    @Override
    public Result writeScene(int scene) {
        if (!isDriveScene(scene)) {
            return Result.fail(REASON_BAD_SCENE);
        }
        if (!isAvailable()) {
            return Result.fail(REASON_CHANNEL_CLOSED);
        }
        String apiResult;
        try {
            apiResult = bridge.write(scene);
        } catch (Throwable t) {
            AppLog.w(TAG, "写场景抛异常 scene=" + scene + " err=" + t.getClass().getSimpleName());
            return Result.fail(REASON_CALL_FAILED);
        }
        if ("SUCCEED".equals(apiResult)) {
            return Result.ok();
        }
        AppLog.w(TAG, "写场景被拒 scene=" + scene + " result=" + apiResult);
        return Result.fail(REASON_REJECTED);
    }

    /** 是否为本接口暴露的驾驶模式场景值。 */
    static boolean isDriveScene(int scene) {
        return scene == SCENE_NONE || scene == SCENE_ECO
                || scene == SCENE_KING || scene == SCENE_CUSTOM;
    }

    // ---- 生产反射桥 ----

    /**
     * 生产反射桥：ServiceManager → ECarXCarSetManager → ScenemodManager → CB_SCEMOD_SceneModSeld。
     *
     * <p>全 {@code try-catch Throwable}；任一步失败就把已经拿到的引用清掉、返回 false，
     * 不会带半残状态去调方法。
     */
    static final class ReflectionBridge implements SceneBridge {

        private final Context context;

        private Object scenemodManager;
        private Method selMethod;
        private boolean built;

        ReflectionBridge(Context context) {
            this.context = context != null ? context.getApplicationContext() : null;
        }

        @Override
        public boolean load() {
            if (built) {
                return scenemodManager != null && selMethod != null;
            }
            built = true;
            try {
                scenemodManager = buildScenemodManager();
                if (scenemodManager == null) {
                    return false;
                }
                selMethod = scenemodManager.getClass().getMethod(METHOD_SCENEMOD_SELD, int.class);
                return selMethod != null;
            } catch (Throwable t) {
                scenemodManager = null;
                selMethod = null;
                return false;
            }
        }

        /** 一步步拿场景 manager；任一步拿不到返回 null。 */
        private Object buildScenemodManager() throws Exception {
            if (context == null) {
                return null;
            }
            Class<?> smClass = Class.forName(CLS_SERVICE_MANAGER);
            Method getService = smClass.getMethod(METHOD_GET_SERVICE, String.class);
            Object binder = getService.invoke(null, SERVICE_NAME);
            if (binder == null) {
                return null;
            }
            Object setManager = buildSetManager(binder);
            if (setManager == null) {
                return null;
            }
            Method getScene = setManager.getClass().getMethod(METHOD_GET_SCENEMOD);
            return getScene.invoke(setManager);
        }

        /** 反射 {@code new ECarXCarSetManager(IBinder, Context, Handler)}。 */
        private Object buildSetManager(Object binder) throws Exception {
            Class<?> setCls = Class.forName(CLS_SET_MANAGER);
            Class<?> binderCls = Class.forName("android.os.IBinder");
            Constructor<?> ctor = setCls.getConstructor(binderCls, Context.class, Handler.class);
            Handler handler = new Handler(Looper.getMainLooper());
            return ctor.newInstance(binder, context, handler);
        }

        @Override
        public String write(int value) {
            if (scenemodManager == null || selMethod == null) {
                return null;
            }
            try {
                Object apiResult = selMethod.invoke(scenemodManager, Integer.valueOf(value));
                return apiResultName(apiResult);
            } catch (Throwable t) {
                return null;
            }
        }

        /**
         * 把回包 {@code ApiResult} 转成名字串。
         *
         * <p>它是枚举（{@code SUCCEED / FAILED / PARAM_ERROR / INVALID /
         * CARSIG_SERVICE_NOT_RUNNING}）；用 {@code name()} 而不是 {@code toString()}，
         * 以免 toString 被重写成本地化文案。拿不到名字时返回 null（调用方按失败处理）。
         */
        private static String apiResultName(Object apiResult) {
            if (apiResult == null) {
                return null;
            }
            if (apiResult instanceof Enum) {
                return ((Enum<?>) apiResult).name();
            }
            try {
                Method name = apiResult.getClass().getMethod("name");
                Object v = name.invoke(apiResult);
                return v instanceof String ? (String) v : apiResult.toString();
            } catch (Throwable t) {
                return apiResult.toString();
            }
        }
    }
}
