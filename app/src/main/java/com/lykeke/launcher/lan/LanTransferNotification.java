package com.lykeke.launcher.lan;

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
 * 前台服务通知（通知渠道模型 26+，低版本走旧构造）。
 *
 * <p>单独成类的原因：{@link NotificationChannel} 与
 * {@code Notification.Builder(Context, String)} 都是 API 26 才有的类型与构造。
 * 如果把这段代码写进 {@link LanTransferService}，Dalvik 在 API 19 车机上
 * 加载该类做校验时就会失败。本类内部再避掉 26 以下的调用路径，
 * 做到任何一个入口单独被调用都不会碰到高版本 API。
 *
 * {@code keepalive/KeepAliveNotification} 同一处修正）。分档仍由
 * {@link #hasChannelModel()} 决定；26+ 分支内另带一份
 * {@code SDK_INT >= O} 的静态复核，让 lint 能就地把高版本调用钉在版本分支里。
 */
final class LanTransferNotification {

    private static final int NOTIFICATION_ID = 0x4C41;

    private static final String CHANNEL_ID = "lan_transfer";

    private LanTransferNotification() {
    }

    /** 建立通知渠道并进入前台。 */
    static void enter(Service service, String url) {
        boolean channelModel = hasChannelModel();
        if (channelModel) {
            createChannel(service);
        }
        Notification notification = builder(service, channelModel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(service.getString(R.string.lan_notification_title))
                .setContentText(url)
                .setOngoing(true)
                .build();
        service.startForeground(NOTIFICATION_ID, notification);
    }

    /** 26+ 带渠道 id 构造通知；低版本用不带渠道的旧构造（API 11+）。 */
    private static Notification.Builder builder(Service service, boolean channelModel) {
        if (channelModel && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
                service.getString(R.string.lan_notification_channel),
                NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(channel);
    }

    /** 本车机有没有「通知渠道」这套模型——答案只问能力门。 */
    private static boolean hasChannelModel() {
        return CapabilityGate.getInstance().can(ICapabilityGate.FEATURE_NOTIF_CHANNEL);
    }
}
