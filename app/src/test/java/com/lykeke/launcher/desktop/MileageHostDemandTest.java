package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.mileage.MileageSignalSource;
import com.lykeke.launcher.mileage.MileageSnapshot;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 *
 * <p><b>这条追裁要钉的是什么</b>：改前 {@code MileageHost.start()} 是全工程唯一的起线程入口，
 * 而它只在 {@code VehicleModeView} 里被调——冷启动直接进壁纸模式的用户，
 * 组合卡的里程段因此永远空白。改后线程生死由<b>两路需求取或</b>决定：
 * 车辆模式一路、壁纸模式一路，各自记账、互不覆盖。
 *
 * <p><b>为什么这些用例必须真的让线程跑起来</b>：若只断言「需求字段变了」，
 * 那么「记了账却不起线程」这种错法照样全绿，而它正是这次要修的病灶。
 * 所以 {@link MileageHost#isActive()} 与快照投递都用真线程验，
 * 投递用 {@code CountDownLatch} 等，不靠 {@code sleep} 碰运气。
 *
 * <p><b>怎么造实例</b>：{@code MileageHost} 的生产构造走 {@code Context} + {@code Looper}，
 * 在纯 JVM 上都不可用（本工程无 Robolectric）。所以用包私有构造注入
 * {@link MileageHost.SourcePicker}（选源）与 {@link MileageHost.Poster}（投递），
 * 与 {@code DashboardCastHostTest} 注入 {@code Scheduler} 同一范式。
 */
public class MileageHostDemandTest {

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
        source = new FakeSource(new MileageSnapshot(12_345L, 678L, 0, 55, 1));
        sourceAvailable = true;
        picks.set(0);
    }

    // ---------------- 第 8 条：出厂态冷启动 ----------------

    /**
     * 出厂态（两块里程视图都隐藏）冷启动进壁纸模式：不起轮询。
     *
     * <p>壁纸模式侧在出厂态记的是 {@code false}（两块都隐藏），所以这里模拟的就是那次记账。
     * 判据是 {@code isActive()} 为 false <b>且选源一次都没发生</b>——
     * 后者才是「启动路径零新增」的真凭据：线程没起但源被构造了，同样是白花开销。
     */
    @Test
    public void factoryStateStartsNothing() {
        MileageHost host = host();

        host.setWallpaperDemand(false);

        assertFalse("出厂两块里程视图都隐藏，不许起轮询", host.isActive());
        assertEquals("没需求就不该选源（选源要反射探 820A）", 0, picks.get());
    }

    /** 冷启动后什么都不做（连记账都没调）也是不跑：默认值必须是「不要」。 */
    @Test
    public void aFreshHostIsIdleByDefault() {
        assertFalse("需求默认全为假，新建即空闲", host().isActive());
    }

    // ---------------- 第 9 条：打开组合卡 ----------------

    /**
     * 编辑覆盖层打开组合卡 → 轮询起来，且里程段真的收到快照。
     *
     * <p>两件事都要断言：<b>起来</b>（{@code isActive()}）与 <b>真的推到了</b>
     * （交付探针收到同一份快照）。只断言前者，就会漏掉「线起了但推的是空」这种形态。
     */
    @Test
    public void openingTheCombinedCardStartsPollingAndDelivers() throws Exception {
        MileageHost host = host();
        final CountDownLatch delivered = new CountDownLatch(1);
        host.setDeliveryProbe(new MileageHost.DeliveryProbe() {
            @Override
            public void onDelivered(MileageSnapshot snapshot) {
                delivered.countDown();
            }
        });

        host.setWallpaperDemand(true);

        assertTrue("组合卡可见就该轮询", host.isActive());
        assertTrue("组合卡里程段必须收到快照（不是只起了线程）",
                delivered.await(3, TimeUnit.SECONDS));
        assertEquals("同一份快照只读一次一轮", 1, source.reads.get());
    }

    /**
     * 壁纸那一路只记自己那份账，不会顺手把车辆那一路也点亮。
     *
     * <p>错法形态：{@code setWallpaperDemand(true)} 里顺手调 {@code start()}（等于替车辆模式记账）。
     * 那样 {@code setWallpaperDemand(false)} 只销掉一半，线程仍然活着——
     * 用户明明把组合卡关掉了，里程却还在读。判据因此落在这里。
     */
    @Test
    public void wallpaperDemandDoesNotFakeVehicleDemand() {
        MileageHost host = host();
        host.setWallpaperDemand(true);
        assertTrue("壁纸需求自身足以让线程跑起来", host.isActive());

        host.setWallpaperDemand(false);

        assertFalse("壁纸需求撤掉后必须停：不许被车辆那一路的默认值顶成常开", host.isActive());
    }

    // ---------------- 第 10 条：关掉组合卡 ----------------

    /** 再关掉组合卡（两块都不可见）→ 轮询停下，不空跑。 */
    @Test
    public void closingTheCombinedCardStopsPolling() {
        MileageHost host = host();
        host.setWallpaperDemand(true);
        assertTrue(host.isActive());

        host.setWallpaperDemand(false);

        assertFalse("两块里程视图都不可见就不该空跑", host.isActive());
    }

    // ---------------- 第 11 条：车辆模式进出后壁纸组合卡仍可见 ----------------

    /**
     * 进车辆模式 → 退出，此时壁纸组合卡仍可见：轮询<b>不停</b>。
     *
     * <p>这一条是本追裁最容易写错的地方：把 {@code stop()} 写成直接停线程，
     * 用户从车辆模式退回壁纸模式，组合卡的里程段就再也不刷新了。
     * 正确的模型是「两路各记一份，任一方要就继续跑」。
     *
     * <p>本例把顺序写成「壁纸先要、车辆后进后出」——正是用户切去车辆模式再切回的真实时序。
     */
    @Test
    public void leavingVehicleModeKeepsWallpaperPolling() throws Exception {
        MileageHost host = host(DEFAULT_TEST_INTERVAL_MS);
        host.setWallpaperDemand(true);      // 壁纸组合卡可见
        host.start();                       // 进车辆模式
        assertTrue(host.isActive());

        host.stop();                        // 退出车辆模式

        assertTrue("壁纸那一路的账还没销，线程必须继续跑", host.isActive());
        // 线程仍在推：再等下一轮投递，确认不是「running 为真但线程已经退出」
        final CountDownLatch again = new CountDownLatch(2);
        host.setDeliveryProbe(new MileageHost.DeliveryProbe() {
            @Override
            public void onDelivered(MileageSnapshot snapshot) {
                again.countDown();
            }
        });
        assertTrue("退出车辆模式后线程还得真的活着在推", again.await(3, TimeUnit.SECONDS));
    }

    /** 反过来：先进车辆模式、壁纸后要，退出车辆模式后同样不能停。 */
    @Test
    public void vehicleModeEnteredFirstAlsoKeepsWallpaperAlive() {
        MileageHost host = host();
        host.start();                       // 只进车辆模式
        host.setWallpaperDemand(true);      // 用户随后在编辑态打开了组合卡
        host.stop();                        // 退出车辆模式

        assertTrue("壁纸需求仍然为真，不许停", host.isActive());
    }

    // ---------------- 第 12 条：两路都不可见 ----------------

    /** 车辆模式与壁纸组合卡都不可见 → 轮询停下。 */
    @Test
    public void bothDemandsOffStopsPolling() {
        MileageHost host = host();
        host.start();
        host.setWallpaperDemand(true);
        assertTrue(host.isActive());

        host.setWallpaperDemand(false);
        assertTrue("车辆模式还要读数，轮询得留着", host.isActive());

        host.stop();
        assertFalse("两路都不要了，线程必须停", host.isActive());
    }

    /** 停掉之后再要，能重新起来（不留下「停过就再也起不来」的残留状态）。 */
    @Test
    public void demandCanComeBackAfterAStop() throws Exception {
        MileageHost host = host();
        host.setWallpaperDemand(true);
        host.setWallpaperDemand(false);
        assertFalse(host.isActive());

        host.setWallpaperDemand(true);

        assertTrue("重新可见要能重新起线程", host.isActive());
        assertEquals("停的时候放掉了源，重起要重新选一次", 2, picks.get());
    }

    // ---------------- 降级语义不变 ----------------

    /**
     * 选不到源（非 820A）：不起线程，也不抛出；下一次需求变化再试。
     *
     * <p>这是裁决书 §7.2 最后一条「{@code source == null} 时不起线程，既有降级语义不变」。
     */
    @Test
    public void withoutASourceNothingStartsButTheDemandIsRemembered() {
        sourceAvailable = false;
        MileageHost host = host();

        host.setWallpaperDemand(true);

        assertFalse("非 820A 没有里程信号，不许起线程", host.isActive());
        assertEquals("", host.reason());

        // 需求没被丢掉：源恢复后下一次 sync 就该起来——这里用「再报一次」触发那次 sync
        sourceAvailable = true;
        host.setWallpaperDemand(true);
        assertTrue("源可用后下一次需求同步要能起线程", host.isActive());
    }

    /** 重复报同一份需求不会起出第二条线程，也不会重复选源。 */
    @Test
    public void repeatedDemandDoesNotSpawnASecondThread() {
        MileageHost host = host();
        for (int i = 0; i < 5; i++) {
            host.setWallpaperDemand(true);
        }
        host.start();
        host.start();

        assertTrue(host.isActive());
        assertEquals("需求幂等：选源只发生一次", 1, picks.get());
    }

    // ---------------- 工具 ----------------

    private MileageHost host() {
        return host(DEFAULT_TEST_INTERVAL_MS);
    }
    /**
     * 造一个可测的驱动器。
     *
     * @param intervalMs 轮询间隔：生产是 5 秒，测里给 30~50 ms——
     *                   要断言的是「线程还活着一轮轮在推」，不该为此真等 5 秒
     */
    private MileageHost host(long intervalMs) {
        return new MileageHost(new MileageHost.SourcePicker() {
            @Override
            public MileageSignalSource pick() {
                picks.incrementAndGet();
                return sourceAvailable ? source : null;
            }
        }, new MileageHost.Poster() {
            @Override
            public void post(Runnable task) {
                task.run();                 // 同步投递：首轮快照立刻可见，不依赖主线程 Looper
            }
        }, intervalMs);
    }

    /** 假信号源：记住读了几次，返回构造时给的摘要。 */
    private static final class FakeSource implements MileageSignalSource {

        final AtomicInteger reads = new AtomicInteger();
        private final MileageSnapshot snapshot;
        final List<MileageSnapshot> pushed = new ArrayList<MileageSnapshot>();

        FakeSource(MileageSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public MileageSnapshot readSnapshot() {
            reads.incrementAndGet();
            pushed.add(snapshot);
            return snapshot;
        }

        @Override
        public String reason() {
            return "";
        }
    }
}
