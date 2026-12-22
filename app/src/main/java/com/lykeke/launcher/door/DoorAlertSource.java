package com.lykeke.launcher.door;

import com.lykeke.launcher.domain.AlertSource;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.AlertTextSource;
import com.lykeke.launcher.domain.DrivingState;

/**
 * 车门告警源：把「行驶中 + 有门未关」接进告警浮层（纯 Java，零 android import）。
 *
 * <p>判级口径来自 {@code docs/告警源盘点与仲裁契约.md} §1.4：
 * <ul>
 *   <li>行车未关门提醒开关开着 + 确证在行驶 + 至少一门未关
 *       → {@link AlertState#WARN}；</li>
 *   <li>开关关着、行驶状态拿不到、快照不可用、门全关 → <b>不浮带</b>。</li>
 * </ul>
 *
 * <p><b>行驶状态拿不到就按不报处理，不默认静止</b>：{@link DrivingState#isDriving()}
 * 只有在确证行驶档时才为 true；未知、驻车、倒车、空档一律 false，本类据此直接返回
 * {@link AlertState#none()}。不拿「没收到档位」去猜一个静止或行驶的结论。
 *
 * <p><b>只看门、不看窗</b>：设计口径是「行驶中门未关」，车窗由车门行文案单独表达，
 * 不参与本告警的判级（{@link DoorSnapshot#openedWindowCount} 不读）。
 *
 * <p><b>开关在构造期定一次</b>：{@code doorEnabled} 取的是接线那一刻
 * {@code DriveWarnSettings.isDoorEnabled()} 的值。用户改开关后，接线方重建一个
 * 本类实例再登记进聚合器即可（聚合器按来源 id 去重，会原地替换）。
 *
 * <p><b>本类不判浮不浮</b>：它只回答「车门此刻报什么等级的告警」。优先级、滞回、
 * 最短显示全部在 {@code domain/AlertAggregator}——单一所有者。
 *
 * <p>线程：{@link #sample(long)} 只读 {@link DoorSignalSource} 的快照（无状态、幂等），
 * 由接线方在主线程调用。
 */
public final class DoorAlertSource implements AlertSource {

    /** 来源标识：优先级表的第二位。 */
    public static final String ID = "door";

    /**
     * 「查看」动作标识。
     *
     * <p>非 null 即意味着带上那枚动作片可获焦（§4A.8：带默认不进主焦点链，
     * 唯一可选站是「查看」）。动作指向哪里由 UI 层按这个串决定，本层只给标识。
     */
    public static final String ACTION_OPEN = "open:door";

    private final DoorSignalSource source;
    private final boolean doorEnabled;
    private final DrivingState driving;
    private final AlertTextSource texts;

    /**
     * @param source      车门车窗信号源；null 时恒不报
     * @param doorEnabled 行车未关门提醒开关（{@code DriveWarnSettings.isDoorEnabled()} 的当前值）
     * @param driving     行驶状态取值口；null 或未确证行驶时不报
     * @param texts       文案来源；null 时退回 {@link AlertTextSource#empty()}（只出判定不出文案）
     */
    public DoorAlertSource(DoorSignalSource source, boolean doorEnabled,
                           DrivingState driving, AlertTextSource texts) {
        this.source = source;
        this.doorEnabled = doorEnabled;
        this.driving = driving;
        this.texts = texts != null ? texts : AlertTextSource.empty();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public AlertState sample(long nowMs) {
        if (!doorEnabled) {
            return AlertState.none();
        }
        if (driving == null || !driving.isDriving()) {
            return AlertState.none();
        }
        DoorSnapshot snapshot = readSnapshot();
        if (snapshot == null) {
            return AlertState.none();
        }
        int opened = snapshot.openedDoorCount;
        if (opened <= 0) {
            return AlertState.none();
        }
        return AlertState.of(AlertState.WARN, ID,
                texts.value(ID, opened), texts.detail(ID, AlertState.WARN, opened),
                ACTION_OPEN, nowMs, AlertState.DEFAULT_TTL_MS);
    }

    /** 读一次快照；源为 null 或读抛异常按不可用处理，不把异常抛给聚合器。 */
    private DoorSnapshot readSnapshot() {
        if (source == null) {
            return null;
        }
        try {
            return source.readSnapshot();
        } catch (RuntimeException e) {
            // 来源坏了按「这一来源没有告警」处理：宁可少一条带，也不让异常杀掉调用方的采样链
            return null;
        }
    }
}
