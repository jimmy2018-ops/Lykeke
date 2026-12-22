package com.lykeke.launcher.climate;

/**
 *
 * <p><b>为什么不复用 {@code IHvacWriteChannel}</b>：座椅写走的是
 * {@code CarPropertyManager.setProperty(propertyId, zone, value)} 路径，
 * 不是 {@code VendorApiCandidates} 里的 setter 候选表——两条路径的参数格式不同，
 * 强行塞进同一个接口会让 data 层的实现分叉成两条异型逻辑。
 * 单独一个接口，各自的实现只做自己那件事。
 *
 * <p><b>能力门</b>：{@link #isOpen()} 只认「{@code CarPropertyManager} 实例可取到
 * 且写一次没有抛 {@code SecurityException}」，与 820A 车控能力判定一致。
 * 未探过时恒 false——启动过程中不会自己变 true。
 *
 * <p><b>失败语义同 {@code IHvacWriteChannel}</b>：
 * {@link #set(int, int, int)} 返回 {@code null} 表示成功，
 * 返回非 null 是这次没写成的人话原因，调用方不改本地状态。
 *
 * <p><b>线程</b>：实现必须线程安全。
 */
public interface ISeatWriteChannel {

    /**
     * 写通路是否已开启。
     *
     * @return true 表示可以真下发到车上
     */
    boolean isOpen();

    /**
     * 写一次座椅档位。
     *
     * @param propertyId {@code Hvac800Ids.SEAT_HEAT} 或 {@code Hvac800Ids.SEAT_VENT}
     * @param zone       {@code Hvac800Ids.ZONE_DRIVER} 或 {@code Hvac800Ids.ZONE_PASSENGER}
     * @param level      档位 0 ~ 3
     * @return {@code null} 表示成功；非 null 是失败原因，调用方不改本地状态
     */
    String set(int propertyId, int zone, int level);

    /**
     * 通路永远关闭的哨兵：非 820A / 未探过时使用，调用方据此置灰而不假装成功。
     */
    ISeatWriteChannel CLOSED = new ISeatWriteChannel() {
        @Override
        public boolean isOpen() {
            return false;
        }

        @Override
        public String set(int propertyId, int zone, int level) {
            return "写通路未开启";
        }
    };
}
