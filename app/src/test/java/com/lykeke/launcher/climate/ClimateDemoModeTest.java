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
 * {@code EcarxClimateSignalSource} 由 {@code LauncherApp} 在能力门开启时注入，
 * 但在非 820A 车机上它处处 {@code readState() → null}；而 {@code isDemoMode()}
 * 只判了「对象是不是 null」，于是回答「不是演示态」→ {@link HvacController#getTier()}
 * 返回 {@code TIER_LIVE} → {@code ClimatePanelView} 的演示角标不显示，
 * <b>用户看到 {@link ClimateState#demo()} 的假温度而界面不说它是假的</b>。
 *
 * <p>本类把「源存在但不可用也算演示态」这条根因直接钉住，并把 820A 正常路径
 * 单列一组，确保修完不会反向压制真实数据源。
 *
 * <p>纯 JVM：不碰 SharedPreferences（用 {@link InMemorySharedPreferences}）、
 * 不碰 Handler、不碰任何 Android View。
 */
public class ClimateDemoModeTest {

    private StorageRepository storage;
    private ClimateModel model;

    @Before
    public void setUp() {
        storage = new StorageRepository(new InMemorySharedPreferences());
        model = new ClimateModel(storage);
    }

    // ---------- 验收 1 / 2：没有源 ----------

    @Test
    public void acceptance1_nullSourceIsDemo() {
        // 默认构造就是 NO_SIGNAL_SOURCE；显式注入 null 也必须回到演示态
        model.setSignalSource(null);
        assertTrue("signalSource == null 必须是演示态", model.isDemoMode());
    }

    @Test
    public void acceptance2_sentinelSourceIsDemo() {
        assertEquals(ClimateModel.NO_SIGNAL_SOURCE, model.getSignalSource());
        assertTrue("NO_SIGNAL_SOURCE 哨兵必须是演示态", model.isDemoMode());
        assertTrue("哨兵自身永不就绪", !ClimateModel.NO_SIGNAL_SOURCE.isReady());
    }

    // ---------- 验收 3 / 4：源存在，就绪与不就绪 ----------

    @Test
    public void acceptance3_readySourceIsNotDemo() {
        model.setSignalSource(new ReadySource(ClimateState.demo()));
        assertFalse("注入一个 isReady()==true 的源就必须离开演示态", model.isDemoMode());
    }

    @Test
    public void acceptance4_injectedButNotReadyIsStillDemo() {
        // 这正是本轮修的核心：对象非空、也注入了，但本机读不到值
        model.setSignalSource(new NotReadySource());
        assertFalse("源对象确实被注入了（不是 null 哨兵）",
                model.getSignalSource() == ClimateModel.NO_SIGNAL_SOURCE);
        assertTrue("源存在但不可用，仍是演示态", model.isDemoMode());
    }

    // ---------- 验收 5：分档 ----------

    @Test
    public void acceptance5_notReadySourceGivesDemoTierNotLive() {
        final HvacController controller = controller();
        model.setSignalSource(new NotReadySource());

        assertEquals(IHvacController.TIER_DEMO, controller.getTier());
        assertFalse("绝不能报 TIER_LIVE —— 那会让演示角标消失",
                controller.getTier() == IHvacController.TIER_LIVE);
    }

    @Test
    public void readySourceGivesLiveTier() {
        final HvacController controller = controller();
        model.setSignalSource(new ReadySource(ClimateState.demo()));
        assertEquals(IHvacController.TIER_LIVE, controller.getTier());
    }

    @Test
    public void noSourceGivesDemoTier() {
        final HvacController controller = controller();
        assertEquals(IHvacController.TIER_DEMO, controller.getTier());
    }

    // ---------- 验收 6：820A 正常路径不受影响 ----------

    @Test
    public void acceptance6_livePathReadsAndStoresRealState() {
        // 820A 上 EcarxClimateSignalSource 拿到实例后就是这条路径：
        // isReady()==true 且 readState() 返回真实快照
        ClimateState real = new ClimateState(true, 24.5f, 21.0f, 5, true, false, false,
                true, false, false, 2, 0, 0, 1);
        ReadySource source = new ReadySource(real);
        final HvacController controller = controller();

        model.setSignalSource(source);

        assertEquals("注入时就拉了一次真实值", 1, source.reads);
        assertFalse("820A 正常路径必须不是演示态", model.isDemoMode());
        assertEquals(IHvacController.TIER_LIVE, controller.getTier());
        assertEquals(245, controller.getTempDriver());
        assertEquals(210, controller.getTempPassenger());
        assertEquals(5, controller.getFanSpeed());
        assertTrue(controller.getState().power);
        assertEquals(IHvacController.CIRCULATION_INNER, controller.getCirculation());
    }

    @Test
    public void livePathKeepsUserEditsAndPersists() {
        final HvacController controller = controller();
        model.setSignalSource(new ReadySource(ClimateState.demo()));

        // 上车后用户改风量：真实态下本地记忆照旧落盘，不会被"演示"逻辑吃掉
        controller.setFanSpeed(6);

        assertFalse(model.isDemoMode());
        assertEquals(6, model.getState().fanLevel);
        assertEquals("真实态下同样必须即时落盘",
                6, new ClimateModel(storage).getState().fanLevel);
    }

    // ---------- 边界：readState 返回 null 但 isReady 为真 ----------

    @Test
    public void readyButNullReadStaysDemoOnlyIfSourceSaysSo() {
        // 接口契约是「就绪 = 本机通道可用」。一个 isReady()==true 却读不到值的源
        // 由它自己的 isReady() 说清楚；模型不替它猜。这里钉住模型的判定只看 isReady()。
        model.setSignalSource(new ReadySource(null));
        assertFalse(model.isDemoMode());
        assertEquals("读不到值时模型保旧值（不崩、不清零）",
                ClimateState.demo().fanLevel, model.getState().fanLevel);
    }

    @Test
    public void demoModeIsStableAcrossRepeatedCalls() {
        model.setSignalSource(new NotReadySource());
        for (int i = 0; i < 5; i++) {
            assertTrue("重复判定结果必须一致（无副作用）", model.isDemoMode());
        }
        model.setSignalSource(new ReadySource(ClimateState.demo()));
        for (int i = 0; i < 5; i++) {
            assertFalse(model.isDemoMode());
        }
    }

    @Test
    public void switchingBackAndForthTracksSource() {
        model.setSignalSource(new ReadySource(ClimateState.demo()));
        assertFalse(model.isDemoMode());
        model.setSignalSource(new NotReadySource());
        assertTrue("换回不可用源要立刻回到演示态", model.isDemoMode());
        model.setSignalSource(null);
        assertTrue(model.isDemoMode());
        model.setSignalSource(new ReadySource(ClimateState.demo()));
        assertFalse("再换回可用源要立刻离开演示态", model.isDemoMode());
    }

    // ---------- 替身 ----------

    /** 构造控制器：能力门放行到基础能力，写通路直接放行。 */
    private HvacController controller() {
        return new HvacController(model, CapabilityGate.forTest(19), storage, new OpenChannel());
    }

    /** 可用的源（820A 拿到 SDK 实例后的形态），记录被读了几次。 */
    private static final class ReadySource implements ClimateModel.ClimateSignalSource {
        private final ClimateState value;
        private int reads;

        ReadySource(ClimateState value) {
            this.value = value;
        }

        @Override
        public ClimateState readState() {
            reads++;
            return value;
        }

        @Override
        public boolean isReady() {
            return true;
        }
    }

    /** 不可用的源（非 820A 上 EcarxClimateSignalSource 的形态）：对象在、值永远读不到。 */
    private static final class NotReadySource implements ClimateModel.ClimateSignalSource {
        @Override
        public ClimateState readState() {
            return null;
        }

        @Override
        public boolean isReady() {
            return false;
        }
    }

    /** 写通路放行替身。 */
    private static final class OpenChannel implements IHvacWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(IHvacWriteChannel.HvacWrite write) {
            return null;
        }

        @Override
        public boolean hasMethod(int field) {
            return true;
        }
    }
}
