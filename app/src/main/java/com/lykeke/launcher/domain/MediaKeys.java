package com.lykeke.launcher.domain;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;

/**
 * 媒体键广播的唯一出口（domain 层）。
 *
 * <p>桌面音乐卡片、音乐全屏页、悬浮 Dock 都要向当前播放的在线 App（QQ 音乐 / 网易云 / 酷狗）
 * 发上一首 / 播放暂停 / 下一首，逻辑只写在这一处。发的是标准有序广播，
 * 不绑定任何厂商 SDK，也不读写当前播放应用的数据。
 *
 * <p>只做广播转发：不解析对方状态，播放状态由 {@code NowPlaying}
 * 从系统通知里读。
 *
 * manifest 接收器，用来接管被用户改派给本应用动作的键。如果本类发的广播不带标记，
 * 那个接收器就会接住本应用自己发的「下一首」——用户点一下播放键，全局方控再执行一次
 * 改派动作，轻则双执行、重则死循环。
 *
 * <p>所以每条广播都带 {@link #EXTRA_FROM_LAUNCHER}，接收器见到它就当没看见。
 * 这个 extra 只用于<b>识别自家发出的广播</b>，不改变任何播放语义，第三方音乐 App 一律忽略它。
 */
public final class MediaKeys {

    /**
     * 自身广播标记：值为 {@link Boolean#TRUE}。
     *
     * <p>公开常量，因为接收器（{@code keys/GlobalKeyReceiver}）与策略判定都要认它，
     * 而规则只能有一处定义。别的应用发了同名字段无所谓——它认不出这层语义，
     * 顶多让自己的广播被本应用忽略一次，那是更安全的方向。
     */
    public static final String EXTRA_FROM_LAUNCHER = "com.lykeke.launcher.extra.FROM_LAUNCHER";

    private MediaKeys() {
    }

    /** 上一首。 */
    public static void previous(Context context) {
        send(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    }

    /** 播放 / 暂停。 */
    public static void playPause(Context context) {
        send(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    }

    /** 下一首。 */
    public static void next(Context context) {
        send(context, KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    /**
     *
     * @param context 为空直接返回
     * @param keyCode {@link KeyEvent} 媒体键值；非媒体键由调用方自己保证不传
     */
    public static void sendKey(Context context, int keyCode) {
        send(context, keyCode);
    }

    /**
     * 这条广播是不是本应用自己发的。
     *
     * <p>全局方控的一次判定入口：是自家广播 → 一律当作「不该处理」，任何通道都一样。
     *
     * @param intent 收到的广播；null 视为不是（拿不到就按最保守的方向：不认领）
     * @return true 表示可确认来自本应用
     */
    public static boolean isSelfIntent(Intent intent) {
        return intent != null && intent.getBooleanExtra(EXTRA_FROM_LAUNCHER, false);
    }

    /**
     * 成对发送 DOWN / UP，模拟一次真实按键。
     *
     * @param context 为空直接返回
     * @param keyCode {@link KeyEvent} 媒体键值
     */
    private static void send(Context context, int keyCode) {
        if (context == null) {
            return;
        }
        try {
            long time = SystemClock.uptimeMillis();
            context.sendOrderedBroadcast(keyEvent(time, keyCode, KeyEvent.ACTION_DOWN), null);
            context.sendOrderedBroadcast(keyEvent(time, keyCode, KeyEvent.ACTION_UP), null);
        } catch (RuntimeException ignored) {
            // 车机上个别 ROM 对有序广播返回异常，静默降级，界面不崩
        }
    }

    private static Intent keyEvent(long time, int keyCode, int action) {
        Intent intent = new Intent(Intent.ACTION_MEDIA_BUTTON, null);
        intent.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(time, time, action, keyCode, 0));
        intent.putExtra(EXTRA_FROM_LAUNCHER, true);
        return intent;
    }
}
