package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>守三件事</b>：
 * <ol>
 *   <li><b>没钥匙时行为一字不变</b>：{@link SystemSwitch#modeOf} 必须说
 *   <li><b>只有回读一致才算成</b>：写入返回值不是判据。这条钉住「写了就当成功」这个
 *       最容易被写出来的错误；</li>
 *   <li><b>哪几项不做</b>：未知来源 / 无障碍 / 默认桌面 / 通知 / 存储一律不可直改，
 *       免得后人把它们「顺手」加进来。</li>
 * </ol>
 *
 * <p>本类零 Android 依赖：{@link SystemSwitch} 只有纯函数。
 */
public class SystemSwitchTest {

    // ---------------- 1. 哪几项有可写的键 ----------------

    /**
     * <b>六项里只有 ADB 一项可直改。</b>
     *
     * <p>其余五项各自的理由见 {@link SystemSwitch} 类注释：
     * 未知来源在 26+ 是 appop 按包授权（Secure 上没有键）、无障碍那两个键是系统维护的
     * 派生值、默认桌面 / 通知 / 存储与 {@code WRITE_SECURE_SETTINGS} 无关。
     */
    @Test
    public void onlyAdbHasAWriteableSystemKey() {
        assertTrue("ADB 是六项里唯一在 AOSP 上有可写 0/1 键的一项",
                SystemSwitch.isWritable(SettingsDestination.ADB));

        for (SettingsDestination dest : new SettingsDestination[]{
                SettingsDestination.HOME,
                SettingsDestination.ACCESSIBILITY,
                SettingsDestination.UNKNOWN_SOURCES,
                SettingsDestination.NOTIFICATIONS,
                SettingsDestination.STORAGE}) {
            assertFalse("这一项没有可写的系统键，不许直改：" + dest,
                    SystemSwitch.isWritable(dest));
        }
    }

    /** 空目标不许崩，按「不可写」处理。 */
    @Test
    public void nullDestinationIsNotWritable() {
        assertFalse(SystemSwitch.isWritable(null));
    }

    // ---------------- 2. 走哪条路（无特权行为不变的关键） ----------------

    /**
     * <b>没有钥匙时，六项全部走「打开系统页面」。</b>
     *
     * <p>这条是「无特权时行为不变」最直接的证据：{@link SystemSwitch#MODE_OPEN_PAGE}
     * 只要这一条成立，拿不到权限的车机上按钮行为与改动前逐项相同。
     */
    @Test
    public void withoutTheKeyEveryDestinationOpensTheSystemPage() {
        for (SettingsDestination dest : SettingsDestination.values()) {
            assertEquals("没钥匙时 " + dest + " 必须走跳页面",
                    SystemSwitch.MODE_OPEN_PAGE, SystemSwitch.modeOf(dest, false));
        }
    }

    /** 有钥匙时也只有 ADB 一项转成直改，其余五项仍走跳页面。 */
    @Test
    public void withTheKeyOnlyAdbSwitchesToDirectWrite() {
        assertEquals(SystemSwitch.MODE_WRITE,
                SystemSwitch.modeOf(SettingsDestination.ADB, true));
        for (SettingsDestination dest : new SettingsDestination[]{
                SettingsDestination.HOME,
                SettingsDestination.ACCESSIBILITY,
                SettingsDestination.UNKNOWN_SOURCES,
                SettingsDestination.NOTIFICATIONS,
                SettingsDestination.STORAGE}) {
            assertEquals("有钥匙也不许直改 " + dest,
                    SystemSwitch.MODE_OPEN_PAGE, SystemSwitch.modeOf(dest, true));
        }
    }

    /** 空目标在有钥匙时也走跳页面（不崩、不写）。 */
    @Test
    public void nullDestinationOpensThePageEvenWithTheKey() {
        assertEquals(SystemSwitch.MODE_OPEN_PAGE, SystemSwitch.modeOf(null, true));
    }

    // ---------------- 3. 回读才是判据 ----------------

    /** 回读 == 目标：唯一的「成了」。 */
    @Test
    public void readBackMatchingTheTargetIsTheOnlySuccess() {
        assertEquals(SystemSwitch.OUTCOME_APPLIED,
                SystemSwitch.outcomeOf(true, true, Boolean.TRUE, false));
        assertEquals(SystemSwitch.OUTCOME_APPLIED,
                SystemSwitch.outcomeOf(false, true, Boolean.FALSE, false));
    }

    /**
     * <b>写入返回 false 但回读已经是目标值：算成。</b>
     *
     * <p>某些固件的 {@code putInt} 会因为内部迁移逻辑返回 false，值其实已经落地了
     * （{@code MOVED_TO_SECURE} / {@code MOVED_TO_GLOBAL} 那两张迁移表就干这个）。
     * 那种情况下报「系统拒绝了这个改动」是假话——用户要的结果已经达成。
     */
    @Test
    public void readBackWinsEvenWhenTheWriteReportedFailure() {
        assertEquals(SystemSwitch.OUTCOME_APPLIED,
                SystemSwitch.outcomeOf(true, false, Boolean.TRUE, false));
    }

    /** 写入返回 true 但回读还是旧值：被上层策略改回去了，判 REVERTED，不判成功。 */
    @Test
    public void writeAcceptedButReadBackUnchangedIsReverted() {
        assertEquals(SystemSwitch.OUTCOME_REVERTED,
                SystemSwitch.outcomeOf(true, true, Boolean.FALSE, false));
        assertEquals(SystemSwitch.OUTCOME_REVERTED,
                SystemSwitch.outcomeOf(false, true, Boolean.TRUE, false));
    }

    /** 写入被拒且回读也没变：判 REFUSED（多半是权限没到手）。 */
    @Test
    public void refusedWriteWithUnchangedReadBackIsRefused() {
        assertEquals(SystemSwitch.OUTCOME_REFUSED,
                SystemSwitch.outcomeOf(true, false, Boolean.FALSE, false));
    }

    /**
     * <b>写调用说成了、可回读读不出：不许当成功。</b>
     *
     * <p>这一档是最容易被写错的地方——{@code putInt} 返回 true 就报「已开启」，
     * 而实际上这一拍根本确认不了值到底是多少。单独一档 {@code UNCONFIRMED}，
     * 既不编「系统拒绝了」（那是 REFUSED），也不编「又被改回去了」（那是 REVERTED）。
     */
    @Test
    public void unknownReadBackNeverCountsAsSuccess() {
        assertEquals("写说成了但读不出：确认不了，不是成功",
                SystemSwitch.OUTCOME_UNCONFIRMED,
                SystemSwitch.outcomeOf(true, true, null, false));
        assertEquals("写被拒且读不出：系统根本没接受",
                SystemSwitch.OUTCOME_REFUSED,
                SystemSwitch.outcomeOf(false, false, null, false));
        assertFalse("这一档绝不算成", SystemSwitch.isApplied(
                SystemSwitch.outcomeOf(true, true, null, false)));
    }

    /** 抛了异常：一律 FAILED，不看另外两个参数（异常时它们本来就不可信）。 */
    @Test
    public void thrownFailureOutranksEverythingElse() {
        assertEquals(SystemSwitch.OUTCOME_FAILED,
                SystemSwitch.outcomeOf(true, true, Boolean.TRUE, true));
    }

    // ---------------- 4. 结局的对外语义 ----------------

    /** 只有 APPLIED 算成；另外四档都不算。 */
    @Test
    public void onlyAppliedIsSuccess() {
        assertTrue(SystemSwitch.isApplied(SystemSwitch.OUTCOME_APPLIED));
        assertFalse(SystemSwitch.isApplied(SystemSwitch.OUTCOME_REFUSED));
        assertFalse(SystemSwitch.isApplied(SystemSwitch.OUTCOME_REVERTED));
        assertFalse(SystemSwitch.isApplied(SystemSwitch.OUTCOME_UNCONFIRMED));
        assertFalse(SystemSwitch.isApplied(SystemSwitch.OUTCOME_FAILED));
    }

    /**
     * <b>四种失败都必须给手动路径</b>（派单硬要求「不许静默」）。
     *
     * <p>这一条是「改失败要说明失败原因 + 给手动路径」的可执行形态：
     * 只要 {@link SystemSwitch#needsManualPath} 对四档失败都返回 true，
     * 界面就不可能在失败时把路径收起来。
     */
    @Test
    public void everyFailureNeedsTheManualPath() {
        assertFalse("成了就别再劝用户去手改", SystemSwitch.needsManualPath(
                SystemSwitch.OUTCOME_APPLIED));
        assertTrue(SystemSwitch.needsManualPath(SystemSwitch.OUTCOME_REFUSED));
        assertTrue(SystemSwitch.needsManualPath(SystemSwitch.OUTCOME_REVERTED));
        assertTrue(SystemSwitch.needsManualPath(SystemSwitch.OUTCOME_UNCONFIRMED));
        assertTrue(SystemSwitch.needsManualPath(SystemSwitch.OUTCOME_FAILED));
    }

    // ---------------- 5. 读值归一 ----------------

    /** 键不存在（null）按「关」处理：出厂没开过 ADB 的机器读出来就是 null。 */
    @Test
    public void missingKeyReadsAsOff() {
        assertFalse(SystemSwitch.normalize(null));
        assertFalse(SystemSwitch.normalize(Boolean.FALSE));
        assertTrue(SystemSwitch.normalize(Boolean.TRUE));
    }

    // ---------------- 6. 结局码不许撞值 ----------------

    /** 五个结局码两两不同：撞值会让界面把「被改回去」显示成「成了」。 */
    @Test
    public void outcomeCodesAreDistinct() {
        int[] codes = {SystemSwitch.OUTCOME_APPLIED, SystemSwitch.OUTCOME_REFUSED,
                SystemSwitch.OUTCOME_REVERTED, SystemSwitch.OUTCOME_UNCONFIRMED,
                SystemSwitch.OUTCOME_FAILED};
        for (int i = 0; i < codes.length; i++) {
            for (int j = i + 1; j < codes.length; j++) {
                assertFalse("结局码 " + codes[i] + " 与 " + codes[j] + " 撞值",
                        codes[i] == codes[j]);
            }
        }
        assertFalse("两种走法不许撞值",
                SystemSwitch.MODE_WRITE == SystemSwitch.MODE_OPEN_PAGE);
    }
}
