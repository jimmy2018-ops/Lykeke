package com.lykeke.launcher.pip;

import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.util.Log;
import android.view.Surface;

/**
 *
 * <p><b>它包住什么</b>：{@code DisplayManager#createVirtualDisplay}、
 * {@code VirtualDisplay#resize} / {@code setSurface} / {@code release}，
 * 以及「把目标应用起在那块屏上」的 {@code ActivityOptions#setLaunchDisplayId}。
 * 全工程碰 {@code android.hardware.display} 的<b>只有这一个类</b>
 * （与 {@code domain/OverlayWindowType} 收口窗口类型同一口径：
 * 平台分支只许有一处，加第九个浮窗时不会顺手抄第九遍）。
 *
 * <p><b>版本分档</b>：本类<b>不判版本</b>——{@code pip/VirtualDisplayTier} 是唯一判据，
 * 由 {@code pip/VirtualDisplayController} 先判死再进来。本类只负责「被调到的时候不出错」：
 * 建屏失败返回 false 并给出人话原因，不抛、不崩、不留半成品。
 *
 * <p><b>Surface 从哪来</b>：调用方（画面视图）用 {@link #attachSurface(Surface)} 把
 * 自己的 {@code SurfaceView#getHolder().getSurface()} 交进来；建屏之后再 attach 的，
 * 走 {@code VirtualDisplay#setSurface}（API 20 起）。这条顺序不能反——建屏时没有
 * surface，屏会建在一块空的合成目标上，之后 {@code setSurface} 才把画面接上。
 *
 * <p><b>释放</b>：{@code release()} 幂等。屏是系统级资源，忘了放它不会自己消失。
 */
public final class AndroidVirtualDisplayHost implements IVirtualDisplayHost {

    private static final String TAG = "VirtualDisplayHost";

    /** 虚拟屏标志：只放我们自己的内容，不与主屏镜像（镜像等于把整个桌面塞进卡片）。 */
    private static final int FLAGS = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;

    /**
     * 可信显示标志的位值：{@code VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10}。
     *
     * <p><b>为什么不写 {@code DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED}</b>：它是
     * {@code @SystemApi}，公开 SDK 的 {@code android.jar} 里<b>没有这个常量</b>
     * （compileSdk 34 下引用它会直接编译失败），且 {@code since=34}——本工程 minSdk 19，
     * 在 21~33 上这个位对系统没有意义。位值按平台定义的字面量写死在这儿，
     * 与 {@code domain/OverlayWindowType} 收口窗口类型同一口径：平台常量只许有一处。
     *
     * <p><b>它只由 {@link #resolveFlags(boolean)} 拼进 flags</b>，别处不许再出现。
     */
    private static final int FLAG_TRUSTED = 1 << 10;

    /**
     * 这一轮该用哪组 flags。
     *
     * <p><b>前置分支写在建屏之前，且默认走老路</b>：{@code hasTrustedDisplay} 为假时
     * 就退化成不建屏，也不因为「可能拿到」就硬塞 TRUSTED 位进去——
     * 后者会让没签名的包建屏时被系统直接拒掉，那才是真正的功能倒退。
     *
     * <p><b>拿到权限也只加一位</b>：presentation / own-content-only 那两位一个不动，
     * 本方法不做「可信屏就不用 own-content-only」这类推断，那属于平台语义，
     * 不由我们替它决定。
     *
     * @param hasTrustedDisplay {@code IPlatformProbe#hasTrustedDisplayPrivilege()} 的结论
     *                          （能力号 117，{@code ADD_TRUSTED_DISPLAY}）
     * @return 交给 {@code createVirtualDisplay} 的 flags，永不含未定义的位
     */
    static int resolveFlags(boolean hasTrustedDisplay) {
        return hasTrustedDisplay ? (FLAGS | FLAG_TRUSTED) : FLAGS;
    }

    private final DisplayManager displayManager;
    /** 启动他 App 的出口（UI 与平台的接缝，单测可替身）。 */
    private final AppLauncher launcher;
    /** 触摸注入的实现；null 表示本机没有注入路径，{@link #inject} 一律如实回 false。 */
    private final TouchInjector injector;
    /**
     *
     * <p>存成字段而不是每次建屏现问能力门：建屏是用户按下那一瞬的事，
     * 而权限授予在进程生命周期内不会变（撤销要重启本进程），现问只是多一条
     * 静态依赖，不会更准。构造期问也只是读一个已缓存的 boolean，不拖慢首屏。
     */
    private final boolean trustedDisplay;

    private VirtualDisplay display;
    private Surface surface;
    private int width;
    private int height;
    private String failureReason;

    /**
     * 把目标应用起在指定显示上的出口。
     *
     * <p>抽成接口的原因：{@code ActivityOptions#setLaunchDisplayId} 是 API 26 才有，
     * 而 {@code Context.startActivity(Intent, Bundle)} 要真 Context——两者在 JVM 单测里
     * 都造不出来。接口化之后「26 才有的那条分支」能被单测直接驱动。
     */
    public interface AppLauncher {
        /**
         * @param packageName 目标包名
         * @param displayId   虚拟屏的显示 id
         * @return true 表示已发出启动请求
         */
        boolean launch(String packageName, int displayId);
    }

    /**
     * @param displayManager 系统显示服务；null 时建屏一律失败（不崩）
     * @param launcher       启动他 App 的出口；null 时 {@code launchAppOnDisplay} 返回 false
     * @param injector       触摸注入实现；null 表示本机没有这条路（如实回 false，不假成功）
     */
    public AndroidVirtualDisplayHost(DisplayManager displayManager, AppLauncher launcher,
                                     TouchInjector injector) {
        this(displayManager, launcher, injector, false);
    }

    /**
     * @param displayManager      系统显示服务；null 时建屏一律失败（不崩）
     * @param launcher            启动他 App 的出口；null 时 {@code launchAppOnDisplay} 返回 false
     * @param injector            触摸注入实现；null 表示本机没有这条路（如实回 false，不假成功）
     * @param hasTrustedDisplay   本机是否放行 {@code ADD_TRUSTED_DISPLAY}（能力号 117）；
     */
    public AndroidVirtualDisplayHost(DisplayManager displayManager, AppLauncher launcher,
                                     TouchInjector injector, boolean hasTrustedDisplay) {
        this.displayManager = displayManager;
        this.launcher = launcher;
        this.injector = injector;
        this.trustedDisplay = hasTrustedDisplay;
    }

    /**
     * 交进画面视图的 Surface。
     *
     * <p>屏已经建好时立刻 {@code setSurface} 接上；还没建时先记下，等 {@link #create}
     * 用它建屏。两种顺序都要能走通——{@code SurfaceView} 的 surface 什么时候可用
     * 取决于窗口事务，调用方没法保证它先于建屏。
     *
     * @param newSurface 画面视图的 Surface；可为 null（表示视图已被销毁）
     */
    public void attachSurface(Surface newSurface) {
        this.surface = newSurface;
        if (display != null && canDrawOntoVirtualDisplay()) {
            try {
                display.setSurface(newSurface);
            } catch (RuntimeException e) {
                Log.w(TAG, "setSurface failed", e);
            }
        }
    }

    /**
     * 本机能不能对虚拟屏改 surface / 改尺寸。
     *
     * <p>{@code VirtualDisplay#setSurface} 是 API 20、{@code resize} 是 API 21；
     * 19~20 上这两步都做不了，所以门把它们整体置灰（见
     * {@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_VIRTUAL_DISPLAY}）。
     * 这里再问一次版本，是为了让「低版本进不来」这件事在静态上可见，
     * 而不是只靠调用方记得先过能力门。
     */
    private static boolean canDrawOntoVirtualDisplay() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP;
    }

    @Override
    public boolean create(String name, int w, int h) {
        if (displayManager == null) {
            failureReason = "本机拿不到显示服务，建不了虚拟屏";
            return false;
        }
        if (w <= 0 || h <= 0) {
            failureReason = "画面尺寸还没算出来，建不了虚拟屏";
            return false;
        }
        if (display != null) {
            return resize(w, h);
        }
        try {
            display = displayManager.createVirtualDisplay(name, w, h, densityDpi(), surface,
                    resolveFlags(trustedDisplay));
        } catch (RuntimeException e) {
            Log.w(TAG, "createVirtualDisplay threw", e);
            failureReason = "本机拒绝创建虚拟屏";
            display = null;
            return false;
        }
        if (display == null) {
            // createVirtualDisplay 在系统把虚拟屏裁掉 / 数量超限时返回 null 而不抛
            failureReason = "本机最多只能建这么多虚拟屏，请先关掉别的内嵌窗口";
            return false;
        }
        width = w;
        height = h;
        failureReason = null;
        return true;
    }

    /** 已建时改尺寸；{@code resize} 是 API 21 起的方法，本类只在门放行后才会被调到。 */
    private boolean resize(int w, int h) {
        if (!canDrawOntoVirtualDisplay()) {
            return false;
        }
        if (w == width && h == height) {
            return true;
        }
        try {
            display.resize(w, h, densityDpi());
            width = w;
            height = h;
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "resize failed", e);
            return false;
        }
    }

    @Override
    public boolean launchAppOnDisplay(String packageName) {
        if (launcher == null || display == null || packageName == null || packageName.isEmpty()) {
            return false;
        }
        return launcher.launch(packageName, display.getDisplay().getDisplayId());
    }

    @Override
    public boolean inject(int action, int x, int y) {
        if (injector == null || display == null) {
            return false;
        }
        return injector.inject(action, x, y, display.getDisplay().getDisplayId());
    }

    /**
     * 本机能不能把触摸送进内嵌画面。
     *
     * <p><b>必须让界面知道这件事</b>：建屏成功不等于能点。注入依赖
     * {@code INJECT_EVENTS}（signature 级），本工程不申请权限，所以绝大多数车机上
     * 这条是 false——界面据此写明「内嵌画面只能看，要操作请全屏打开」，而不是让
     * 用户对着画面点半天没反应。
     *
     * @return true 表示注入路径已就绪
     */
    public boolean canInjectTouch() {
        return injector != null && injector.isAvailable();
    }

    /**
     * 不能注入时的人话原因（能注入时为空串）。
     *
     * <p>由平台层给而不是界面自己编：具体原因只有它知道（拿不到
     * {@code IInputManager} 代理 / 权限被拒 / ROM 裁掉了注入入口）。
     * 界面负责展示，不替它解释。
     *
     * @return 非 null 字符串
     */
    public String injectUnavailableReason() {
        return injector == null ? "本机不支持把触摸注入到内嵌画面" : injector.unavailableReason();
    }

    @Override
    public boolean isActive() {
        return display != null;
    }

    @Override
    public String lastFailureReason() {
        return failureReason;
    }

    /**
     * 释放屏。幂等。
     *
     * <p>顺序：先断 surface 再 release。反过来会让合成端在屏已经被拆掉之后
     * 还收到一次 buffer 提交，个别 ROM 上会打一条 SurfaceFlinger 的 error 日志。
     */
    @Override
    public void release() {
        if (display == null) {
            surface = null;
            return;
        }
        VirtualDisplay doomed = display;
        display = null;
        width = 0;
        height = 0;
        surface = null;
        if (canDrawOntoVirtualDisplay()) {
            try {
                doomed.setSurface(null);
            } catch (RuntimeException e) {
                Log.w(TAG, "detach surface failed", e);
            }
        }
        try {
            doomed.release();
        } catch (RuntimeException e) {
            Log.w(TAG, "release failed", e);
        }
    }

    /** 虚拟屏的显示 id；未建屏时为 {@code -1}（{@code Display.INVALID_DISPLAY} 之外的哨兵）。 */
    public int displayId() {
        if (display == null) {
            return -1;
        }
        return display.getDisplay().getDisplayId();
    }

    /** 建的屏该用什么密度：取系统默认密度，让目标应用按车机习惯的档位排版。 */
    private int densityDpi() {
        return android.content.res.Resources.getSystem().getDisplayMetrics().densityDpi;
    }
}
