package com.lykeke.launcher.volume;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 音量弹窗的状态机与旋钮导航（domain 层，纯逻辑 + 注入 {@link IVolumePort}，可 JVM 单测）。
 *
 * <p><b>它管什么</b>：
 * <ol>
 *   <li><b>分路</b>：媒体 / 导航 / 提示音三路，各自的当前档位与最大值；</li>
 *   <li><b>调量</b>：左右方向键改当前这一路的档位，走 {@link IVolumePort#setVolume}；</li>
 *   <li><b>静音</b>：切到 0 并记住静音前的档位，再按一次按记下来的档位恢复
 *       （<b>不是</b>「直接归零」）；</li>
 *   <li><b>导航</b>：上下切路、左右调量、返回关闭；打开时焦点落在第一路；</li>
 *   <li><b>焦点回归</b>：关闭时给出「该把焦点交回哪里」的状态，供 UI 层复原。</li>
 * </ol>
 *
 * <p><b>为什么不碰 {@code AudioManager}</b>：本类是 business 层，只认 {@link IVolumePort}。
 * 真调系统的实现在 {@code data/AudioVolumePort}，单测用假实现逐格断言参数
 * （哪一路、多少档位、flags 是否为 0）。
 *
 * <p><b>为什么不 hack SystemUI</b>：本工程做的是<b>应用内</b>音量面板，不是接管系统音量 UI
 * 面板用公开的 {@code getStreamVolume} / {@code setStreamVolume}，任何车机都能用。
 *
 * <p><b>为什么不抢焦点害别的弹窗</b>：弹窗由 UI 层挂在自己的 Dialog / 悬浮窗上，
 * 状态机在这里只负责「我开了」与「我关了 + 该回到哪个焦点」。是否加窗口标志位、
 * 落哪个窗口层，是 UI 层的事，本类不碰 {@code android.view}。
 *
 * <p><b>线程</b>：调用方保证同一时刻只有一个线程进本类（生产实现全部走主线程按键回调）。
 */
public final class VolumePanel {

    /** 关闭后焦点该回到哪儿：什么都没变（打开前就没有焦点落点）。 */
    public static final int FOCUS_NONE = 0;

    /** 关闭后焦点该回到打开前的宿主视图（底栏音量键 / 调用方传入的入口视图）。 */
    public static final int FOCUS_RESTORE_PREVIOUS = 1;

    /** 上下键：往上切一路。 */
    public static final int NAV_UP = -1;

    /** 上下键：往下切一路。 */
    public static final int NAV_DOWN = 1;

    /** 左右键：加一档。 */
    public static final int NAV_PLUS = 2;

    /** 左右键：减一档。 */
    public static final int NAV_MINUS = 3;

    /** 一次导航动作的处置结果。 */
    public static final int HANDLED = 0;

    /** 不认识的动作：调用方交还系统（不吞键）。 */
    public static final int IGNORED = 1;

    /** 关闭动作已被消费：调用方该把弹窗收掉。 */
    public static final int CLOSED = 2;

    /** 音量面板的变更回调（UI 层据此重画）。 */
    public interface Listener {
        /** 状态变了：路数、当前行、各路的档位都可能变，界面应整块重读。 */
        void onVolumeChanged();
    }

    private final IVolumePort port;
    private final VolumeMemory memory;
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /** 当前选中的行号（{@link VolumeStreams} 的下标），不是音频流编号。 */
    private int row;

    /** 弹窗是否打开。 */
    private boolean open;

    /** 打开前焦点所在的宿主是否存在（关闭时据此决定焦点回归方式）。 */
    private boolean hadFocusBefore;

    /**
     * @param port   系统音量出口；null 时全部读数返回 0、写入一律失败（面板照常打开但全灰）
     * @param memory 静音前档位记忆；null 时退化为纯内存
     */
    public VolumePanel(IVolumePort port, VolumeMemory memory) {
        this.port = port;
        this.memory = memory != null ? memory : new VolumeMemory(null);
    }

    // ---------------- 生命周期 ----------------

    /**
     * 打开面板。
     *
     * @param hadFocusBefore 打开前宿主是否持有焦点（关闭时据此决定焦点怎么还）
     */
    public void open(boolean hadFocusBefore) {
        this.open = true;
        this.hadFocusBefore = hadFocusBefore;
        this.row = 0;       // 每次打开都落在第一路（导航），与 VolumeStreams.ORDER 一致
        notifyChanged();
    }

    /**
     * 关闭面板。
     *
     * @return 焦点该回到哪：{@link #FOCUS_RESTORE_PREVIOUS} 或 {@link #FOCUS_NONE}
     */
    public int close() {
        open = false;
        int focus = hadFocusBefore ? FOCUS_RESTORE_PREVIOUS : FOCUS_NONE;
        hadFocusBefore = false;
        notifyChanged();
        return focus;
    }

    /** 面板是否打开。 */
    public boolean isOpen() {
        return open;
    }

    // ---------------- 读 ----------------

    /** 弹窗里有几路。 */
    public int rowCount() {
        return VolumeStreams.count();
    }

    /** 当前选中的行号。 */
    public int currentRow() {
        return row;
    }

    /** 当前选中行对应的音频流。 */
    public int currentStream() {
        return VolumeStreams.at(row);
    }

    /** 第 {@code index} 路的最大档位；系统服务不可用时 0。 */
    public int maxOf(int index) {
        if (port == null) {
            return 0;
        }
        return Math.max(0, port.maxVolume(VolumeStreams.at(index)));
    }

    /** 第 {@code index} 路的当前档位；越界读数钳到合法区间。 */
    public int levelOf(int index) {
        int max = maxOf(index);
        if (max <= 0) {
            return 0;
        }
        int level = port == null ? 0 : port.currentVolume(VolumeStreams.at(index));
        return clamp(level, max);
    }

    /**
     * 第 {@code index} 路这一档能不能调。
     *
     * <p>判据只有一条：最大档位 &gt; 0。<b>最大值是 0 就是这台车没有这一路</b>
     * （部分车机 ROM 把 STREAM_NOTIFICATION 的 max 设成 0），此时界面要把这一行置灰
     * 并写明「该车型不支持」，不是画一个拖不动的滑条。
     */
    public boolean availableOf(int index) {
        return maxOf(index) > 0;
    }

    // ---------------- 写 ----------------

    /**
     * 把第 {@code index} 路调到 {@code level}（钳制到 0 ~ 最大值）。
     *
     * @return true 表示系统接受了这次写入
     */
    public boolean setLevel(int index, int level) {
        int max = maxOf(index);
        if (max <= 0 || port == null) {
            return false;
        }
        int stream = VolumeStreams.at(index);
        int target = clamp(level, max);
        if (target == levelOf(index)) {
            return true;        // 已经是这个值：不重复下发，省一次 binder 调用
        }
        return port.setVolume(stream, target, 0);
    }

    /**
     * 第 {@code index} 路的静音键：<b>切到 0 / 恢复上一档</b>，不是「直接归零」。
     *
     * <p>恢复值时优先用 {@link VolumeMemory} 记下的「静音前档位」；
     * 没记过（第一次就在 0，或换了设备）时取最大值的一半，并保证至少 1 档——
     * 恢复成 0 等于按了没反应。
     *
     * @return true 表示这次切换被系统接受
     */
    public boolean toggleMute(int index) {
        int max = maxOf(index);
        if (max <= 0 || port == null) {
            return false;
        }
        int stream = VolumeStreams.at(index);
        int current = levelOf(index);
        if (current > 0) {
            // 先记再清零：反过来写会记下 0，恢复时就没档位可回
            memory.remember(stream, current);
            return port.setVolume(stream, 0, 0);
        }
        int remembered = memory.recall(stream, max);
        int target = remembered > 0 ? remembered : Math.max(1, max / 2);
        return port.setVolume(stream, clamp(target, max), 0);
    }

    // ---------------- 旋钮 / 方向键 ----------------

    /**
     * 一次导航动作（车机没有触摸屏，全部功能必须能靠方向键走完）。
     *
     * <ul>
     *   <li>{@link #NAV_UP} / {@link #NAV_DOWN}：换行，到头不循环（循环会让用户不知道自己在哪）；</li>
     *   <li>{@link #NAV_PLUS} / {@link #NAV_MINUS}：当前行加 / 减一档，到头钳住；</li>
     * </ul>
     *
     * <p>换行跨过不可用的行会跳过：一台车没有导航这一路时，上下键不该停在一条灰行上。
     *
     * @param action 导航动作
     * @return {@link #HANDLED} 表示已消费；{@link #IGNORED} 表示不认识（调用方交还系统）
     */
    public int navigate(int action) {
        if (!open) {
            return IGNORED;
        }
        if (action == NAV_UP) {
            return moveRow(-1);
        }
        if (action == NAV_DOWN) {
            return moveRow(1);
        }
        if (action == NAV_PLUS) {
            stepLevel(1);
            return HANDLED;
        }
        if (action == NAV_MINUS) {
            stepLevel(-1);
            return HANDLED;
        }
        return IGNORED;
    }

    /**
     * 触摸直接选中某一行（触摸屏的入口，键盘仍走 {@link #navigate(int)}）。
     *
     * <p><b>为什么由状态机提供而不是 UI 自己记</b>：「当前是哪一路」只有这里一份真值，
     * UI 自己存一个「被点中的行」会与方向键那条路径分叉——触摸选中之后按一下右键，
     * 会调到用户没看到的另一路上。
     *
     * <p>不可用的行点不中（与 {@link #moveRow(int)} 跳过灰行的口径一致），
     * 面板没开时也不认（那是别人的界面在收事件）。
     *
     * @param index 行号（{@link VolumeStreams} 的下标）
     * @return {@link #HANDLED} 表示已选中；{@link #IGNORED} 表示这一行不该被选中
     */
    public int selectRow(int index) {
        if (!open || index < 0 || index >= VolumeStreams.count() || !availableOf(index)) {
            return IGNORED;
        }
        if (row == index) {
            return HANDLED;     // 已经在这一行：不重画也不重复通知
        }
        row = index;
        notifyChanged();
        return HANDLED;
    }

    /**
     * 返回键：关掉弹窗。
     *
     * @return {@link #CLOSED}；面板本来就没开时返回 {@link #IGNORED}（不吞键）
     */
    public int back() {
        if (!open) {
            return IGNORED;
        }
        close();
        return CLOSED;
    }

    // ---------------- 监听 ----------------

    /** 注册变更回调；null 忽略。 */
    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    /** 注销。 */
    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ---------------- 内部 ----------------

    /** 上下移动：跳过不可用的行，到头不动。 */
    private int moveRow(int direction) {
        int from = row;
        int next = from + direction;
        while (next >= 0 && next < VolumeStreams.count()) {
            if (availableOf(next)) {
                row = next;
                notifyChanged();
                return HANDLED;
            }
            next += direction;
        }
        return HANDLED;     // 到头了：仍然消费这次按键，不让它把焦点带出弹窗
    }

    /** 左右调量：走与 {@link #setLevel} 同一条下发路径。 */
    private void stepLevel(int delta) {
        if (!availableOf(row)) {
            return;
        }
        int target = levelOf(row) + delta;
        if (setLevel(row, target)) {
            notifyChanged();
        }
    }

    private void notifyChanged() {
        for (Listener l : listeners) {
            l.onVolumeChanged();
        }
    }

    private static int clamp(int level, int max) {
        if (level < 0) {
            return 0;
        }
        return Math.min(level, max);
    }
}
