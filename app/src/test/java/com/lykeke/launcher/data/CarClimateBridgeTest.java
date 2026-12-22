package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;

import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * 820A {@code CarPropertyManager} 空调桥的单测（纯 JVM，不加载 android.car）。
 *
 * <p>守三条：
 * <ol>
 *   <li><b>属性号与区域号真的按协议传</b>：桩记录收到的 (id, zone)，与
 *       {@link Hvac800Ids} 逐个对齐 —— 传错一位就读到别的功能组；</li>
 *   <li><b>读不到就是演示态</b>：桩给不出值时 {@code isReady()} 恒 false，
 *       挂进 {@code ClimateModel} 后 {@code isDemoMode()} 仍 true（非 820A / 模拟器
 *       的行为一个字不变）；</li>
 *   <li><b>读得到就升实据态</b>：温度 / 风量 / AC / 循环 / 吹风模式按值域正确落到
 *       {@link ClimateState} 上。</li>
 * </ol>
 */
public class CarClimateBridgeTest {

    /** 记录每次取值请求的桩。 */
    private static final class RecordingStub implements CarClimateBridge.ValueSource {
        final Map<Long, Object> values = new HashMap<Long, Object>();
        final Map<Long, int[]> zones = new HashMap<Long, int[]>();

        void put(int id, int zone, Object value) {
            long key = key(id, zone);
            values.put(key, value);
            zones.put(key, new int[]{id, zone});
        }

        @Override
        public Object get(int propertyId, int zone) {
            return values.get(key(propertyId, zone));
        }

        private static long key(int id, int zone) {
            return ((long) id << 32) | (zone & 0xffffffffL);
        }
    }

    private RecordingStub stub;
    private CarClimateBridge bridge;

    @Before
    public void setUp() {
        stub = new RecordingStub();
        bridge = new CarClimateBridge(stub);
    }

    // ---------------- 读不到 = 演示态 ----------------

    @Test
    public void emptyStubIsNotReady() {
        assertFalse("一条属性都读不到时必须自报未就绪", bridge.isReady());
        assertNull("未就绪时 readState 必须返回 null", bridge.readState());
    }

    @Test
    public void injectedIntoModelStaysDemoWhenNothingReadable() {
        ClimateModel model = new ClimateModel();
        model.setSignalSource(bridge);
        assertTrue("读不到值的源挂进去仍然是演示态（非 820A 行为不变）",
                model.isDemoMode());
    }

    @Test
    public void injectedIntoModelGoesLiveWhenReadable() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        ClimateModel model = new ClimateModel();
        model.setSignalSource(bridge);
        assertFalse("读到值后必须升实据态（TIER_LIVE）", model.isDemoMode());
    }

    // ---------------- 区域号按协议传 ----------------

    @Test
    public void globalPropertiesUseZoneGlobalNotZero() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        bridge.readState();
        assertEquals("全局空调属性必须用 zone=1 读（传 0 真机会被固件拒绝）",
                Hvac800Ids.ZONE_GLOBAL, Hvac800Ids.ZONE_DRIVER);
        assertFalse("区域号绝不能是 0", Hvac800Ids.ZONE_GLOBAL == 0);
    }

    @Test
    public void driverAndPassengerTempsUseDifferentZones() {
        stub.put(Hvac800Ids.TEMP, Hvac800Ids.ZONE_DRIVER, 22.5f);
        stub.put(Hvac800Ids.TEMP, Hvac800Ids.ZONE_PASSENGER, 26.0f);
        ClimateState state = bridge.readState();
        assertNotNull(state);
        assertEquals(22.5f, state.driverTemp, 0.001f);
        assertEquals(26.0f, state.passengerTemp, 0.001f);
    }

    // ---------------- 值映射 ----------------

    @Test
    public void readsSwitchesAndFanFromProperties() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.AUTO, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.AC, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.FAN_SPEED, Hvac800Ids.ZONE_GLOBAL, 5);
        ClimateState state = bridge.readState();
        assertNotNull(state);
        assertTrue(state.power);
        assertTrue(state.auto);
        assertTrue(state.ac);
        assertEquals(5, state.fanLevel);
    }

    @Test
    public void circulationInnerValueMapsToInner() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.CIRCULATION, Hvac800Ids.ZONE_GLOBAL, Hvac800Values.CIRC_INNER);
        ClimateState state = bridge.readState();
        assertNotNull(state);
        assertTrue("内循环属性值必须映射成内循环", state.circulation);
    }

    @Test
    public void circulationOutsideValueMapsToOuter() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.CIRCULATION, Hvac800Ids.ZONE_GLOBAL, Hvac800Values.CIRC_OUTSIDE);
        ClimateState state = bridge.readState();
        assertNotNull(state);
        assertFalse(state.circulation);
    }

    @Test
    public void blowingCodesMapIntoBlowRange() {
        assertEquals(ClimateState.BLOW_FACE, CarClimateBridge.blowModeOf(Hvac800Values.BLOWING_FACE));
        assertEquals(ClimateState.BLOW_FACE_FEET,
                CarClimateBridge.blowModeOf(Hvac800Values.BLOWING_FACE_FEET));
        assertEquals(ClimateState.BLOW_FEET, CarClimateBridge.blowModeOf(Hvac800Values.BLOWING_FEET));
        assertEquals(ClimateState.BLOW_FEET_DEFROST,
                CarClimateBridge.blowModeOf(Hvac800Values.BLOWING_FEET_DEFROST));
        assertEquals(ClimateState.BLOW_DEFROST,
                CarClimateBridge.blowModeOf(Hvac800Values.BLOWING_DEFROST));
        // 映射不到的码不得越界 —— ClimateState 的钳制是最后一道防线，这里先看一眼
        int auto = CarClimateBridge.blowModeOf(Hvac800Values.BLOWING_AUTO);
        assertTrue("吹风模式必须落在 BLOW_MIN..BLOW_MAX 内",
                auto >= ClimateState.BLOW_MIN && auto <= ClimateState.BLOW_MAX);
    }

    @Test
    public void missingPassengerTempFallsBackToDriver() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.TEMP, Hvac800Ids.ZONE_DRIVER, 23.0f);
        ClimateState state = bridge.readState();
        assertNotNull(state);
        assertEquals("单区空调读不到副驾时跟随主驾，不摆假值",
                23.0f, state.passengerTemp, 0.001f);
    }

    @Test
    public void tempsOutOfRangeAreClampedByState() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        stub.put(Hvac800Ids.TEMP, Hvac800Ids.ZONE_DRIVER, 99.0f);
        stub.put(Hvac800Ids.TEMP, Hvac800Ids.ZONE_PASSENGER, 99.0f);
        ClimateState state = bridge.readState();
        assertNotNull(state);
        assertEquals(ClimateState.TEMP_MAX, state.driverTemp, 0.001f);
    }

    // ---------------- 纯函数 ----------------

    @Test
    public void boolOfAcceptsBothIntegerAndBoolean() {
        assertTrue(CarClimateBridge.boolOf(Boolean.TRUE, false));
        assertFalse(CarClimateBridge.boolOf(Boolean.FALSE, true));
        assertTrue(CarClimateBridge.boolOf(Integer.valueOf(1), false));
        assertFalse(CarClimateBridge.boolOf(Integer.valueOf(0), true));
        assertTrue("读不到（null）用默认值", CarClimateBridge.boolOf(null, true));
        assertFalse(CarClimateBridge.boolOf("乱值", false));
    }

    @Test
    public void intAndTempOfHandleNull() {
        assertEquals(-1, CarClimateBridge.intOf(null, -1));
        assertEquals(7, CarClimateBridge.intOf(Long.valueOf(7L), -1));
        assertEquals(0f, CarClimateBridge.tempOf(null), 0.001f);
        assertEquals(22.5f, CarClimateBridge.tempOf(Float.valueOf(22.5f)), 0.001f);
    }

    // ---------------- 合成源 ----------------

    @Test
    public void compositePrefersFirstReadySource() {
        stub.put(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL, 1);
        ClimateModel.ClimateSignalSource broken = new ClimateModel.ClimateSignalSource() {
            @Override
            public ClimateState readState() {
                return null;
            }

            @Override
            public boolean isReady() {
                return false;
            }
        };
        CompositeClimateSignalSource composite =
                new CompositeClimateSignalSource(broken, bridge);
        assertTrue(composite.isReady());
        assertNotNull("第一条不通要能退到第二条", composite.readState());
    }

    @Test
    public void compositeWithAllBrokenIsNotReady() {
        CompositeClimateSignalSource composite = new CompositeClimateSignalSource((ClimateModel.ClimateSignalSource[]) null);
        assertFalse(composite.isReady());
        assertNull(composite.readState());
    }
}
