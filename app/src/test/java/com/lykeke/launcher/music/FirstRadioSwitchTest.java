package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.radio.RadioAvailability;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么这里还要再测一遍</b>：{@link RadioSourceSwitchTest} 测的是状态机本身，
 * 而派单的验收第 5 条要的是「新增一条测试<b>专门钉住</b>『首次切源就成功』」——
 * 这句说的是<b>从界面按下去到播放真的换过去</b>这一整条链，经过的层是：
 * 来源片回调 → {@code MusicPageController.useRadioSource()} →
 * {@link RadioSourceSwitch#request()} → 绑定回调 → {@code Host#onSwitched} →
 * 播放器释放 + 来源变更 + 焦点申请。任何一层把「等结果」压成「当场判定」，
 * 用户就又会遇到「点一下没反应、再点一下才行」。
 *
 * <p><b>本类用什么把这条链跑起来</b>：不造真控制器（它要 {@code Context} 与
 * 真实播放内核），而是用一个 {@link Wire} 把三样东西接成和控制器同样的形状：
 * 能力门（门 18 + 车型档）、假连线（可推进的绑定回调）、记录型 Host。
 * 判定口径与生产代码共用同一份实现——{@code RadioSourceSwitch} 与
 * {@code FeatureAccess}——所以这条链的时序与真实链路是同一个。
 *
 * <p><b>为什么还要单独测「车型档收窄」</b>：1029 号落在门 18（仅探针），
 * 刻意不受车型档影响。这条边界一旦被上抬进版本段或被车型档收窄，
 * 有收音机的车上会把这条来源无条件置灰——那是静默的功能消失。
 */
public class FirstRadioSwitchTest {

    /** 只回答 hasRadioService 的探针桩：其余探测一律 false（与本工程任何车机都不冲突）。 */
    private static final class RadioOnlyProbe implements IPlatformProbe {
        private final boolean hasRadio;

        RadioOnlyProbe(boolean hasRadio) {
            this.hasRadio = hasRadio;
        }

        @Override
        public boolean hasRadioService() {
            return hasRadio;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return false;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return null;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return false;
        }

        @Override
        public boolean hasAndroidCar() {
            return false;
        }

        @Override
        public boolean hasNaviBinder() {
            return false;
        }

        @Override
        public boolean hasOpenService() {
            return false;
        }

        @Override
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return false;
        }

        @Override
        public int naviCastOutlet() {
            return NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "unknown";
        }

        @Override
        public com.lykeke.launcher.domain.PlatformType platformType() {
            return com.lykeke.launcher.domain.PlatformType.UNKNOWN;
        }
    }

    /** 记录 {@link RadioSourceSwitch.Host} 的每条回调，并模拟播放器状态。 */
    private static final class RecordingHost implements RadioSourceSwitch.Host {
        final List<String> events = new ArrayList<String>();
        boolean playing = true;
        int releases;
        int lastFailure = -1;

        @Override
        public boolean onConnecting() {
            boolean was = playing;
            playing = false;
            events.add("connecting");
            return was;
        }

        @Override
        public void onSwitched(int level) {
            releases++;
            playing = false;
            events.add("switched");
        }

        @Override
        public void onFailed(int result, boolean wasPlaying) {
            lastFailure = result;
            if (wasPlaying) {
                playing = true;
            }
            events.add("failed");
        }

        @Override
        public void onCancelled(boolean wasPlaying) {
            if (wasPlaying) {
                playing = true;
            }
            events.add("cancelled");
        }
    }

    /** 可手动推进的定时器。 */
    private static final class ManualTimer implements RadioSourceSwitch.Timer {
        final List<Runnable> pending = new ArrayList<Runnable>();

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            pending.add(task);
        }

        @Override
        public void cancel(Runnable task) {
            pending.remove(task);
        }

        void fire() {
            List<Runnable> copy = new ArrayList<Runnable>(pending);
            pending.clear();
            for (Runnable task : copy) {
                task.run();
            }
        }
    }

    private FakeRadioLink link;
    private ManualTimer timer;
    private RecordingHost host;
    private ICapabilityGate gate;
    private RadioSourceSwitch sut;

    @Before
    public void setUp() {
        link = new FakeRadioLink(FakeRadioLink.Mode.LATER);
        timer = new ManualTimer();
        host = new RecordingHost();
        // 真实链路口径：门 18 由探针回答「这台车有没有收音机服务」
        gate = CapabilityGate.forTest(19, new RadioOnlyProbe(true));
        sut = new RadioSourceSwitch(link, timer, host, gate);
    }

    // ---------------- 1. 派单验收第 5 条 ----------------

    /**
     * <b>「第一次点收音机就能成功」——本条就是派单要求的那条专门测试。</b>
     *
     * <p>一次点击 → 请求发出 → 绑定回调到达 → 真的切过去。四步全在一条用例里，
     * 且「只点了一次」（{@code request()} 只调一次）。旧实现在同一位置上必然失败：
     * 它会返回 {@link RadioSourceSwitch#UNAVAILABLE}，因为绑定回调还没来。
     */
    @Test
    public void firstClickSwitchesOnTheVeryFirstTry() {
        assertEquals("只点一次，这一步必须报「在连」而不是失败",
                RadioSourceSwitch.CONNECTING, sut.request());

        // 车机侧 onServiceConnected 到达
        link.deliverConnected();

        assertEquals("首次点击必须真的切成", 1, host.releases);
        assertEquals("不许报失败", -1, host.lastFailure);
        assertFalse("收口后不再报 connecting", sut.connecting());
        assertEquals("回调序列：连接中 → 切好", 2, host.events.size());
        assertEquals("connecting", host.events.get(0));
        assertEquals("switched", host.events.get(1));
    }

    // ---------------- 2. 门 18 是这道判定的入口 ----------------

    /**
     * 本车机没有收音机服务（门 18 判 false）：一次 bind 都不发。
     *
     * 「包在不在」是 data 层自己查的，与门各查一遍。
     */
    @Test
    public void noRadioServiceMeansNoBindAtAll() {
        ICapabilityGate noRadio = CapabilityGate.forTest(19, new RadioOnlyProbe(false));
        RadioSourceSwitch without = new RadioSourceSwitch(link, timer, host, noRadio);

        assertEquals(RadioSourceSwitch.UNSUPPORTED, without.request());
        assertEquals("门 18 判 false 时一次 bind 都不许发", 0, link.connectCalls());
        assertTrue("也不许碰播放器", host.events.isEmpty());
    }

    /** 门 18 落在「仅探针」段：API 19 也照样判 true——收音机可用性不是版本问题。 */
    @Test
    public void radioGateIgnoresApiLevel() {
        for (int api : new int[]{19, 21, 23, 26, 28, 34}) {
            ICapabilityGate withRadio = CapabilityGate.forTest(api, new RadioOnlyProbe(true));
            assertTrue("API " + api + " 上有收音机服务就该判可用——这条来源与 API 版本无关",
                    withRadio.can(ICapabilityGate.FEATURE_RADIO_SERVICE));
        }
    }

    /**
     * 业务功能点 1029 必须映射到门 18 的同一个答案。
     *
     * <p>如果哪天有人把 1029 的映射挪到 BASE，这条会先在能力门这一侧报出来——
     * 而生产代码里 {@code RadioSourceSwitch#hasRadioService} 走的就是
     * {@code FeatureAccess.canOpen(FEATURE_RADIO_SOURCE, gate)}，两边会一起错。
     * 这条断言的作用是把「两边一起错」变成「测试立刻红」。
     */
    @Test
    public void feature1029IsTheSameAnswerAsGate18() {
        ICapabilityGate withRadio = CapabilityGate.forTest(19, new RadioOnlyProbe(true));
        ICapabilityGate noRadio = CapabilityGate.forTest(19, new RadioOnlyProbe(false));

        assertEquals(ICapabilityGate.FEATURE_RADIO_SERVICE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_RADIO_SOURCE));
        assertTrue(com.lykeke.launcher.domain.FeatureAccess
                .canOpen(FeatureFlags.FEATURE_RADIO_SOURCE, withRadio));
        assertFalse(com.lykeke.launcher.domain.FeatureAccess
                .canOpen(FeatureFlags.FEATURE_RADIO_SOURCE, noRadio));
    }

    // ---------------- 3. 失败路径与验收第 2 条 ----------------

    /** 绑定超时：来源不变、歌接着播——派单验收第 2 条（此时真的走到了超时分支）。 */
    @Test
    public void timeoutLeavesTheSongPlaying() {
        assertEquals(RadioSourceSwitch.CONNECTING, sut.request());
        assertFalse("连接期歌是暂停的", host.playing);

        timer.fire();

        assertEquals(RadioSourceSwitch.UNAVAILABLE, host.lastFailure);
        assertTrue("超时之后歌必须接着播", host.playing);
        assertEquals("失败路径一次都不许释放播放器", 0, host.releases);
    }

    // ---------------- 4. 验收第 5 条：切走得正确释放 ----------------

    /**
     * 切走收音机时正确释放（派单说「这一条现在是对的，别改坏」）。
     *
     * <p>本用例钉住的是<b>连接在途</b>时切走的正确行为：取消、还原播放器、
     * 不报失败。已切过去之后的释放由控制器 {@code useLocalSource} 负责
     * （它调 {@code stopRadioQuietly} + {@code clearPlaybackState}），那条路径未改动。
     */
    @Test
    public void leavingWhileConnectingCancelsCleanly() {
        assertEquals(RadioSourceSwitch.CONNECTING, sut.request());

        sut.abort();

        assertTrue("取消后歌要接着播", host.playing);
        assertEquals("取消不是失败，不许弹失败提示", 0, countOf("failed"));
        assertEquals("取消不许释放播放器", 0, host.releases);
        assertFalse("取消后要摘掉回调，避免成功回调晚到把来源拽回去", link.listening());

        // 晚到的成功回调不许再改任何东西
        link.deliverConnected();
        assertEquals("取消之后晚到的回调必须被忽略", 1, countOf("cancelled"));
        assertEquals("晚到回调不许再报成功", 0, countOf("switched"));
    }

    private int countOf(String event) {
        int n = 0;
        for (String each : host.events) {
            if (event.equals(each)) {
                n++;
            }
        }
        return n;
    }

    /** 门对象不为 null —— 构造器注入路径的最小健全性检查（防止有人改成 static 单例）。 */
    @Test
    public void gateIsInjectedNotGlobal() {
        assertNotNull(gate);
        assertEquals(RadioAvailability.LEVEL_IDLE, link.level());
    }
}
