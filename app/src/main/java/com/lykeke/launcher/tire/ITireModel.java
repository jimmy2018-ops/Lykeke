package com.lykeke.launcher.tire;

/**
 * 胎压界面状态机契约（ARCHITECTURE.md §2.4）。
 *
 * <p>界面只读这一份快照：四轮压力值、四轮分级、上次更新时间、数据源是否连接。
 * 底下走 OBD 蓝牙还是别的数据源，界面不关心；没有数据源时按「传感器离线」渲染，
 * <b>任何情况下都不编造数值</b>（无读数的轮位一律 {@link Float#NaN}）。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #pressures()} 与 {@link #levels()} 返回的是<b>快照</b>，调用方不得修改，
 *       改了也不会回写模型；</li>
 *   <li>分级取值只用 {@code CardStateMapper} 的 {@code TIRE_NORMAL / TIRE_WARN /
 *       TIRE_DANGER / TIRE_OFFLINE}，不另立一套同义常量；</li>
 *   <li>监听回调在「写入线程」上触发（OBD 轮询线程），UI 接入方负责切主线程，
 *       见 {@code desktop/TireHost}。</li>
 * </ul>
 */
public interface ITireModel {

    /**
     * 四轮胎压，单位 bar，顺序为左前 / 右前 / 左后 / 右后。
     * 无有效读数的轮位为 {@link Float#NaN}，不填 0、不填估计值。
     */
    float[] pressures();

    /**
     * 四轮分级，顺序与 {@link #pressures()} 一致。
     * 取值见 {@code CardStateMapper.TIRE_NORMAL / TIRE_WARN / TIRE_DANGER / TIRE_OFFLINE}。
     */
    int[] levels();

    /** 上次成功拿到读数的时刻（{@code System.currentTimeMillis()}）；从未拿到过返回 0。 */
    long lastUpdate();

    /** OBD（或其它数据源）当前是否已连接并在读数。 */
    boolean isConnected();

    /**
     * 注册监听者。注册后不会立刻回灌当前值，调用方自己先读一次快照再注册。
     *
     * @param l 监听者，可为 null（视为不注册）
     */
    void addListener(TireListener l);

    /**
     * 注销监听者，与 {@link #addListener} 配对使用。
     *
     * <p>本方法不在 ARCHITECTURE.md §2.4 的方法清单里，是接入侧必需的补充：
     * 桌面胎贴是长生命周期 View，只加不减必然把 View 拖在模型上造成泄漏。
     *
     * @param l 监听者，可为 null
     */
    void removeListener(TireListener l);

    /** 胎压变化回调。 */
    interface TireListener {
        /**
         * 读数或分级发生变化。
         *
         * @param pressures 四轮压力快照（bar），无读数为 NaN
         * @param levels    四轮分级快照
         */
        void onTireChanged(float[] pressures, int[] levels);
    }
}
