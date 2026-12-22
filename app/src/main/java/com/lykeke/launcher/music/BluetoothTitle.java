package com.lykeke.launcher.music;

/**
 * 曲目显示文案的兜底规则（domain 层，纯函数，<b>零 {@code android.*} import</b>）。
 *
 * 常常<b>只报播放态、不报元数据</b>，或者报上来的是空串。此时界面会显示
 * 「未知曲目 - 未知歌手」——那是工程语言，不是人话，而且信息量为零：
 * 用户明明知道自己在听蓝牙，界面却告诉他「不知道在放什么」。
 *
 * <p><b>正确做法</b>：知道来源是蓝牙时，说「蓝牙音乐」；知道是本机 / 云盘时
 * 保留原有的「未知曲目」（那两路真可能是标签没写，用户需要知道这个事实）。
 * 差别只在<b>来源已知</b>这一条信息上，所以判定也必须按来源分。
 *
 * <p><b>为什么不直接连 AVRCP</b>：那要厂商私有接口（C 类能力），换一台车机就失效。
 * 系统媒体会话（{@link MusicSessionTracker} 那条既有链路）已经能拿到蓝牙应用的元数据，
 * 本类只补「拿不到时说什么」这一件事，<b>不另起第二条会话查询入口</b>。
 *
 * <p><b>为什么是纯函数</b>：文案兜底有四条分支（有歌名 / 只有歌手 / 全空且蓝牙 /
 * 全空且非蓝牙），要在 JVM 上逐条钉住，不能靠真车机碰到了才验。
 */
public final class BluetoothTitle {

    /**
     * 这个 {@code NowPlaying} 是不是蓝牙音乐来源。
     *
     * @param pkg 会话包名；null / 空返回 false
     * @return true 表示是车机蓝牙音乐应用
     */
    public static boolean isBluetooth(String pkg) {
        return pkg != null && BluetoothMusic.BT_PHONE_PACKAGE.equals(pkg);
    }

    /**
     * 「有曲目、但字段为空」时该显示什么。
     *
     * @param pkg      会话包名
     * @param field    要显示的那一个字段（歌名或歌手）的原始值；可为 null / 空
     * @param fallback 非蓝牙来源时的兜底文案（调用方传既有的 R.string）
     * @return 要显示的文字；蓝牙来源且字段为空时返回「蓝牙音乐」
     */
    public static String display(String pkg, String field, String fallback) {
        if (!isEmpty(field)) {
            return field;
        }
        if (isBluetooth(pkg)) {
            return BT_PLACEHOLDER;
        }
        return isEmpty(fallback) ? "" : fallback;
    }

    /**
     * 蓝牙占位文案。
     *
     * <p>固定是「蓝牙音乐」四个字，不使用「未知 / 曲目 / 歌曲」这类词：
     * 用户此刻确实在听蓝牙，说「蓝牙音乐」是<b>在说事实</b>，说「未知曲目」是在暴露实现细节。
     */
    static final String BT_PLACEHOLDER = "蓝牙音乐";

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
