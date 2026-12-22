package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>这一份为什么必须存在</b>：四类焦点事件的处置差异是这一轮的全部价值。
 * 真车上验一次要放歌 + 开导航 + 拔耳机，构建机上一样都做不了；而这四类处置的
 * 判断（停不停、续不续、压不压）<b>完全不含 Android 对象</b>，所以可以逐条钉死。
 *
 * <p>钉的三件事：
 * <ol>
 *   <li><b>可压低那档绝不许停</b>——一刀切全暂停会让用户觉得"听歌时一导航就断"，
 *       这正是本轮要修掉的体验；</li>
 *   <li><b>永久失焦之后焦点回来不许自己响</b>——用户得自己按播放；</li>
 *   <li><b>短期失焦之后焦点回来必须自己续上</b>——导航说完歌要接着放，不该让用户再点一次。</li>
 * </ol>
 */
public class AudioFocusMachineTest {

    private AudioFocusMachine machine;

    @Before
    public void setUp() {
        machine = new AudioFocusMachine();
    }

    // ---------------- 1. 平台原始值 → 事件 ----------------

    /**
     * 四个平台常量必须逐一映射到四个不同的事件。
     *
     * <p>数值直接引 {@code android.media.AudioManager} 的常量名（编译期字面量，
     * JVM 单测里能用），与 {@link AudioFocusMachine#translate} 内部写死的数字互为校验：
     * 任何一边改了都会让这条测试红。
     */
    @Test
    public void bothPlatformAndLocalConstantsAgree() {
        assertEquals(AudioFocusMachine.EVENT_LOSS,
                AudioFocusMachine.translate(android.media.AudioManager.AUDIOFOCUS_LOSS));
        assertEquals(AudioFocusMachine.EVENT_LOSS_TRANSIENT,
                AudioFocusMachine.translate(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT));
        assertEquals(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK,
                AudioFocusMachine.translate(
                        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK));
        assertEquals(AudioFocusMachine.EVENT_GAIN,
                AudioFocusMachine.translate(android.media.AudioManager.AUDIOFOCUS_GAIN));
    }

    /** 四个平台常量必须映射到<b>四个互不相同</b>的事件，撞档就等于两档被同一套处置。 */
    @Test
    public void fourPlatformValuesMapToFourDistinctEvents() {
        int[] events = {
                AudioFocusMachine.translate(android.media.AudioManager.AUDIOFOCUS_LOSS),
                AudioFocusMachine.translate(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT),
                AudioFocusMachine.translate(
                        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK),
                AudioFocusMachine.translate(android.media.AudioManager.AUDIOFOCUS_GAIN)
        };
        for (int i = 0; i < events.length; i++) {
            for (int j = i + 1; j < events.length; j++) {
                assertNotEquals("第 " + i + " 档与第 " + j + " 档撞了", events[i], events[j]);
            }
            assertNotEquals("不许有任何一档落进未知", AudioFocusMachine.EVENT_UNKNOWN, events[i]);
        }
    }

    /** 不认识的值（含 0、正数、更负的数）一律判未知，不许误当成相邻档。 */
    @Test
    public void unknownPlatformValuesAreNotMistakenForNeighbours() {
        assertEquals(AudioFocusMachine.EVENT_UNKNOWN, AudioFocusMachine.translate(0));
        assertEquals(AudioFocusMachine.EVENT_UNKNOWN, AudioFocusMachine.translate(-4));
        assertEquals(AudioFocusMachine.EVENT_UNKNOWN, AudioFocusMachine.translate(2));
        assertEquals(AudioFocusMachine.EVENT_UNKNOWN, AudioFocusMachine.translate(Integer.MIN_VALUE));
    }

    // ---------------- 2. AUDIOFOCUS_LOSS ----------------

    /** 永久失焦：暂停，且不置续播位。 */
    @Test
    public void lossPausesAndDoesNotArmResume() {
        int action = machine.handle(AudioFocusMachine.EVENT_LOSS, true);
        assertEquals(AudioFocusMachine.ACTION_PAUSE_HOLD, action);
        assertFalse("永久失焦不许留续播意图", machine.waitingResume());
        assertFalse(machine.ducked());
    }

    /** 永久失焦之后焦点回来：不许自己响。这是本条最重要的断言。 */
    @Test
    public void afterLossRegainDoesNotResume() {
        machine.handle(AudioFocusMachine.EVENT_LOSS, true);
        int action = machine.handle(AudioFocusMachine.EVENT_GAIN, false);
        assertNotEquals("永久失焦后拿到焦点不能自动续播",
                AudioFocusMachine.ACTION_RESTORE_AND_RESUME, action);
        assertEquals(AudioFocusMachine.ACTION_NONE, action);
    }

    /** 本来就没出声时收到永久失焦：不产生任何动作（没有"停"可言）。 */
    @Test
    public void lossWhileIdleDoesNothing() {
        assertEquals(AudioFocusMachine.ACTION_NONE,
                machine.handle(AudioFocusMachine.EVENT_LOSS, false));
    }

    /** 先压着音量、再来一次永久失焦：必须把压低状态一并清掉。 */
    @Test
    public void lossClearsDuckThatWasAlreadyApplied() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        assertTrue(machine.ducked());
        machine.handle(AudioFocusMachine.EVENT_LOSS, true);
        assertFalse("永久失焦后不许还记着压过音量", machine.ducked());
        assertEquals("焦点回来后不该再去还原一个已清掉的状态",
                AudioFocusMachine.ACTION_NONE, machine.handle(AudioFocusMachine.EVENT_GAIN, false));
    }

    // ---------------- 3. AUDIOFOCUS_LOSS_TRANSIENT ----------------

    /** 短期失焦：暂停，且置上续播位（导航说话的常见档）。 */
    @Test
    public void transientLossPausesAndArmsResume() {
        int action = machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        assertEquals(AudioFocusMachine.ACTION_PAUSE_THEN_RESUME, action);
        assertTrue("短期失焦必须记住回来要续播", machine.waitingResume());
    }

    /** 短期失焦之后焦点回来：撤销压低 + 续播。 */
    @Test
    public void afterTransientLossRegainResumes() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        int action = machine.handle(AudioFocusMachine.EVENT_GAIN, false);
        assertEquals(AudioFocusMachine.ACTION_RESTORE_AND_RESUME, action);
        assertFalse("续播位用过就要清掉，否则下一次 GAIN 会再续一次",
                machine.waitingResume());
    }

    /** 连着两次短期失焦（导航两句连播）只续一次。 */
    @Test
    public void repeatedTransientLossStillResumesExactlyOnce() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, false);
        assertEquals(AudioFocusMachine.ACTION_RESTORE_AND_RESUME,
                machine.handle(AudioFocusMachine.EVENT_GAIN, false));
        assertEquals("第二次 GAIN 没有可续的东西",
                AudioFocusMachine.ACTION_NONE,
                machine.handle(AudioFocusMachine.EVENT_GAIN, false));
    }

    /**
     * 用户手动暂停的歌不许被导航"救活"。
     *
     * <p>已经在暂停时收到短期失焦，不置续播位；焦点回来什么都不做。
     */
    @Test
    public void transientLossWhilePausedDoesNotArmResume() {
        int action = machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, false);
        assertEquals(AudioFocusMachine.ACTION_NONE, action);
        assertFalse("用户自己暂停的歌，导航说完不许自己响", machine.waitingResume());
    }

    /** 先压低、再短期失焦：这是"短提示音变成长播报"的真实顺序，音量必须还回去。 */
    @Test
    public void transientLossAfterDuckRestoresVolume() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        int action = machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        assertEquals(AudioFocusMachine.ACTION_PAUSE_THEN_RESUME, action);
        assertFalse("已经要停了，不必还留着压低状态", machine.ducked());
    }

    /** 压着音量时又收到短期失焦、且此刻没在播：要还音量（否则下次起播带着小音量）。 */
    @Test
    public void transientLossWhileDuckedAndIdleRestoresVolume() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        int action = machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, false);
        assertEquals(AudioFocusMachine.ACTION_RESTORE, action);
        assertFalse(machine.ducked());
    }

    // ---------------- 4. AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ----------------

    /** 可压低：<b>不暂停</b>，只压音量。这是"听歌时一导航就断"的修复点。 */
    @Test
    public void canDuckNeverPauses() {
        int action = machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        assertEquals(AudioFocusMachine.ACTION_DUCK, action);
        assertNotEquals("可压低这一档绝不能返回暂停",
                AudioFocusMachine.ACTION_PAUSE_HOLD, action);
        assertNotEquals("可压低这一档绝不能返回暂停",
                AudioFocusMachine.ACTION_PAUSE_THEN_RESUME, action);
        assertTrue(machine.ducked());
        assertFalse("压低不是暂停，不许置续播位", machine.waitingResume());
    }

    /** 连着两条短提示音：不重复压（避免把同一个音量值反复写）。 */
    @Test
    public void repeatedCanDuckIsIdempotent() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        assertEquals(AudioFocusMachine.ACTION_NONE,
                machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true));
        assertTrue(machine.ducked());
    }

    /** 可压低之后焦点回来：还原音量，<b>不续播</b>（本来就没停过）。 */
    @Test
    public void afterCanDuckRegainOnlyRestoresVolume() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        int action = machine.handle(AudioFocusMachine.EVENT_GAIN, true);
        assertEquals(AudioFocusMachine.ACTION_RESTORE, action);
        assertFalse(machine.ducked());
    }

    /** 没在出声时收到可压低：不压（静音状态下压音量没有任何意义）。 */
    @Test
    public void canDuckWhileIdleDoesNothing() {
        assertEquals(AudioFocusMachine.ACTION_NONE,
                machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, false));
        assertFalse(machine.ducked());
    }

    // ---------------- 5. 可压低 / 短期失焦必须分开 ----------------

    /**
     * <b>本轮的核心断言</b>：这两档返回的动作必须不同。
     *
     * <p>导航短提示音走 {@code CAN_DUCK}（不停），长播报走 {@code LOSS_TRANSIENT}（停）。
     * 两条都返回暂停就是"一刀切"，那正是要修的体验问题；本断言把"分开"这件事钉死，
     * 将来谁把它们合并成一个分支，这里立刻红。
     */
    @Test
    public void duckAndTransientMustBehaveDifferently() {
        AudioFocusMachine duckCase = new AudioFocusMachine();
        AudioFocusMachine stopCase = new AudioFocusMachine();
        int duck = duckCase.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        int stop = stopCase.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        assertNotEquals("可压低与短期失焦的处置不许一样", duck, stop);
        assertEquals("可压低不暂停", AudioFocusMachine.ACTION_DUCK, duck);
        assertEquals("短期失焦要暂停", AudioFocusMachine.ACTION_PAUSE_THEN_RESUME, stop);
    }

    // ---------------- 6. AUDIOFOCUS_GAIN 与外部叫停 ----------------

    /** 干干净净拿到焦点：什么都不用做。 */
    @Test
    public void bareGainDoesNothing() {
        assertEquals(AudioFocusMachine.ACTION_NONE,
                machine.handle(AudioFocusMachine.EVENT_GAIN, true));
    }

    /** 未知事件一律不动：宁可少做一个动作，也不要误暂停。 */
    @Test
    public void unknownEventIsInert() {
        assertEquals(AudioFocusMachine.ACTION_NONE,
                machine.handle(AudioFocusMachine.EVENT_UNKNOWN, true));
        assertFalse(machine.ducked());
        assertFalse(machine.waitingResume());
    }

    /**
     * 拔耳机（{@code AUDIO_BECOMING_NOISY}）：清空续播意图。
     *
     * <p>这是最容易被漏的一条：如果只暂停不清位，用户拔掉耳机后正好来了个焦点事件，
     * 歌就在外放里自己响起来了。
     */
    @Test
    public void outputLostClearsResumeIntent() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        assertTrue(machine.waitingResume());
        machine.onStoppedExternally();
        assertFalse("拔耳机之后不许再续播", machine.waitingResume());
        assertFalse(machine.ducked());
        assertEquals("此后再拿到焦点也不许自己响",
                AudioFocusMachine.ACTION_NONE, machine.handle(AudioFocusMachine.EVENT_GAIN, false));
    }

    /** {@link AudioFocusMachine#reset()} 把两个状态位都归零。 */
    @Test
    public void resetClearsEverything() {
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true);
        machine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT, true);
        machine.reset();
        assertFalse(machine.ducked());
        assertFalse(machine.waitingResume());
    }

    // ---------------- 7. 压低系数 ----------------

    /** 压低系数必须在 (0, 1) 之间：0 等于静音（用户以为播放器坏了），1 等于没压。 */
    @Test
    public void duckVolumeIsARealReduction() {
        assertTrue("压低系数必须小于 1", AudioFocusMachine.DUCK_VOLUME < 1.0f);
        assertTrue("压低系数必须大于 0（0 等于静音）", AudioFocusMachine.DUCK_VOLUME > 0.0f);
    }

    /** 事件与动作的数值两两不同：撞值会让 switch 走错分支。 */
    @Test
    public void eventAndActionConstantsAreDistinctWithinTheirOwnFamilies() {
        int[] events = {
                AudioFocusMachine.EVENT_UNKNOWN, AudioFocusMachine.EVENT_LOSS,
                AudioFocusMachine.EVENT_LOSS_TRANSIENT,
                AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, AudioFocusMachine.EVENT_GAIN
        };
        assertAllDistinct(events);
        int[] actions = {
                AudioFocusMachine.ACTION_NONE, AudioFocusMachine.ACTION_PAUSE_HOLD,
                AudioFocusMachine.ACTION_PAUSE_THEN_RESUME, AudioFocusMachine.ACTION_DUCK,
                AudioFocusMachine.ACTION_RESTORE, AudioFocusMachine.ACTION_RESTORE_AND_RESUME
        };
        assertAllDistinct(actions);
    }

    private static void assertAllDistinct(int[] values) {
        for (int i = 0; i < values.length; i++) {
            for (int j = i + 1; j < values.length; j++) {
                assertNotEquals("常量 " + i + " 与 " + j + " 撞值", values[i], values[j]);
            }
        }
    }
}
