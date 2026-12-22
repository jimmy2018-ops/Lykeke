package com.lykeke.launcher.motion;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * 动效总开关与降级（motion 层）。
 *
 * <p><b>任何动效开始前都要问一句 {@link #canAnimate()}</b>：为 false 时调用方必须
 * <b>立即落终态</b>——模式直接到位、卡片直接全亮、焦点描边常亮、按压尺寸复位。
 * 这是车机场景的硬要求：用户在系统里关掉动画就是不想看动画，
 * 不能拿「动画进行中」当理由把界面停在半截。</p>
 *
 * <p><b>运行中改设置也要收口</b>：{@link #attach} 会挂一个 {@link ContentObserver} 盯住
 * 系统设置，值一变就刷新缓存；各动效在自己的逐帧回调里读这个缓存，
 * 于是关掉动画的下一帧就会跳到终态，不用等下一次交互。</p>
 *
 * <p><b>读不到设置时默认允许动画</b>：老车机 / 定制系统上 {@code Settings.Global} 可能
 * 缺键或抛异常，那种情况按「系统没关动画」处理。宁可多播一次动画，也不能因为
 * 一次读取失败把整个界面的过渡全关掉。</p>
 */
public final class MotionGate {

    /** 系统「动画时长缩放」设置键。 */
    private static final String KEY_ANIMATOR_DURATION_SCALE = "animator_duration_scale";

    /** 读不到设置时的缩放档：1.0 表示按设计时长播放。 */
    private static final float DEFAULT_SCALE = 1f;

    /** 缩放后的最短时长：再短就没有过渡感了，按 1 帧算。 */
    private static final long MIN_DURATION_MS = 1L;

    /**
     *
     * <p><b>为什么需要它</b>：驾驶模式页承诺「开启后桌面与卡片切换不再有过渡动画」，
     * 而此前它只落一个 {@code drive_mode_enabled} 布尔、<b>没有任何一处回读</b>，
     * 于是那句承诺是空头。本字段就是它的落点：业务侧关掉动画时，
     * {@link #canAnimate()} 与系统「动画时长缩放 = 0」走同一条降级路径，
     * 20 多处动效调用点一行都不用改。
     *
     * <p><b>不写系统设置</b>：改 {@code Settings.Global.animator_duration_scale} 要
     * {@code WRITE_SECURE_SETTINGS}（平台签名级），且会影响别的应用——那不是本应用该做的。
     * 所以这里只在<b>本进程内</b>把动效收掉，且与系统开关是「或」的关系（任一要求关就关）。
     */
    private static volatile boolean businessOverride;

    private static volatile float scale = DEFAULT_SCALE;
    private static ContentObserver watcher;

    private MotionGate() {
    }

    /**
     * 读系统动画缩放设置并开始跟随。应用启动时调一次，重复调用无副作用。
     *
     * <p>任何异常都不外抛：读不到就保持 1.0，界面照常可用。</p>
     */
    public static void attach(Context context) {
        if (context == null) {
            scale = DEFAULT_SCALE;
            return;
        }
        final Context app = context.getApplicationContext();
        scale = readScale(app);
        watch(app);
    }

    /** 当前是否可以播放动效；false 时调用方直接落终态。 */
    public static boolean canAnimate() {
        return scale > 0f && !businessOverride;
    }

    /**
     * 业务侧要求关闭动效（驾驶模式的「关闭动画」）。
     *
     * <p>与系统开关取「或」：系统关了就关，业务关了也关；两边都开才播。
     * 调用方只在这一个地方改它，重复调用无副作用。
     *
     * @param off true 表示本进程内不播动效
     */
    public static void setBusinessCeilingOff(boolean off) {
        businessOverride = off;
    }

    /** 业务侧当前是不是要求关动效（排障与单测读）。 */
    public static boolean businessCeilingOff() {
        return businessOverride;
    }

    /**
     * 按时长缩放折算实际时长。
     *
     * @param ms 设计时长（毫秒），取自 {@link MotionSpec}
     * @return 折算后的时长；动画关闭时返回 {@link #MIN_DURATION_MS}，
     *         调用方本就不该在此时启动动画
     */
    public static long scaleDuration(long ms) {
        long scaled = Math.round(ms * scale);
        return scaled < MIN_DURATION_MS ? MIN_DURATION_MS : scaled;
    }

    /** 挂系统设置监听：值变了立刻刷新缓存，运行中的动画下一帧就会收口。 */
    private static synchronized void watch(final Context app) {
        if (watcher != null) {
            return;
        }
        try {
            watcher = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    scale = readScale(app);
                }
            };
            app.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(KEY_ANIMATOR_DURATION_SCALE), false, watcher);
        } catch (RuntimeException e) {
            watcher = null;            // 注册失败只是失去实时跟随，静态读取照旧
        }
    }

    /** 读系统设置；缺键 / 非法值 / 异常一律回落 1.0。 */
    private static float readScale(Context context) {
        try {
            ContentResolver resolver = context.getContentResolver();
            float value = Settings.Global.getFloat(resolver, KEY_ANIMATOR_DURATION_SCALE, DEFAULT_SCALE);
            return value < 0f ? DEFAULT_SCALE : value;
        } catch (RuntimeException e) {
            return DEFAULT_SCALE;      // 老系统没有这个键 / 权限异常：按允许动画处理
        }
    }
}
