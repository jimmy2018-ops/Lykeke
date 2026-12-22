package com.lykeke.launcher.keepalive;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.os.Build;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 * 保活常驻通知（通知渠道模型 26+，低版本走旧构造）。
 *
 * <p>单独成类的原因与 {@code lan/LanTransferNotification} 一致：
 * {@link NotificationChannel} 与 {@code Notification.Builder(Context, String)}
 * 都是 API 26 才有的类型与构造，若写进 {@link KeepAliveService}，Dalvik 在低版本
 * 车机上加载该类做校验时就会失败。本类内部再避掉 26 以下的调用路径，
 * 做到任何一个入口单独被调用都不会碰到高版本 API。
 *
 * 原先这里两处都写 {@code Build.VERSION.SDK_INT >= Build.VERSION_CODES.O}——
 * 那正是「能力门 4（{@code FEATURE_NOTIF_CHANNEL}）零生产消费」的成因。
 * 现在分档仍由 {@link #hasChannelModel()} 决定；26+ 分支内另带一份
 * {@code SDK_INT >= O} 的静态复核，让 lint 能就地把高版本调用钉在版本分支里。
 */
final class KeepAliveNotification {

    private static final int NOTIFICATION_ID = 0x4B41;

    private static final String CHANNEL_ID = "keep_alive";

    private KeepAliveNotification() {
    }

    /** 建立通知渠道并把服务提到前台（常驻、不可划掉）。 */
    static void enter(Service service) {
        boolean channelModel = hasChannelModel();
        if (channelModel) {
            createChannel(service);
        }
        Notification notification = builder(service, channelModel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(service.getString(R.string.keepalive_notification_title))
                .setContentText(service.getString(R.string.keepalive_notification_text))
                .setOngoing(true)
                .build();
        service.startForeground(NOTIFICATION_ID, notification);
    }

    /** 26+ 带渠道 id 构造通知；低版本用不带渠道的旧构造（API 11+）。 */
    private static Notification.Builder builder(Service service, boolean channelModel) {
        if (channelModel && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 门是业务真源（可降档）；SDK_INT 是静态事实，两者都满足才走 26+ 构造。
            return new Notification.Builder(service, CHANNEL_ID);
        }
        return new Notification.Builder(service);
    }

    /** 建立通知渠道；渠道是 26 新增的模型，低版本没有这个东西，直接跳过。 */
    private static void createChannel(Service service) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) service.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                service.getString(R.string.keepalive_notification_channel),
                NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(channel);
    }

    /**
     * 本车机有没有「通知渠道」这套模型——答案只问能力门。
     *
     * <p>能力门是只读缓存的单例，这里只是比一个 int，没有额外开销；
     * 每次 {@code enter} 只问一次，避免同一次构造里两次读数不一致。
     */
    private static boolean hasChannelModel() {
        return CapabilityGate.getInstance().can(ICapabilityGate.FEATURE_NOTIF_CHANNEL);
    }
}
