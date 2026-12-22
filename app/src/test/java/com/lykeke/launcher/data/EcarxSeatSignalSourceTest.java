package com.lykeke.launcher.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>覆盖：真实读取口（桩）读到主驾 / 副驾 → ready、两条都读不到 → 不可用、null 上下文 / null 读口 → 不可用不抛。
 * 核心语义：<b>判据是「属性读得到」而不是「档位非零」</b>——四路全 0 是合法状态。
 */
public class EcarxSeatSignalSourceTest {

    /** 桩读口：按 propertyId + zone 给固定值。 */
    private static EcarxSeatSignalSource.SeatPropertyReader stub(final int propertyId,
            final int zone, final Object value) {
        return new EcarxSeatSignalSource.SeatPropertyReader() {
            @Override
            public Object read(int id, int z) {
                if (id == propertyId && z == zone) {
                    return value;
                }
                return null;
            }
        };
    }

    @Test
    public void driverSeatPropertyReadableIsReady() {
        EcarxSeatSignalSource source = new EcarxSeatSignalSource(
                stub(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_DRIVER, 0));
        assertTrue("主驾座椅属性可读（档位为 0 也算可读）应就绪", source.isReady());
    }

    @Test
    public void passengerSeatPropertyReadableIsReady() {
        EcarxSeatSignalSource source = new EcarxSeatSignalSource(
                stub(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_PASSENGER, 2));
        assertTrue("主驾读不到、副驾读得到也应就绪", source.isReady());
    }

    @Test
    public void bothNullIsNotReady() {
        EcarxSeatSignalSource source = new EcarxSeatSignalSource(
                stub(Hvac800Ids.TEMP, Hvac800Ids.ZONE_DRIVER, 22f));
        assertFalse("座椅属性两条都读不到应如实不可用", source.isReady());
    }

    @Test
    public void nullContextDegradesWithoutCrash() {
        EcarxSeatSignalSource source = new EcarxSeatSignalSource((android.content.Context) null);
        assertFalse("null 上下文应不可用且不抛", source.isReady());
    }

    @Test
    public void nullReaderIsNotReady() {
        EcarxSeatSignalSource source = new EcarxSeatSignalSource(
                (EcarxSeatSignalSource.SeatPropertyReader) null);
        assertFalse("null 读口应不可用且不抛", source.isReady());
    }

    @Test
    public void unlockListenerNotRegisteredReturnsFalse() {
        EcarxSeatSignalSource source = new EcarxSeatSignalSource(
                stub(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_DRIVER, 1));
        assertFalse("本批次无解锁通道，应如实返回 false",
                source.registerUnlockListener(null));
        source.unregisterUnlockListener(null);
    }
}
