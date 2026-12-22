package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>钉住四件事：第一下走一级（重拉）；重拉后要等冷却才升级到二级（重建）；
 * 重建后要等冷却才回到一级——冷却期内的判定一律不动，避免无限重建；
 * 画面回来过就<b>立刻</b>回到一级，但冷却跨回合不重置。
 */
public class PipSelfHealTest {

    /** 第一下该走一级（重拉），不该直接重建。 */
    @Test
    public void firstHealGoesToLevelOne() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);

        assertEquals(1, actions.reattachCount);
        assertEquals("第一下不该直接重建", 0, actions.rebuildCount);
    }

    /** 重拉之后的冷却期内，再判盲也不升级到重建。 */
    @Test
    public void rebuildCooldownBlocksImmediateEscalation() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);
        heal.heal(2000L);
        heal.heal(PipSelfHeal.REBUILD_COOLDOWN_MS);   // 距重拉不足 8000ms

        assertEquals(1, actions.reattachCount);
        assertEquals("冷却期内不许升级到重建", 0, actions.rebuildCount);
    }

    /** 重拉后等够冷却，才升级到二级（重建）。 */
    @Test
    public void escalatesToRebuildAfterReattachCooldown() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);
        heal.heal(1000L + PipSelfHeal.REBUILD_COOLDOWN_MS);

        assertEquals(1, actions.reattachCount);
        assertEquals(1, actions.rebuildCount);
    }

    /** 重建之后的冷却期内，再判盲不回到一级（防抖：不连续重建、也不立刻重拉）。 */
    @Test
    public void reattachCooldownBlocksImmediateRetry() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);
        long rebuiltAt = 1000L + PipSelfHeal.REBUILD_COOLDOWN_MS;
        heal.heal(rebuiltAt);
        heal.heal(rebuiltAt + 1L);

        assertEquals(1, actions.reattachCount);
        assertEquals(1, actions.rebuildCount);
    }

    /** 重建后等够冷却，回到一级再走一轮。 */
    @Test
    public void cyclesBackToReattachAfterRebuildCooldown() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);
        long rebuiltAt = 1000L + PipSelfHeal.REBUILD_COOLDOWN_MS;
        heal.heal(rebuiltAt);
        heal.heal(rebuiltAt + PipSelfHeal.REATTACH_COOLDOWN_MS);

        assertEquals("冷却后该回到一级", 2, actions.reattachCount);
        assertEquals(1, actions.rebuildCount);
    }

    /**
     * 下一手必须仍是重拉，而不是直接升级成重建——重建会把内嵌应用赶回它自己的桌面。
     */
    @Test
    public void healthyFrameReturnsToLevelOne() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);                       // 一级：重拉
        heal.onHealthyFrame();                  // 画面回来了：本轮盲期结束
        heal.heal(1000L + PipSelfHeal.REATTACH_COOLDOWN_MS);

        assertEquals("恢复后再判盲仍该走一级", 2, actions.reattachCount);
        assertEquals("恢复后不许直接重建", 0, actions.rebuildCount);
    }

    /**
     * {@link PipSelfHeal#heal(long)} 如实报告这一手有没有真出手：
     * 冷却期内 false，出手 true；没装出口也 false。
     */
    @Test
    public void healReportsWhetherItActed() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        assertTrue("第一手没冷却，该出手并返回 true", heal.heal(1000L));
        assertFalse("冷却期内不动，返回 false", heal.heal(2000L));
        assertTrue("冷却到期，该出手并返回 true",
                heal.heal(1000L + PipSelfHeal.REBUILD_COOLDOWN_MS));

        assertFalse("没装出口一律 false", new PipSelfHeal(null).heal(1000L));
    }

    /**
     * 冷却跨回合不重置：画面闪一下不把动作级限流清零，
     * 否则「黑一下、亮一下」每亮一下都能绕过冷却，重拉被打成高频抖动。
     */
    @Test
    public void healthyFrameDoesNotResetCooldown() {
        RecordingActions actions = new RecordingActions();
        PipSelfHeal heal = new PipSelfHeal(actions);

        heal.heal(1000L);
        heal.onHealthyFrame();                  // 画面回来，但冷却账不动
        heal.heal(2000L);

        assertEquals("冷却未到期，不该再出手", 1, actions.reattachCount);
    }

    /** 没装出口时是安全空操作，不崩。 */
    @Test
    public void nullActionsIsNoOp() {
        PipSelfHeal heal = new PipSelfHeal(null);

        heal.onHealthyFrame();
        heal.heal(1000L);
        heal.heal(2000L);

        assertFalse(heal.heal(9000L));
    }

    /** 记动作的假出口。 */
    private static final class RecordingActions implements PipSelfHeal.Actions {
        int reattachCount;
        int rebuildCount;

        @Override
        public boolean reattach() {
            reattachCount++;
            return true;
        }

        @Override
        public boolean rebuild() {
            rebuildCount++;
            return true;
        }
    }
}
