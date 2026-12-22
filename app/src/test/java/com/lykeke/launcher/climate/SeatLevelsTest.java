package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>真实现状</b>（读代码得出，先查再测）：
 * <ul>
 *   <li><b>已实现</b>：四路档位（主驾加热 / 副驾加热 / 主驾通风 / 副驾通风），
 *       取值域 {@code 0 ~ 3}（{@code 0} = 关），主驾与副驾<b>各自独立</b>；
 *       越界钳制在 {@link ClimateState#clampSeatLevel} 一处；
 *       每次变更立即落盘到 {@code climate_snapshot} 的 {@code hd/hp/vd/vp} 四个 key；</li>
 *   <li><b>UI 已接</b>：{@code view_climate_panel.xml} 四个 {@code SeatLevelView}，
 *       左右方向键步进、确认键不做事，{@code ClimatePanelWiring.bindSeat} 接到
 *       {@code setSeatHeat} / {@code setSeatVent}；</li>
 *       （{@code CarPropertyManager.setProperty} 路径，属性
 *       {@code SEAT_HEAT=0x10050200} / {@code SEAT_VENT=0x10050100}），
 *       先下发、成功才改本地；写通路关闭时如实拒绝，本地状态不动；</li>
 *   <li><b>未实现 2：加热与通风的互斥</b>。<b>没有互斥</b>——两者是完全独立的字段，
 *       {@link ClimateState} 的构造期只做范围钳制，没有任何跨字段规则。
 *       因此同一侧座椅<b>可以同时</b>加热 3 档 + 通风 3 档，代码不会拦、界面也不会提示。
 *       这在下文 {@link #heatAndVentCanBeOnAtTheSameTimeBecauseNothingForbidsIt()} 里
 *       如实钉住，并说明这是「现状」而不是「设计」。</li>
 * </ul>
 */
public class SeatLevelsTest {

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
                new SilentChannel(), new OpenSeatChannel());
    }

    // ---------------- 一、档位范围 0~3 ----------------

    @Test
    public void seatLevelRangeIsZeroToThree() {
        assertEquals(0, ClimateState.SEAT_LEVEL_MIN);
        assertEquals(3, ClimateState.SEAT_LEVEL_MAX);
        assertEquals(ClimateState.SEAT_LEVEL_MAX, SeatLevelView.MAX_LEVEL);
        assertEquals("绘制段数与档位上限一致", ClimateState.SEAT_LEVEL_MAX,
                SeatLevelView.SEGMENT_COUNT);
    }

    @Test
    public void clampCoversEveryBoundary() {
        assertEquals("下界", 0, ClimateState.clampSeatLevel(Integer.MIN_VALUE));
        assertEquals(0, ClimateState.clampSeatLevel(-1));
        assertEquals(0, ClimateState.clampSeatLevel(0));
        assertEquals(1, ClimateState.clampSeatLevel(1));
        assertEquals(3, ClimateState.clampSeatLevel(3));
        assertEquals("上界", 3, ClimateState.clampSeatLevel(4));
        assertEquals(3, ClimateState.clampSeatLevel(Integer.MAX_VALUE));
    }

    // ---------------- 二、座椅加热：档位 / 越界钳制 / 落盘 ----------------

    @Test
    public void driverHeatLevelsGoThroughTheWholeRangeAndPersist() {
        for (int level = 0; level <= ClimateState.SEAT_LEVEL_MAX; level++) {
            controller.setSeatHeat(ClimateState.ZONE_DRIVER, level);
            assertEquals("主驾加热档位", level, reloaded().seatHeatDriver);
        }
    }

    @Test
    public void passengerHeatIsIndependentFromDriverHeat() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, 1);

        ClimateState saved = reloaded();
        assertEquals(3, saved.seatHeatDriver);
        assertEquals("副驾不许被主驾带跑", 1, saved.seatHeatPassenger);
    }

    @Test
    public void heatLevelIsClampedOnBothEndsAndPersistedClamped() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 9);
        assertEquals("上界 3", ClimateState.SEAT_LEVEL_MAX, reloaded().seatHeatDriver);

        controller.setSeatHeat(ClimateState.ZONE_DRIVER, -4);
        assertEquals("下界 0", ClimateState.SEAT_LEVEL_MIN, reloaded().seatHeatDriver);
    }

    /** 非法区域编号按主驾处理（与 {@code seatHeatAt} 的口径一致），不许崩、不许写副驾。 */
    @Test
    public void unknownZoneFallsBackToDriverSeat() {
        controller.setSeatHeat(77, 2);
        ClimateState saved = reloaded();
        assertEquals("非法 zone 视为主驾", 2, saved.seatHeatDriver);
        assertEquals("副驾一个字都不该动", 0, saved.seatHeatPassenger);
    }

    // ---------------- 三、座椅通风：档位 / 越界钳制 / 落盘 ----------------

    @Test
    public void driverVentLevelsGoThroughTheWholeRangeAndPersist() {
        for (int level = 0; level <= ClimateState.SEAT_LEVEL_MAX; level++) {
            controller.setSeatVent(ClimateState.ZONE_DRIVER, level);
            assertEquals("主驾通风档位", level, reloaded().seatVentDriver);
        }
    }

    @Test
    public void passengerVentIsIndependentFromDriverVent() {
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 2);
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 3);

        ClimateState saved = reloaded();
        assertEquals(2, saved.seatVentDriver);
        assertEquals(3, saved.seatVentPassenger);
    }

    @Test
    public void ventLevelIsClampedOnBothEndsAndPersistedClamped() {
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 99);
        assertEquals(ClimateState.SEAT_LEVEL_MAX, reloaded().seatVentPassenger);

        controller.setSeatVent(ClimateState.ZONE_PASSENGER, -9);
        assertEquals(ClimateState.SEAT_LEVEL_MIN, reloaded().seatVentPassenger);
    }

    @Test
    public void unknownZoneFallsBackToDriverVent() {
        controller.setSeatVent(-1, 1);
        ClimateState saved = reloaded();
        assertEquals(1, saved.seatVentDriver);
        assertEquals(0, saved.seatVentPassenger);
    }

    // ---------------- 四、加热与通风能否同时开：现状 = 能 ----------------

    /**
     * <b>现状：同一侧座椅可以同时加热与通风</b>。
     *
     * <p>为什么能：加热与通风是 {@link ClimateState} 里两个<b>完全独立</b>的字段，
     * 构造期只做范围钳制（{@code clampSeatLevel}），<b>没有任何跨字段规则</b>；
     * {@link ClimateModel#setSeatHeat} 与 {@link ClimateModel#setSeatVent} 各改各的一项，
     * 谁也不会去归零另一个。
     *
     * <p><b>这是现状，不是经过论证的设计</b>：现实中的座椅多半不能同时加热与通风
     * （两套执行机构往往互斥），而本工程现在既不拦、界面也不提示。
     * 本用例把它钉成一条<b>可见的事实</b>，将来若要加互斥，这条会第一时间变红，
     * 从而确保改动是<b>有意的</b>。
     */
    @Test
    public void heatAndVentCanBeOnAtTheSameTimeBecauseNothingForbidsIt() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 3);

        ClimateState saved = reloaded();
        assertEquals("加热 3 档", 3, saved.seatHeatDriver);
        assertEquals("通风 3 档同时成立（当前无互斥逻辑）", 3, saved.seatVentDriver);
        assertFalse("两项都不是 0，说明确实同时在开", saved.seatHeatDriver == 0);
    }

    /**
     * 互斥逻辑若将来加进来，最可能落在 {@link ClimateState} 的构造期（与 ECO / 最大制冷同一处）。
     * 这条用「先加热后通风」的顺序再验一遍：<b>开着加热时点通风，加热不会被打回 0</b>。
     */
    @Test
    public void turningOnVentDoesNotClearHeat() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 2);
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 1);

        ClimateState saved = reloaded();
        assertEquals("加热档位原样保留", 2, saved.seatHeatDriver);
        assertEquals("通风档位生效", 1, saved.seatVentDriver);
    }

    /** 反向顺序同样不互相清零。 */
    @Test
    public void turningOnHeatDoesNotClearVent() {
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 2);
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, 1);

        ClimateState saved = reloaded();
        assertEquals("通风档位原样保留", 2, saved.seatVentPassenger);
        assertEquals("加热档位生效", 1, saved.seatHeatPassenger);
    }

    /**
     * 与真正的互斥对（ECO × 最大制冷）对照：那一对在构造期就被归一到唯一形态，
     * 所以「同时为真」不可能出现。座椅这一对没有这条规则——差别正是本节要说的。
     */
    @Test
    public void theOnlyRealExclusionInTheSnapshotIsEcoVersusMaxAc() {
        ClimateState both = new ClimateState(true, 22f, 22f, 3, false, false, false, true,
                false, false, 3, 3, 3, 3, true, true, ClimateState.BLOW_FACE);

        assertTrue("最大制冷保留了", both.maxAc);
        assertFalse("节能被压成 false —— 这才是真互斥", both.eco);
        assertEquals("座椅加热 3 档没有被归一", 3, both.seatHeatDriver);
        assertEquals("座椅通风 3 档没有被归一", 3, both.seatVentDriver);
    }


    /**
     * <b>座椅写走 ISeatWriteChannel，不走 IHvacWriteChannel 字段表</b>。
     *
     * <p>{@code IHvacWriteChannel.HvacWrite} 的字段编号 1~13 全是空调本体，
     * 没有座椅——座椅写独立走 {@code ISeatWriteChannel} 路径（属性号
     * {@code SEAT_HEAT=0x10050200} / {@code SEAT_VENT=0x10050100}）。
     * 因此 SilentChannel（IHvacWriteChannel 替身）不应收到任何座椅写记录。
     */
    @Test
    public void seatLevelsGoThroughSeatChannelNotHvacChannel() {
        SilentChannel hvacChannel = new SilentChannel();
        HvacController local = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, hvacChannel, new OpenSeatChannel());

        local.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        local.setSeatVent(ClimateState.ZONE_PASSENGER, 2);

        assertTrue("座椅写走独立通路：HVAC 字段表不应有座椅记录", hvacChannel.sent.isEmpty());
        assertEquals("写通路 open，本地状态应更新", 3, local.getState().seatHeatDriver);
    }

    /**
     * 写通路关闭时，座椅本地状态不应改变。
     */
    @Test
    public void seatWriteWithClosedChannelLeavesLocalStateUnchanged() {
        HvacController local = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new SilentChannel(), ISeatWriteChannel.CLOSED);
        local.setSeatHeat(ClimateState.ZONE_DRIVER, 2);
        assertEquals("写通路关闭：本地档位不能改", 0, local.getState().seatHeatDriver);
    }

    /** 字段编号表里确实只有空调本体 13 项，没有座椅——座椅用独立通路。 */
    @Test
    public void writeChannelFieldTableHasNoSeatEntries() {
        assertEquals("字段编号从 1 开始", 1, IHvacWriteChannel.HvacWrite.FIELD_MIN);
        assertEquals("字段编号到 13 结束（最大制冷）", 13, IHvacWriteChannel.HvacWrite.FIELD_MAX);
        assertEquals(13, IHvacWriteChannel.HvacWrite.FIELD_MAX_AC);
    }

    // ---------------- 六、落盘 key 与粒度 ----------------

    @Test
    public void seatLevelsUseFourIndependentKeysAndSurviveRestart() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 1);
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, 2);
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 3);
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 0);

        String raw = prefs.getString(ClimateModel.KEY_CLIMATE_SNAPSHOT, "");
        for (String key : new String[]{"hd=1", "hp=2", "vd=3", "vp=0"}) {
            assertTrue("落盘串应含 " + key + "，实际：" + raw, raw.contains(key));
        }

        ClimateState saved = reloaded();
        assertEquals(1, saved.seatHeatDriver);
        assertEquals(2, saved.seatHeatPassenger);
        assertEquals(3, saved.seatVentDriver);
        assertEquals(0, saved.seatVentPassenger);
    }

    /** 改座椅不改空调本体：四路座椅之外一个字都不动。 */
    @Test
    public void seatChangeDoesNotDisturbAirConditioningFields() {
        controller.setTempDriver(255);
        controller.setFanSpeed(5);
        controller.setAc(true);
        ClimateState base = reloaded();

        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        ClimateState after = reloaded();

        assertEquals(base.driverTemp, after.driverTemp, 0.001f);
        assertEquals(base.fanLevel, after.fanLevel);
        assertEquals(base.ac, after.ac);
        assertEquals("座椅自己变了", 3, after.seatHeatDriver);
    }

    /** 同值重复设置不写盘。 */
    @Test
    public void settingTheSameSeatLevelTwiceDoesNotWriteAgain() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 2);
        int commits = prefs.getCommitCount();

        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 2);
        assertEquals(commits, prefs.getCommitCount());
    }

    /** 每次真变化恰好一次 commit。 */
    @Test
    public void eachSeatChangeWritesExactlyOneCommit() {
        int base = prefs.getCommitCount();
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 1);
        assertEquals(base + 1, prefs.getCommitCount());

        controller.setSeatVent(ClimateState.ZONE_DRIVER, 1);
        assertEquals(base + 2, prefs.getCommitCount());
    }

    // ---------------- 七、能力门关上时 ---------------------------------------------------

    /** 能力门不可用时四路座椅一律不生效（与空调其余控件同一口径）。 */
    @Test
    public void unsupportedPanelRejectsSeatWrites() {
        HvacController gated = new HvacController(new ClimateModel(storage), null, storage,
                new SilentChannel());

        gated.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        gated.setSeatVent(ClimateState.ZONE_DRIVER, 3);

        assertEquals(0, gated.getState().seatHeatDriver);
        assertEquals(0, gated.getState().seatVentDriver);
    }

    // ---------------- 工具 ----------------

    private ClimateState reloaded() {
        return new ClimateModel(new StorageRepository(prefs)).getState();
    }

    /** 记下发但不做别的假通路；座椅本就不该经过它。 */
    private static final class SilentChannel implements IHvacWriteChannel {
        final java.util.List<IHvacWriteChannel.HvacWrite> sent
                = new java.util.ArrayList<IHvacWriteChannel.HvacWrite>();

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(IHvacWriteChannel.HvacWrite write) {
            sent.add(write);
            return null;
        }

        @Override
        public boolean hasMethod(int field) {
            return true;
        }
    }

    /** 座椅写通路放行替身：set() 永远成功。 */
    private static final class OpenSeatChannel implements ISeatWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String set(int propertyId, int zone, int level) {
            return null;
        }
    }
}
