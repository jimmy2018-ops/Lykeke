package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.HvacController;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>对应派单的五条验收，一条一组：
 * <ol>
 *   <li>{@link #defaultsMatchTheOlderConstructionContract} —— 新字段默认值与既有字段同一套构造约定；</li>
 *   <li>{@link #settersGoThroughTheWriteChannel} 等 —— setter 走反射候选（注入假通路验调用），
 *       类不在位 → 状态不变、不抛；</li>
 *   <li>{@link #ecoAndMaxAcAreMutuallyExclusive} —— ECO 与最大制冷互斥，开 A 自动关 B；</li>
 *   <li>{@link #unsupportedPartsReportUnavailable} —— 不支持时可用性查询给出 false + 人话原因
 *       （不依赖 View）；</li>
 *   <li>{@link #threeLevelsSurviveRestart} —— 三档与既有字段同一份存储，落盘后能回读。</li>
 * </ol>
 *
 * <p><b>为什么用可用性查询而不是 View 断言</b>：本工程单测跑在 JVM 上、无 Android 运行时，
 * 界面置灰的判据是 {@link IHvacController#partAvailable(int)}，把它钉住就等于钉住了
 * 「界面会不会置灰」；直接 new 一个 View 反而只能测出 Robolectric 的行为。
 */
public class HvacPartLevelsTest {

    private StorageRepository storage;
    private ClimateModel model;
    private FakeChannel channel;
    private HvacController controller;

    @Before
    public void setUp() {
        storage = new StorageRepository(new InMemorySharedPreferences());
        model = new ClimateModel(storage);
        channel = new FakeChannel();
        controller = new HvacController(model, CapabilityGate.forTest(19), storage, channel);
    }

    // ---------- 验收 1：默认值与既有字段同一套构造约定 ----------

    @Test
    public void defaultsMatchTheOlderConstructionContract() {
        ClimateState fresh = ClimateState.demo();
        assertFalse("节能出厂关", fresh.eco);
        assertFalse("最大制冷出厂关", fresh.maxAc);
        assertEquals("吹风模式出厂吹面", ClimateState.BLOW_FACE, fresh.blowMode);
    }

    /**
     * 14 参数那个老构造器造出来的快照，三个新字段必须是出厂值。
     *
     * <p>这条守的是「老代码不用改」：任何还在用 14 参构造的调用点（车辆信号源、
     * 早期测试、外部拼快照的地方）都不该因为本轮加字段而造出奇怪的态。
     */
    @Test
    public void legacyConstructorKeepsFactoryDefaultsForNewFields() {
        ClimateState legacy = new ClimateState(true, 22.0f, 21.0f, 4, true, false, false, true,
                false, false, 1, 0, 0, 2);
        assertFalse(legacy.eco);
        assertFalse(legacy.maxAc);
        assertEquals(ClimateState.BLOW_FACE, legacy.blowMode);
        assertTrue("既有字段一个不许被新构造器带偏", legacy.ac);
        assertEquals(21.0f, legacy.passengerTemp, 0.001f);
        assertEquals(2, legacy.seatVentPassenger);
    }

    @Test
    public void blowModeIsClampedOnConstruction() {
        ClimateState high = ClimateState.of(ClimateState.demo(), false, false, 99);
        assertEquals(ClimateState.BLOW_MAX, high.blowMode);
        ClimateState low = ClimateState.of(ClimateState.demo(), false, false, -7);
        assertEquals(ClimateState.BLOW_MIN, low.blowMode);
    }

    // ---------- 验收 2：setter 走同一套反射候选（用假写通路验调用） ----------

    @Test
    public void settersGoThroughTheWriteChannel() {
        controller.setBlowingMode(IHvacController.BLOWING_FEET);
        controller.setEco(true);
        controller.setMaxAc(true);

        assertEquals(3, channel.sent.size());
        assertWrite(channel.sent.get(0), IHvacWriteChannel.HvacWrite.FIELD_BLOWING_MODE,
                IHvacController.BLOWING_FEET);
        assertWrite(channel.sent.get(1), IHvacWriteChannel.HvacWrite.FIELD_ECO, 1);
        assertWrite(channel.sent.get(2), IHvacWriteChannel.HvacWrite.FIELD_MAX_AC, 1);
    }

    /**
     * 写方法不在位（通路拒写）时：状态一个字不动，且<b>不抛异常</b>。
     *
     * <p>这就是派单要求的「类不在位走不可用降级」在状态层的落点：
     * 面板置灰由 {@link #unsupportedPartsReportUnavailable} 这一组守住。
     */
    @Test
    public void rejectedWritesLeaveStateUntouchedAndDoNotThrow() {
        channel.failure = "找不到方法：eco";

        controller.setEco(true);
        controller.setMaxAc(true);
        controller.setBlowingMode(IHvacController.BLOWING_DEFROST);

        assertFalse("写失败时节能不许变", controller.isEco());
        assertFalse("写失败时最大制冷不许变", controller.isMaxAc());
        assertEquals("写失败时吹风模式不许变", IHvacController.BLOWING_FACE,
                controller.getBlowingMode());
        assertEquals(3, channel.sent.size());
    }

    @Test
    public void missingChannelRejectsWritesWithoutThrowing() {
        HvacController noChannel = new HvacController(model, CapabilityGate.forTest(19), storage,
                null);

        noChannel.setEco(true);
        noChannel.setMaxAc(true);
        noChannel.setBlowingMode(IHvacController.BLOWING_FEET);

        assertFalse(noChannel.isEco());
        assertFalse(noChannel.isMaxAc());
        assertEquals(IHvacController.BLOWING_FACE, noChannel.getBlowingMode());
    }

    // ---------- 验收 3：互斥规则 ----------

    @Test
    public void ecoAndMaxAcAreMutuallyExclusive() {
        controller.setEco(true);
        assertTrue(controller.isEco());
        assertFalse(controller.isMaxAc());

        controller.setMaxAc(true);
        assertTrue("开最大制冷必须自动关节能", controller.isMaxAc());
        assertFalse("节能与最大制冷不能同时亮", controller.isEco());

        controller.setEco(true);
        assertTrue(controller.isEco());
        assertFalse("开节能必须自动关最大制冷", controller.isMaxAc());
    }

    @Test
    public void maxAcLocksBlowModeToFace() {
        controller.setBlowingMode(IHvacController.BLOWING_FEET);
        assertEquals(IHvacController.BLOWING_FEET, controller.getBlowingMode());

        controller.setMaxAc(true);
        assertEquals("最大制冷期间吹风固定吹面", IHvacController.BLOWING_FACE,
                controller.getBlowingMode());

        // 最大制冷期间改吹风模式：连下发都不该发生
        int before = channel.sent.size();
        controller.setBlowingMode(IHvacController.BLOWING_DEFROST);
        assertEquals(before, channel.sent.size());
        assertEquals(IHvacController.BLOWING_FACE, controller.getBlowingMode());

        controller.setMaxAc(false);
        controller.setBlowingMode(IHvacController.BLOWING_DEFROST);
        assertEquals(IHvacController.BLOWING_DEFROST, controller.getBlowingMode());
    }

    // ---------- 验收 4：不支持时明确置灰（用可用性查询验） ----------

    @Test
    public void unsupportedPartsReportUnavailable() {
        // 一个写方法都没有：等价于「这台车没有这三档」
        assertFalse(controller.partAvailable(IHvacController.PART_ECO));
        assertFalse(controller.partAvailable(IHvacController.PART_MAX_AC));
        assertFalse(controller.partAvailable(IHvacController.PART_BLOW));
        assertTrue("不可用要给出去人话原因", controller.partReason(IHvacController.PART_ECO)
                .contains("该车型不支持"));
    }

    @Test
    public void supportedPartsReportAvailableWithEmptyReason() {
        channel.availableFields.add(Integer.valueOf(IHvacWriteChannel.HvacWrite.FIELD_ECO));
        channel.availableFields.add(Integer.valueOf(IHvacWriteChannel.HvacWrite.FIELD_MAX_AC));
        channel.availableFields.add(Integer.valueOf(
                IHvacWriteChannel.HvacWrite.FIELD_BLOWING_MODE));

        assertTrue(controller.partAvailable(IHvacController.PART_ECO));
        assertTrue(controller.partAvailable(IHvacController.PART_MAX_AC));
        assertTrue(controller.partAvailable(IHvacController.PART_BLOW));
        assertEquals("", controller.partReason(IHvacController.PART_ECO));
    }

    @Test
    public void onlyTheFieldsThatExistAreAvailable() {
        channel.availableFields.add(Integer.valueOf(IHvacWriteChannel.HvacWrite.FIELD_ECO));

        assertTrue(controller.partAvailable(IHvacController.PART_ECO));
        assertFalse("没有写方法的档位仍要置灰",
                controller.partAvailable(IHvacController.PART_MAX_AC));
        assertFalse(controller.partAvailable(IHvacController.PART_BLOW));
    }

    @Test
    public void capabilityGateOffMakesEveryPartUnavailable() {
        ICapabilityGate rejecting = new ICapabilityGate() {
            @Override
            public boolean can(int feature) {
                return false;
            }

            @Override
            public int sdkInt() {
                return 19;
            }

            @Override
            public String reasonOf(int feature) {
                return "本车机不支持";
            }

            @Override
            public String unsupportedToast() {
                return "不支持";
            }
        };
        FakeChannel open = new FakeChannel();
        open.availableFields.add(Integer.valueOf(IHvacWriteChannel.HvacWrite.FIELD_ECO));
        HvacController gated = new HvacController(new ClimateModel(storage), rejecting, storage,
                open);

        assertFalse("能力门关上时连写方法存在也不算可用",
                gated.partAvailable(IHvacController.PART_ECO));
        assertEquals("本车机不支持", gated.partReason(IHvacController.PART_ECO));
        gated.setEco(true);
        assertFalse(gated.isEco());
        assertEquals("能力门关上时一次都不该下发", 0, open.sent.size());
    }

    @Test
    public void unknownPartIsRejectedSafely() {
        assertFalse(controller.partAvailable(999));
        assertTrue(controller.partReason(999).contains("999"));
    }

    // ---------- 验收 5：三档与既有字段同一份存储，落盘可回读 ----------

    @Test
    public void threeLevelsSurviveRestart() {
        controller.setEco(true);
        controller.setFanSpeed(5);
        controller.setBlowingMode(IHvacController.BLOWING_FEET_DEFROST);
        controller.setTempDriver(245);

        HvacController reloaded = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new FakeChannel());

        assertTrue("节能要能回读", reloaded.isEco());
        assertEquals("吹风模式要能回读", IHvacController.BLOWING_FEET_DEFROST,
                reloaded.getBlowingMode());
        assertEquals("既有字段不受影响", 5, reloaded.getFanSpeed());
        assertEquals(245, reloaded.getTempDriver());
    }

    @Test
    public void maxAcSurvivesRestart() {
        controller.setMaxAc(true);

        HvacController reloaded = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new FakeChannel());

        assertTrue(reloaded.isMaxAc());
        assertFalse(reloaded.isEco());
        assertEquals(IHvacController.BLOWING_FACE, reloaded.getBlowingMode());
    }

    /**
     * 老版本写下的 14 字段串必须还能读：升级不能把用户的空调记忆清零。
     *
     * <p>这是本轮唯一一处「落盘格式向前兼容」的硬要求——车机熄火即断电，
     * 一次升级把状态打回出厂值，用户下次上车会发现空调全变了。
     */
    @Test
    public void legacyFourteenFieldSnapshotStillReads() {
        storage.putString(ClimateModel.KEY_CLIMATE_SNAPSHOT,
                "p=1;dt=45;pt=43;f=6;ac=1;au=0;sy=0;ci=0;df=1;dr=0;hd=2;hp=0;vd=1;vp=0");

        ClimateModel legacy = new ClimateModel(storage);

        assertEquals("老串里的温度要读出来", 22.5f, legacy.getState().driverTemp, 0.001f);
        assertEquals(6, legacy.getState().fanLevel);
        assertTrue(legacy.getState().defrostFront);
        assertEquals(2, legacy.getState().seatHeatDriver);
        assertFalse("老串没有这三个 key，走出厂值", legacy.getState().eco);
        assertFalse(legacy.getState().maxAc);
        assertEquals(ClimateState.BLOW_FACE, legacy.getState().blowMode);
    }

    /**
     * 旧 key 里的值必须搬过来，搬完删掉旧 key，不许「下次开机又搬一遍把新选择顶掉」。
     */
    @Test
    public void legacyBlowingModeKeyIsMigratedOnce() {
        storage.putInt(HvacController.KEY_BLOWING_MODE, IHvacController.BLOWING_DEFROST);

        HvacController migrated = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new FakeChannel());

        assertEquals(IHvacController.BLOWING_DEFROST, migrated.getBlowingMode());
        assertEquals("搬完必须删旧 key", 0,
                storage.getInt(HvacController.KEY_BLOWING_MODE, 0));

        // 用户改成吹脚之后重启：不能被旧 key 顶回除霜
        migrated.setBlowingMode(IHvacController.BLOWING_FEET);
        HvacController again = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new FakeChannel());
        assertEquals(IHvacController.BLOWING_FEET, again.getBlowingMode());
    }

    @Test
    public void existingFieldWritesDoNotResetTheNewLevels() {
        controller.setEco(true);
        int fanBefore = controller.getFanSpeed();

        controller.setFanSpeed(fanBefore + 1);
        controller.setTempDriver(260);
        controller.toggleCirculation();

        assertTrue("改别的字段不许把节能打回关", controller.isEco());
    }

    @Test
    public void equalsAndHashCodeCoverTheNewFields() {
        ClimateState base = ClimateState.demo();
        assertNotEquals(base, ClimateState.of(base, true, false, base.blowMode));
        assertNotEquals(base, ClimateState.of(base, false, true, base.blowMode));
        assertNotEquals(base, ClimateState.of(base, false, false, ClimateState.BLOW_FEET));
        assertEquals(base.hashCode(), ClimateState.demo().hashCode());
    }

    // ---------- 脚手架 ----------

    private static void assertWrite(IHvacWriteChannel.HvacWrite write, int field, int value) {
        assertEquals("字段编号", field, write.field());
        assertEquals("下发值", value, write.value());
    }

    /**
     * 写通路替身：记下每一次下发，并单独回答「某字段的写方法在不在」。
     *
     * <p>{@code availableFields} 与 {@code failure} 刻意分开：前者是「这台车有没有这一档」
     * （硬件事实），后者是「这一次写有没有成」（会话状态）。两者混在一起，
     * 就测不出「方法在但通路没开」这种真实组合。
     */
    private static final class FakeChannel implements IHvacWriteChannel {

        final List<HvacWrite> sent = new ArrayList<HvacWrite>();
        final List<Integer> availableFields = new ArrayList<Integer>();
        String failure;

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(HvacWrite write) {
            sent.add(write);
            return failure;
        }

        @Override
        public boolean hasMethod(int field) {
            return availableFields.contains(Integer.valueOf(field));
        }
    }
}
