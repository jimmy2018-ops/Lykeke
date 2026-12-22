package com.lykeke.launcher.radio;

/**
 * 收音机状态码的解码（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>状态码是枚举值，不是位域</b>：这是取证文档 §6 那条「{@code getRadioStatus()}
 * 各位含义未确认」的答案。观察到的返回值是 11 个互不重叠的离散常量——
 * 它们不是可位的标志位（4096 / 4097 / 4098 是相邻序号而非 bit 位），
 * 因此解码是「等值匹配 + 归类」，「按位与」写法必错。
 *
 * <p><b>取值来源</b>：`docs/收音机协议取证.md` §8 登记的本轮观察。十进制与十六进制
 * 一并写出，方便与后续实测日志对照（2621 之类的读数一看就知道不在表里）。
 *
 * <p><b>不认识的码一律 {@link #UNKNOWN}</b>：不同固件可能加状态，
 * 猜成「播放中」会让界面显示一个假真相，猜成「已关闭」又会让用户以为被关掉了。
 */
public final class RadioStatus {

    /** 播放中（观察值 4097 / 0x1001）。 */
    public static final int PLAYING = 4097;

    /** 已暂停（观察值 4096 / 0x1000）。 */
    public static final int PAUSED = 4096;

    /** 被抢占（来电 / 导航播报，观察值 4098 / 0x1002）。 */
    public static final int INTERRUPT = 4098;

    /** 搜索上一台（观察值 8193 / 0x2001）。 */
    public static final int SEEKING_PREV = 8193;

    /** 搜索下一台（观察值 8192 / 0x2000）。 */
    public static final int SEEKING_NEXT = 8192;

    /** 扫描中（观察值 16384 / 0x4000）。 */
    public static final int SCANNING = 16384;

    /** 静音（观察值 20480 / 0x5000）。 */
    public static final int MUTE = 20480;

    /** 空闲（观察值 24576 / 0x6000）；服务内部还会按播放标志细分成播放/暂停。 */
    public static final int IDLE = 24576;

    /** 已关闭（观察值 28672 / 0x7000）。 */
    public static final int CLOSED = 28672;

    /** 轮播进行中（观察值 12288 / 0x3000）；本工程不触发，只用于正确显示。 */
    public static final int CAROUSELING = 12288;

    /** 轮播等待（观察值 12289 / 0x3001）；同上。 */
    public static final int CAROUSEL_WAITING = 12289;

    /** 解码结果：状态码不在已知表里，或本轮没读到。 */
    public static final int UNKNOWN = -1;

    /** 已知状态码全表，供单测逐个校验分类覆盖。 */
    public static final int[] ALL_STATES = {
            PLAYING, PAUSED, INTERRUPT, SEEKING_PREV, SEEKING_NEXT,
            SCANNING, MUTE, IDLE, CLOSED, CAROUSELING, CAROUSEL_WAITING
    };

    /**
     * 与 {@link #ALL_STATES} <b>逐行对应</b>的状态文案。
     *
     * <p>写成表而不是 {@code switch}：switch 每加一个状态就多一个 case，
     * 圈复杂度会随状态数增长越过 {@code 项目约定.md} §2 的 10（本方法一度到 12）。
     * 两行错位是唯一的风险，由 {@code RadioStatusTest.everyStatusHasItsOwnDescription}
     * 断言「11 条文案互不相同且都不含原始数字」兜底。
     */
    private static final String[] STATE_TEXTS = {
            "播放中", "已暂停", "被其他声音抢占", "正在搜上一个台", "正在搜下一个台",
            "正在扫描", "已静音", "空闲", "已关闭", "轮播中", "轮播等待"
    };

    /**
     * 服务是否处于「已经打开、可以调频」的态。
     *
     * <p>只认 {@link #PLAYING} / {@link #PAUSED} / {@link #MUTE}：
     * 静音也是开着（用户按了静音键而不是关机）；{@link #IDLE} 与 {@link #CLOSED}
     * 一律算没开——开关机走码 1/2，本工程不做（见 {@link RadioAvailability} 的说明）。
     *
     * @param status 状态码
     * @return 已打开返回 true
     */
    public static boolean isOpened(int status) {
        return status == PLAYING || status == PAUSED || status == MUTE;
    }

    /** 是否正在出声（只有播放中算）。 */
    public static boolean isPlaying(int status) {
        return status == PLAYING;
    }

    /** 是否处于「正在搜台 / 扫描」这类过渡态；界面据此把调频键置灰。 */
    public static boolean isBusy(int status) {
        return status == SEEKING_NEXT || status == SEEKING_PREV || status == SCANNING
                || status == CAROUSELING || status == CAROUSEL_WAITING;
    }

    /**
     * 状态码的人话说明（界面直接显示）。
     *
     * @param status 状态码
     * @return 中文说明；不认识的码返回"状态未知（{code}）"，把原始值带出来便于排查
     */
    public static String describe(int status) {
        int row = rowOf(status);
        return row < 0 ? "状态未知（" + status + "）" : STATE_TEXTS[row];
    }

    /** 状态码在登记表里的行号；未登记返回 -1。 */
    private static int rowOf(int status) {
        for (int row = 0; row < ALL_STATES.length; row++) {
            if (ALL_STATES[row] == status) {
                return row;
            }
        }
        return -1;
    }

    /** 工具类不实例化。 */
    private RadioStatus() {
    }
}
