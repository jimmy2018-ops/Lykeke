package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.radio.RadioAvailability;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * 是「停歌 → connect() → 紧跟同步查 canControl()」。{@code connect()} 只发请求、等级还是
 * {@code LEVEL_IDLE}，于是每台车第一次点收音机都返回失败（P1-1）；而歌在判定之前
 * 就被 {@code clearPlaybackState()} 释放了，失败路径不还原（P1-2）。
 * 当时没有任何测试能发现，因为假件只有「已连上」与「永远连不上」两个终态，
 * 「connect() 之后、回调之前」那一段根本没有被测到。
 *
 * <p>本类用 {@link FakeRadioLink} 把这一段变成可推进的，逐条钉住派单的五个验收：
 * <ol>
 *   <li><b>第一次点就成功</b>（{@link #firstClickSucceedsOnceBindingComesBack}）；</li>
 *   <li><b>绑定失败时歌继续播</b>（{@link #failureResumesThePausedSong}，含「从未释放」）；</li>
 *   <li><b>连接中有明确反馈</b>（{@link #connectingIsReportedBeforeTheResult}）；</li>
 *   <li><b>提示与行为一致</b>（{@link #failureLeavesSourceUntouched}，判定与文案同源）；</li>
 *   <li><b>切走时正确释放</b>（{@link #abortRestoresPlaybackWithoutReportingFailure}）。</li>
 * </ol>
 * 另加四条：超时（{@link #silentBindingTimesOut}）、防重入（{@link #secondClickWhileConnectingIsBusy}）、
 * 接口不符（{@link #mismatchFailsImmediately}）、已连着时不重复 bind（{@link #alreadyReadySkipsReconnect}）。
 */
public class RadioSourceSwitchTest {

    /** 记录 {@link RadioSourceSwitch.Host} 收到的每一条回调，并模拟播放器状态。 */
    private static final class RecordingHost implements RadioSourceSwitch.Host {
        final List<String> events = new ArrayList<String>();
        /** 播放器当前是否在播（用来验「失败后接着播」）。 */
        boolean playing = true;
        /** {@code release()} 被调过几次：切成功才允许释放，失败一次都不许。 */
        int releases;
        /** 最近一次失败码。 */
        int lastFailure = -1;
        int lastLevel = -1;

        @Override
        public boolean onConnecting() {
            boolean was = playing;
            playing = false;
            events.add("connecting");
            return was;
        }

        @Override
        public void onSwitched(int level) {
            // 切成功才释放：与生产实现的 clearPlaybackState() 同语义
            releases++;
            playing = false;
            lastLevel = level;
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

    /** 可手动推进的定时器：记下任务与延时，由用例决定何时触发。 */
    private static final class ManualTimer implements RadioSourceSwitch.Timer {
        final List<Runnable> pending = new ArrayList<Runnable>();
        long lastDelay = -1L;

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            pending.add(task);
            lastDelay = delayMs;
        }

        @Override
        public void cancel(Runnable task) {
            pending.remove(task);
        }

        /** 触发所有在等的任务（模拟时间到）。 */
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
    private RadioSourceSwitch sut;

    @Before
    public void setUp() {
        link = new FakeRadioLink(FakeRadioLink.Mode.LATER);
        timer = new ManualTimer();
        host = new RecordingHost();
        sut = new RadioSourceSwitch(link, timer, host);
    }

    // ---------------- 1. 第一次点就成功 ----------------

    /**
     * <b>P1-1 的核心回归</b>：请求发出时返回 CONNECTING（不是失败），
     * 绑定回调到了才真正切过去。
     *
     * <p>这条用例在旧实现上必然红：旧实现在 {@code connect()} 之后立刻查
     * {@code canControl()}，那一刻是 IDLE，直接返回 UNAVAILABLE。
     */
    @Test
    public void firstClickSucceedsOnceBindingComesBack() {
        int immediate = sut.request();

        assertEquals("请求已发出时必须报「在连」，不能报失败——这是 P1-1 的根因",
                RadioSourceSwitch.CONNECTING, immediate);
        assertTrue("在连期间必须被标记成 connecting", sut.connecting());
        assertEquals("此时还没有切过去，一次释放都不该发生", 0, host.releases);
        assertEquals("必须真的发了 bind", 1, link.connectCalls());

        // 车机侧回调 onServiceConnected
        link.deliverConnected();

        assertEquals("绑定成功之后必须真的切过去", 1, host.releases);
        assertFalse("收口后不能再报 connecting", sut.connecting());
        assertEquals("成功时不报失败", -1, host.lastFailure);
        assertEquals(RadioAvailability.LEVEL_READY, host.lastLevel);
        assertTrue("回调顺序必须是 连接中 → 切好", host.events.indexOf("connecting")
                < host.events.indexOf("switched"));
    }

    /** 同步就连上的车机（假件 NOW 档）：一次点击就返回 OK，不多等一轮。 */
    @Test
    public void alreadyConnectedOnClickReturnsOkImmediately() {
        link.mode(FakeRadioLink.Mode.NOW);

        int immediate = sut.request();

        assertEquals("当场就连上时应当直接报成功", RadioSourceSwitch.OK, immediate);
        assertEquals("只释放一次", 1, host.releases);
        assertFalse(sut.connecting());
    }

    /** 上一次已经连好、这次只是再点一下：不许重复 bind。 */
    @Test
    public void alreadyReadySkipsReconnect() {
        link.mode(FakeRadioLink.Mode.NOW);
        sut.request();
        int before = link.connectCalls();

        int second = sut.request();

        assertEquals(RadioSourceSwitch.OK, second);
        assertEquals("已经连着就不该再发一次 bind", before, link.connectCalls());
    }

    // ---------------- 2. 失败不许杀歌 ----------------

    /**
     * <b>P1-2 的核心回归</b>：绑定失败时歌必须接着播，且播放器<b>一次都没被释放</b>。
     *
     * <p>旧实现在判定之前就调 {@code clearPlaybackState()}（内部 {@code playback.release()}），
     * 失败路径不回滚——歌被杀了，界面还写着「已留在当前来源」。
     */
    @Test
    public void failureResumesThePausedSong() {
        assertTrue("前置：歌正在播", host.playing);

        sut.request();
        assertFalse("连接期先把歌暂停（不是释放）", host.playing);

        // 服务既不回调成功也不回调失败：由超时兜底收口
        timer.fire();

        assertEquals("失败必须报出来", RadioSourceSwitch.UNAVAILABLE, host.lastFailure);
        assertTrue("失败后歌必须接着播", host.playing);
        assertEquals("失败路径一次都不许释放播放器", 0, host.releases);
    }

    /** 绑定发不出去（connect() 当场 false）：立刻走失败分支，也绝不释放播放器。 */
    @Test
    public void connectRejectedFailsWithoutTouchingPlayback() {
        link.mode(FakeRadioLink.Mode.NEVER);

        int result = sut.request();

        assertEquals("发不出绑定时必须当场报不可用", RadioSourceSwitch.UNAVAILABLE, result);
        assertEquals(RadioSourceSwitch.UNAVAILABLE, host.lastFailure);
        assertTrue("歌要接着播", host.playing);
        assertEquals("一次都不许释放", 0, host.releases);
        assertFalse(sut.connecting());
        assertEquals("收口后要把监听摘掉", 0, timer.pending.size());
    }

    /** 描述符不符（包在、但对方不是那个服务）：立刻失败，歌接着播。 */
    @Test
    public void mismatchFailsImmediately() {
        sut.request();

        link.deliverMismatch();

        assertEquals(RadioSourceSwitch.UNAVAILABLE, host.lastFailure);
        assertTrue(host.playing);
        assertEquals(0, host.releases);
        assertFalse(sut.connecting());
        assertFalse("接口不符的绑定没有价值，要断掉让下次能重新 bind", 0 == link.disconnectCalls());
    }

    // ---------------- 3. 连接中要有反馈 ----------------

    /** 连接期先报 connecting，收口后才报结论——两个事件都要有，且顺序正确。 */
    @Test
    public void connectingIsReportedBeforeTheResult() {
        sut.request();

        assertEquals("发起连接时必须报一次 connecting", 1, countOf("connecting"));
        assertEquals("此时还不许报结论", 0, countOf("switched") + countOf("failed"));

        link.deliverConnected();

        assertEquals("成功后仍然只有一次 connecting（不重复播报）", 1, countOf("connecting"));
        assertEquals(1, countOf("switched"));
    }

    // ---------------- 4. 失败时来源保持原样 ----------------

    /**
     * 失败路径不许出现 {@code switched}：来源不变这件事由「没收到成功回调」保证，
     * 界面上的来源片与提示文案因此与声音一致。
     */
    @Test
    public void failureLeavesSourceUntouched() {
        sut.request();
        timer.fire();

        assertEquals("超时是失败，不是成功", 0, countOf("switched"));
        assertEquals(1, countOf("failed"));
        assertEquals("失败码必须是 UNAVAILABLE（文案据它选句）",
                RadioSourceSwitch.UNAVAILABLE, host.lastFailure);
    }

    // ---------------- 5. 切走要正确释放 ----------------

    /**
     * 连接途中用户切去别处：取消、还原播放器、<b>不报失败</b>。
     *
     * <p>不报失败是有意义的：用户是自己改的主意，弹一句「收音机没连上」是噪音。
     * 而播放器必须还回去——否则用户切回本地时歌是停的，看起来像「切回本地坏了」。
     */
    @Test
    public void abortRestoresPlaybackWithoutReportingFailure() {
        sut.request();
        assertFalse("前置：连接期歌是暂停的", host.playing);

        assertTrue("在途时必须能取消", sut.abort());

        assertTrue("取消后歌要接着播", host.playing);
        assertEquals("取消不算失败", 0, countOf("failed"));
        assertEquals("取消也不许释放播放器", 0, host.releases);
        assertFalse(sut.connecting());
        assertEquals("取消之后不允许再有心跳残留", 0, timer.pending.size());
        assertFalse("取消后要摘掉回调，避免成功回调晚到又把来源拽回收音机",
                link.listening());
    }

    /** 没有在途连接时 abort 是无害空操作（调用方可以无脑调）。 */
    @Test
    public void abortWithoutPendingIsHarmless() {
        assertFalse(sut.abort());
        assertTrue("歌没被动过", host.playing);
        assertEquals(0, host.events.size());
    }

    // ---------------- 6. 超时 ----------------

    /**
     * 服务既不回调成功也不回调失败：超时兜底必须收口。
     *
     * <p>没有这一档，界面永远停在「连接中…」而歌一直是暂停的——比报错更糟。
     */
    @Test
    public void silentBindingTimesOut() {
        link.mode(FakeRadioLink.Mode.SILENT);
        sut.request();

        assertEquals("必须挂上一个超时任务", 1, timer.pending.size());
        assertEquals("超时时长就是约定的 5s", RadioSourceSwitch.CONNECT_TIMEOUT_MS,
                timer.lastDelay);
        assertTrue("超时之前仍在等", sut.connecting());

        timer.fire();

        assertFalse("超时必须收口", sut.connecting());
        assertEquals(RadioSourceSwitch.UNAVAILABLE, host.lastFailure);
        assertTrue("超时也要把歌还回去", host.playing);
        assertEquals(0, host.releases);
    }

    /** 按时成功之后超时任务必须被取消，不能过 5 秒再把成功改判成失败。 */
    @Test
    public void successCancelsTheTimeout() {
        sut.request();
        link.deliverConnected();

        assertEquals("成功后超时任务必须被取消", 0, timer.pending.size());

        timer.fire();   // 就算真的触发了，也不该改判

        assertEquals("已经成功，不该再报失败", 0, countOf("failed"));
        assertEquals(1, countOf("switched"));
    }

    // ---------------- 7. 防重入 ----------------

    /** 连接在途时再点：返回 BUSY，不重复 bind、不发第二份回调。 */
    @Test
    public void secondClickWhileConnectingIsBusy() {
        sut.request();
        int binds = link.connectCalls();

        int second = sut.request();

        assertEquals("在途时必须报 BUSY（不是失败、也不是成功）",
                RadioSourceSwitch.BUSY, second);
        assertEquals("不许重复 bind", binds, link.connectCalls());
        assertEquals("也不许再播一次 connecting", 1, countOf("connecting"));

        link.deliverConnected();
        assertEquals("只收口一次", 1, countOf("switched"));
    }

    // ---------------- 8. 没有服务 ----------------

    /** 本机没有收音机服务：一次 bind 都不发（与 data 层「先问包在不在」同一口径）。 */
    @Test
    public void missingServiceNeverBinds() {
        link.notInstalled();

        int result = sut.request();

        assertEquals(RadioSourceSwitch.UNSUPPORTED, result);
        assertEquals("没有服务的车机上不许发 bind", 0, link.connectCalls());
        assertEquals("也不许碰播放器", 0, host.events.size());
    }

    // ---------------- 9. 关页 ----------------

    /** 关页（{@code MusicPageController.close()}）走 close()：取消在途并彻底摘回调。 */
    @Test
    public void closeAbortsAndDetaches() {
        sut.request();

        sut.close();

        assertFalse(sut.connecting());
        assertFalse(link.listening());
        assertEquals(0, timer.pending.size());
        assertTrue("关页也要把歌还回去（进程还活着，桌面卡片还要播）", host.playing);
    }

    // ---------------- 工具 ----------------

    private int countOf(String event) {
        int n = 0;
        for (String each : host.events) {
            if (event.equals(each)) {
                n++;
            }
        }
        return n;
    }

    /** 构造器接受 null 连线时退回 UNSUPPORTED（预览 / 单测的安全降级）。 */
    @Test
    public void nullLinkIsUnsupportedNotACrash() {
        RadioSourceSwitch bare = new RadioSourceSwitch(null, timer, host);
        assertEquals(RadioSourceSwitch.UNSUPPORTED, bare.request());
        assertNotNull(host.events);
        assertTrue("一次都不该碰播放器", host.events.isEmpty());
    }
}
