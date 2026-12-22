package com.lykeke.launcher.volume;

/**
 * 音量弹窗里的三路音频流（domain 层，纯常量，<b>零 {@code android.*} import</b>）。
 *
 * <p><b>为什么只有三路</b>：车机上真正会互相互相盖住的是「媒体 / 导航 / 提示音」这三类——
 * 媒体是音乐与视频，导航是播报，提示音是系统提示与按键音。再往下拆（通话、闹钟、铃声）
 * 在车机上由系统或蓝牙通话进程独占，本工程写了也改不动，写进来只会给用户一个按了没反应的滑条。
 *
 * <p><b>常量值与 {@code AudioManager.STREAM_*} 严格对应</b>：这不是随手定的数字，
 * 而是 Android 自 API 1 起就固定在 {@code AudioSystem} 里的流类型编号
 * （STREAM_MUSIC=3 / STREAM_NOTIFICATION=5 / STREAM_SYSTEM=1）。
 * 把数字放在纯类里，是为了让 JVM 单测能断言「我们说的这一路 = 平台的那一路」，
 * 而 {@link IVolumePort} 的实现把它原样交给 {@code AudioManager}，
 * 中间<b>不再有任何一层重新编号</b>。
 *
 * <p>本类不引用 {@code AudioManager} 常量本身：那会让纯类无法在 JVM 单测里加载
 * （{@code android.media.AudioManager} 在单元测试路径上是桩类，静态常量可读但类加载有风险，
 * 且本工程既有口径是「domain 层不 import android」）。{@code VolumeStreamsTest}
 * 用 {@code assertEquals(AudioManager.STREAM_MUSIC, VolumeStreams.MUSIC)} 把两边钉死。
 */
public final class VolumeStreams {

    /** 媒体：音乐 / 视频 / 有声读物。对应 {@code AudioManager.STREAM_MUSIC}。 */
    public static final int MUSIC = 3;

    /** 提示音：按键音 / 系统提示。对应 {@code AudioManager.STREAM_SYSTEM}。 */
    public static final int SYSTEM = 1;

    /** 导航播报。对应 {@code AudioManager.STREAM_NOTIFICATION}。 */
    public static final int NAVIGATION = 5;

    /**
     * 弹窗里从上到下的顺序（也是方向键上下切换的顺序）。
     *
     * <p>顺序不是随便排的：<b>导航在最上面</b>是车机的既有习惯——用户伸手去调音量时
     * 十次有九次是嫌导航太吵；媒体放第二（最常用但不急）；提示音放最后。
     * 单测 {@code VolumeStreamsTest#orderIsStable} 钉住这个顺序，防止后来者随手改。
     */
    private static final int[] ORDER = {NAVIGATION, MUSIC, SYSTEM};

    private VolumeStreams() {
    }

    /** 弹窗里的音频流条数。 */
    public static int count() {
        return ORDER.length;
    }

    /**
     * 第 {@code index} 路音频流。
     *
     * @param index 0 ~ {@link #count()} - 1；越界时钳到两端（调用方不必自己判）
     * @return {@code AudioManager.STREAM_*} 数值
     */
    public static int at(int index) {
        int clamped = index < 0 ? 0 : Math.min(index, ORDER.length - 1);
        return ORDER[clamped];
    }

    /**
     * 这一路在弹窗里是第几行。
     *
     * @param stream 音频流
     * @return 行号；不认识的路返回 -1（调用方据此判「这一路不在弹窗里」）
     */
    public static int indexOf(int stream) {
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i] == stream) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 这一路的中文名（只用于日志与无障碍描述；界面文案在 {@code res/strings.xml}，
     * 由 UI 层按行号取，本类不持有任何给用户看的字符串）。
     *
     * @param stream 音频流
     * @return 稳定的英文代号，便于日志检索
     */
    public static String tagOf(int stream) {
        if (stream == MUSIC) {
            return "music";
        }
        if (stream == NAVIGATION) {
            return "navigation";
        }
        if (stream == SYSTEM) {
            return "system";
        }
        return "unknown";
    }

    /**
     * 静音时记的「上一档」是否还能恢复。
     *
     * <p>判据：记下来的档位 &gt; 0 且不超过当前最大档位。上限会变（用户插拔耳机时
     * 某些 ROM 会换 profile），超过上限的旧值直接当没有，否则恢复出来是个越界写入。
     *
     * @param remembered 记住的档位
     * @param max        当前最大档位
     * @return true 表示可以按记下来的档位恢复
     */
    public static boolean restorable(int remembered, int max) {
        return remembered > 0 && max > 0 && remembered <= max;
    }
}
