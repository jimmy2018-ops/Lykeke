package com.lykeke.launcher.drive;

import android.content.Context;

import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 驾驶模式控制器（P7）。
 *
 * <p>domain 层：只维护驾驶模式开关态、以及 {@link DriveModeListener} 派发；每次变更
 * 立即通过 {@link StorageRepository} 的 commit() 同步落盘（老车机熄火断电防护）。
 * 本类不 new View、不碰 WindowManager、不碰 SharedPreferences。
 *
 * <b>一行都没碰车控</b>——用户点「驾驶模式」以为改了车，其实只有本应用的动画变慢了。
 * 现在经 {@link DriveSceneWriter}（由 {@code domain/VehicleSignalSources} 工厂在能力门
 * {@code FEATURE_CAR_CONTROL} 判过后注入）往车机上真写场景模式：
 * 开 → {@code SCENE_ECO}（经济）、关 → {@code SCENE_NONE}。
 *
 * <p><b>写失败不伪造成功</b>：有通路但写不通时，本地开关<b>回滚不翻</b>（不落盘、不通知），
 * 原因记在 {@link #lastError()} 交界面提示。
 * <b>无通路不退化</b>：非 820A 拿到 {@link DriveSceneWriter#UNAVAILABLE}，
 */
public class DriveModeController {

    /** 落盘 key：驾驶模式开关。 */
    public static final String KEY_DRIVE_MODE = "drive_mode_enabled";

    private static volatile DriveModeController instance;

    private final StorageRepository storage;
    private final List<DriveModeListener> listeners = new CopyOnWriteArrayList<DriveModeListener>();

    private volatile DriveSceneWriter sceneWriter = DriveSceneWriter.UNAVAILABLE;

    /** 上一次写失败的人话原因；写成功或无车控通路时为 null。 */
    private volatile String lastError;

    private volatile boolean driveMode;

    public DriveModeController(StorageRepository storage) {
        this.storage = storage;
        this.driveMode = storage != null && storage.getBoolean(KEY_DRIVE_MODE, false);
        // 下次上电第一帧就该是关动画的状态，不能等用户再进一次设置页。
        applyBehavior(this.driveMode);
    }

    /** 进程内单例。 */
    public static DriveModeController getInstance(StorageRepository storage) {
        if (instance == null) {
            synchronized (DriveModeController.class) {
                if (instance == null) {
                    instance = new DriveModeController(storage);
                }
            }
        }
        return instance;
    }

    /** 从 Context 自取 storage 的单例入口，供系统实例化组件使用。 */
    public static DriveModeController getInstance(Context context) {
        if (instance == null) {
            synchronized (DriveModeController.class) {
                if (instance == null) {
                    StorageRepository storage = context != null
                            ? StorageRepository.getInstance(context) : null;
                    DriveModeController created = new DriveModeController(storage);
                    // 非 820A 拿到 UNAVAILABLE（恒不可用），退化为纯本地语义。
                    if (context != null) {
                        created.setSceneWriter(VehicleSignalSources.getInstance(context)
                                .driveSceneWriter());
                    }
                    instance = created;
                }
            }
        }
        return instance;
    }

    /**
     *
     * <p>只允许经 {@code domain/VehicleSignalSources} 工厂注入；传 null 视为
     * {@link DriveSceneWriter#UNAVAILABLE}（不假装有通路）。
     *
     * @param writer 写通路；null 等价于不可用
     */
    public void setSceneWriter(DriveSceneWriter writer) {
        this.sceneWriter = writer != null ? writer : DriveSceneWriter.UNAVAILABLE;
    }

    /** 当前注上的写通路（供测试/探测读，不对外界面）。 */
    public DriveSceneWriter sceneWriter() {
        return sceneWriter;
    }

    /**
     * 上一次驾驶模式切换失败的原因（人话）。
     *
     * <p>无车控通路时走纯本地语义，不属于失败，此方法返回 null。
     *
     * @return 失败原因；无失败为 null
     */
    public String lastError() {
        return lastError;
    }

    // ---------------- 状态读写 ----------------

    /** 开启驾驶模式。已开启时返回 false（无变化，不重复派发）。 */
    public boolean enable() {
        return setDriveMode(true);
    }

    /** 关闭驾驶模式。已关闭时返回 false。 */
    public boolean disable() {
        return setDriveMode(false);
    }

    /** 驾驶模式当前是否开启（读口）。 */
    public boolean isEnabled() {
        return driveMode;
    }

    // ---------------- 监听 ----------------

    /** 注册监听，新注册者立刻拿到当前态（与 IWallpaperController 一致）。 */
    public void addListener(DriveModeListener l) {
        if (l == null) {
            return;
        }
        if (!listeners.contains(l)) {
            listeners.add(l);
        }
        l.onDriveModeChanged(driveMode);
    }

    public void removeListener(DriveModeListener l) {
        listeners.remove(l);
    }

    // ---------------- 内部实现 ----------------

    private synchronized boolean setDriveMode(boolean on) {
        if (driveMode == on) {
            return false;
        }
        if (!writeScene(on)) {
            return false;
        }
        lastError = null;
        driveMode = on;
        if (storage != null) {
            storage.putBoolean(KEY_DRIVE_MODE, on);
        }
        applyBehavior(on);
        notifyListeners();
        return true;
    }

    /**
     *
     * <p><b>无通路不等失败</b>：{@code writer.isAvailable()} 为假（非 820A / 服务未起来）
     * 时返回 true，让本地开关照旧工作（原有纯本地语义，不退化、不报错）。
     * <b>有通路必须写</b>：写不通就返回 false 并在 {@link #lastError} 记下原因，
     * 调用方据此回滚开关。
     *
     * @param on 驾驶模式是否要开
     * @return true 表示可以翻本地态（无通路 或 车控真回 SUCCEED）；false 表示写车控失败
     */
    private boolean writeScene(boolean on) {
        DriveSceneWriter writer = sceneWriter;
        boolean available = false;
        try {
            available = writer != null && writer.isAvailable();
        } catch (Throwable t) {
            available = false;
        }
        if (!available) {
            return true;    // 纯本地语义（非 820A）：照旧不报错
        }
        DriveSceneWriter.Result result;
        try {
            result = writer.writeScene(on
                    ? DriveSceneWriter.SCENE_ECO : DriveSceneWriter.SCENE_NONE);
        } catch (Throwable t) {
            result = DriveSceneWriter.Result.fail(DriveSceneWriter.REASON_CALL_FAILED);
        }
        if (result == null || !result.isOk()) {
            lastError = result != null && result.reason() != null
                    ? result.reason() : DriveSceneWriter.REASON_CALL_FAILED;
            return false;
        }
        return true;
    }

    /**
     *
     * <p><b>为什么单独一个方法、两处都调</b>：读到旧值与用户刚改，必须走同一条落点，
     * 否则「上次熄火时开着」这一档只有一半生效。改一处忘一处正是本页此前的病灶。
     *
     * <p><b>本机真做得到的那一条</b>：关闭动画。动效总闸 {@code motion/MotionGate}
     * 提供进程内收口口，20 多处动效调用点都读它，本类只负责在开关变化时翻它。
     * 亮度与抽屉两条本机做不到（无亮度信号源 / 无全局抽屉锁），页面上已如实写明。
     *
     * @param on 驾驶模式是否开启
     */
    private static void applyBehavior(boolean on) {
        MotionGate.setBusinessCeilingOff(on);
    }

    private void notifyListeners() {
        boolean snapshot = driveMode;
        for (int i = 0; i < listeners.size(); i++) {
            DriveModeListener l = listeners.get(i);
            if (l != null) {
                l.onDriveModeChanged(snapshot);
            }
        }
    }

    /** 驾驶模式变化监听。 */
    public interface DriveModeListener {
        void onDriveModeChanged(boolean driveMode);
    }
}
