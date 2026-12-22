package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.cloud.CloudPlaySource;

import org.junit.Test;

/**
 *
 * <p><b>派单要求的那一条</b>是「切源时焦点正确转移」。三档来源两两切换共 9 种组合，
 * 这里逐一钉死，因为最容易漏的恰好不是常见那几条：
 * <ul>
 *   <li>{@code 本地 → 收音机}：收音机<b>没有起播步骤</b>，不显式申请就永远空着；</li>
 *   <li>{@code 收音机 → 本地}：要先放手，否则我们的播放器与收音机同时占着同一条声道；</li>
 *   <li>{@code 本地 ↔ 云盘}：同一条播放内核换曲目，不必松手（松了会被导航钻空子）。</li>
 * </ul>
 */
public class AudioFocusPolicyTest {

    /** 三档来源，按界面顺序（本地 → 云盘 → 收音机）。 */
    private static final CloudPlaySource[] ALL = {
            CloudPlaySource.LOCAL, CloudPlaySource.CLOUD, CloudPlaySource.RADIO
    };

    // ---------------- 1. 九种切法逐条 ----------------

    /** 切到收音机必须显式重新申请焦点——这一档没有起播路径能顺带把焦点要回来。 */
    @Test
    public void switchingToRadioAlwaysReacquires() {
        for (CloudPlaySource from : ALL) {
            assertEquals("从 " + from + " 切到收音机必须重新占住音乐声道",
                    AudioFocusPolicy.REACQUIRE, AudioFocusPolicy.afterSwitch(from, CloudPlaySource.RADIO));
        }
    }

    /** 切到本机 / 云盘不需要额外动作：起播时 {@code play()} 会申请焦点。 */
    @Test
    public void switchingToAnInternalSourceKeepsTheExistingPath() {
        for (CloudPlaySource from : ALL) {
            assertEquals(AudioFocusPolicy.KEEP,
                    AudioFocusPolicy.afterSwitch(from, CloudPlaySource.LOCAL));
            assertEquals(AudioFocusPolicy.KEEP,
                    AudioFocusPolicy.afterSwitch(from, CloudPlaySource.CLOUD));
        }
    }

    /** 本机 ↔ 云盘：同一条播放内核，焦点不必松手（松手会被导航插播）。 */
    @Test
    public void internalToInternalNeverReacquires() {
        assertEquals(AudioFocusPolicy.KEEP,
                AudioFocusPolicy.afterSwitch(CloudPlaySource.LOCAL, CloudPlaySource.CLOUD));
        assertEquals(AudioFocusPolicy.KEEP,
                AudioFocusPolicy.afterSwitch(CloudPlaySource.CLOUD, CloudPlaySource.LOCAL));
    }

    /** 原地不动（同一档切同一档）不该触发任何动作。 */
    @Test
    public void switchingToTheSameSourceDoesNothing() {
        for (CloudPlaySource source : ALL) {
            // 收音机原地不动仍算「重新占住」是安全的（申请焦点幂等），这里只要求另外两档不动作
            if (source != CloudPlaySource.RADIO) {
                assertEquals(AudioFocusPolicy.KEEP,
                        AudioFocusPolicy.afterSwitch(source, source));
            }
        }
    }

    /** 目标是 null：没有来源，什么都不做。 */
    @Test
    public void nullTargetDoesNothing() {
        for (CloudPlaySource from : ALL) {
            assertEquals(AudioFocusPolicy.KEEP, AudioFocusPolicy.afterSwitch(from, null));
        }
        assertEquals(AudioFocusPolicy.KEEP, AudioFocusPolicy.afterSwitch(null, null));
    }

    /** 起点是 null（还没开始）：往收音机切照样要申请。 */
    @Test
    public void unknownStartStillReacquiresForRadio() {
        assertEquals(AudioFocusPolicy.REACQUIRE,
                AudioFocusPolicy.afterSwitch(null, CloudPlaySource.RADIO));
        assertEquals(AudioFocusPolicy.KEEP,
                AudioFocusPolicy.afterSwitch(null, CloudPlaySource.LOCAL));
    }

    // ---------------- 2. 返回值本身要能区分 ----------------

    /** 两个返回值必须不同值，否则调用方的 switch 会走错分支。 */
    @Test
    public void theTwoOutcomesAreDistinguishable() {
        assertTrue(AudioFocusPolicy.KEEP != AudioFocusPolicy.REACQUIRE);
    }

    /** 取值写死：这两个常量会被 switch 用，改值等于改语义，必须显式改这条测试。 */
    @Test
    public void outcomesAreWellDefinedConstants() {
        assertEquals(0, AudioFocusPolicy.KEEP);
        assertEquals(1, AudioFocusPolicy.REACQUIRE);
    }
}
