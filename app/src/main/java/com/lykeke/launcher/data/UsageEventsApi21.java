package com.lykeke.launcher.data;

import android.annotation.SuppressLint;
import android.app.usage.UsageEvents;

/**
 * {@code UsageEvents} 事件游标的隔离宿主（仅 API 21+ 加载）。
 *
 * <p><b>这个类存在的唯一理由</b>：{@link UsageEvents}、它的内部类 {@link UsageEvents.Event}
 * 与后者的事件类型常量（{@code MOVE_TO_FOREGROUND} 等）都是 since-21 的符号。
 * 引用留在 {@link AndroidForegroundProbe} 里时，API 19 的 Dalvik 在类校验阶段就会打
 * {@code Could not find class 'android.app.usage.UsageEvents$Event'} 与
 * {@code VFY: unable to resolve new-instance ... UsageEvents$Event}，
 *
 * <p><b>那些行本身不致命</b>：本类只在 {@code modernPath}（{@code sdk >= MIN_MODERN} = 22）
 * 时才被 {@code queryModern()} 调到，API 19 上永远走不到。但把
 * 「这里有一个 19 上会 VerifyError 的方法」留在正常日志里，会让下一次
 * 「{@code Could not find} = 0」这条验收判据失去意义。
 *
 * <p>挪进本类后，Dalvik 的类加载是惰性的，{@code SDK_INT < 21} 时本类
 * <b>永远不会被触碰</b>，校验警告消失——与 {@code domain/OverlayPermissionApi23}、
 * {@code data/AudioFocusRequestApi26} 同一手法（见
 *
 * <p><b>不要直接调用本类</b>——入口是 {@link AndroidForegroundProbe#queryModern()}。
 */
@SuppressLint("NewApi")
@android.annotation.TargetApi(android.os.Build.VERSION_CODES.LOLLIPOP)
final class UsageEventsApi21 {

    /** 22~28 的「进入前台」事件类型。 */
    private static final int MOVE_TO_FOREGROUND = UsageEvents.Event.MOVE_TO_FOREGROUND;
    /** 29+ 把上一个改名为 ACTIVITY_RESUMED。 */
    private static final int ACTIVITY_RESUMED = UsageEvents.Event.ACTIVITY_RESUMED;
    /** 22~28 的「退到后台」事件类型。 */
    private static final int MOVE_TO_BACKGROUND = UsageEvents.Event.MOVE_TO_BACKGROUND;
    /** 29+ 把上一个改名为 ACTIVITY_PAUSED。 */
    private static final int ACTIVITY_PAUSED = UsageEvents.Event.ACTIVITY_PAUSED;

    private UsageEventsApi21() {
    }

    /**
     * 逐条走完事件游标，返回「最近一次进入前台且之后没退场」的包名；给不出结论返回 null。
     *
     * <p>不用 {@code queryUsageStats} 的原因：那个接口返回的是按包聚合的「最近使用时刻」，
     * 同一个包里所有 Activity 混在一起，判不出「现在」。事件流才有先后顺序。
     *
     * <p>自己在前台时上层仍然会收到自己的事件：那不是「别的应用盖住了我」，
     * 交给 {@code selfOwnPackage()} 的消费方按「本应用在前台」处理更准，这里不算前台应用。
     *
     * @param events  已经查回来的事件流；null 时返回 null（调用方按「未知」处理）
     * @param maxScan 最多看多少条（防一张超长事件表把主线程拖住）
     * @return 包名，或 null（没到达过前台 / 已经退场 / 事件流是空的）
     */
    static String scan(UsageEvents events, int maxScan) {
        if (events == null) {
            return null;
        }
        UsageEvents.Event event = new UsageEvents.Event();
        String foreground = null;
        int scanned = 0;
        while (events.getNextEvent(event) && scanned < maxScan) {
            scanned++;
            int type = event.getEventType();
            String pkg = event.getPackageName();
            if (pkg == null || pkg.trim().isEmpty()) {
                continue;
            }
            if (type == MOVE_TO_FOREGROUND || type == ACTIVITY_RESUMED) {
                foreground = pkg.trim();
            } else if ((type == MOVE_TO_BACKGROUND || type == ACTIVITY_PAUSED)
                    && pkg.trim().equals(foreground)) {
                foreground = null;
            }
        }
        return foreground;
    }
}
