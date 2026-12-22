package com.lykeke.launcher.data;

import android.content.Context;
import android.util.Log;

import java.lang.ref.WeakReference;

/**
 * 全局导航动作（返回 / 回桌面 / 最近任务 / 息屏）的静态桥（数据与平台层）。
 *
 * <p><b>为什么是静态桥</b>：{@code floatball/GlobalActionService} 继承
 * {@code AccessibilityService}，由 Android Framework 在用户授权后实例化，拿不到构造注入，
 * 也无法被悬浮球持有。悬浮球只有「调一个方法」这一条路，因此收口在这里。
 * 这是 {@code 项目约定.md} §4「Framework 实例化的 Service 允许 static 桥」口径的第三处应用
 * （前两处：{@code music/PlayingListener}、{@code ui/KeyCaptureService}）。
 *
 * <p><b>不 import 服务类</b>：服务侧只从本类调 {@link #deliver(int)}，本类反过来只保存一个
 * 服务实例的弱引用与授权查询，<b>不 import {@code floatball} 包任何类型</b>——
 * {@code ARCHITECTURE.md} §1.2「data 不得 import UI 包」照旧成立。服务类名以字符串登记。
 *
 * <p><b>动作常量自己定义，不复用平台 int</b>：{@code AccessibilityService.GLOBAL_ACTION_*}
 * 是 API 16 起的公开常量（BACK=1 / HOME=2 / RECENTS=3），但常量值是平台实现细节；
 * 本层只认自己的四个名字，由服务侧做「名字 → 平台常量」的唯一一次映射。
 * 好处是不引 {@code android.accessibilityservice} 进数据层，JVM 单测可以直接跑。
 *
 * <p><b>弱引用持服务</b>：服务的生命周期归系统，随时可能被解绑，低内存时被回收甚至连
 * {@code onDestroy} 都不回调。静态字段因此只存一个 {@link WeakReference}：系统一放手，
 * 服务实例就能被回收，进程级静态字段不会反过来把一个死实例钉在内存里。弱引用已失效时
 * {@link #isAvailable()} 与 {@link #deliver(int)} 一律按「服务不在」处理（返回 false），
 * 不抛异常、不清空调用方状态。服务侧的 {@code onUnbind} / {@code onDestroy} 两处撤销是
 * 更早的一道闸：能走到的话，悬浮球在实例被回收之前就已经置灰。
 *
 * <p><b>不落盘、不写日志内容</b>：只记「执行了哪个动作」这一条级别日志（三个固定字符串），
 * 不含任何界面内容、定位、车架号、账号；熄火断电没有丢失面。
 */
public final class GlobalActionBridge {

    private static final String TAG = "GlobalAction";

    /** 返回上一屏（等价系统返回键）。 */
    public static final int ACTION_BACK = 1;
    /** 回桌面。 */
    public static final int ACTION_HOME = 2;
    /** 打开最近任务。 */
    public static final int ACTION_RECENTS = 3;

    /**
     *
     * <p>对应 {@code AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN}，那是 <b>API 28</b> 才有的
     * 全局动作。低版本上服务侧如实返回 false（{@code performGlobalAction} 收到未知动作号本来
     * 就返回 false），不算错误——派单要的是「做得到的做，做不到的说清」。
     */
    public static final int ACTION_DISPLAY_OFF = 4;

    /**
     * 本应用导航无障碍服务的全限定类名。
     *
     * <p>与 {@code AndroidManifest} 里的 {@code floatball/GlobalActionService} 声明一一对应；
     * 写字符串而非类字面量，避免数据层 import UI 包。
     */
    public static final String SERVICE_CLASS = "com.lykeke.launcher.floatball.GlobalActionService";

    /**
     * 服务侧的执行口（由服务在 {@code onServiceConnected} 时登记、{@code onDestroy} 时撤销）。
     *
     * <p>放接口而不是直接存 {@code AccessibilityService}：本层只关心「能不能执行」，
     * 不关心它是什么平台类。
     */
    public interface Performer {
        /**
         * 执行一个全局动作。
         *
         * @param action {@link #ACTION_BACK} / {@link #ACTION_HOME} / {@link #ACTION_RECENTS}
         * @return true 表示系统接受了这次请求（服务已连上且动作合法）
         */
        boolean perform(int action);
    }

    /**
     * 当前已连上的服务；null 表示服务没起来或已被解绑。
     *
     * <p>存弱引用而非强引用：见类注释「弱引用持服务」。
     */
    private static volatile WeakReference<Performer> performerRef;

    /** 工具类不实例化。 */
    private GlobalActionBridge() {
    }

    /** 服务连上时登记：由 {@code GlobalActionService.onServiceConnected} 调用。 */
    public static void attach(Performer target) {
        performerRef = new WeakReference<Performer>(target);
    }

    /** 服务解绑 / 销毁时撤销：之后 {@link #isAvailable} 立刻变 false，悬浮球随之置灰。 */
    public static void detach(Performer target) {
        if (target != null && current() == target) {
            performerRef = null;
        }
    }

    /**
     * 服务此刻是否可用（已连上，能执行全局动作）。
     *
     * <p>只看「真连上」这一条，不看系统设置里那条授权记录：用户刚打开开关、系统还没把服务
     * 绑起来的那一小段时间里，点下去仍然不会生效，此时置灰才是诚实的。
     */
    public static boolean isAvailable() {
        return current() != null;
    }

    /**
     * 执行一个全局动作。
     *
     * @param action {@link #ACTION_BACK} / {@link #ACTION_HOME} / {@link #ACTION_RECENTS}
     * @return true 表示服务在且系统接受了请求；false 表示没连上或动作非法（调用方负责给出提示）
     */
    public static boolean deliver(int action) {
        if (!isValid(action)) {
            return false;
        }
        Performer target = current();
        if (target == null) {
            return false;
        }
        try {
            boolean done = target.perform(action);
            if (!done) {
                Log.w(TAG, "global action rejected");
            }
            return done;
        } catch (Throwable t) {
            // 厂商 ROM 改过 AccessibilityService，个别机型 performGlobalAction 直接抛。
            // 这里吞掉并返回 false，由悬浮球按「不可用」提示，不让一次点击带崩悬浮窗。
            Log.w(TAG, "global action failed", t);
            return false;
        }
    }

    /**
     * 取出当前活着的服务实例；已被回收（弱引用失效）时返回 null。
     *
     * <p>解引用是弱引用唯一的读取口：所有判空都必须走这里，别在别处再碰 {@code performerRef}。
     */
    private static Performer current() {
        WeakReference<Performer> ref = performerRef;
        return ref == null ? null : ref.get();
    }

    /**
     * 服务是否已在系统设置里被用户打开——用于区分「没授权」与「授权了但还没绑上」两种提示。
     *
     * @param context 任意 Context；null 时返回 false
     */
    public static boolean isEnabled(Context context) {
        return AccessibilityServices.isEnabled(context, SERVICE_CLASS, isAvailable());
    }

    /** 动作取值是否在本层的常量之内。 */
    private static boolean isValid(int action) {
        return action == ACTION_BACK || action == ACTION_HOME || action == ACTION_RECENTS
                || action == ACTION_DISPLAY_OFF;
    }
}
