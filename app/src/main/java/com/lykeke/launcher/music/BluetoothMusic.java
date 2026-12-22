package com.lykeke.launcher.music;

/**
 * 蓝牙音乐（A2DP）源的可用性判定（domain 层，纯函数，<b>零 {@code android.*} import</b>）。
 *
 * <p><b>为什么要有这一层</b>：车机上的「蓝牙音乐」不是本应用放的，是车机自带的蓝牙应用
 * （领克/亿咖通这批车机上是 {@value #BT_PHONE_PACKAGE}）在放。本应用能做的只有三件事：
 * 判断蓝牙音频是否连上、判断那个应用在不在、然后把它的启动页拉起来。三件事都是可判定的
 * 事实，抽成纯函数就能在桌面 JVM 上把全部分支跑一遍，不必等真车。
 *
 * <p><b>为什么单独一个类而不是塞进 {@link MusicApps}</b>：{@link MusicApps} 管的是「按白名单
 * 顺序找第一个已装的音乐 App」，是一条纯查表逻辑；蓝牙这一路多了一个**连接态**维度
 * （装着但没连上 ≠ 能用），判定规则不同，混在一处会让那条最常用的路径多背三个入参。
 *
 * <p><b>三态而不是布尔</b>：界面要说的话不一样——「没装蓝牙音乐」和「蓝牙没连上」是两句
 * 不同的人话，用一个 {@code boolean} 就只能含糊地说「不可用」。
 */
public final class BluetoothMusic {

    /** 车机蓝牙音乐应用的包名（领克 / 亿咖通这批车机）。 */
    public static final String BT_PHONE_PACKAGE = "com.ecarx.btphone";

    /** 蓝牙音频已连上、蓝牙音乐应用也在：可以切过去。 */
    public static final int READY = 0;

    /** 蓝牙适配器可用、音频也可能连着，但这台车机没装蓝牙音乐应用：切过去没有落脚点。 */
    public static final int NEEDS_BT_PHONE = 1;

    /** 蓝牙不可用（本机没有适配器 / 音频没连上 / 系统版本太低）：保持现状。 */
    public static final int UNAVAILABLE = 2;

    /**
     * A2DP 连接状态广播的起始版本。
     *
     * <p>{@code android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED} 是 API 11
     * 引入的；本工程 {@code minSdk 19}，所以这条门在真机上永远通过——留着是为了让纯函数
     * 在单测里能覆盖「低版本降级」这一支，不至于让那个分支变成没人走过的死代码。
     */
    private static final int MIN_SDK_A2DP = 11;

    private BluetoothMusic() {
    }

    /**
     * 判定蓝牙音乐源当前可用性。
     *
     * @param a2dpConnected    A2DP 是否已连接（来自系统广播；unknown 一律按未连接处理）
     * @param btPhoneInstalled 车机是否装了 {@link #BT_PHONE_PACKAGE}
     * @param sdkInt           系统版本
     * @return {@link #READY} / {@link #NEEDS_BT_PHONE} / {@link #UNAVAILABLE}
     */
    public static int availability(boolean a2dpConnected, boolean btPhoneInstalled, int sdkInt) {
        if (sdkInt < MIN_SDK_A2DP) {
            return UNAVAILABLE;
        }
        if (!btPhoneInstalled) {
            // 没装就没落脚点，连没连上都一样——这句是给用户看的「这台车没有蓝牙音乐」
            return NEEDS_BT_PHONE;
        }
        if (!a2dpConnected) {
            return UNAVAILABLE;
        }
        return READY;
    }

    /**
     * 是否要让蓝牙音乐排在「外部音乐」白名单的最前面。
     *
     * <p>只有 {@link #READY} 才插队：其余两态必须让「外部音乐」的行为与没做蓝牙之前
     * <b>一模一样</b>，否则一台没有蓝牙音乐的模拟器上点「外部音乐」就会什么都不发生。
     */
    public static boolean takesPriority(int availability) {
        return availability == READY;
    }

    /** 给日志与人话提示用的一句话；未知值按不可用收口，不外抛。 */
    public static String describe(int availability) {
        switch (availability) {
            case READY:
                return "READY";
            case NEEDS_BT_PHONE:
                return "NEEDS_BT_PHONE";
            case UNAVAILABLE:
                return "UNAVAILABLE";
            default:
                return "UNAVAILABLE(" + availability + ")";
        }
    }
}
