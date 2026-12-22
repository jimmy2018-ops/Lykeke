package com.lykeke.launcher.hud;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HUD 扫描的状态机（纯 Java，零 android import，可在 JVM 上直接单测）。
 *
 * <p>差距表 #86 补的是「扫描时要有进度与结果、能取消、会超时」。
 * 这三件事全是状态判定，不该藏在弹层的 {@code View} 里 —— 藏在 View 里就只有
 * 「装到车上看一眼」一种验证方式，而看不到的恰恰是「超时那一刻到底停没停」。
 *
 * <p><b>四态</b>：
 * <table border="1">
 *   <caption>状态与语义</caption>
 *   <tr><th>状态</th><th>何时进入</th><th>弹层上写什么</th></tr>
 *   <tr><td>{@link #SEARCHING}</td><td>开始扫描，且未到超时</td><td>「正在找… 已找到 N 台」</td></tr>
 *   <tr><td>{@link #FOUND}</td><td>用户点了停止，且至少找到一台</td><td>「找到 N 台」+ 列表</td></tr>
 *   <tr><td>{@link #EMPTY}</td><td>用户点了停止，一台都没找到</td><td>「没找到设备」+ 排查建议</td></tr>
 *   <tr><td>{@link #TIMEOUT}</td><td>扫到 {@link #timeoutMs()} 仍未停</td><td>「搜了 N 秒没结果，已停止」</td></tr>
 *   <tr><td>{@link #CANCELLED}</td><td>用户点了取消</td><td>弹层关闭</td></tr>
 * </table>
 *
 * <p><b>超时是硬约束</b>：{@link #tick(long)} 一旦越过时限就<b>自己</b>进
 * {@link #TIMEOUT} 并返回「该停了」，调用方必须据此停扫。之后任何一台设备再来
 * 都不再进列表 —— 「超时之后还偷偷接着扫」是这块最容易被写错的地方。
 *
 * <p><b>去重</b>：同一台设备在扫描窗口里会被反复上报（BLE 广播就是这么发的），
 * 按地址去重，保留第一次见到的名字（后来经常给空名字）。
 */
public final class HudScanState {

    /** 正在扫描。 */
    public static final int SEARCHING = 0;
    /** 已停止，找到至少一台。 */
    public static final int FOUND = 1;
    /** 已停止，一台都没找到。 */
    public static final int EMPTY = 2;
    /** 到时限自动停止。 */
    public static final int TIMEOUT = 3;
    /** 用户取消。 */
    public static final int CANCELLED = 4;

    /** 默认扫描时限（毫秒）：30 秒。再长用户就以为界面死了。 */
    public static final long DEFAULT_TIMEOUT_MS = 30_000L;

    /** 扫描结果条目（不可变）。 */
    public static final class Found {
        /** 蓝牙地址（连接用）。 */
        public final String address;
        /** 设备名；可能为空。 */
        public final String name;

        Found(String address, String name) {
            this.address = address;
            this.name = name == null ? "" : name;
        }

        /** 界面上显示的文本：名字 + 地址后 6 位，不展示完整 MAC。 */
        public String label() {
            String shown = name.isEmpty() ? "未命名" : name;
            return shown + " · " + BleHudChannel.shortAddr(address);
        }

        @Override
        public String toString() {
            return label();
        }
    }

    private final long timeoutMs;
    private final Map<String, Found> found = new LinkedHashMap<String, Found>();
    private int status = SEARCHING;
    private long elapsedMs;

    /** 用默认 30 秒时限。 */
    public HudScanState() {
        this(DEFAULT_TIMEOUT_MS);
    }

    /**
     * @param timeoutMs 扫描时限（毫秒），小于等于 0 时取 {@link #DEFAULT_TIMEOUT_MS}
     */
    public HudScanState(long timeoutMs) {
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
    }

    /**
     * 上报一台设备。
     *
     * @param address 蓝牙地址；为空时忽略（没有地址的条目没法连）
     * @param name    设备名，可为 null / 空
     * @return true 表示这是<b>新</b>设备（已去重）；非扫描中时恒为 false
     */
    public boolean add(String address, String name) {
        if (status != SEARCHING || address == null || address.trim().isEmpty()) {
            return false;
        }
        String key = HudSettingsStore.normalizeAddress(address);
        if (found.containsKey(key)) {
            return false;
        }
        found.put(key, new Found(key, name));
        return true;
    }

    /**
     * 推进时钟。
     *
     * @param nowElapsedMs 扫描已进行的毫秒数（单调递增，不要传系统墙上时间）
     * @return true 表示刚越过时限、调用方<b>必须停扫</b>；已停止过或尚未越线时返回 false
     */
    public boolean tick(long nowElapsedMs) {
        if (status != SEARCHING) {
            return false;
        }
        elapsedMs = Math.max(elapsedMs, nowElapsedMs);
        if (elapsedMs < timeoutMs) {
            return false;
        }
        status = TIMEOUT;
        return true;
    }

    /**
     * 用户主动停止（「停止扫描」按钮）。
     *
     * @return 停止后的状态：{@link #FOUND} 或 {@link #EMPTY}；已经停止过则返回当前状态
     */
    public int stop() {
        if (status != SEARCHING) {
            return status;
        }
        status = found.isEmpty() ? EMPTY : FOUND;
        return status;
    }

    /** 用户取消整个弹层。 */
    public void cancel() {
        status = CANCELLED;
    }

    /**
     * 清空已找到的设备（换了一个扫描目的时用）。
     *
     * @return true 表示表里本来有东西、已被清空
     */
    public boolean clearDevices() {
        if (found.isEmpty()) {
            return false;
        }
        found.clear();
        return true;
    }

    /** 当前状态，取值 {@code SEARCHING} / {@code FOUND} / {@code EMPTY} / {@code TIMEOUT} / {@code CANCELLED}。 */
    public int status() {
        return status;
    }

    /** 是否还在扫（只有这一态下才该调 {@link #add}）。 */
    public boolean isSearching() {
        return status == SEARCHING;
    }

    /** 已找到几台（去重后）。 */
    public int foundCount() {
        return found.size();
    }

    /** 已进行毫秒数。 */
    public long elapsedMs() {
        return elapsedMs;
    }

    /** 扫描时限（毫秒）。 */
    public long timeoutMs() {
        return timeoutMs;
    }

    /** 已找到的设备，按首次上报顺序；只读。 */
    public List<Found> devices() {
        return Collections.unmodifiableList(new ArrayList<Found>(found.values()));
    }

    /**
     * 再搜一轮：回到 {@link #SEARCHING}，清空计时，<b>保留</b>已找到的设备。
     *
     * <p>保留结果是有意的：用户点「再搜一次」往往是想看看有没有新设备探头，
     * 把已经找到的那几台清掉会让他重新等一遍。已停过的状态才能重置，
     * 正在扫的时候调它是空操作。
     *
     * @return true 已重置回扫描中
     */
    public boolean restart() {
        if (status == SEARCHING) {
            return false;
        }
        status = SEARCHING;
        elapsedMs = 0L;
        return true;
    }

    /**
     * 停在「已结束」的那一态。
     *
     * @return true 表示扫描已结束（找到 / 没找到 / 超时 / 取消），界面上不该再有「正在找…」
     */
    public boolean isFinished() {
        return status != SEARCHING;
    }
}
