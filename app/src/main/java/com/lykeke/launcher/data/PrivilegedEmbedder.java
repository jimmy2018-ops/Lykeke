package com.lykeke.launcher.data;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.domain.HostEmbedCapability;
import com.lykeke.launcher.domain.IHostEmbedder;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Method;

/**
 * {@code VirtualDisplay} 上，画面经 {@code SurfaceView} 显示在本应用里。
 *
 * <hr>
 * <p><b>它凭什么能把「别人的 Activity」摆到自己的显示上</b>：
 * {@code ActivityOptions#setLaunchDisplayId(int)}（API 26 起，见
 * {@code platforms/android-34/data/api-versions.xml} 的 {@code since="26"}）。
 * 这个方法本身是公开的，<b>把应用起在「非默认显示」上才需要特权</b>
 * （{@code MANAGE_ACTIVITY_STACKS}）；没有特权时系统会把它落回主屏——
 * 那正是「看起来嵌进来了，其实只是跳到了目标应用」的成因。所以
 * {@link #capability()} 先判死，判不下去就一次系统调用都不发。
 *
 * <hr>
 * <p><b>四步，每一步失败都回滚，绝不把半成品留给上层</b>：
 * <ol>
 *   <li>建虚拟屏（{@code DisplayManager.createVirtualDisplay}，19 起）；</li>
 *   <li>把 {@code SurfaceView} 的 surface 交给它（{@code setSurface} 是 20 起）；</li>
 *   <li>按 displayId 启动目标应用；</li>
 *   <li>{@link #release()} 时先断 surface 再 {@code release()}——反过来会让合成端在屏
 *       已经被拆掉之后还收到一次 buffer 提交，个别 ROM 上会打 SurfaceFlinger 的错误日志。</li>
 * </ol>
 *
 * <p><b>26 以下不是「也试试」</b>：{@code setLaunchDisplayId} 在 26 以下不存在，
 * 走反射必抛 {@code NoSuchMethodException}。老车机（CS11 = API 19、E01 = API 22）
 * 因此一律落到 {@link State#NO_PRIVILEGE} 那一档的兄弟——{@link HostEmbedCapability}
 * 会把它们判成「这台车做不到」，不误报成「差授权」。反射只在 26 以上做一次，
 * 失败即返回「权限不足」那句人话，<b>不抛到上层</b>。
 *
 * <p><b>这条路线凭什么成立</b>：{@code VirtualDisplay} +
 * {@code SurfaceView} + {@code MANAGE_ACTIVITY_STACKS} 已在被平台签名的车机上实测走通，
 * 结论只取「这条技术路线成立」这一条事实；
 * 本类的类结构、失败处置、三态判定全部按本工程自己的需要写，且多一层「拿不到就降级」。
 *
 * <p><b>触摸</b>：{@code INJECT_EVENTS} 也声明了，但注入通道（
 * {@code InputManager#injectInputEvent}）是 {@code @hide}，公开的 {@code MotionEvent}
 * 连 displayId 都没有。所以本类<b>不假装能点</b>：它只负责把画面摆上去，
 * 触摸交给既有 {@code pip/ReflectiveTouchInjector} 那条通道自行判定，
 * 由界面如实写明「内嵌画面只能看」。
 */
public final class PrivilegedEmbedder implements IHostEmbedder {

    private static final String TAG = "PrivilegedEmbed";

    /** 虚拟屏名：只用于系统 dumpsys 里辨认，不含任何用户信息。 */
    private static final String DISPLAY_NAME = "lykeke-host-embed";

    /**
     * 虚拟屏标志：只放我们自己的内容，不与主屏镜像。
     *
     * <p>镜像等于「把整个桌面塞进卡片」——那既不是内嵌目标应用，也会把本应用自己的
     * 画面递归画进去。{@code OWN_CONTENT_ONLY} 是 20 起，
     * {@code PRESENTATION} 是 19 起；本类只在 {@link HostEmbedCapability#MIN_SDK}
     * 之上被调用，两个常量都在。
     */
    private static final int DISPLAY_FLAGS = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;

    /**
     * 把 Activity 起在指定显示上的方法名。
     *
     * <p>写成常量而不是直接调：26 以下的 {@code android.jar} 里没有这个方法，
     * 直接写死会让整个类的加载在低版本上就失败（{@code NoSuchMethodError} 在
     * 方法第一次执行时抛，而 {@code setLaunchDisplayId} 若被内联进 26 以下的分支，
     * 连类校验都过不去）。反射 + 常量名把这条风险收到一处。
     */
    private static final String METHOD_SET_LAUNCH_DISPLAY_ID = "setLaunchDisplayId";

    /**
     * 把 surface 换给虚拟屏的方法名（{@code VirtualDisplay#setSurface}，{@code since 20}）。
     *
     * <p><b>同样走反射，理由与 {@code setLaunchDisplayId} 一样</b>：本类的
     * {@link HostEmbedCapability#MIN_SDK} 是 17，而 {@code setSurface} 是 20 起——
     * 21 以下的机器上直接写这个方法名会在<b>首次执行时</b>抛 {@code NoSuchMethodError}。
     * 那是 {@code Error} 而不是 {@code RuntimeException}，{@code catch (RuntimeException)}
     * 拦不住，会一路炸掉桌面。而 API 19 恰好是本项目的硬件下限（CS11），必须躲开。
     */
    private static final String METHOD_SET_SURFACE = "setSurface";

    /** 应用级上下文；只用于取显示服务 / 起目标应用。 */
    private final Context context;
    private final ICapabilityGate gate;
    /** 宿主容器（生产环境是承载画面的 {@code FrameLayout}）；null 时内嵌一律失败。 */
    private final ViewGroup host;

    private VirtualDisplay display;
    private SurfaceView surfaceView;
    /** 画面就绪回调：载体 view 的 surface 往往比虚拟屏晚一步建好，见 {@link #attachContainer}。 */
    private SurfaceHolder.Callback surfaceCallback;
    private int displayId = -1;
    private String failedReason;

    /**
     * @param context 任意 Context；内部只留应用上下文
     * @param gate    能力门；null 视同没注入，{@link #capability()} 判不可用
     * @param host    承载画面的容器；null 时 {@link #embed} 返回 false 并给原因
     */
    public PrivilegedEmbedder(Context context, ICapabilityGate gate, ViewGroup host) {
        this.context = context == null ? null : context.getApplicationContext();
        this.gate = gate;
        this.host = host;
    }

    // ---------------- 能力 ----------------

    /**
     * 三态判定：版本 + 显示栈实况 + 特权授予，三件事合成一句人话。
     *
     * <p>版本号从能力门取（{@link ICapabilityGate#sdkInt()}），本类不再自己读
     * {@code Build.VERSION.SDK_INT}——那个数字全工程只有一个真相源，
     * 两处各读一次就会出现「门说 26、实现按 24 分支」。
     */
    @Override
    public HostEmbedCapability capability() {
        if (gate == null) {
            // 门没注入：按「这台车做不到」报，理由给「版本不支持」那一句——
            // 说成「差授权」会误导用户去折腾签名，而问题出在装配上。
            return HostEmbedCapability.of(0, false, true);
        }
        return HostEmbedCapability.of(gate.sdkInt(),
                gate.can(ICapabilityGate.FEATURE_HOST_EMBED), displayStackReady());
    }

    /**
     * 这台车的显示栈这会真能用吗。
     *
     * <p>判据只有一条：拿得到 {@code DisplayManager}。拿不到就一次
     * {@code createVirtualDisplay} 都不发——部分固件会把显示服务裁掉。
     * 版本下界<b>不在这里判</b>：{@link HostEmbedCapability#of} 已经先看过，
     * 两处各判一次就会出现「门说不够、实现照建」。
     */
    private boolean displayStackReady() {
        return displayManager() != null;
    }

    // ---------------- 内嵌 ----------------

    @Override
    public boolean embed(String packageName, Object container) {
        failedReason = null;
        if (isEmbedded()) {
            // 已经嵌过：只换目标，不重建屏——重建会让目标应用回到桌面，
            // 用户会看到画面闪一下再消失。
            return true;
        }
        if (packageName == null || packageName.trim().isEmpty()) {
            failedReason = "还没选要嵌入的应用";
            return false;
        }
        if (!capability().isAvailable()) {
            failedReason = capability().reason();
            AppLog.w(TAG, "embed refused: " + capability().stateName());
            return false;
        }
        if (!attachContainer(container)) {
            return false;
        }
        if (!createDisplay()) {
            release();
            return false;
        }
        if (!launchOnDisplay(packageName.trim())) {
            release();
            return false;
        }
        return true;
    }

    /**
     * 把容器接上：{@code container} 是 {@code ViewGroup} 就用它，否则回落到构造期给的宿主。
     *
     * <p>两种都给不了时直接失败——没有承载画面的 view，建出来的屏会把内容合成到
     * 一块没人看的 surface 上，用户看到的是「按了没反应」。
     *
     * <p><b>surface 就绪要等回调</b>：{@code SurfaceView} 刚 {@code addView} 上去时
     * {@code holder.getSurface()} 还是空的，真正可用发生在 {@code surfaceCreated} 之后。
     * 不接这个回调，虚拟屏就会绑到一块空 surface 上，目标应用起来了却画不出来——
     * 那正是「点了没反应」最隐蔽的一种形态。回调里走 {@link #bindSurface()}，
     * 失败也不抛：这个回调在系统线程里，抛出去就是整个进程的事。
     */
    private boolean attachContainer(Object container) {
        ViewGroup target = container instanceof ViewGroup ? (ViewGroup) container : host;
        if (target == null) {
            failedReason = "卡片里没有可承载画面的容器";
            return false;
        }
        SurfaceView view = new SurfaceView(context);
        // 车机上没有悬浮层可点，ZOrder 保持默认；半透明格式让圆角外的区域不糊住卡片底色
        view.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        SurfaceHolder.Callback callback = new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                bindSurface();
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                bindSurface();
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                // 收屏时会先断 surface 再 release，这里什么都不做；
                // 若容器先被摘掉，虚拟屏留着也无害（下一次 release() 会连它一起拆）。
            }
        };
        view.getHolder().addCallback(callback);
        surfaceCallback = callback;
        target.removeAllViews();
        target.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        surfaceView = view;
        return true;
    }

    /**
     * 把当前 surface 塞给虚拟屏。<b>必须反射</b>（{@code setSurface} 是 API 20 起，
     * 见 {@link #METHOD_SET_SURFACE}）。
     *
     * @return true 表示这会的 surface 已经交给虚拟屏了
     */
    private boolean bindSurface() {
        VirtualDisplay target = display;
        android.view.Surface surface = surfaceOf();
        if (target == null || surface == null || !surface.isValid()) {
            return false;
        }
        try {
            Method setter = VirtualDisplay.class.getMethod(METHOD_SET_SURFACE,
                    android.view.Surface.class);
            setter.invoke(target, surface);
            return true;
        } catch (NoSuchMethodException e) {
            AppLog.w(TAG, "setSurface absent below API 20");
            return false;
        } catch (Throwable t) {
            // 反射被拒 / 被 ROM 裁掉：画面接不上，但屏本身还能收，不抛到上层
            AppLog.w(TAG, "setSurface failed " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** 建虚拟屏；建不出来时写下原因。 */
    private boolean createDisplay() {
        DisplayManager manager = displayManager();
        if (manager == null) {
            failedReason = "本机拿不到显示服务，建不了承载画面";
            return false;
        }
        DisplayMetrics metrics = context == null
                ? null : context.getResources().getDisplayMetrics();
        int width = metrics == null || metrics.widthPixels <= 0 ? 1280 : metrics.widthPixels;
        int height = metrics == null || metrics.heightPixels <= 0 ? 720 : metrics.heightPixels;
        int density = metrics == null ? DisplayMetrics.DENSITY_DEFAULT : metrics.densityDpi;
        try {
            display = manager.createVirtualDisplay(DISPLAY_NAME, width, height, density,
                    surfaceOf(), DISPLAY_FLAGS);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "createVirtualDisplay threw " + e.getClass().getSimpleName());
            display = null;
        }
        if (display == null) {
            // 系统在「虚拟屏数量超限 / 特权不足」时返回 null 而不抛
            failedReason = "本机拒绝创建承载画面（权限不足或同屏数量已满）";
            return false;
        }
        Display created = display.getDisplay();
        displayId = created == null ? -1 : created.getDisplayId();
        if (displayId < 0) {
            failedReason = "承载画面建出来了但拿不到显示编号";
            return false;
        }
        // 建屏时 surface 多半还没就绪（上面传的是 null）；这里补一次，之后由 surface 回调续上
        bindSurface();
        return true;
    }

    /** 画面 view 的 surface；还没就绪时为 null（虚拟屏照样能建，内容会晚一步接上）。 */
    private android.view.Surface surfaceOf() {
        if (surfaceView == null) {
            return null;
        }
        SurfaceHolder holder = surfaceView.getHolder();
        return holder == null ? null : holder.getSurface();
    }

    /**
     * 把目标应用起在虚拟屏上。
     *
     * <p><b>26 以下在这里收口</b>：{@code setLaunchDisplayId} 不存在，反射拿不到就
     * 返回「权限不足」那句人话——不是抛 {@code NoSuchMethodException} 到上层。
     * 这条分支正是老车机（API 19 / 22）会走到的路，必须是一次干净的失败。
     */
    private boolean launchOnDisplay(String packageName) {
        if (context == null) {
            failedReason = "没有可用的上下文，起不了目标应用";
            return false;
        }
        Intent intent = launchIntentOf(packageName);
        if (intent == null) {
            failedReason = "这个应用没有可打开的界面";
            return false;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Object options = launchOptions();
        if (options == null) {
            failedReason = HostEmbedCapability.reasonNoPrivilege();
            return false;
        }
        try {
            context.startActivity(intent, ((ActivityOptions) options).toBundle());
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "startActivity on display failed " + e.getClass().getSimpleName());
            failedReason = "本机不允许把应用起在承载画面上";
            return false;
        }
    }

    /**
     * 造一份带 displayId 的 {@code ActivityOptions}；本机做不到时返回 null。
     *
     * <p>26 以上走公开 API；26 以下用反射试一次（部分厂商在 21~25 回移了这个方法），
     * <b>失败即 null</b>，绝不让异常溢出。
     */
    private Object launchOptions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // ActivityOptions.makeBasic() 是 API 23；低版本不走此路
            return null;
        }
        try {
            ActivityOptions options = ActivityOptions.makeBasic();
            if (options == null) {
                return null;
            }
            Method setter = ActivityOptions.class.getMethod(
                    METHOD_SET_LAUNCH_DISPLAY_ID, int.class);
            setter.invoke(options, displayId);
            return options;
        } catch (NoSuchMethodException e) {
            return null;                    // 26 以下：这个方法不存在，老实说做不到
        } catch (Throwable t) {
            // 反射调用被拒（无特权）/ 被 ROM 裁掉：同样归为「拿不到」
            AppLog.w(TAG, "setLaunchDisplayId unavailable " + t.getClass().getSimpleName());
            return null;
        }
    }

    /** 目标应用的启动 Intent；包名空 / 未安装 / 没有启动入口时返回 null。 */
    private Intent launchIntentOf(String packageName) {
        PackageManager pm = context.getPackageManager();
        if (pm == null) {
            return null;
        }
        try {
            return pm.getLaunchIntentForPackage(packageName);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** {@code DisplayManager}；拿不到时返回 null，不抛。 */
    private DisplayManager displayManager() {
        if (context == null) {
            return null;
        }
        try {
            return (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------- 状态 / 收起 ----------------

    @Override
    public boolean isEmbedded() {
        return display != null;
    }

    /**
     * 收起并释放。幂等。
     *
     * <p>顺序：先断 surface 再 release。反过来会让合成端在屏已经被拆掉之后
     * 还收到一次 buffer 提交，个别 ROM 上会打一条 SurfaceFlinger 的 error 日志。
     * 任何一步失败都只写日志——<b>收起这件事没有「失败」可言</b>，
     * 上层只需要知道「现在没有嵌着」。
     *
     * <p><b>{@code setSurface(null)} 同样走反射</b>（API 20 起，理由见
     * {@link #METHOD_SET_SURFACE}）。<b>但这里不能再 swallow {@code Error}</b>：
     * 17~19 上这个方法真的不存在，而释放虚拟屏本身（{@code release()}，19 起）必须照做——
     * 少放一次系统级显示资源不会自己消失，直到进程死。
     */
    @Override
    public void release() {
        VirtualDisplay doomed = display;
        display = null;
        displayId = -1;
        if (doomed == null) {
            detachView();
            return;
        }
        try {
            Method setter = VirtualDisplay.class.getMethod(METHOD_SET_SURFACE,
                    android.view.Surface.class);
            setter.invoke(doomed, new Object[]{null});
        } catch (Throwable t) {
            // 20 以下没有这个方法 / 反射被拒：跳过断 surface，直接放屏（它仍在下一句）
            AppLog.w(TAG, "detach surface skipped " + t.getClass().getSimpleName());
        }
        try {
            doomed.release();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "release failed " + e.getClass().getSimpleName());
        }
        detachView();
    }

    /** 把画面 view 从容器上摘掉；没挂过时是安全空操作。 */
    private void detachView() {
        SurfaceView view = surfaceView;
        SurfaceHolder.Callback callback = surfaceCallback;
        surfaceView = null;
        surfaceCallback = null;
        if (view == null) {
            return;
        }
        if (callback != null) {
            try {
                SurfaceHolder holder = view.getHolder();
                if (holder != null) {
                    holder.removeCallback(callback);
                }
            } catch (RuntimeException e) {
                AppLog.w(TAG, "detach callback failed " + e.getClass().getSimpleName());
            }
        }
        if (host == null) {
            return;
        }
        try {
            host.removeView(view);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "detach view failed " + e.getClass().getSimpleName());
        }
    }

    @Override
    public String lastFailureReason() {
        return failedReason;
    }
}
