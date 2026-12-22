package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.CarModelGate;
import com.lykeke.launcher.domain.CarModelSettings;
import com.lykeke.launcher.domain.CarModelTier;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p>验三件事，每一件都是这一页能立住的前提：
 * <ol>
 *   <li><b>出厂态零行为变化</b>：没选过机型时，收窄门的结论与被装饰的能力门<b>逐项相同</b>；</li>
 *   <li><b>只收窄、不授予</b>：选了档也只能把探针说能用的能力再关掉，永远点不亮没探到的接口；</li>
 *   <li><b>落盘即时且可回读</b>：写进去读不回来就算失败，并回到出厂键（不是「键存在但值为 auto」）。</li>
 * </ol>
 *
 * <p>全部纯 JVM：探测用假实现、存储用内存 {@link ISettingsStore}，不碰 Android 框架。
 */
public class CarModelGateTest {

    /** 全 true 的假探测：模拟「这台车什么厂商接口都有」。 */
    private static final class AllProbe implements IPlatformProbe {
        @Override
        public boolean hasEcarxVehicleSdk() {
            return true;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return 0;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return "com.ecarx.sdk.vehicle.VehicleAPI";
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return true;
        }

        @Override
        public boolean hasAndroidCar() {
            return true;
        }

        @Override
        public boolean hasNaviBinder() {
            return true;
        }

        @Override
        public boolean hasOpenService() {
            return true;
        }

        @Override
        public boolean hasRadioService() {
            return true;
        }

        @Override
        public boolean canToggle360Camera() {
            return true;
        }

        @Override
        public boolean canVoiceCommand() {
            return true;
        }

        @Override
        public boolean canDriveMode() {
            return true;
        }

        @Override
        public int naviCastOutlet() {
            return NAVI_CAST_SWITCHABLE;
        }

        @Override
        public String vehicleType() {
            return "test";
        }

        @Override
        public PlatformType platformType() {
            return PlatformType.A820A;
        }
    }

    /** 内存版设置口：验证落盘语义，不依赖 SharedPreferences。 */
    private static final class MemoryStore implements ISettingsStore {
        private final Map<String, String> values = new HashMap<String, String>();

        @Override
        public boolean putString(String key, String value) {
            values.put(key, value);
            return true;
        }

        @Override
        public String getString(String key, String defaultValue) {
            return values.containsKey(key) ? values.get(key) : defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            values.put(key, String.valueOf(value));
            return true;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            return values.containsKey(key) ? Integer.parseInt(values.get(key)) : defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            values.put(key, String.valueOf(value));
            return true;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return values.containsKey(key) ? Boolean.parseBoolean(values.get(key)) : defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            values.put(key, String.valueOf(value));
            return true;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return values.containsKey(key) ? Long.parseLong(values.get(key)) : defaultValue;
        }

        @Override
        public boolean remove(String key) {
            values.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            values.clear();
            return true;
        }
    }

    /** API 26 上「什么接口都探到了」的实测门：平台能力应当全开。 */
    private static ICapabilityGate measured() {
        CapabilityGate gate = CapabilityGate.forTest(26, new AllProbe());
        return gate;
    }

    private static final int[] PLATFORM_FEATURES = {
            ICapabilityGate.FEATURE_CAR_CONTROL,
            ICapabilityGate.FEATURE_DASHBOARD_CAST,
            ICapabilityGate.FEATURE_NAVI_BINDER,
            ICapabilityGate.FEATURE_OPEN_SERVICE,
            ICapabilityGate.FEATURE_ANDROID_CAR,
    };

    // ---------------- 1. 出厂态零行为变化 ----------------

    /** AUTO 档：平台能力逐项与实测门一致，没有一个被多关或多开。 */
    @Test
    public void autoTierMatchesTheMeasuredGateItemByItem() {
        ICapabilityGate measured = measured();
        CarModelGate gate = new CarModelGate(measured, CarModelTier.AUTO);
        for (int feature : PLATFORM_FEATURES) {
            assertEquals("AUTO 档改动了平台能力的判定：feature=" + feature,
                    measured.can(feature), gate.can(feature));
        }
    }

    /** AUTO 档：版本能力也逐项一致。 */
    @Test
    public void autoTierKeepsEveryVersionFeature() {
        ICapabilityGate measured = measured();
        CarModelGate gate = new CarModelGate(measured, CarModelTier.AUTO);
        for (int feature = ICapabilityGate.FEATURE_BASE;
             feature <= ICapabilityGate.FEATURE_VERSION_LAST; feature++) {
            assertEquals("AUTO 档改动了版本能力：feature=" + feature,
                    measured.can(feature), gate.can(feature));
        }
    }

    /** 传 null 档位等于 AUTO：不崩，也不乱改判定。 */
    @Test
    public void nullTierFallsBackToAuto() {
        CarModelGate gate = new CarModelGate(measured(), null);
        assertEquals(CarModelTier.AUTO, gate.tier());
        assertTrue(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
    }

    // ---------------- 2. 只收窄、不授予 ----------------

    /** 选 CS11：车控等五项全部关掉（矩阵里 CS11 五项全无）。 */
    @Test
    public void cs11TierClosesEveryPlatformFeature() {
        CarModelGate gate = new CarModelGate(measured(), CarModelTier.CS11);
        for (int feature : PLATFORM_FEATURES) {
            assertFalse("CS11 档不该放行平台能力：feature=" + feature, gate.can(feature));
        }
    }

    /** 选 820A：车控 / 仪表投屏 / 导航三项开，悬浮窗与 android.car 关。 */
    @Test
    public void a820aTierAllowsExactlyItsThreeFeatures() {
        CarModelGate gate = new CarModelGate(measured(), CarModelTier.A820A);
        assertTrue(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        assertTrue(gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
        assertTrue(gate.can(ICapabilityGate.FEATURE_NAVI_BINDER));
        assertFalse(gate.can(ICapabilityGate.FEATURE_OPEN_SERVICE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_ANDROID_CAR));
    }

    /** 选 E03：只有悬浮窗开放服务一项开。 */
    @Test
    public void e03TierAllowsOnlyTheOpenService() {
        CarModelGate gate = new CarModelGate(measured(), CarModelTier.E03);
        assertTrue(gate.can(ICapabilityGate.FEATURE_OPEN_SERVICE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        assertFalse(gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
        assertFalse(gate.can(ICapabilityGate.FEATURE_NAVI_BINDER));
    }

    /**
     * <b>只收窄、不授予</b>：探针说没有的接口，选哪一档都点不亮。
     *
     * <p>这条是安全上的必要条件——用户选错档位顶多把功能置灰，
     * 绝不能凭空打开一个厂商接口。
     */
    @Test
    public void noTierCanEverGrantAnUnmeasuredFeature() {
        ICapabilityGate empty = CapabilityGate.forTest(26, null);
        for (CarModelTier tier : CarModelTier.values()) {
            CarModelGate gate = new CarModelGate(empty, tier);
            for (int feature : PLATFORM_FEATURES) {
                assertFalse("档位 " + tier + " 凭空放行了没探到的接口：feature=" + feature,
                        gate.can(feature));
            }
        }
    }

    /** 版本能力不受档位影响：选 CS11 也不会把 API 26 才有的能力关掉或打开。 */
    @Test
    public void tierNeverTouchesVersionFeatures() {
        ICapabilityGate measured = measured();
        CarModelGate gate = new CarModelGate(measured, CarModelTier.CS11);
        for (int feature = ICapabilityGate.FEATURE_BASE;
             feature <= ICapabilityGate.FEATURE_VERSION_LAST; feature++) {
            assertEquals("档位改动了版本能力：feature=" + feature,
                    measured.can(feature), gate.can(feature));
        }
    }

    /** 换档后判定立刻跟着走（页面保存档位走的就是这条）。 */
    @Test
    public void retierTakesEffectImmediately() {
        CarModelGate gate = new CarModelGate(measured(), CarModelTier.A820A);
        assertTrue(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        gate.retier(CarModelTier.CS11);
        assertFalse(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        gate.retier(CarModelTier.AUTO);
        assertTrue("回到 AUTO 必须还原成实测结论", gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
    }

    /** 被档位挡住时的文案必须说清「是档位挡住的」，不能复用实测门的「不支持」。 */
    @Test
    public void reasonOfSaysTheTierIsWhatBlocks() {
        ICapabilityGate measured = measured();
        CarModelGate gate = new CarModelGate(measured, CarModelTier.CS11);
        String reason = gate.reasonOf(ICapabilityGate.FEATURE_CAR_CONTROL);
        assertNotNull(reason);
        assertEquals(CarModelGate.FEATURE_NOT_ON_THIS_MODEL, reason);
        assertFalse("不能把实测门那句「本车机不支持」原样搬过来",
                measured.reasonOf(ICapabilityGate.FEATURE_CAR_CONTROL).equals(reason));
    }

    /** 实测量本来就不通时，文案仍走实测门那句（不把「接口没有」说成「档位挡住」）。 */
    @Test
    public void reasonOfKeepsMeasuredReasonWhenProbeSaysNo() {
        ICapabilityGate empty = CapabilityGate.forTest(26, null);
        CarModelGate gate = new CarModelGate(empty, CarModelTier.CS11);
        assertEquals(empty.reasonOf(ICapabilityGate.FEATURE_CAR_CONTROL),
                gate.reasonOf(ICapabilityGate.FEATURE_CAR_CONTROL));
    }

    // ---------------- 3. 落盘 ----------------

    /** 没存过键 = AUTO（出厂态不写盘）。 */
    @Test
    public void freshSettingsLoadAsAuto() {
        assertEquals(CarModelTier.AUTO, new CarModelSettings(new MemoryStore()).load());
    }

    /** 存 820A 再读回来还是 820A，并且写的是稳定标识而不是序号。 */
    @Test
    public void saveThenLoadRoundTrips() {
        MemoryStore store = new MemoryStore();
        CarModelSettings settings = new CarModelSettings(store);
        assertTrue(settings.saveAndVerify(CarModelTier.A820A));
        assertEquals(CarModelTier.A820A, settings.load());
        assertEquals("a820a", store.getString(CarModelSettings.KEY_CAR_MODEL_TIER, null));
    }

    /** 存 AUTO 等于删键：出厂态就应该是「没有这个键」。 */
    @Test
    public void savingAutoRemovesTheKey() {
        MemoryStore store = new MemoryStore();
        CarModelSettings settings = new CarModelSettings(store);
        settings.saveAndVerify(CarModelTier.CS11);
        assertEquals(CarModelTier.CS11, settings.load());
        assertTrue(settings.saveAndVerify(CarModelTier.AUTO));
        assertEquals(null, store.getString(CarModelSettings.KEY_CAR_MODEL_TIER, null));
        assertEquals(CarModelTier.AUTO, settings.load());
    }

    /** 认不出来的值一律回到 AUTO：宁可让用户重选，也不拿猜出来的档位去改判能力。 */
    @Test
    public void unknownStoredValueFallsBackToAuto() {
        MemoryStore store = new MemoryStore();
        store.putString(CarModelSettings.KEY_CAR_MODEL_TIER, "some_future_car");
        assertEquals(CarModelTier.AUTO, new CarModelSettings(store).load());
        assertEquals(CarModelTier.AUTO, CarModelTier.fromId(null));
        assertEquals(CarModelTier.AUTO, CarModelTier.fromId(""));
    }

    /** 四车机档的标识互不相同且可逆（落盘的是标识，不是序号）。 */
    @Test
    public void everyTierIdIsUniqueAndReversible() {
        for (CarModelTier tier : CarModelTier.values()) {
            assertEquals("标识不可逆：" + tier, tier, CarModelTier.fromId(tier.id()));
        }
        assertEquals("AUTO 不该被当成已指定机型", false, CarModelTier.AUTO.isExplicit());
        assertTrue(CarModelTier.CS11.isExplicit());
    }

    // ---------------- 4. 生效门 ----------------

    /** 生效门永远是同一个对象：调用方缓存它之后也必须读到最新档位。 */
    @Test
    public void effectiveGateIsTheSameInstanceSoCachedCallersSeeTheNewTier() {
        ICapabilityGate before = EffectiveGate.get();
        EffectiveGate.install(CarModelTier.CS11);
        assertNotNull(EffectiveGate.get());
        assertEquals("生效门被换成了新对象，缓存它的调用方会停在旧档",
                true, before == EffectiveGate.get());
        assertEquals(CarModelTier.CS11, EffectiveGate.tier());
        EffectiveGate.install(CarModelTier.AUTO);           // 收尾：别影响同 JVM 的其它用例
        assertEquals(CarModelTier.AUTO, EffectiveGate.tier());
    }

    /** null 档位装进来等于 AUTO，不崩。 */
    @Test
    public void installingNullTierMeansAuto() {
        EffectiveGate.install(CarModelTier.A820A);
        EffectiveGate.install(null);
        assertEquals(CarModelTier.AUTO, EffectiveGate.tier());
    }
}
