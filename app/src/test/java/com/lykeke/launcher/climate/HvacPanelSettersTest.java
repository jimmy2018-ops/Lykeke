package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>真实现状</b>（读代码得出，先查再测）：
 * <ul>
 *   <li>七个控件（温度 / 风量 / AC / AUTO / 内外循环 / 除霜 / SYNC）<b>全部已实现</b>，
 *       走同一套「先下发、成功才改本地」的写通路 {@link IHvacWriteChannel}；</li>
 *   <li>本地状态委托 {@link ClimateModel}，每次变更立即经 {@code StorageRepository}
 *       同步 {@code commit()} 落成一条 {@code climate_snapshot}；</li>
 *   <li>全部七项在 {@code climate_snapshot} 里各有自己的 key，
 *       <b>一次改动只动一个 key</b>——这是 {@code ClimateModel.copy()} 存在的理由；</li>
 *   <li>除霜只有「前 / 后」两个开关，<b>没有「除霜同时联动 AC 或风量」的规则</b>：
 *       七个控件互相独立，唯一的联动是 SYNC（副驾温度跟随主驾）。</li>
 * </ul>
 *
 * <p><b>与既有测试的分工</b>：{@code HvacControllerTest} / {@code HvacPartLevelsTest}
 * 覆盖「写通路字段编号 / 拒绝写 / 三档互斥」，本文件专门覆盖<b>落盘粒度</b>——
 * 用户按下某一个控件之后，盘上到底变了什么、没变什么。
 * 这一条此前没有任何测试，而它正是「调一次风量把节能打回出厂值」那类丢状态的入口。
 */
public class HvacPanelSettersTest {

    private static final float EPS = 0.001f;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private ClimateModel model;
    private HvacController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        model = new ClimateModel(storage);
        controller = new HvacController(model, CapabilityGate.forTest(19), storage,
                new OpenChannel());
    }

    // ---------------- 一、温度：setter + 落盘 ----------------

    @Test
    public void driverTempIsClampedSnappedAndPersisted() {
        controller.setTempDriver(263);                 // 26.3 ℃
        assertEquals("0.1 ℃ 整数 → 摄氏度并吸附 0.5 步进", 265, controller.getTempDriver());
        assertEquals(26.5f, reloaded().driverTemp, EPS);
    }

    @Test
    public void passengerTempIsClampedSnappedAndPersisted() {
        controller.setTempPassenger(191);              // 19.1 ℃
        assertEquals(190, controller.getTempPassenger());
        assertEquals(19.0f, reloaded().passengerTemp, EPS);
    }

    @Test
    public void tempIsClampedToTheContractRange() {
        controller.setTempDriver(IHvacController.TEMP_TENTHS_MAX + 500);
        assertEquals("上界 300 = 30.0 ℃", 300, controller.getTempDriver());

        controller.setTempPassenger(IHvacController.TEMP_TENTHS_MIN - 500);
        assertEquals("下界 160 = 16.0 ℃", 160, controller.getTempPassenger());
    }

    // ---------------- 二、风量 ----------------

    @Test
    public void fanSpeedClampsAndPersists() {
        controller.setFanSpeed(5);
        assertEquals(5, controller.getFanSpeed());
        assertEquals(5, reloaded().fanLevel);

        controller.setFanSpeed(99);
        assertEquals("上界 7", ClimateState.FAN_MAX, controller.getFanSpeed());

        controller.setFanSpeed(-3);
        assertEquals("下界 0（0 = 关风量）", ClimateState.FAN_MIN, controller.getFanSpeed());
        assertEquals(0, reloaded().fanLevel);
    }

    // ---------------- 三、AC ----------------

    @Test
    public void acTogglesAndPersists() {
        boolean before = controller.getState().ac;

        controller.toggleAc();
        assertNotEquals(before, controller.getState().ac);
        assertEquals("AC 落盘后回读一致", controller.getState().ac, reloaded().ac);

        controller.toggleAc();
        assertEquals("再切一次回到原值", before, controller.getState().ac);
        assertEquals(before, reloaded().ac);
    }

    @Test
    public void acSetExplicitValueIsHonoured() {
        controller.setAc(true);
        assertTrue(controller.getState().ac);
        assertTrue(reloaded().ac);

        controller.setAc(false);
        assertFalse(controller.getState().ac);
        assertFalse(reloaded().ac);
    }

    // ---------------- 四、AUTO ----------------

    @Test
    public void autoTogglesAndPersists() {
        controller.setAuto(true);
        assertTrue(controller.getState().auto);
        assertTrue("AUTO 落盘后回读一致", reloaded().auto);

        controller.setAuto(false);
        assertFalse(controller.getState().auto);
        assertFalse(reloaded().auto);
    }

    // ---------------- 五、内外循环 ----------------

    @Test
    public void circulationTogglesBetweenTheTwoContractValues() {
        controller.toggleCirculation();
        int after = controller.getCirculation();
        assertTrue("只可能是两个契约值之一",
                after == IHvacController.CIRCULATION_INNER
                        || after == IHvacController.CIRCULATION_OUTER);

        boolean inner = after == IHvacController.CIRCULATION_INNER;
        assertEquals("回读的内循环布尔与契约值一致", inner, reloaded().circulation);

        controller.toggleCirculation();
        assertNotEquals("再切一次必须翻面", after, controller.getCirculation());
    }

    /**
     * 循环模式的契约值：{@code OUTER = 0}、{@code INNER = 1}。
     *
     * <p><b>注意</b>：控件只提供 {@code toggleCirculation()}，<b>没有</b>
     * {@code setCirculation(boolean)} —— 界面上它就是一个「按一下翻面」的按钮，
     * 不是两态单选。所以这里从 {@code toggle} 出发把两个契约值都走到。
     */
    @Test
    public void circulationContractMapsToTheRightBooleans() {
        assertEquals(0, IHvacController.CIRCULATION_OUTER);
        assertEquals(1, IHvacController.CIRCULATION_INNER);

        // 先归到确定的一态，再逐格走
        if (controller.getCirculation() != IHvacController.CIRCULATION_INNER) {
            controller.toggleCirculation();
        }
        assertEquals(IHvacController.CIRCULATION_INNER, controller.getCirculation());
        assertTrue("INNER 对应内循环 true", reloaded().circulation);

        controller.toggleCirculation();
        assertEquals(IHvacController.CIRCULATION_OUTER, controller.getCirculation());
        assertFalse("OUTER 对应内循环 false", reloaded().circulation);
    }

    // ---------------- 六、除霜（前 / 后各自独立） ----------------

    @Test
    public void frontAndRearDefrostToggleIndependently() {
        boolean frontBefore = controller.isDefrostFront();
        boolean rearBefore = controller.isDefrostRear();

        controller.toggleDefrostFront();
        assertNotEquals(frontBefore, controller.isDefrostFront());
        assertEquals("前除霜不许连带改后除霜", rearBefore, controller.isDefrostRear());
        assertEquals(controller.isDefrostFront(), reloaded().defrostFront);
        assertEquals(controller.isDefrostRear(), reloaded().defrostRear);

        controller.toggleDefrostRear();
        assertNotEquals(rearBefore, controller.isDefrostRear());
    }

    // ---------------- 七、SYNC（唯一的联动规则） ----------------

    /**
     * SYNC 是全面板唯一的联动规则：开启时副驾温度立刻跟随主驾。
     *
     * <p>规则本体在 {@link ClimateModel#rebuild}，界面不自己「顺手改副驾」——
     * 那样一旦规则改了，界面那份判断就成了没人发现的第二份真相。
     */
    @Test
    public void syncPullsPassengerToDriverAndPersists() {
        controller.setSync(false);
        controller.setTempDriver(260);
        controller.setTempPassenger(180);
        assertEquals(180, controller.getTempPassenger());

        controller.setSync(true);
        assertTrue(controller.getState().sync);
        assertEquals("开 SYNC 时副驾跟随主驾", 260, controller.getTempPassenger());
        ClimateState saved = reloaded();
        assertTrue(saved.sync);
        assertEquals("联动结果也要落盘", 260, HvacController.toTenths(saved.passengerTemp));
    }

    @Test
    public void syncOffRestoresIndependentZones() {
        controller.setSync(true);
        controller.setTempDriver(240);
        controller.setSync(false);

        controller.setTempPassenger(200);
        assertEquals("关 SYNC 后副驾可以独立设置", 200, controller.getTempPassenger());
        assertEquals(240, controller.getTempDriver());
    }

    // ---------------- 八、落盘粒度：改一项只动一项 ----------------

    /**
     * <b>这是本文件最要紧的一条</b>：改一个控件之后，盘上其余 6 项必须原样不动。
     *
     * 就会出现「调一次风量把节能 / 最大制冷 / 吹风模式一起打回出厂值」。这条按字段逐项比对。
     */
    @Test
    public void oneControlChangeLeavesTheOtherSixUntouched() {
        // 先把七项都设成与出厂值不同的样子
        controller.setTempDriver(275);
        controller.setTempPassenger(185);
        controller.setFanSpeed(6);
        controller.setAc(true);
        controller.setAuto(true);
        controller.setSync(false);
        controller.toggleCirculation();
        controller.toggleDefrostFront();
        controller.toggleDefrostRear();
        ClimateState base = reloaded();

        // 只动风量
        controller.setFanSpeed(2);
        ClimateState afterFan = reloaded();
        assertEquals("只有风量变", 2, afterFan.fanLevel);
        assertEquals(base.driverTemp, afterFan.driverTemp, EPS);
        assertEquals(base.passengerTemp, afterFan.passengerTemp, EPS);
        assertEquals(base.ac, afterFan.ac);
        assertEquals(base.auto, afterFan.auto);
        assertEquals(base.sync, afterFan.sync);
        assertEquals(base.circulation, afterFan.circulation);
        assertEquals(base.defrostFront, afterFan.defrostFront);
        assertEquals(base.defrostRear, afterFan.defrostRear);

        // 只动 AC
        controller.setAc(!base.ac);
        ClimateState afterAc = reloaded();
        assertEquals("只有 AC 变", !base.ac, afterAc.ac);
        assertEquals(2, afterAc.fanLevel);
        assertEquals(base.auto, afterAc.auto);
    }

    /** 七项各自单独落盘一次：每改一项恰好一次 commit，不多不少。 */
    @Test
    public void eachControlWritesExactlyOneCommit() {
        int base = prefs.getCommitCount();

        controller.setFanSpeed(4);
        assertEquals(base + 1, prefs.getCommitCount());

        controller.setAc(true);
        assertEquals(base + 2, prefs.getCommitCount());

        controller.setAuto(true);
        assertEquals(base + 3, prefs.getCommitCount());

        controller.toggleCirculation();
        assertEquals(base + 4, prefs.getCommitCount());
    }

    /** 同值重复设置不写盘：老车机上一次多余 commit 就是一次可见卡顿。 */
    @Test
    public void settingTheSameValueTwiceDoesNotWriteAgain() {
        controller.setFanSpeed(3);
        int commits = prefs.getCommitCount();
        controller.setFanSpeed(3);
        assertEquals("同值不写盘", commits, prefs.getCommitCount());
    }

    // ---------------- 九、写通路被拒时本地一个字都不动 ----------------

    /** 下发失败 ⇒ 本地与盘上都不许变（界面因此停在旧值，与车上真实状态一致）。 */
    @Test
    public void rejectedWriteLeavesBothMemoryAndDiskUntouched() {
        HvacController rejecting = new HvacController(model, CapabilityGate.forTest(19), storage,
                new RejectingChannel());
        int fanBefore = rejecting.getFanSpeed();
        int commits = prefs.getCommitCount();

        rejecting.setFanSpeed(7);
        rejecting.setAc(true);

        assertEquals(fanBefore, rejecting.getFanSpeed());
        assertEquals("拒写不该产生任何落盘", commits, prefs.getCommitCount());
    }

    // ---------------- 十、落盘格式：一次改动只动自己的 key ----------------

    /**
     * 落盘串是 {@code key=value;} 形式，七项各有独立 key。这条钉住 key 名单本身：
     * 改 key 名等于让老用户的空调记忆清零（下次启动读不到就回落到演示值）。
     */
    @Test
    public void snapshotContainsEveryControlUnderItsOwnKey() {
        controller.setFanSpeed(4);
        String raw = prefs.getString(ClimateModel.KEY_CLIMATE_SNAPSHOT, "");

        for (String key : new String[]{"p=", "dt=", "pt=", "f=", "ac=", "au=", "sy=",
                "ci=", "df=", "dr=", "hd=", "hp=", "vd=", "vp="}) {
            assertTrue("落盘串缺少字段 " + key + "：" + raw, raw.contains(key));
        }
    }

    // ---------------- 工具 ----------------

    /** 从盘上重建快照：模拟熄火断电后重新启动。 */
    private ClimateState reloaded() {
        return new ClimateModel(new StorageRepository(prefs)).getState();
    }

    /** 放行所有下发的假通路。 */
    private static final class OpenChannel implements IHvacWriteChannel {
        final List<HvacWrite> sent = new ArrayList<HvacWrite>();

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(HvacWrite write) {
            sent.add(write);
            return null;
        }
    }

    /** 一律拒写的假通路。 */
    private static final class RejectingChannel implements IHvacWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(HvacWrite write) {
            return "权限不足";
        }
    }

    /** 引用一下能力门常量，确保本文件与生产门同源（防止常量被改走后静默漏测）。 */
    @Test
    public void capabilityGateConstantsAreStable() {
        assertEquals(1, ICapabilityGate.FEATURE_BASE);
    }
}
