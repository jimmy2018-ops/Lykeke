package com.lykeke.launcher.data;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;

/**
 * API 26 新版音频焦点接口的隔离宿主（仅 API 26+ 加载）。
 *
 * <p><b>这个类存在的唯一理由</b>：{@link AudioFocusRequest}（since 26）与
 * {@link AudioAttributes.Builder}（since 21）都是高版本类。把它们的方法引用**或类型引用**
 * 留在 {@link AudioFocusAgent} 里，API 19~20 的 Dalvik 在类校验时就会打
 * {@code Could not find class 'android.media.AudioAttributes$Builder'} 与
 * {@code VFY: unable to find class referenced in signature (Landroid/media/AudioFocusRequest;)}。
 * 那些行本身不致命（{@code modern} 位为 false 时这条路径根本走不到），
 * 但它们把「这里有一个 19 上会 VerifyError 的方法」藏进了正常日志里，
 *
 * <p>把引用挪进本类后，Dalvik 的类加载是惰性的，{@code SDK_INT < 26} 时本类
 * <b>永远不会被触碰</b>，校验警告自然消失——与 {@code domain/OverlayPermissionApi23}
 *
 * <p><b>为什么持有句柄的类型写 {@code Object}</b>：调用方 {@link AudioFocusAgent} 必须
 * 一个高版本类型都不出现，连字段类型也不能是 {@link AudioFocusRequest}——字段声明本身就是
 * 「签名里引用了这个类」，Dalvik 照样要解析。所以请求对象在调用方只以 {@code Object} 记着，
 * 强转只发生在本类内部。
 *
 * <p><b>不要直接调用本类</b>——入口是 {@link AudioFocusAgent#request()}，
 * 它只在 {@code modern} 为 true（能力门 {@code FEATURE_AUDIO_FOCUS_MODERN} = MIN_API_26）时进来。
 */
@SuppressLint("NewApi")
@android.annotation.TargetApi(android.os.Build.VERSION_CODES.O)
final class AudioFocusRequestApi26 {

    private AudioFocusRequestApi26() {
    }

    /**
     * 申请焦点并造出请求句柄。
     *
     * <p>{@code USAGE_MEDIA} + {@code CONTENT_TYPE_MUSIC} 与 {@code ExoPlayback} 给播放器的
     * 属性对齐：系统据此判断「这是音乐，不是提示音」，{@code CAN_DUCK} 这一档才发得出来。
     *
     * <p>{@code setAcceptsDelayedFocusGain(false)}：延时获取意味着排队等，
     * 而排队期间我们根本不出声——「等别人说完再放」本来就是 {@code LOSS_TRANSIENT} 的语义，
     * 不需要再把「延时授权」叠上去。
     *
     * @param handle 长度 1 的数组，出参：申请成功后把句柄写回 {@code handle[0]}，
     *               供 {@link #abandon} 使用（调用方只当 {@code Object} 存着）
     * @return 系统的 {@code AUDIOFOCUS_REQUEST_*} 结果码
     */
    @SuppressLint("NewApi")
    @android.annotation.TargetApi(android.os.Build.VERSION_CODES.O)
    static int request(AudioManager manager, AudioManager.OnAudioFocusChangeListener listener,
                       Handler handler, Object[] handle) {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(false)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(listener, handler)
                .build();
        int result = manager.requestAudioFocus(request);
        if (handle != null && handle.length > 0) {
            handle[0] = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ? request : null;
        }
        return result;
    }

    /** 释放焦点。{@code handle} 必须是 {@link #request} 返回的那个对象。 */
    @SuppressLint("NewApi")
    @android.annotation.TargetApi(android.os.Build.VERSION_CODES.O)
    static void abandon(AudioManager manager, Object handle) {
        if (handle instanceof AudioFocusRequest) {
            manager.abandonAudioFocusRequest((AudioFocusRequest) handle);
        }
    }
}
