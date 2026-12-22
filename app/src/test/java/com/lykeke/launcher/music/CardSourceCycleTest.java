package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.cloud.CloudPlaySource;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p>派单点的验收是「切换源 → 播放器收到的源变了」，所以这里的核心假件
 * {@link RecordingHost} 就是播放器那一侧：它记录<b>被调到的是哪个方法</b>以及
 * <b>之后 {@code source()} 报什么</b>——后者才是播放编排真正据此分发的依据。
 * 只要 {@code source()} 真的变了，「只变 UI 高亮」这条缺陷就复现不出来。
 *
 * 清单从「本地 → 云盘 → 若干已装应用」收敛为固定的「本地 → 云盘」两项。
 * 因此原本覆盖外部档的三条用例（多应用逐台走、已卸载保持原来源、包名区分）
 * 一并删除——它们测的能力已不存在，留着只会是测不动的空壳。
 *
 * <p>现在守三件容易做错的事：
 * <ol>
 *   <li><b>顺序是本地 → 云盘</b>，且绕一圈回到本地；</li>
 *   <li><b>切不成时来源保持原样</b>（云盘没配），界面不许假装成功；</li>
 *   <li><b>只有一个来源时原地不动</b>，不弹「已切到本地」这种废话。</li>
 * </ol>
 */
public class CardSourceCycleTest {

    /** 假的播放编排：记下被调到哪个方法，并如实回报来源。 */
    private static final class RecordingHost implements MusicSourceHost {
        private CloudPlaySource current = CloudPlaySource.LOCAL;
        private int localCalls;
        private int cloudCalls;
        private int radioCalls;
        /** 云盘是否可用（false 时不动状态，等价于「没配」）。 */
        private boolean cloudUsable = true;
        /** 收音机是否可用（false 时不动状态，等价于「本机没有这个服务」）。 */
        private boolean radioUsable = true;

        @Override
        public CloudPlaySource source() {
            return current;
        }

        @Override
        public void useLocalSource() {
            localCalls++;
            current = CloudPlaySource.LOCAL;
        }

        @Override
        public int useCloudSource() {
            cloudCalls++;
            if (!cloudUsable) {
                return MusicPageController.CLOUD_NOT_CONFIGURED;
            }
            current = CloudPlaySource.CLOUD;
            return MusicPageController.CLOUD_OK;
        }

        @Override
        public int useRadioSource() {
            radioCalls++;
            if (!radioUsable) {
                return MusicSourceHost.RADIO_UNSUPPORTED;
            }
            current = CloudPlaySource.RADIO;
            return MusicSourceHost.RADIO_OK;
        }
    }

    // ---------------- 清单顺序 ----------------

    @Test
    public void optionsAreLocalThenCloud() {
        List<MusicSourceOption> options = MusicSourceOption.build();

        assertEquals("早期迭代起清单恒为三项（本地 / 云盘 / 收音机）", 3, options.size());
        assertEquals(MusicSourceOption.Kind.LOCAL, options.get(0).kind);
        assertEquals(MusicSourceOption.Kind.CLOUD, options.get(1).kind);
        assertEquals(MusicSourceOption.Kind.RADIO, options.get(2).kind);
    }

    /** 清单不可变：调用方拿到后不该能改掉顺序。 */
    @Test(expected = UnsupportedOperationException.class)
    public void optionsAreImmutable() {
        MusicSourceOption.build().add(MusicSourceOption.local());
    }

    // ---------------- 循环与「播放器收到的源真的变了」 ----------------

    @Test
    public void cycleWalksAllThreeSourcesAndWrapsAround() {
        RecordingHost host = new RecordingHost();
        CardSourceCycle cycle = new CardSourceCycle(host);

        // 本地 → 云盘
        CardSourceCycle.Result first = cycle.cycle();
        assertTrue("切到云盘必须真的成", first.switched);
        assertEquals(CloudPlaySource.CLOUD, host.source());
        assertEquals(1, host.cloudCalls);
        assertEquals(MusicSourceOption.Kind.CLOUD, cycle.current().kind);

        CardSourceCycle.Result second = cycle.cycle();
        assertTrue("切到收音机必须真的成", second.switched);
        assertEquals(CloudPlaySource.RADIO, host.source());
        assertEquals(1, host.radioCalls);
        assertEquals(MusicSourceOption.Kind.RADIO, cycle.current().kind);

        // 收音机 → 绕回本地
        CardSourceCycle.Result third = cycle.cycle();
        assertTrue(third.switched);
        assertEquals(CloudPlaySource.LOCAL, host.source());
        assertEquals(1, host.localCalls);
        assertEquals(MusicSourceOption.Kind.LOCAL, cycle.current().kind);

        // 再按一次又回云盘，确认是循环而不是走到头停住
        CardSourceCycle.Result fourth = cycle.cycle();
        assertTrue(fourth.switched);
        assertEquals(CloudPlaySource.CLOUD, host.source());
        assertEquals(2, host.cloudCalls);
    }

    /**
     * 只有一项时原地不动。
     *
     * <p>真实清单恒为两项，这一档构造不出来；但 {@link MusicSourceOption#next}
     * 的「只剩一项」语义必须自己成立——将来若有平台不带云盘，这条是唯一的兜底。
     */
    @Test
    public void singleOptionNextReturnsItself() {
        List<MusicSourceOption> only = Collections.singletonList(MusicSourceOption.local());
        MusicSourceOption next = MusicSourceOption.next(only, MusicSourceOption.local());

        assertNotNull(next);
        assertTrue("只有一项时下一项就是它自己", next.sameAs(MusicSourceOption.local()));
    }

    // ---------------- 切不成时不许假装 ----------------

    /** 云盘没配：来源保持原样，且给一句人话。 */
    @Test
    public void unavailableCloudKeepsCurrentSource() {
        RecordingHost host = new RecordingHost();
        host.cloudUsable = false;
        CardSourceCycle cycle = new CardSourceCycle(host);

        CardSourceCycle.Result result = cycle.cycle();
        assertFalse("云盘没配就不该切过去", result.switched);
        assertEquals("来源必须保持原样", CloudPlaySource.LOCAL, host.source());
        assertEquals(MusicSourceOption.Kind.LOCAL, cycle.current().kind);
        assertFalse(result.reason.isEmpty());
    }

    /**
     *
     * <p>这一档是「服务不存在 → 该来源不可用并说明，不许崩」在<b>切源链路</b>上的验收：
     * 卡片按到第三下时不能停在「界面已换、声音没换」的假成功状态。
     */
    @Test
    public void unavailableRadioKeepsCurrentSource() {
        RecordingHost host = new RecordingHost();
        host.radioUsable = false;
        CardSourceCycle cycle = new CardSourceCycle(host);

        // 先走到云盘，再尝试收音机
        assertTrue(cycle.cycle().switched);
        assertEquals(CloudPlaySource.CLOUD, host.source());

        CardSourceCycle.Result result = cycle.cycle();
        assertFalse("没有收音机服务就不该切过去", result.switched);
        assertEquals("来源必须停在上一次的云盘", CloudPlaySource.CLOUD, host.source());
        assertEquals("片上文字也必须停在云盘", MusicSourceOption.Kind.CLOUD, cycle.current().kind);
        assertFalse(result.reason.isEmpty());
    }

    // ---------------- 用播放态校准 ----------------

    /**
     * 系统报来的播放包名不参与来源判定。
     *
     * <p>本工程自出的两种来源都不带包名；报来的包名若不是本应用，说明声音是
     * <b>别人</b>放的，那不是清单里的任何一种来源，只能落在本地档。
     */
    @Test
    public void currentStaysLocalWhateverThePlayingPackageSays() {
        RecordingHost host = new RecordingHost();
        CardSourceCycle cycle = new CardSourceCycle(host);

        cycle.syncFromPlaying("com.tencent.qqmusic");
        assertEquals(MusicSourceOption.Kind.LOCAL, cycle.current().kind);

        cycle.syncFromPlaying("com.netease.cloudmusic");
        assertEquals(MusicSourceOption.Kind.LOCAL, cycle.current().kind);

        cycle.syncFromPlaying(null);
        assertEquals(MusicSourceOption.Kind.LOCAL, cycle.current().kind);
    }

    // ---------------- 条目本身的语义 ----------------

    @Test
    public void kindMapsToThePlaySourceEnum() {
        assertEquals(CloudPlaySource.LOCAL, MusicSourceOption.local().playSource());
        assertEquals(CloudPlaySource.CLOUD, MusicSourceOption.cloud().playSource());
    }

    @Test
    public void sameAsDistinguishesKinds() {
        assertTrue(MusicSourceOption.local().sameAs(MusicSourceOption.local()));
        assertTrue(MusicSourceOption.cloud().sameAs(MusicSourceOption.cloud()));
        assertFalse(MusicSourceOption.local().sameAs(MusicSourceOption.cloud()));
        assertFalse(MusicSourceOption.local().sameAs(null));
    }

    /** next 在清单外时回到第一项，不留在清单外。 */
    @Test
    public void nextFromUnknownGoesToFirst() {
        List<MusicSourceOption> options = MusicSourceOption.build();

        // 云盘的反向：从一个不属于清单的值出发
        assertEquals(MusicSourceOption.Kind.LOCAL,
                MusicSourceOption.next(options, null).kind);
    }

    /** indexOf 对清单外的值返回 -1，对每一项都能定位。 */
    @Test
    public void indexOfLocatesKnownKindsOnly() {
        List<MusicSourceOption> options = MusicSourceOption.build();

        assertEquals(0, MusicSourceOption.indexOf(options, MusicSourceOption.local()));
        assertEquals(1, MusicSourceOption.indexOf(options, MusicSourceOption.cloud()));
        assertEquals(-1, MusicSourceOption.indexOf(options, null));
        assertEquals(-1, MusicSourceOption.indexOf(null, MusicSourceOption.local()));
    }
}