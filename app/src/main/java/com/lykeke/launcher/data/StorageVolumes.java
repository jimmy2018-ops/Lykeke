package com.lykeke.launcher.data;

import android.content.Context;

import java.util.List;

/**
 * 存储卷门面（data 层）：卷发现 + 插拔监听，两件事只在这里收口。
 *
 * <p><b>它替上层收口哪几件事</b>：
 * <ol>
 *   <li><b>卷发现</b>：{@link StorageRoots#discover}——API 24+ 走 {@code StorageManager}
 *       的 {@code getStorageVolumes()}，API 19~23 走 {@code Environment} + 应用私有目录 +
 *       {@code /proc/mounts}；</li>
 *   <li><b>插拔监听</b>：{@link StorageEvents} 的 8 条广播，动态注册、按版本带 {@code file} scheme。</li>
 * </ol>
 *
 * <p><b>为什么扫盘器不自己碰这些</b>：{@code android.os.storage.*} 与
 * {@code registerReceiver} 都属于平台适配，放进业务层会让那条链路在 JVM 上无法单测。
 * 本类只回答「卷在哪 / 什么时候变了」，遍历与去重仍在业务层。
 *
 * <p><b>线程</b>：{@link #storageRoots()} 会读 {@code /proc/mounts} 并探目录，
 * <b>必须在后台线程调用</b>；{@link #startWatch} / {@link #stopWatch} 在主线程调，
 * 回调也在主线程（本类不切线程）。
 */
public final class StorageVolumes {

    private final Context app;
    private final int sdkInt;
    private StorageEvents.Handle handle;

    /**
     * @param context 任意 Context；内部只留应用上下文
     * @param sdkInt  系统版本号，由调用方从能力门（{@code CapabilityGate}）取
     */
    public StorageVolumes(Context context, int sdkInt) {
        Context appContext = context == null ? null : context.getApplicationContext();
        this.app = appContext != null ? appContext : context;
        this.sdkInt = sdkInt;
    }

    /**
     * 当前可读的存储根（内置存储 + 全部已挂载外部卷）。
     *
     * <p>会读 {@code /proc/mounts} 并做 {@code File} 探测，<b>只能在后台线程调</b>。
     *
     * @return 绝对目录表；没有任何可读卷时为空表，永不为 null
     */
    public List<String> storageRoots() {
        if (app == null) {
            return new java.util.ArrayList<String>();
        }
        try {
            return StorageRoots.discover(app, sdkInt);
        } catch (RuntimeException ignored) {
            return new java.util.ArrayList<String>();
        }
    }

    /**
     * 开始监听插拔；重复调用先停后起。
     *
     * @param listener 回调（主线程）；为 null 等价于 {@link #stopWatch()}
     * @return true 表示注册成功
     */
    public boolean startWatch(StorageEvents.Listener listener) {
        stopWatch();
        if (app == null || listener == null) {
            return false;
        }
        handle = StorageEvents.start(app, sdkInt, listener);
        return handle != null;
    }

    /** 停止监听；未在监听时无副作用。 */
    public void stopWatch() {
        StorageEvents.Handle current = handle;
        handle = null;
        StorageEvents.stop(app, current);
    }
}
