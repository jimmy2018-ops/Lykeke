package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯页面结果（不可变 final 值对象，domain 层，纯 Java）。
 *
 * <p>ARCHITECTURE.md §2.24.8.1：
 * <ul>
 *   <li>Kind 仅含 READY, REFRESHED, DENIED, BUSY, FAILED。</li>
 *   <li>READY / REFRESHED 携带非 null capabilities/snapshot；REFRESHED 另带实际 refreshOutcome。</li>
 *   <li>DENIED / BUSY / FAILED 不携带状态。</li>
 *   <li>不得携带异常、Context、View、controller 或可执行动作。</li>
 * </ul>
 */
public final class AmbientPageResult {

    /** 结果类别。 */
    public enum Kind {
        /** 初始后台构造完成，携带 capabilities/snapshot。 */
        READY,
        /** 显式刷新完成，携带 capabilities/snapshot/refreshOutcome。 */
        REFRESHED,
        /** 准入失败。 */
        DENIED,
        /** 资源占用（构造在途或已有活跃会话）。 */
        BUSY,
        /** 构造或运行失败。 */
        FAILED
    }

    public final Kind kind;
    public final long generation;
    public final AmbientCapabilities capabilities;
    public final AmbientStateSnapshot snapshot;
    public final CommandOutcome refreshOutcome;

    private AmbientPageResult(Kind kind, long generation,
            AmbientCapabilities capabilities, AmbientStateSnapshot snapshot,
            CommandOutcome refreshOutcome) {
        this.kind = kind;
        this.generation = generation;
        this.capabilities = capabilities;
        this.snapshot = snapshot;
        this.refreshOutcome = refreshOutcome;
    }

    public static AmbientPageResult ready(
            long generation, AmbientCapabilities caps, AmbientStateSnapshot snapshot) {
        return new AmbientPageResult(Kind.READY, generation, caps, snapshot, null);
    }

    public static AmbientPageResult refreshed(
            long generation, AmbientCapabilities caps,
            AmbientStateSnapshot snapshot, CommandOutcome outcome) {
        return new AmbientPageResult(Kind.REFRESHED, generation, caps, snapshot, outcome);
    }

    public static AmbientPageResult denied(long generation) {
        return new AmbientPageResult(Kind.DENIED, generation, null, null, null);
    }

    public static AmbientPageResult busy(long generation) {
        return new AmbientPageResult(Kind.BUSY, generation, null, null, null);
    }

    public static AmbientPageResult failed(long generation) {
        return new AmbientPageResult(Kind.FAILED, generation, null, null, null);
    }
}
