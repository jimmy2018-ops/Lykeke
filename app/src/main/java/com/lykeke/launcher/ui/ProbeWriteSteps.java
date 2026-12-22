package com.lykeke.launcher.ui;

/**
 * 「测试写能力」真写那一步的判定链（UI 表现层，纯逻辑、零 Android 依赖）。
 *
 * <p><b>为什么单独一个类</b>：判定链（驻车 → 取当前值 → 写回 → 回述）是这一步唯一的
 * 安全逻辑，必须能被 JVM 单测逐格钉住。而 {@code ProbeWriteAction} 要弹 {@code AlertDialog}、
 * 要取 {@code Context} 字符串，没有设备就跑不起来。把纯判定搬出来，
 * 空调开着一点就把车真的关掉。
 *
 * <p><b>值只有一个来源</b>：{@link IHvacWritePort#currentPowerValue()}。
 * 它返回 {@code null}（读不到车上此刻的真值）时，本类<b>整步放弃</b>，
 * 绝不拿常数或默认值顶上。这条比「测出写能力」重要得多。
 *
 * <p><b>顺序不可换</b>：先判驻车，再取值。反过来会在行驶中白读一次车控。
 */
final class ProbeWriteSteps {

    /** 没有写能力出口时的那句话。 */
    static final String NO_PORT = "没有车控写能力出口";

    /** 结论档位。 */
    enum Outcome {
        /** 真的写成了，「下发值」= 调用方读到的当前值。 */
        DONE,
        /** 没有确证在驻车，一次也没碰车控。 */
        NOT_PARKED,
        /** 读不到车上此刻的真实值，一次也没碰车控。 */
        NO_CURRENT,
        /** 真写被拒或抛异常。 */
        FAILED,
    }

    /**
     * 一次真写的结果（不可变）。
     *
     * <p>带 {@link #written} 是为了让单测能断言「下发的正是当前值」——
     * 只看 {@link #outcome} 分不出「写成功」与「写成功但值错了」。
     */
    static final class Result {

        /** 结论档位。 */
        final Outcome outcome;

        /** 实际交给 {@link IHvacWritePort#writeBack(int)} 的值；没走到那一步时为 0。 */
        final int written;

        /** 失败原因（人话中文）；成功或未执行时为空串。 */
        final String reason;

        private Result(Outcome outcome, int written, String reason) {
            this.outcome = outcome;
            this.written = written;
            this.reason = reason == null ? "" : reason;
        }
    }

    private ProbeWriteSteps() {
    }

    /**
     * 走完整条判定链。
     *
     * @param port        写能力出口；null 直接判 {@link Outcome#FAILED}
     * @param beforeWrite 即将真写前的通知（页面用它挂「正在写一次…」）；可为 null
     * @return 结论，永不为 null
     */
    static Result run(IHvacWritePort port, Runnable beforeWrite) {
        if (port == null) {
            return new Result(Outcome.FAILED, 0, NO_PORT);
        }
        if (!port.parked()) {
            return new Result(Outcome.NOT_PARKED, 0, "");
        }
        Integer current = port.currentPowerValue();
        if (current == null) {
            return new Result(Outcome.NO_CURRENT, 0, "");
        }
        if (beforeWrite != null) {
            beforeWrite.run();
        }
        int value = current.intValue();
        String failure = port.writeBack(value);
        return failure == null
                ? new Result(Outcome.DONE, value, "")
                : new Result(Outcome.FAILED, value, failure);
    }
}
