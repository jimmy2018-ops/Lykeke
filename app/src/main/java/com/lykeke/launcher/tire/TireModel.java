package com.lykeke.launcher.tire;

import com.lykeke.launcher.desktop.CardStateMapper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 胎压状态机（domain 层，纯 Java，零 android import）。
 *
 * <p>职责只有一件：把数据源给的原始读数变成「四轮压力 + 四轮分级 + 时间戳 + 连接态」
 * 这一份快照，并通知监听者。分级一律委托 {@link CardStateMapper#classifyTire(float, float,
 * float, float, float)}，本类不内联任何阈值。
 *
 * <p>三条状态规则：
 * <ul>
 *   <li><b>有读数</b>：按当前阈值分级，写入 {@link #lastUpdate()}；</li>
 *   <li><b>无读数</b>（NaN / 非正数 / 数组缺位）：该轮判离线，<b>不编造数值</b>；</li>
 *   <li><b>降级演示态</b>（{@link #enterDemoState()}）：OBD 连不上或本车没有胎压 PID 时
 *       由编排层调用 —— 清空全部读数、四轮全离线、连接置 false，界面照常渲染。</li>
 * </ul>
 *
 * <p>线程：本类不做线程切换，所有写入都在调用方线程；因此监听回调也在调用方线程触发，
 * UI 接入方（{@code desktop/TireHost}）自己负责切主线程。
 */
public final class TireModel implements ITireModel {

    /** 轮位数量，与卡片族保持一致。 */
    public static final int WHEEL_COUNT = CardStateMapper.TIRE_WHEEL_COUNT;

    /**
     * 当前分级阈值。
     *
     * 写它的在主线程（用户按保存），读它的在 OBD 轮询线程（{@code applyReadings}），
     * 而阈值是「一组自洽的四个数」，必须整组可见——漏一个写屏障就可能让轮询线程
     * 看到「新的危险下限 + 旧的警告下限」，而那正是 {@code isValid()} 明确要排除的状态。
     */
    private volatile TireSettings.Thresholds thresholds;
    private final List<TireListener> listeners = new CopyOnWriteArrayList<TireListener>();
    private final float[] pressures = new float[WHEEL_COUNT];
    private final int[] levels = new int[WHEEL_COUNT];

    private long lastUpdate;
    private boolean connected;

    /** 默认阈值（卡片族常量）的模型。 */
    public TireModel() {
        this(TireSettings.Thresholds.defaults());
    }

    /**
     * @param thresholds 分级阈值；传 null 回退到卡片族默认值
     */
    public TireModel(TireSettings.Thresholds thresholds) {
        this.thresholds = thresholds != null ? thresholds : TireSettings.Thresholds.defaults();
        clearReadings();
    }

    // ---------------- 写入 ----------------

    /**
     * 写入一批读数并重新分级。
     *
     * @param readings 四轮压力（bar），顺序 左前 / 右前 / 左后 / 右后；
     *                 数组为 null、长度不足或某轮为 NaN 时，该轮记离线
     * @param nowMs    本次读数的时刻（{@code System.currentTimeMillis()}），作为 {@link #lastUpdate()}
     */
    public void applyReadings(float[] readings, long nowMs) {
        // 每轮各读一次字段就可能「前两轮用新线、后两轮用旧线」——一组读数跨两套阈值
        // 判出来的分档是自相矛盾的。读一次快照，四轮必用同一组。
        TireSettings.Thresholds snapshot = thresholds;
        for (int i = 0; i < WHEEL_COUNT; i++) {
            float bar = valueAt(readings, i);
            pressures[i] = bar;
            levels[i] = CardStateMapper.classifyTire(bar, snapshot.dangerLowBar,
                    snapshot.warnLowBar, snapshot.normalHighBar, snapshot.warnHighBar);
        }
        lastUpdate = nowMs;
        notifyListeners();
    }

    /** 数据源连接状态变化。只改标志，不动读数；重复设置同值不通知。 */
    public void setConnected(boolean connected) {
        if (this.connected == connected) {
            return;
        }
        this.connected = connected;
        notifyListeners();
    }

    /**
     * 进入演示态：清空全部读数、四轮全离线、连接置 false。
     *
     * <p>用于「OBD 连不上 / 本车不支持胎压 PID」的降级路径：界面显示传感器离线，
     * 不崩、不转圈、不编造数值。{@link #lastUpdate()} 保留上次成功读数的时刻，
     * 便于界面区分「从未读到」与「读到过但现在断了」（0 表示从未读到）。
     */
    public void enterDemoState() {
        clearReadings();
        connected = false;
        notifyListeners();
    }

    // ---------------- 读取 ----------------

    @Override
    public float[] pressures() {
        return pressures.clone();
    }

    @Override
    public int[] levels() {
        return levels.clone();
    }

    @Override
    public long lastUpdate() {
        return lastUpdate;
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public void addListener(TireListener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    @Override
    public void removeListener(TireListener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    /** 当前生效的阈值，供设置界面回显。 */
    public TireSettings.Thresholds thresholds() {
        return thresholds;
    }

    /**
     *
     * <p><b>为什么不重新分级</b>：本方法只换阈值，不动已有读数与分级。
     * 「用新线把当前读数重算一遍」是调用方的事（{@code desktop/TireHost#applyThresholds}
     * 接着调 {@link #applyReadings(float[], long)}），那样「何时重算」的判据只有一处——
     * 本类不必知道「有没有有效读数」这种界面侧的问题。
     *
     * <p>非法值（{@code null} 或 {@link TireSettings.Thresholds#isValid()} 为假）整笔丢弃：
     * 留着旧阈值继续判定，比换成一组「危险下限高于警告下限」的阈值安全——后者会让
     * 每一轮读数都被判成矛盾状态。
     *
     * @param value 新阈值
     * @return true 表示已换上新阈值
     */
    public boolean setThresholds(TireSettings.Thresholds value) {
        if (value == null || !value.isValid()) {
            return false;
        }
        thresholds = value;
        return true;
    }

    /** 四轮中最严重的在线分级；四轮全离线返回 {@code TIRE_OFFLINE}。 */
    public int summaryLevel() {
        return CardStateMapper.worstTireStatus(levels);
    }

    // ---------------- 内部 ----------------

    /** 清读数：压力置 NaN、分级置离线，不动 {@link #lastUpdate}。 */
    private void clearReadings() {
        for (int i = 0; i < WHEEL_COUNT; i++) {
            pressures[i] = Float.NaN;
            levels[i] = CardStateMapper.TIRE_OFFLINE;
        }
    }

    /** 取某轮读数；缺位与非法值统一按 NaN（离线）处理。 */
    private static float valueAt(float[] readings, int index) {
        if (readings == null || index >= readings.length) {
            return Float.NaN;
        }
        float value = readings[index];
        return CardStateMapper.isOffline(value) ? Float.NaN : value;
    }

    /** 通知监听者；传快照，监听者改不动模型内部状态。 */
    private void notifyListeners() {
        if (listeners.isEmpty()) {
            return;
        }
        float[] pressureSnapshot = pressures.clone();
        int[] levelSnapshot = levels.clone();
        for (TireListener l : listeners) {
            l.onTireChanged(pressureSnapshot.clone(), levelSnapshot.clone());
        }
    }
}
