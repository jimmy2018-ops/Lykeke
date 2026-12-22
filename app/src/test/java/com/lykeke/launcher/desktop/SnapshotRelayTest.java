package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.energy.EnergySnapshot;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 *
 * <p><b>守的是 P0-2 / P1-1 接线时最容易犯的错</b>：告警源自己也去读一遍厂商信号。
 * 那样一轮就有<b>两次读</b>，而且两次读可能读到不同的值——卡片写「充电正常」、
 * 告警带却按「充电异常」浮出来（或反过来），用户看到的是自相矛盾的界面。
 * 本类钉住它在告警接线之后仍然成立。
 *
 * <p><b>为什么前两条不同步起线程</b>：它们验的是「转交口拿的是不是同一份」，
 * 与轮询节奏无关；{@link SnapshotRelay} 是纯 Java 值传递，同步验更稳、更快。
 * 真线程下的「一轮一次」由最后一条 + 既有 {@code EnergyHostDemandTest} 一起守。
 */
public class SnapshotRelayTest {

    // ---------------- 转交口语义 ----------------

    @Test
    public void relayHandsOutExactlyTheSnapshotThatWasWritten() {
        SnapshotRelay.Energy relay = new SnapshotRelay.Energy();
        EnergySnapshot first = new EnergySnapshot(1, 2, 180, 420, 0.3f);

        relay.set(first);
        assertSame("写入的那一份必须原样回来（同一引用，不是再读一次源）",
                first, relay.readSnapshot());

        EnergySnapshot second = new EnergySnapshot(3, 4, 160, 400, 0.5f);
        relay.set(second);
        assertSame("下一轮写入后读到的是新的那一份", second, relay.readSnapshot());
    }

    @Test
    public void unavailableReadingIsReportedAsNullNotAsTheStaleValue() {
        SnapshotRelay.Energy relay = new SnapshotRelay.Energy();
        relay.set(new EnergySnapshot(1, 2, 180, 420, 0.3f));

        // 本轮读不到：如实写 null，不许把上一轮的旧值当成本轮读数喂给告警判定。
        relay.set(null);

        assertNull("读数不可用时必须回 null（聚合器据此按降级口径收起那条带）",
                relay.readSnapshot());
    }

    /**
     * 停止轮询后转交口必须被清空。
     *
     * <p><b>这是本条接线最容易漏掉的一半</b>：{@code EnergyHost.stop()} 只停线程不动转交口，
     * 告警源就会把最后一份快照当成「此刻」的读数一直读——用户退出车辆模式之后，
     * 那条带既没消失也不会再更新。契约 §4A.10 要求「读数中途丢失 → 带收起」。
     */
    @Test
    public void stoppingTheHostClearsTheRelay() throws Exception {
        CountingEnergySource source = new CountingEnergySource(
                new EnergySnapshot(1, 2, 180, 420, 0.3f));
        final CountDownLatch delivered = new CountDownLatch(1);
        EnergyHost host = new EnergyHost(new EnergyHost.SourcePicker() {
            @Override
            public EnergySignalSource pick() {
                return source;
            }
        }, new EnergyHost.Poster() {
            @Override
            public void post(Runnable task) {
                task.run();
            }
        }, 5000L);
        host.setDeliveryProbe(new EnergyHost.DeliveryProbe() {
            @Override
            public void onDelivered(EnergySnapshot snapshot) {
                delivered.countDown();
            }
        });
        host.setWallpaperDemand(true);
        assertTrue("先得真读到一轮，才有「旧值」可留", delivered.await(3, TimeUnit.SECONDS));

        host.setWallpaperDemand(false);

        // 退出之后没人再写转交口：它必须为空，否则告警源会把旧值当成此刻的读数。
        assertNull("停轮询后转交口要清空（不许留最后一份快照当活读数）",
                relayOf(host).readSnapshot());
    }

    /** 取驱动器内部那个转交口（包内可见；生产路径不这么做，单测才读它）。 */
    private static SnapshotRelay.Energy relayOf(EnergyHost host) {
        try {
            java.lang.reflect.Field f = EnergyHost.class.getDeclaredField("alertRelay");
            f.setAccessible(true);
            return (SnapshotRelay.Energy) f.get(host);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("取不到 alertRelay（字段被改名了？）", e);
        }
    }

    // ---------------- 端到端：接上告警后读数次数不翻倍 ----------------

    /**
     * 能量驱动器接上电池告警后，一轮读几次厂商接口。
     *
     * <p>这是 P1-1 的集成断言：告警接线的代价必须是 0 次额外读数。
     */
    @Test
    public void energyHostStillReadsTheVendorSourceOncePerRound() throws Exception {
        CountingEnergySource source = new CountingEnergySource(
                new EnergySnapshot(1, 2, 180, 420, 0.3f));
        final CountDownLatch delivered = new CountDownLatch(1);
        EnergyHost host = new EnergyHost(new EnergyHost.SourcePicker() {
            @Override
            public EnergySignalSource pick() {
                return source;
            }
        }, new EnergyHost.Poster() {
            @Override
            public void post(Runnable task) {
                task.run();
            }
        }, 5000L);
        host.setDeliveryProbe(new EnergyHost.DeliveryProbe() {
            @Override
            public void onDelivered(EnergySnapshot snapshot) {
                delivered.countDown();
            }
        });

        host.setWallpaperDemand(true);

        assertTrue("首份快照必须真的送达", delivered.await(3, TimeUnit.SECONDS));
        assertEquals("一轮只许读一次厂商接口（告警采样读转交口，不自己再读）",
                1, source.reads.get());
        host.setWallpaperDemand(false);
    }

    /** 数读了几次的能量源。 */
    private static final class CountingEnergySource implements EnergySignalSource {

        final AtomicInteger reads = new AtomicInteger();
        private final EnergySnapshot snapshot;

        CountingEnergySource(EnergySnapshot snapshot) {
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
        }
    }
}
