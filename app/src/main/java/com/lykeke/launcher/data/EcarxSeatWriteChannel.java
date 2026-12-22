package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.climate.ISeatWriteChannel;

/**
 * 把 {@link ISeatWriteChannel} 的契约落到 {@code CarPropertyManager.setProperty} 上。
 *
 * <p><b>反射路径</b>：复用 {@link CarClimateBridge#rawSetForSeat(int, int, int)}——
 * {@code CarPropertyManager} 的类解析（{@code Car.createCar} + {@code getCarManager}）
 * 只在 {@link CarClimateBridge} 里写一次，本类不再持有独立的反射栈；
 * 写调用是 {@code setIntProperty} 或 {@code setProperty}，由 {@link CarClimateBridge} 分发。
 * 全反射、全 try-catch Throwable，非 820A 上零 ClassNotFoundError 风险。
 *
 * <p><b>能力探测（{@code isOpen()}）</b>：懒探测——首次调用时向主驾座椅加热写 0
 * （幂等，原值写回无变化），写成功即标记通路已开；非 820A 时反射失败，界面保持置灰。
 *
 * <p><b>不 import android.car / com.ecarx 任何类</b>，全经 {@link CarClimateBridge}。
 *
 * <p><b>日志脱敏</b>：只写属性号与失败原因，不写车辆标识。
 */
public final class EcarxSeatWriteChannel implements ISeatWriteChannel {

    /**
     * 读写共用的 {@link CarClimateBridge} 实例——管理器缓存在此处，
     * {@link #rawSetForSeat} 通过它复用 {@code CarPropertyManager} 单例。
     */
    private final CarClimateBridge bridge;

    /** 写通路状态：null = 还没探过，true = 探过且通，false = 探过且不通。 */
    private volatile Boolean open;

    /** 仅供单测注入假写口（不经真实管理器）。 */
    private final PropertyWriter testWriter;

    /** 属性写的最小抽象；生产走 {@code bridge}，单测走桩。 */
    interface PropertyWriter {
        /**
         * @param propertyId 属性号
         * @param zone       区域号
         * @param value      Integer 档位值
         * @return null = 成功；非 null = 失败原因
         */
        String set(int propertyId, int zone, int value);
    }

    /** 生产构造。 */
    public EcarxSeatWriteChannel(Context context) {
        this(context, null);
    }

    /** 包私有构造：注入假写口（单测用）。 */
    EcarxSeatWriteChannel(Context context, PropertyWriter testWriter) {
        this.bridge = new CarClimateBridge(context != null ? context.getApplicationContext() : null);
        this.testWriter = testWriter;
        if (testWriter != null) {
            // 桩写口视为已探测通过，直接标记为开
            this.open = Boolean.TRUE;
        }
    }

    @Override
    public boolean isOpen() {
        Boolean cached = open;
        if (cached != null) {
            return cached.booleanValue();
        }
        // 懒探测：写一次主驾加热 0（幂等，写回原值无变化）。
        // 非 820A 时反射失败，探测失败，按钮保持置灰，没有异常外溢。
        synchronized (this) {
            if (open == null) {
                String result = doSet(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_DRIVER, 0);
                open = Boolean.valueOf(result == null);
            }
            return open.booleanValue();
        }
    }

    /**
     * 探测写能力：写一次主驾加热当前值（原值写回，幂等）。
     *
     * <p><b>当前生产零调用</b>：本版本没有座椅诊断页，此方法仅供将来接入诊断入口时使用。
     * 能力探测已由 {@link #isOpen()} 懒触发，无需手动调用本方法。
     *
     * @param currentLevel 当前主驾座椅加热档位（写回原值 = 无变化）
     * @return null = 探测成功（通路开启）；非 null = 失败原因
     */
    public synchronized String probe(int currentLevel) {
        if (open != null) {
            return open ? null : "写通路已探测但不可用";
        }
        String result = doSet(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_DRIVER, currentLevel);
        open = Boolean.valueOf(result == null);
        return result;
    }

    @Override
    public synchronized String set(int propertyId, int zone, int level) {
        if (!isOpen()) {
            return "本车机不支持座椅下发，仅保存为本地档位";
        }
        return doSet(propertyId, zone, level);
    }

    // ---- 内部 ----

    private String doSet(int propertyId, int zone, int level) {
        if (testWriter != null) {
            return testWriter.set(propertyId, zone, level);
        }
        return bridge.rawSetForSeat(propertyId, zone, level);
    }

    /** 单测入口：清除探测缓存，让下一次 probe() 重跑。 */
    static void resetForTest(EcarxSeatWriteChannel ch) {
        ch.open = null;
    }
}
