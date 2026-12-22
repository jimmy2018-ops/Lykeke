package com.lykeke.launcher.door;

/**
 * 一次车门/车窗状态摘要（不可变值对象）。
 *
 * <p>既保留开启总数（{@code openedDoorCount} / {@code openedWindowCount}，供
 * {@code CardStateMapper.doorSummaryText} 组装复合文案），也保留<b>逐门/逐窗布尔</b>，
 * 供逐门开关状态展示。位置编号 1~4：1 左前 / 2 右前 / 3 左后 / 4 右后，与
 * {@code EcarxDoorSignalSource.POS} 一致。
 *
 * <p>不变量：<b>计数 = 对应布尔数组中 {@code true} 的个数</b>。生产路径统一走
 * {@link #DoorSnapshot(boolean[], boolean[])} 数组构造，计数由数组推导，二者不会矛盾；
 * 两参构造只留给「只有总数、无逐门数据」的兼容场景（见该构造说明）。
 *
 * <p>锁车状态本批次不进摘要（无消费字段=死代码，见架构 §6.4），返回 -1 表示不可用。
 */
public final class DoorSnapshot {

    /** 门/窗位数量：1 左前 / 2 右前 / 3 左后 / 4 右后。 */
    public static final int POSITION_COUNT = 4;

    /** 四门中开启的门数（0~4）；-1 表示可用性未知/不可用。 */
    public final int openedDoorCount;

    /** 四窗中开启的窗数（0~4）；-1 表示可用性未知/不可用。 */
    public final int openedWindowCount;

    /** 逐门开启状态；长度恒为 {@link #POSITION_COUNT}，下标 0~3 对应位置 1~4。 */
    private final boolean[] doorOpened;

    /** 逐窗开启状态；长度恒为 {@link #POSITION_COUNT}，下标 0~3 对应位置 1~4。 */
    private final boolean[] windowOpened;

    /**
     * 数组构造（生产路径）。逐门/逐窗布尔按位置顺序传入，计数由数组自动推导，
     * 保证「计数 = 布尔为 {@code true} 的个数」不变量。
     *
     * @param doorOpened    逐门开启状态（1 左前 / 2 右前 / 3 左后 / 4 右后）；
     *                      长度不足按缺省 false 补齐，多余截断
     * @param windowOpened  逐窗开启状态，长度口径同 {@code doorOpened}
     */
    public DoorSnapshot(boolean[] doorOpened, boolean[] windowOpened) {
        this.doorOpened = copy(doorOpened);
        this.windowOpened = copy(windowOpened);
        this.openedDoorCount = countTrue(this.doorOpened);
        this.openedWindowCount = countTrue(this.windowOpened);
    }

    /**
     * 兼容构造：只有总数、无逐门数据（旧数据源或无逐门数据的场景）。
     *
     * <p>在 0~4 范围内，逐门/逐窗数组按「前 {@code count} 个为开、其余为关」排列，
     * 与既有计数语义一致；{@code -1} 为不可用哨兵，此时逐门布尔无意义、全置 false。
     * 契约外输入按归一处理：负数（含 -1）一律归 {@code -1} 哨兵，大于 4 钳到 4，
     * 归一后计数与逐门布尔保持「计数 = true 个数」不变量。
     * 生产路径应统一走 {@link #DoorSnapshot(boolean[], boolean[])}。
     *
     * @param openedDoorCount  四门中开启的门数（0~4），-1 表示不可用
     * @param openedWindowCount 四窗中开启的窗数（0~4），-1 表示不可用
     */
    public DoorSnapshot(int openedDoorCount, int openedWindowCount) {
        this.openedDoorCount = normalizeCount(openedDoorCount);
        this.openedWindowCount = normalizeCount(openedWindowCount);
        this.doorOpened = fillFromCount(this.openedDoorCount);
        this.windowOpened = fillFromCount(this.openedWindowCount);
    }

    /** 兼容构造计数归一：负数一律归 {@code -1} 哨兵，正数钳到 0~4，保证计数 = true 个数。 */
    private static int normalizeCount(int count) {
        if (count < 0) {
            return -1;
        }
        return Math.min(count, POSITION_COUNT);
    }

    /**
     * 位置 1~4 的门是否开启。
     *
     * @param position 门位（1 左前 / 2 右前 / 3 左后 / 4 右后）
     * @return 开启为 true；越界（非 1~4）返回 false，不抛异常
     */
    public boolean isDoorOpened(int position) {
        return inRange(position) && doorOpened[position - 1];
    }

    /**
     * 位置 1~4 的窗是否开启。
     *
     * @param position 窗位（1 左前 / 2 右前 / 3 左后 / 4 右后）
     * @return 开启为 true；越界（非 1~4）返回 false，不抛异常
     */
    public boolean isWindowOpened(int position) {
        return inRange(position) && windowOpened[position - 1];
    }

    /** 位置是否落在 1~4 有效区间。 */
    private static boolean inRange(int position) {
        return position >= 1 && position <= POSITION_COUNT;
    }

    /** 防御性拷贝：固定长度 4，入参 null / 短数组按缺省 false 补齐，多余截断。 */
    private static boolean[] copy(boolean[] src) {
        boolean[] out = new boolean[POSITION_COUNT];
        if (src != null) {
            System.arraycopy(src, 0, out, 0, Math.min(src.length, POSITION_COUNT));
        }
        return out;
    }

    /** 兼容构造的布尔布局：前 {@code count} 个为开；负数（不可用哨兵）全关。 */
    private static boolean[] fillFromCount(int count) {
        boolean[] out = new boolean[POSITION_COUNT];
        for (int i = 0; i < POSITION_COUNT && i < count; i++) {
            out[i] = true;
        }
        return out;
    }

    /** 统计布尔数组中 {@code true} 的个数。 */
    private static int countTrue(boolean[] flags) {
        int n = 0;
        for (boolean flag : flags) {
            if (flag) {
                n++;
            }
        }
        return n;
    }
}
