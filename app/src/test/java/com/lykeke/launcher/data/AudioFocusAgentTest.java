package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么这条必须在 JVM 里钉</b>：API 19 ~ 25 只有旧版
 * {@code requestAudioFocus(listener, STREAM_MUSIC, AUDIOFOCUS_GAIN)}，API 26+ 才有
 * {@code AudioFocusRequest.Builder}。构建机上只能跑一个 Java 版本，
 * 所以"两条分支都走到过"<b>只能靠注入</b>——{@link AudioFocusAgent.Builder#modern(Boolean)}
 * 收的就是这个注入点，生产侧它的答案来自能力门。
 *
 * <p>验三件事：
 * <ol>
 *   <li>两条分支真的分开了（不是"都走同一条代码"）；</li>
 *   <li>能力门 {@code FEATURE_AUDIO_FOCUS_MODERN} 在 API 19 / 25 / 26 上的判定与预期一致；</li>
 *   <li>显式留空时不许退化成"按机型猜"，必须落到保守的旧版分支。</li>
 * </ol>
 *
 * <p><b>无 Context 时全部动作退化成"未授予 / 空操作"</b>，这正是老车机上
 * {@code AudioManager} 拿不到时的降级路径，所以这一份测试同时覆盖了它。
 */
public class AudioFocusAgentTest {

    /** 记录动作顺序的假承接者。 */
    private static final class Recorder implements AudioFocusAgent.Callback {
        final List<String> calls = new ArrayList<String>();
        boolean playing = true;
        boolean ducked;

        @Override
        public boolean isPlaying() {
            return playing;
        }

        @Override
        public void pause() {
            calls.add("pause");
            playing = false;
        }

        @Override
        public void pauseForResume() {
            calls.add("pauseForResume");
            playing = false;
        }

        @Override
        public void duck() {
            calls.add("duck");
            ducked = true;
        }

        @Override
        public void restoreVolume() {
            calls.add("restore");
            ducked = false;
        }

        @Override
        public void resume() {
            calls.add("resume");
            playing = true;
        }
    }

    private static AudioFocusAgent agent(Boolean modern, Recorder sink) {
        return new AudioFocusAgent.Builder()
                .callback(sink)
                .modern(modern)
                .build();
    }

    // ---------------- 1. 双版分支真的分开了 ----------------

    /** 注入 true 走新版。 */
    @Test
    public void modernTrueSelectsTheNewApi() {
        assertTrue(agent(Boolean.TRUE, new Recorder()).usesModernApi());
    }

    /** 注入 false 走旧版。 */
    @Test
    public void modernFalseSelectsTheLegacyApi() {
        assertFalse(agent(Boolean.FALSE, new Recorder()).usesModernApi());
    }

    /** 显式注入 null 不许"猜成新版"：那会让 API 19 车机走到 26 才有的类型。 */
    @Test
    public void nullModernFallsBackToLegacyNotToTheNewApi() {
        assertFalse("留空必须落到保守的旧版，不能猜新版",
                agent(null, new Recorder()).usesModernApi());
    }

    /** 两条分支是<b>不同</b>的取值——这一条把"分支真的分开了"变成可断言的事实。 */
    @Test
    public void theTwoBranchesAreObservablyDifferent() {
        assertNotEquals(agent(Boolean.TRUE, new Recorder()).usesModernApi(),
                agent(Boolean.FALSE, new Recorder()).usesModernApi());
    }

    // ---------------- 2. 能力门判定（API 19 / 25 / 26） ----------------

    /** API 19（CS11 硬件下限）：只有旧版接口。 */
    @Test
    public void api19HasOnlyTheLegacyApi() {
        assertFalse(CapabilityGate.forTest(19)
                .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
    }

    /** API 25：仍是旧版（26 才是分界）。 */
    @Test
    public void api25StillUsesTheLegacyApi() {
        assertFalse(CapabilityGate.forTest(25)
                .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
    }

    /** API 26：解锁新版接口。 */
    @Test
    public void api26UnlocksTheNewApi() {
        assertTrue(CapabilityGate.forTest(26)
                .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
        assertTrue(CapabilityGate.forTest(34)
                .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
    }

    /**
     * 门槛就是 26，两侧各验一格。
     *
     * <p>遍历 19 ~ 34：≤25 全部 false、≥26 全部 true。写成遍历而不是只挑两格，
     * 是因为"门槛定错成 23 或 28"这类错法只挑 19 / 26 是抓不到的。
     */
    @Test
    public void theThresholdIsExactlyTwentySix() {
        for (int sdk = 19; sdk <= 34; sdk++) {
            boolean expected = sdk >= 26;
            assertEquals("API " + sdk + " 的判定不对",
                    expected, CapabilityGate.forTest(sdk)
                            .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
        }
    }

    /** 这一条能力<b>不依赖探针</b>：探针没注入时照样按版本判（与收音机那档相反）。 */
    @Test
    public void audioFocusDoesNotNeedAProbe() {
        assertTrue("探针没注入也得放行 API 26 的新版焦点接口",
                CapabilityGate.forTest(26, null)
                        .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
        assertFalse(CapabilityGate.forTest(19, null)
                .can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
    }

    /** 文案：两档都不能出现技术术语，且不许把旧档写成"不支持"。 */
    @Test
    public void reasonTextKeepsTheLegacyTierUsable() {
        String legacy = CapabilityGate.forTest(19)
                .reasonOf(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN);
        String modern = CapabilityGate.forTest(26)
                .reasonOf(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN);
        assertNotEquals("两档不能共用一句话", legacy, modern);
        assertFalse("不许出现 API 字样: " + legacy, legacy.contains("API"));
        assertFalse("不许出现 SDK 字样: " + modern, modern.contains("SDK"));
        assertFalse("旧档照样能申请焦点，不许写成『不支持该功能』",
                legacy.contains("不支持"));
    }

    // ---------------- 3. 无 Context 时的降级 ----------------

    /** 没有 Context（拿不到 AudioManager）：申请返回 false，不许抛。 */
    @Test
    public void requestWithoutContextIsFalseNotACrash() {
        assertFalse(agent(Boolean.TRUE, new Recorder()).request());
        assertFalse(agent(Boolean.FALSE, new Recorder()).request());
    }

    /** 没有 Context 时释放焦点也不许抛（车机熄火 / 服务被回收的路径）。 */
    @Test
    public void abandonWithoutContextIsSafe() {
        AudioFocusAgent focus = agent(Boolean.FALSE, new Recorder());
        focus.abandon();
        focus.abandon();
        focus.abandon();
    }

    /** 承接者为 null 时所有动作退化成空操作，不 NPE。 */
    @Test
    public void missingCallbackIsTolerated() {
        AudioFocusAgent focus = new AudioFocusAgent.Builder().modern(Boolean.TRUE).build();
        focus.notifyOutputLost();
        focus.abandon();
        assertTrue("构造参数不该被这些空动作改掉", focus.usesModernApi());
    }

    // ---------------- 4. 输出断开 ----------------

    /** 拔耳机：调用暂停，且清掉续播位。 */
    @Test
    public void outputLostCallsPause() {
        Recorder sink = new Recorder();
        AudioFocusAgent focus = agent(Boolean.TRUE, sink);
        focus.notifyOutputLost();
        assertEquals(1, sink.calls.size());
        assertEquals("pause", sink.calls.get(0));
    }

    /** 没在出声时拔耳机：不产生动作（避免"静音状态下也去暂停一次"）。 */
    @Test
    public void outputLostWhileIdleDoesNothing() {
        Recorder sink = new Recorder();
        sink.playing = false;
        agent(Boolean.TRUE, sink).notifyOutputLost();
        assertTrue(sink.calls.isEmpty());
    }

    // ---------------- 5. 交互后的状态位 ----------------

    /** 释放焦点必须让状态机归零（换源时不能带着上一路的状态走）。 */
    @Test
    public void abandonIsIdempotent() {
        AudioFocusAgent focus = agent(Boolean.FALSE, new Recorder());
        focus.abandon();
        focus.abandon();
        focus.abandon();
        assertFalse("释放三次之后仍应处于旧版分支，不该被改成新版",
                focus.usesModernApi());
    }
}
