package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.energy.EnergySnapshot;

import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 *
 * <p><b>这条判决要钉的是什么</b>：改前 {@code EnergyHost.start()} 是全工程唯一的起线程入口，
 * 而它只在 {@code VehicleModeView} 被调——冷启动直接进壁纸模式的用户，
 * 能量小磁贴因此永远不推快照。改后线程生死由<b>两路需求取或</b>决定：
 * 车辆模式一路、壁纸模式一路，各自记账、互不覆盖。
 *
 * <p><b>为什么这些用例必须真的让线程跑起来</b>：若只断言「需求字段变了」，
 * 那么「记了账却不起线程」这种错法照样全绿，而它正是这次要修的病灶。
 * 所以 {@link EnergyHost#isActive()} 与快照投递都用真线程验，
 * 投递用 {@code CountDownLatch} 等，不靠 {@code sleep} 碰运气。
 *
 * <p><b>为什么还要数 release()</b>：能量源注册了厂商 PHEV 回调，
 * {@code release()} 漏调会让句柄留在车机系统层（整机泄漏），多调则是对已释放的源重复解注册。
 * 因此 {@link FakeSource#releases} 逐例断言，见 {@link #releaseIsCalledExactlyOnceWhenBothDemandsDrop()}。
 *
 * <p><b>怎么造实例</b>：{@code EnergyHost} 的生产构造走 {@code Context} + {@code Looper}，
 * 在纯 JVM 上都不可用（本工程无 Robolectric）。所以用包私有构造注入
 * {@link EnergyHost.SourcePicker}（选源）与 {@link EnergyHost.Poster}（投递），
 * 与 {@code MileageHostDemandTest} 同一范式。
 */
public class EnergyHostDemandTest {

    /** 单测轮询间隔：生产是 5 秒，这里 30 ms —— 验的是「线程还在一轮轮推」，不该为此真等 5 秒。 */
    private static final long DEFAULT_TEST_INTERVAL_MS = 30L;

    /** 选源结果：默认给一个能读到数的假源，个别用例改成 null 验降级。 */
    private FakeSource source;
    /** 是否允许选到源。 */
    private boolean sourceAvailable;

    /** 选源调用次数：钉「同一需求不会反复选源」。 */
    private final AtomicInteger picks = new AtomicInteger();

    @Before
    public void setUp() {
        source = new FakeSource(new EnergySnapshot(1, 2, 180, 420, 0.3f));
        sourceAvailable = true;
        picks.set(0);
    }

    // ---------------- 第 1 条：出厂态冷启动 ----------------

    /**
     * 出厂态（能量小卡隐藏）冷启动进壁纸模式：不起轮询。
     *
     * <p>壁纸模式侧在出厂态记的是 {@code false}（小卡隐藏），所以这里模拟的就是那次记账。
     * 判据是 {@code isActive()} 为 false <b>且选源一次都没发生</b>——
     * 后者才是「启动路径零新增」的真凭据：线程没起但源被构造了，同样是白花开销。
     */
    @Test
    public void factoryStateStartsNothing() {
        EnergyHost host = host();

        host.setWallpaperDemand(false);

        assertFalse("出厂能量小卡隐藏，不许起轮询", host.isActive());
        assertEquals("没需求就不该选源（选源要反射探 820A）", 0, picks.get());
        assertEquals("没起过线程就不该 release 任何源", 0, source.releases.get());
    }

    /** 冷启动后什么都不做（连记账都没调）也是不跑：默认值必须是「不要」。 */
    @Test
    public void aFreshHostIsIdleByDefault() {
        assertFalse("需求默认全为假，新建即空闲", host().isActive());
    }

    // ---------------- 第 2 条：打开能量小卡 ----------------

    /**
     * 壁纸模式打开能量小卡 → 轮询起来，且小卡真的收到快照。
     *
     * <p>两件事都要断言：<b>起来</b>（{@code isActive()}）与 <b>真的推到了</b>
     * （交付探针收到同一份快照）。只断言前者，就会漏掉「线起了但推的是空」这种形态。
     */
    @Test
    public void openingTheEnergyTileStartsPollingAndDelivers() throws Exception {
        EnergyHost host = host();
        final CountDownLatch delivered = new CountDownLatch(1);
        host.setDeliveryProbe(new EnergyHost.DeliveryProbe() {
            @Override
            public void onDelivered(EnergySnapshot snapshot) {
                delivered.countDown();
            }
        });

        host.setWallpaperDemand(true);

        assertTrue("小卡可见就该轮询", host.isActive());
        assertTrue("能量小卡必须收到快照（不是只起了线程）",
                delivered.await(3, TimeUnit.SECONDS));
        assertEquals("同一份快照只读一次一轮", 1, source.reads.get());
    }

    /**
     * 壁纸那一路只记自己那份账，不会顺手把车辆那一路也点亮。
     *
     * <p>错法形态：{@code setWallpaperDemand(true)} 里顺手调 {@code start()}（等于替车辆模式记账）。
     * 那样 {@code setWallpaperDemand(false)} 只销掉一半，线程仍然活着——
     * 用户明明把小卡关掉了，能量却还在读。判据因此落在这里。
     */
    @Test
    public void wallpaperDemandDoesNotFakeVehicleDemand() {
        EnergyHost host = host();
        host.setWallpaperDemand(true);
        assertTrue("壁纸需求自身足以让线程跑起来", host.isActive());

        host.setWallpaperDemand(false);

        assertFalse("壁纸需求撤掉后必须停：不许被车辆那一路的默认值顶成常开", host.isActive());
    }

    // ---------------- 第 3 条：关掉能量小卡 ----------------

    /** 再关掉能量小卡 → 轮询停下，不空跑。 */
    @Test
    public void closingTheEnergyTileStopsPolling() {
        EnergyHost host = host();
        host.setWallpaperDemand(true);
        assertTrue(host.isActive());

        host.setWallpaperDemand(false);

        assertFalse("小卡不可见就不该空跑", host.isActive());
    }

    // ---------------- 第 4 条：车辆模式进出后壁纸小卡仍可见 ----------------

    /**
     * 进车辆模式 → 退出，此时壁纸能量小卡仍可见：轮询<b>不停</b>，且<b>不许提前 release</b>。
     *
     * <p>这一条是最容易写错的地方：把 {@code stop()} 写成直接停线程（顺手 release），
     * 用户从车辆模式退回壁纸模式，能量小卡就再也不刷新了——而且厂商回调已被解注册，
     * 再想起来得重新选源。正确的模型是「两路各记一份，任一方要就继续跑」。
     *
     * <p>本例把顺序写成「壁纸先要、车辆后进后出」——正是用户切去车辆模式再切回的真实时序。
     */
    @Test
    public void leavingVehicleModeKeepsWallpaperPolling() throws Exception {
        EnergyHost host = host(DEFAULT_TEST_INTERVAL_MS);
        host.setWallpaperDemand(true);      // 壁纸能量小卡可见
        host.start();                       // 进车辆模式
        assertTrue(host.isActive());

        host.stop();                        // 退出车辆模式

        assertTrue("壁纸那一路的账还没销，线程必须继续跑", host.isActive());
        assertEquals("还有一方要，绝不许提前 release 厂商回调", 0, source.releases.get());
        // 线程仍在推：再等下一轮投递，确认不是「running 为真但线程已经退出」
        final CountDownLatch again = new CountDownLatch(2);
        host.setDeliveryProbe(new EnergyHost.DeliveryProbe() {
            @Override
            public void onDelivered(EnergySnapshot snapshot) {
                again.countDown();
            }
        });
        assertTrue("退出车辆模式后线程还得真的活着在推", again.await(3, TimeUnit.SECONDS));
    }

    /** 反过来：先进车辆模式、壁纸后要，退出车辆模式后同样不能停。 */
    @Test
    public void vehicleModeEnteredFirstAlsoKeepsWallpaperAlive() {
        EnergyHost host = host();
        host.start();                       // 只进车辆模式
        host.setWallpaperDemand(true);      // 用户随后在编辑态打开了小卡
        host.stop();                        // 退出车辆模式

        assertTrue("壁纸需求仍然为真，不许停", host.isActive());
        assertEquals("还有一方要，不许提前 release", 0, source.releases.get());
    }

    // ---------------- 第 5 条：两边都不可见 → 停 + release 正好一次 ----------------

    /**
     * 车辆模式与壁纸小卡都不可见 → 轮询停下，且 {@code release()} <b>正好一次</b>。
     *
     * <p>这是本批最关键的一条：漏调 = 厂商 PHEV 回调泄漏整机，多调 = 重复解注册。
     * 因此不但断言线程停了，还逐次记账数的变迁——两路撤销的中间态不许 release，
     * 只有归零那一刻才放一次。
     */
    @Test
    public void releaseIsCalledExactlyOnceWhenBothDemandsDrop() {
        EnergyHost host = host();
        host.start();
        host.setWallpaperDemand(true);
        assertTrue(host.isActive());

        host.setWallpaperDemand(false);
        assertTrue("车辆模式还要读数，轮询得留着", host.isActive());
        assertEquals("只销了一路，不许 release", 0, source.releases.get());

        host.stop();
        assertFalse("两路都不要了，线程必须停", host.isActive());
        assertEquals("归零这一刻解注册一次", 1, source.releases.get());

        // 已经停了再报一次不要：不许多解注册一次
        host.stop();
        host.setWallpaperDemand(false);
        assertEquals("停着的时候再报「不要」不许重复 release", 1, source.releases.get());
    }

    /** 停掉之后再要，能重新起来：重新选源、release 之后再释放源不会被复用。 */
    @Test
    public void demandCanComeBackAfterAStop() throws Exception {
        EnergyHost host = host();
        host.setWallpaperDemand(true);
        host.setWallpaperDemand(false);
        assertFalse(host.isActive());
        assertEquals(1, source.releases.get());

        host.setWallpaperDemand(true);

        assertTrue("重新可见要能重新起线程", host.isActive());
        assertEquals("停的时候放掉了源，重起要重新选一次", 2, picks.get());
        assertEquals("新一轮只在起来时读源，不重复 release 旧源", 1, source.releases.get());
    }

    // ---------------- 第 6 条：线程不重复起 ----------------

    /** 重复报同一份需求不会起出第二条线程，也不会重复选源。 */
    @Test
    public void repeatedDemandDoesNotSpawnASecondThread() {
        EnergyHost host = host();
        for (int i = 0; i < 5; i++) {
            host.setWallpaperDemand(true);
        }
        host.start();
        host.start();

        assertTrue(host.isActive());
        assertEquals("需求幂等：选源只发生一次", 1, picks.get());
        assertEquals("没停过就不许 release", 0, source.releases.get());
    }

    // ---------------- 降级语义不变 ----------------

    /**
     * 选不到源（非 820A）：不起线程，也不抛出；下一次需求变化再试。
     *
     * <p>这是裁决 §7.2 最后一条「{@code source == null} 时不起线程，既有降级语义不变」。
     */
    @Test
    public void withoutASourceNothingStartsButTheDemandIsRemembered() {
        sourceAvailable = false;
        EnergyHost host = host();

        host.setWallpaperDemand(true);

        assertFalse("非 820A 没有能量信号，不许起线程", host.isActive());
        assertEquals("", host.reason());
        assertEquals("没有源就没有可 release 的东西", 0, source.releases.get());

        // 需求没被丢掉：源恢复后下一次 sync 就该起来——这里用「再报一次」触发那次 sync
        sourceAvailable = true;
        host.setWallpaperDemand(true);
        assertTrue("源可用后下一次需求同步要能起线程", host.isActive());
    }

    // ---------------- 工具 ----------------

    private EnergyHost host() {
        return host(DEFAULT_TEST_INTERVAL_MS);
    }

    /**
     * 造一个可测的驱动器。
     *
     * @param intervalMs 轮询间隔：生产是 5 秒，测里给 30 ms——
     *                   要断言的是「线程还活着一轮轮在推」，不该为此真等 5 秒
     */
    private EnergyHost host(long intervalMs) {
        return new EnergyHost(new EnergyHost.SourcePicker() {
            @Override
            public EnergySignalSource pick() {
                picks.incrementAndGet();
                return sourceAvailable ? source : null;
            }
        }, new EnergyHost.Poster() {
            @Override
            public void post(Runnable task) {
                task.run();                 // 同步投递：首轮快照立刻可见，不依赖主线程 Looper
            }
        }, intervalMs);
    }

    /** 假信号源：记住读了几次与 release 了几次，返回构造时给的摘要。 */
    private static final class FakeSource implements EnergySignalSource {

        final AtomicInteger reads = new AtomicInteger();
        final AtomicInteger releases = new AtomicInteger();
        private final EnergySnapshot snapshot;

        FakeSource(EnergySnapshot snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public EnergySnapshot readSnapshot() {
            reads.incrementAndGet();
            return snapshot;
        }

        @Override
        public String reason() {
            return "";
        }

        @Override
        public void release() {
            releases.incrementAndGet();
        }
    }
}
