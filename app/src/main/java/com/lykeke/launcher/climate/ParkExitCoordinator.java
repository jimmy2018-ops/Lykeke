package com.lykeke.launcher.climate;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p><b>它把三件事接起来</b>：{@link ParkExitSignalSource}（人走了没有）→
 * {@link ParkExitPolicy}（该做什么）→ {@link IHvacController}（真去关空调）。
 * 三者各自独立、各自可测；本类只做编排，不含任何判定规则。
 *
 * <p><b>边沿触发，不做电平执行</b>：{@link #onTick()} 会被上层按固定节拍调用，
 * 而「已下车」是一个持续为真的状态。如果每个节拍都执行一次，{@code REMIND_ONLY}
 * 档会每秒提醒一次。所以本类只在 {@code false → true} 那一次动作，并在
 * {@code true → false}（人回来了）时复位——{@link #consumeAction()} 取走结论后清空。
 *
 * <p><b>安全口径（三层）</b>：
 * <ol>
 *   <li>信号源不可用 → 一次都不执行，`NONE`；</li>
 *   <li>策略是默认的 {@link ParkExitPolicy#KEEP} → 一次都不执行，`NONE`；</li>
 *   <li>只有真确证「已下车」且策略明确要求时才动空调——判不出来时与「没下车」等价，
 *       这是本项目一贯的方向（见 {@code data/ParkingState} 的同类裁决）。</li>
 * </ol>
 *
 * <p><b>不做的事</b>：不落盘策略（{@link ParkExitPolicy#save} 负责）、不弹窗、
 * 不写日志到文件、不起线程。上层要提醒就取 {@link #consumeAction()} 的结论自己弹。
 *
 * <p>零 Android import，可在 JVM 单测里直接调。
 */
public final class ParkExitCoordinator {

    /** 空调下发口（只认契约，不认识实现）。 */
    public interface HvacPort {

        /** 空调此刻是不是开着。 */
        boolean isHvacOn();

        /** 关空调（关 AC + 关总开关 + 风量归零）。 */
        void turnHvacOff();
    }

    private final ISettingsStore storage;

    /** 下车信号源；默认是「本机没有」。 */
    private ParkExitSignalSource source = UnavailableParkExitSignalSource.get();

    /** 上一次看到的「已下车」电平，用于边沿判定。 */
    private boolean lastExited;

    /** 最近一次算出的动作，取走即清。 */
    private ParkExitPolicy.Action pending = ParkExitPolicy.Action.NONE;

    /**
     * @param storage 策略落盘口；null 时读到的恒是默认档（保持不动）
     */
    public ParkExitCoordinator(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 换装下车信号源。
     *
     * @param signalSource 新信号源；null 回落到 {@link UnavailableParkExitSignalSource}
     */
    public void setSignalSource(ParkExitSignalSource signalSource) {
        this.source = signalSource != null ? signalSource : UnavailableParkExitSignalSource.get();
        this.lastExited = false;
    }

    /** 本机此刻能不能拿下车/锁车信号（界面据此决定策略选择器是否可点）。 */
    public boolean isAvailable() {
        try {
            return source.isAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 不可用原因；可用时为空串，永不为 null。 */
    public String unavailableReason() {
        if (isAvailable()) {
            return "";
        }
        String reason = source.reason();
        return reason == null ? UnavailableParkExitSignalSource.REASON : reason;
    }

    /** 当前策略（读盘，存坏了回落默认档）。 */
    public int policy() {
        return ParkExitPolicy.load(storage);
    }

    /**
     * 写策略并回读核对。
     *
     * @param policy 新策略，越界不写
     * @return 盘上确实是这个值才返回 true
     */
    public boolean setPolicy(int policy) {
        if (!ParkExitPolicy.save(storage, policy)) {
            return false;
        }
        return ParkExitPolicy.load(storage) == policy;
    }

    /**
     * 按一次节拍检查下车状态；只在「没下车 → 下车」那一刻算出动作并执行空调副作用。
     *
     * <p>本方法幂等且可被任意频率调用：同一段「已下车」只算一次。
     *
     * @param hvac 空调下发口；null 时只算动作、不执行（单测与降级都用它）
     * @return 本次是否新产生了一个动作
     */
    public boolean onTick(HvacPort hvac) {
        if (!isAvailable()) {
            lastExited = false;
            return false;
        }
        boolean exited = readExited();
        if (exited == lastExited) {
            return false;                       // 电平没变：什么都不做（这就是边沿触发）
        }
        lastExited = exited;
        if (!exited) {
            return false;                       // 人回来了：只复位，不产生动作
        }
        boolean hvacOn = hvac != null && hvac.isHvacOn();
        ParkExitPolicy.Action action = ParkExitPolicy.actionFor(policy(), hvacOn);
        if (action == ParkExitPolicy.Action.TURN_OFF && hvac != null) {
            hvac.turnHvacOff();
        }
        pending = action;
        return action != ParkExitPolicy.Action.NONE;
    }

    /**
     * 取走并清空最近一次的动作。
     *
     * <p>「取走即清」保证界面刷新多少次都只处理一次——提醒不会因为一次重绘就重复弹。
     *
     * @return 动作，没有时返回 {@link ParkExitPolicy.Action#NONE}
     */
    public ParkExitPolicy.Action consumeAction() {
        ParkExitPolicy.Action action = pending;
        pending = ParkExitPolicy.Action.NONE;
        return action;
    }

    /** 当前「已下车」电平（供单测与界面显示）。 */
    public boolean isParkExited() {
        return isAvailable() && readExited();
    }

    /** 读一次瞬时电平；源抛异常按「没下车」处理（安全侧）。 */
    private boolean readExited() {
        try {
            return source.isParkExited();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
