package com.lykeke.launcher.pip;

import android.util.Log;
import android.view.MotionEvent;

import java.lang.reflect.Method;

/**
 *
 * <p><b>这条路为什么可能走不通，且必须如实说</b>：把触摸送进「别的应用在虚拟屏上的窗口」
 * 只有一条路——{@code InputManager#injectInputEvent(MotionEvent, int)}。它是
 * <b>{@code @hide}</b>（{@code android.jar} 里查不到，只能反射），且要
 * {@code INJECT_EVENTS} 权限，那是 {@code signature|privileged} 级。
 * 本工程<b>不申请任何新权限</b>（manifest 零 diff 红线），所以即使在装了平台签名的车上，
 * 只要 ROM 没把这条权限单独授给本包名，注入依然不通。
 *
 * <p><b>因此本类的正确行为是「拿不到就说拿不到」</b>：
 * {@link #isAvailable()} 在第一次尝试反射时判死，{@link #unavailableReason()} 给一句
 * 能贴到界面上的话。绝不做「返回 true 但什么都没发生」那种假成功——
 * 用户点一下不响，比界面上写着「本机不能注入触摸」糟糕得多。
 *
 * <p><b>触摸事件怎么构造</b>：{@code MotionEvent.obtain(...)} 的公开重载都不带
 * displayId，{@code MotionEvent#setDisplayId} 也不在公开 SDK 里。也就是说
 * 即便 {@code injectInputEvent} 反射成功，事件也<b>只能落到默认显示</b>——
 * 这是这条路在公开 API 上的硬限制，写在这里以免后人误以为「注进去就等于落到虚拟屏」。
 * 真要让点击落到内嵌画面上，需要的是厂商接口（按 displayId 注入），不是改几行反射。
 */
public final class ReflectiveTouchInjector implements TouchInjector {

    private static final String TAG = "TouchInjector";

    /** 平台的动作常量（{@code MotionEvent.ACTION_*}），本层只在注入时翻一次。 */
    private static final int PLATFORM_ACTION_DOWN = 0;
    private static final int PLATFORM_ACTION_UP = 1;
    private static final int PLATFORM_ACTION_MOVE = 2;

    private static final String REASON_NO_METHOD = "本机不支持把触摸注入到内嵌画面";
    private static final String REASON_REJECTED = "本机没有开放触摸注入权限，内嵌画面只能看不能点";

    /** 反射查到的注入目标；null 表示不可用。 */
    private static Method injectMethod;

    /** 与 {@link #injectMethod} 配对的 {@code IInputManager} 代理；两者同生同灭。 */
    private static Object inputManager;

    /** 已经查过一次（无论成不成，不重复查——触摸是热路径）。 */
    private static boolean resolved;

    /** 不可用时的那句人话。 */
    private static String reason;

    /** 注入方法是否已就绪（静态缓存，全进程一次）。 */
    @Override
    public boolean isAvailable() {
        resolve();
        return injectMethod != null;
    }

    @Override
    public String unavailableReason() {
        resolve();
        return injectMethod == null ? reason : "";
    }

    /**
     * 注入一次触摸。
     *
     * <p>返回 false 的三种情形都必须被调用方当成「这次没点成」：
     * 方法没拿到、构造事件失败、系统拒绝。没有任何一种可以被当成成功。
     *
     * <p>{@code displayId} 参数<b>本类用不上</b>（见类注释的最后一段），
     * 保留它是因为契约要求调用方明确说清「注给谁」——将来换成厂商接口时，
     * 这个参数就是那一层要用的东西。
     */
    @Override
    public boolean inject(int action, int x, int y, int displayId) {
        resolve();
        Method method = injectMethod;
        Object manager = inputManager;
        if (method == null || manager == null) {
            return false;
        }
        int platformAction = toPlatformAction(action);
        if (platformAction < 0) {
            return false;
        }
        MotionEvent event = obtain(platformAction, x, y);
        if (event == null) {
            return false;
        }
        try {
            method.invoke(manager, event, 0 /* INJECT_INPUT_EVENT_MODE_ASYNC */);
            return true;
        } catch (Throwable t) {
            // 权限被拒 / ROM 改了签名 / 代理被回收：一律按「注不进去」处理，且从此判死
            Log.w(TAG, "inject failed", t);
            markUnavailable(REASON_REJECTED);
            return false;
        } finally {
            event.recycle();
        }
    }

    /** 按平台动作常量造一个事件；失败返回 null（不抛）。 */
    private static MotionEvent obtain(int platformAction, int x, int y) {
        long now = android.os.SystemClock.uptimeMillis();
        try {
            // 六参重载：downTime / eventTime / action / x / y / metaState。
            // 没有 displayId 参数——这正是类注释最后一段说的那个硬限制。
            return MotionEvent.obtain(now, now, platformAction, x, y, 0);
        } catch (RuntimeException e) {
            Log.w(TAG, "obtain failed", e);
            return null;
        }
    }

    /** 本层三档动作 → 平台常量；未知动作返回 -1。 */
    private static int toPlatformAction(int action) {
        switch (action) {
            case IVirtualDisplayController.ACTION_DOWN:
                return PLATFORM_ACTION_DOWN;
            case IVirtualDisplayController.ACTION_UP:
                return PLATFORM_ACTION_UP;
            case IVirtualDisplayController.ACTION_MOVE:
                return PLATFORM_ACTION_MOVE;
            default:
                return -1;
        }
    }

    /**
     * 反射查 {@code IInputManager#injectInputEvent}。
     *
     * <p>只查一次并缓存结论：这条路的结果不会在进程存活期间改变。
     */
    private static synchronized void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        Object manager = serviceManagerBinder();
        if (manager == null) {
            markUnavailable(REASON_NO_METHOD);
            return;
        }
        try {
            Method method = manager.getClass().getMethod(
                    "injectInputEvent", MotionEvent.class, int.class);
            method.setAccessible(true);
            injectMethod = method;
            inputManager = manager;
            reason = "";
        } catch (Throwable t) {
            Log.w(TAG, "injectInputEvent not available", t);
            markUnavailable(REASON_NO_METHOD);
        }
    }

    /** 共享一个不可用结论：一旦判死就不再变（避免「这次不行下次又试」的抖动）。 */
    private static void markUnavailable(String why) {
        injectMethod = null;
        inputManager = null;
        reason = why;
    }

    /**
     * 取 {@code IInputManager} 代理；拿不到返回 null。
     *
     * <p>走 {@code ServiceManager.getService("input")} + {@code IInputManager.Stub.asInterface}：
     * 老 ROM 上 {@code INPUT_SERVICE} 可能被裁掉，也可能改过签名——
     * 两条都由反射失败兜住，不抛到调用方。
     */
    private static Object serviceManagerBinder() {
        try {
            Class<?> serviceManager = Class.forName("android.os.ServiceManager");
            Method getService = serviceManager.getDeclaredMethod("getService", String.class);
            getService.setAccessible(true);
            Object binder = getService.invoke(null, "input");
            if (binder == null) {
                return null;
            }
            Class<?> stub = Class.forName("android.hardware.input.IInputManager$Stub");
            Method asInterface = stub.getDeclaredMethod("asInterface", android.os.IBinder.class);
            asInterface.setAccessible(true);
            return asInterface.invoke(null, binder);
        } catch (Throwable t) {
            Log.w(TAG, "input service unavailable", t);
            return null;
        }
    }
}
