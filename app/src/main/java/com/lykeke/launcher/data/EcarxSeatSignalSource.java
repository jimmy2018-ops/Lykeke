package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.climate.SeatSignalSource;

/**
 * 「恒不可用」变成「能读到座椅加热属性才可用」。
 *
 * <p><b>它解决什么问题</b>：{@code climate/SeatSignalSource.UNAVAILABLE} 让座椅加热 /
 * 通风记忆三槽在界面上<b>永远置灰</b>——不是没做，是没人注入真实现。本类就是那份实现：
 * 判据只有一条「{@code CarPropertyManager.getProperty(SEAT_HEAT, zone)} 读得到值」，
 * 读得到才说可用，读不到（模拟器 / 非 820A / 权限不足 / 属性没开放）一律如实返回 false。
 *
 * <p><b>为什么是「读得到」而不是「值非零」</b>：四路档位全 0 是<b>合法状态</b>（座椅没开加热），
 * 拿它当「没信号」会把大多数时候误判成不可用。判据只能是<b>属性本身存不存在</b>：
 * {@code getProperty} 返回 null = 这台车没开这条属性。
 *
 * <p><b>只读，不写</b>：本类只调 {@code getProperty}（经 {@link CarClimateBridge} 那份
 * 已缓存的管理器实例，不重复反射）。座椅档位真正下发走的是
 * {@code climate/HvacController#setSeatHeat/setSeatVent} 那条既有出口，
 * 本轮<b>没有</b>给座椅开写通路——{@code IHvacWriteChannel} 的字段表里没有座椅，
 * 往上加编号会让「哪个编号是谁」出现第二份真相（见 {@code HvacController} 该处注释），
 * 所以写通路仍按现状关闭，界面据此置灰，<b>不伪造成功</b>。
 *
 * <p><b>能力门</b>：由 {@code domain/VehicleSignalSources#seatSignal()} 在
 * {@code ICapabilityGate.FEATURE_CAR_CONTROL} 上判过才构造；本类自己不重判，
 * 但即便构造了、属性读不到，{@link #isReady()} 也会 false —— 两道保险。
 *
 * <p><b>不 import 任何 android.car / 厂商类</b>：{@link CarClimateBridge} 已是全反射，
 * 本类只经它读值，非 820A 上零 ClassNotFoundError 风险。
 */
public final class EcarxSeatSignalSource implements SeatSignalSource {

    /** 属性读取口；生产为真实 {@link CarClimateBridge}，单测可注入桩。 */
    private final SeatPropertyReader reader;

    /**
     * 包私有的最小读口：只回答「这条座椅属性读得到吗」一件事。
     *
     * <p>把 {@link CarClimateBridge} 收在这一个方法后面，单测不必去造
     * {@code CarPropertyManager} 的替身（它有几十个抽象方法，造不出来），
     * 与 {@code CarClimateBridge#ValueSource} 同一范式。
     */
    interface SeatPropertyReader {
        /**
         * @param propertyId 属性号（{@link Hvac800Ids}）
         * @param zone       区域号
         * @return 读到的原始值；读不到返回 null
         */
        Object read(int propertyId, int zone);
    }

    /**
     * 生产构造：只保存上下文，<b>不做任何反射</b>（首次 {@link #isReady()} 才读）。
     *
     * @param context 上下文；null 时 {@link #isReady()} 恒 false
     */
    public EcarxSeatSignalSource(Context context) {
        this(bridgeReader(context));
    }

    /** 包私有构造：注入桩读口（单测用）。 */
    EcarxSeatSignalSource(SeatPropertyReader reader) {
        this.reader = reader;
    }

    /** 生产读口：套一层 {@link CarClimateBridge}，复用它的管理器实例缓存。 */
    private static SeatPropertyReader bridgeReader(Context context) {
        final CarClimateBridge bridge = new CarClimateBridge(context);
        return new SeatPropertyReader() {
            @Override
            public Object read(int propertyId, int zone) {
                return bridge.rawValueForSeat(propertyId, zone);
            }
        };
    }

    /**
     * 本机是否真的读得到座椅加热属性。
     *
     * <p>主驾区读得到就算就绪；主驾读不到再试副驾（有的固件只开副驾那条）。
     * 两条都读不到 = 这台车没开放座椅信号，如实 false。
     *
     * @return true 表示座椅档位有真实信号来源
     */
    @Override
    public boolean isReady() {
        if (reader == null) {
            return false;
        }
        Object driver = reader.read(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_DRIVER);
        if (driver != null) {
            return true;
        }
        return reader.read(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_PASSENGER) != null;
    }

    /**
     * 解锁 / 开门事件：本批次<b>没有</b>这条通道。
     *
     * <p>如实返回 false，调用方据此不假装已接上（约定见 {@code SeatSignalSource}
     * 接口注释）。将来若接入车门的 {@code EcarxDoorSignalSource} 事件，
     * 在这里转成 {@link UnlockListener#onUnlocked()} 即可，接口不变。
     *
     * @param listener 事件回调；忽略
     * @return 恒 false —— 本批次没接解锁通道
     */
    @Override
    public boolean registerUnlockListener(UnlockListener listener) {
        return false;
    }

    /** 未注册过任何监听，这里是空操作。 */
    @Override
    public void unregisterUnlockListener(UnlockListener listener) {
    }
}
