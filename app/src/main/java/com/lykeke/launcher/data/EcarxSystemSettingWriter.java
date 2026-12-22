package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.IDayNightSystemWriter;

/**
 * 820A 系统昼夜模式写入器（data 层）。
 *
 * <p>反射调 {@code ECarXCarSystemsettingManager.CB_DayNightMode(int)} 写昼夜模式到车控
 *
 * <p><b>反射链</b>：
 * <ol>
 *   <li>{@code ServiceManager.getService("ecarxcar_service")} → IBinder</li>
 *   <li>{@code ECarXCarSystemsettingManager.<init>(Context, IBinder)}</li>
 *   <li>{@code CB_DayNightMode(int mode)}</li>
 * </ol>
 *
 * <p><b>不 import 任何 ecarx.* 类</b>，全反射（防非 820A ClassNotFoundError）。
 * 所有步骤 catch Throwable；任一步失败静默返回 false，不崩、不影响应用内日夜切换。
 *
 * <p><b>能力门</b>：由 {@link com.lykeke.launcher.daynight.DayNightApplier} 判断
 * {@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_CAR_CONTROL} 后决定是否注入；
 * 本类本身不再重判。非 820A 机型永远不会收到本类实例，null writer 被跳过。
 *
 * <p><b>权限</b>：CB_DayNightMode 需 {@code WRITE_SECURE_SETTINGS}（系统签名）。
 * 非 820A 或无权限时 ServiceManager 返回 null binder / 方法抛异常，均被 catch 吞掉。
 */
public final class EcarxSystemSettingWriter implements IDayNightSystemWriter {

    static final String SERVICE_NAME = "ecarxcar_service";
    static final String CLS_SYSSETTING_MGR = "ecarx.car.hardware.vehicle.ECarXCarSystemsettingManager";
    static final String CLS_SERVICE_MANAGER = "android.os.ServiceManager";
    static final String METHOD_GET_SERVICE = "getService";
    static final String METHOD_CB_DAYNIGHT = "CB_DayNightMode";

    private final Context appContext;
    private Object manager;      // ECarXCarSystemsettingManager 实例
    private java.lang.reflect.Method cbDayNight;   // CB_DayNightMode(int)
    private boolean loaded;
    private boolean loadFailed;

    public EcarxSystemSettingWriter(Context context) {
        this.appContext = context != null ? context.getApplicationContext() : null;
    }

    @Override
    public boolean write(int mode) {
        if (!DayNightHelper.isValidMode(mode)) {
            return false;
        }
        if (!ensureLoaded()) {
            return false;
        }
        try {
            cbDayNight.invoke(manager, mode);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---- 延迟加载：首次 write() 才反射，避免应用启动时拿不到 binder 的竞争 ----

    private boolean ensureLoaded() {
        if (loaded) {
            return true;
        }
        if (loadFailed) {
            return false;
        }
        boolean ok = load();
        if (ok) {
            loaded = true;
        } else {
            loadFailed = true;
            manager = null;
            cbDayNight = null;
        }
        return ok;
    }

    private boolean load() {
        if (appContext == null) {
            return false;
        }
        try {
            // 1. 拿 IBinder
            Class<?> smClass = Class.forName(CLS_SERVICE_MANAGER);
            java.lang.reflect.Method getService = smClass.getMethod(METHOD_GET_SERVICE, String.class);
            Object binder = getService.invoke(null, SERVICE_NAME);
            if (binder == null) {
                return false;   // 服务未运行（非 820A 机型或服务未启动）
            }
            // 2. 构造 ECarXCarSystemsettingManager(Context, IBinder)
            Class<?> mgrClass = Class.forName(CLS_SYSSETTING_MGR);
            java.lang.reflect.Constructor<?> ctor =
                    mgrClass.getConstructor(Context.class, android.os.IBinder.class);
            manager = ctor.newInstance(appContext, binder);
            // 3. 拿 CB_DayNightMode(int)
            cbDayNight = mgrClass.getMethod(METHOD_CB_DAYNIGHT, int.class);
            return manager != null && cbDayNight != null;
        } catch (Throwable t) {
            return false;
        }
    }
}
