package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.tire.TireSignalSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * {@link TireHost} 的需求记账：皮肤上屏期间链路保持活跃，车辆模式进出不掐断它。
 *
 * <p><b>为什么用假信号源</b>：真选源要么开蓝牙要么反射厂商 SDK，JVM 里跑不了。
 * {@code TireHost.forTest} 只换「建哪个源」这一件事，起停编排原样被测——所以
 * 「起几次」「停几次」正是本类要钉住的事实。
 *
 * <p><b>为什么关掉告警机制</b>：开启时宿主构造会把胎压源登记进进程内共享的
 * {@code AlertAggregator}，八个用例会往里塞八份、且跨类留残留。本类测的是起停记账，
 * 与告警无关，关掉最干净（{@code AlertFeature} 就是为这种分流留的开关）。
 */
public class TireHostDemandTest {

    @Before
    public void setUp() {
        AlertFeature.setEnabled(false);
    }

    @After
    public void tearDown() {
        AlertFeature.reset();
    }

    /** 记账用假源：只数被起停了几次，isActive 跟着记账走。 */
    private static final class FakeSource implements TireSignalSource {

        int starts;
        int stops;
        private boolean active;
        private boolean startThrows;

        @Override
        public void start() {
            starts++;
            if (startThrows) {
                throw new IllegalStateException("建不起来");
            }
            active = true;
        }

        @Override
        public void stop() {
            stops++;
            active = false;
        }

        @Override
        public boolean isReading() {
            return active;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public String reason() {
            return "";
        }
    }

    /** 每次 create() 都发一个新假源，并把创建次数记在 created 上。 */
    private static final class FakeFactory implements TireHost.SourceFactory {

        final FakeSource last = new FakeSource();
        int created;

        @Override
        public TireSignalSource create() {
            created++;
            return last;
        }
    }

    private final FakeFactory factory = new FakeFactory();

    private TireHost host() {
        return TireHost.forTest(null, factory);
    }

    @Test
    public void clusterSkinDemandStartsTheReadingLink() {
        TireHost host = host();
        assertEquals("起手不该建源", 0, factory.created);
        host.setClusterSkinDemand(true);
        assertTrue(host.hasClusterSkinDemand());
        assertEquals("报需求就要起链路", 1, factory.created);
        assertEquals(1, factory.last.starts);
        assertTrue(factory.last.isActive());
    }

    @Test
    public void stopReadingIsNotAllowedToCutTheLinkWhileTheSkinNeedsIt() {
        TireHost host = host();
        host.setClusterSkinDemand(true);
        host.stopReading();
        assertEquals("皮肤还在屏上，链路不许停", 0, factory.last.stops);
        assertTrue(factory.last.isActive());
    }

    @Test
    public void afterTheSkinIsGoneStopReadingStopsAsBefore() {
        TireHost host = host();
        host.setClusterSkinDemand(true);
        host.setClusterSkinDemand(false);
        assertFalse(host.hasClusterSkinDemand());
        assertEquals("撤需求不主动断链", 0, factory.last.stops);
        assertTrue("车辆模式可能还在用同一份读数", factory.last.isActive());
        host.stopReading();
        assertEquals(1, factory.last.stops);
        assertFalse(factory.last.isActive());
    }

    @Test
    public void repeatedDemandDoesNotBuildASecondSource() {
        TireHost host = host();
        host.setClusterSkinDemand(true);
        host.setClusterSkinDemand(true);
        host.startReading();
        assertEquals("幂等：只有一条链路", 1, factory.created);
        assertEquals(1, factory.last.starts);
    }

    @Test
    public void leavingVehicleModeThenReenteringKeepsTheSameLink() {
        TireHost host = host();
        host.setClusterSkinDemand(true);        // 皮肤上屏
        host.startReading();                    // 用户进车辆模式
        host.stopReading();                     // 用户离开车辆模式
        assertEquals("链路一次都没停", 0, factory.last.stops);
        assertEquals("也没有为重进而重建", 1, factory.created);
    }

    @Test
    public void restartForNewAddressStillRebuildsWhileTheSkinIsUp() {
        TireHost host = host();
        host.setClusterSkinDemand(true);
        assertTrue(host.restartForNewAddress());
        assertEquals("强制重启要绕过需求守卫", 1, factory.last.stops);
        assertEquals("按新地址重建一条", 2, factory.created);
        assertTrue(factory.last.isActive());
    }

    @Test
    public void restartForNewAddressDoesNothingWhenNothingIsRunning() {
        TireHost host = host();
        assertFalse(host.restartForNewAddress());
        assertEquals(0, factory.created);
    }

    @Test
    public void stopAllReallyCutsEvenIfTheSkinStillClaimsDemand() {
        TireHost host = host();
        host.setClusterSkinDemand(true);
        host.stopAll();
        assertEquals("Activity 都没了，不该留一条没人读的连接", 1, factory.last.stops);
        assertFalse(factory.last.isActive());
    }
}
