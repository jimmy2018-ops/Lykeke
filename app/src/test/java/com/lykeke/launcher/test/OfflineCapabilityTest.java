package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.BackgroundKillPlan;
import com.lykeke.launcher.domain.ClockAdjust;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.LogDumpPolicy;
import com.lykeke.launcher.domain.CapabilityGate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * 三条各自证一遍：
 * <ul>
 *   <li>杀后台 —— 没权限时 {@link BackgroundKillPlan#canKill} 恒 false，
 *       界面没有可执行路径（{@code MemoryCleanPageTest} 再补一遍「点两次也不杀」）；</li>
 *   <li>对时 —— 没钥匙时 {@link ClockAdjust#modeOf} 落 {@code MODE_VIEW_ONLY}，
 *       且两格各判各的；</li>
 *   <li>读日志 —— 没权限时 {@link LogDumpPolicy#sourceOf} 恒落「自家文件」那条老路。</li>
 * </ul>
 *
 * <p>另外把「默认勾选恒为 false」「保护名单永远不杀」「容差判定」几件事钉住——
 * 它们都是「看起来能跑但会悄悄出错」的地方。
 */
public class OfflineCapabilityTest {

    // ---------------- 杀后台：没权限时一次都不杀 ----------------

    @Test
    public void noPrivilegeMeansCanKillIsAlwaysFalse() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(candidates("com.example.a", 10));
        plan.setAllChecked(true);
        assertFalse("没有权限时不许杀，哪怕清单非空、全勾上",
                BackgroundKillPlan.canKill(false, true, plan));
    }

    @Test
    public void userMustConfirmBeforeKill() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(candidates("com.example.a", 10));
        plan.setAllChecked(true);
        assertFalse("用户没按确认时不许杀", BackgroundKillPlan.canKill(true, false, plan));
        assertTrue("权限有 + 确认过 + 有勾选才放行",
                BackgroundKillPlan.canKill(true, true, plan));
    }

    @Test
    public void nothingCheckedMeansNothingKilled() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(candidates("com.example.a", 10));
        assertFalse("一条没勾就什么都不做——这是「不许无提示直接杀」的另一半",
                BackgroundKillPlan.canKill(true, true, plan));
    }

    @Test
    public void defaultsAreNeverPreChecked() {
        List<BackgroundKillPlan.Candidate> raw = candidates("com.example.a", 10);
        raw.addAll(candidates("com.example.b", 20));
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(raw);
        for (BackgroundKillPlan.Candidate candidate : plan.candidates()) {
            assertFalse("默认必须一条都不勾：" + candidate.packageName(),
                    candidate.isChecked());
        }
    }

    @Test
    public void protectedPackagesAreNeverInThePlan() {
        List<BackgroundKillPlan.Candidate> raw = candidates(
                "ecarx.naviservice", "com.ecarx.vehicle", "com.android.bluetooth",
                "com.lykeke.launcher", "com.example.ok");
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(raw);
        assertEquals("只有非保护包留下", 1, plan.size());
        assertEquals("com.example.ok", plan.candidates().get(0).packageName());
    }

    @Test
    public void isEmptyPackageIsProtected() {
        assertTrue("空包名当保护处理：不知道是谁就不动",
                BackgroundKillPlan.isProtected(""));
        assertTrue("null 也当保护处理", BackgroundKillPlan.isProtected(null));
    }

    @Test
    public void duplicatePackagesCollapseToOneRow() {
        List<BackgroundKillPlan.Candidate> raw = candidates("com.example.a", 1);
        raw.addAll(candidates("com.example.a", 2));
        assertEquals("同包多进程只留一条", 1, BackgroundKillPlan.of(raw).size());
    }

    @Test
    public void confirmationTextListsEveryCheckedPackage() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(
                candidates("com.example.a", 10, "com.example.b", 20));
        plan.setAllChecked(true);
        String text = BackgroundKillPlan.confirmationText(plan);
        assertTrue("确认框必须逐条列出包名（不许只说数量）：" + text,
                text.contains("com.example.a") && text.contains("com.example.b"));
    }

    @Test
    public void confirmationTextIsEmptyWhenNothingChecked() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(candidates("com.example.a", 10));
        assertEquals("一条没勾时没有可确认的内容", "", BackgroundKillPlan.confirmationText(plan));
        assertEquals("null 清单同样返回空串", "", BackgroundKillPlan.confirmationText(null));
    }

    // ---------------- 对时：没钥匙时只读 ----------------

    @Test
    public void noKeyMeansViewOnly() {
        assertEquals("两条钥匙都没有时必须只读", ClockAdjust.MODE_VIEW_ONLY,
                ClockAdjust.modeOf(false, false));
    }

    @Test
    public void eitherKeyUnlocksThePageButNotTheOtherCell() {
        assertEquals("只有改时间的钥匙，整页可写", ClockAdjust.MODE_WRITE,
                ClockAdjust.modeOf(true, false));
        assertTrue("时刻那一格亮", ClockAdjust.canWriteTime(true));
        assertFalse("时区那一格仍要灰——两条权限在 ROM 上可能只放行一个",
                ClockAdjust.canWriteZone(false));
    }

    @Test
    public void zoneKeyAloneUnlocksOnlyTheZoneCell() {
        assertFalse("时间那格灰", ClockAdjust.canWriteTime(false));
        assertTrue("时区那格亮", ClockAdjust.canWriteZone(true));
    }

    @Test
    public void invalidTimeFieldsAreRejected() {
        assertFalse("25 时不合法", ClockAdjust.isValidRequest(25, 0, 0));
        assertFalse("61 分不合法", ClockAdjust.isValidRequest(0, 61, 0));
        assertFalse("负数不合法", ClockAdjust.isValidRequest(-1, 0, 0));
        assertTrue("23:59:59 合法", ClockAdjust.isValidRequest(23, 59, 59));
        assertTrue("00:00:00 合法", ClockAdjust.isValidRequest(0, 0, 0));
    }

    @Test
    public void epochMillisRespectsTolerance() {
        long target = 1_700_000_000_000L;
        assertEquals("差 1 秒算成了", ClockAdjust.OUTCOME_APPLIED,
                ClockAdjust.outcomeOf(target, true, Long.valueOf(target + 1000L), false));
        assertEquals("差 3 秒不算成", ClockAdjust.OUTCOME_REVERTED,
                ClockAdjust.outcomeOf(target, true, Long.valueOf(target + 3000L), false));
    }

    @Test
    public void clockOutcomeOrderMatchesSwitchWriter() {
        long target = 1_700_000_000_000L;
        assertEquals("回读一致优先于「写返回 false」：部分固件写返回 false 但值已落地",
                ClockAdjust.OUTCOME_APPLIED,
                ClockAdjust.outcomeOf(target, false, Long.valueOf(target), false));
        assertEquals("读不出＝不知道，不许当成功", ClockAdjust.OUTCOME_UNCONFIRMED,
                ClockAdjust.outcomeOf(target, true, null, false));
        assertEquals("抛异常单列一档", ClockAdjust.OUTCOME_FAILED,
                ClockAdjust.outcomeOf(target, true, Long.valueOf(target), true));
        assertEquals("系统拒绝", ClockAdjust.OUTCOME_REFUSED,
                ClockAdjust.outcomeOf(target, false, null, false));
    }

    @Test
    public void needsManualPathExceptWhenApplied() {
        assertFalse(ClockAdjust.needsManualPath(ClockAdjust.OUTCOME_APPLIED));
        assertTrue(ClockAdjust.needsManualPath(ClockAdjust.OUTCOME_REFUSED));
        assertTrue(ClockAdjust.needsManualPath(ClockAdjust.OUTCOME_REVERTED));
        assertTrue(ClockAdjust.needsManualPath(ClockAdjust.OUTCOME_UNCONFIRMED));
        assertTrue(ClockAdjust.needsManualPath(ClockAdjust.OUTCOME_FAILED));
    }

    @Test
    public void epochMillisOfRejectsIllegalInput() {
        assertEquals("年份太小", -1L, ClockAdjust.epochMillisOf(1969, 1, 1, 0, 0, 0));
        assertEquals("月份 0 起是 Java 的坑，这里必须是 1~12", -1L,
                ClockAdjust.epochMillisOf(2026, 0, 1, 0, 0, 0));
        assertEquals("月份 13 不合法", -1L, ClockAdjust.epochMillisOf(2026, 13, 1, 0, 0, 0));
        assertEquals("日 0 不合法", -1L, ClockAdjust.epochMillisOf(2026, 1, 0, 0, 0, 0));
        assertTrue("2026-01-01 00:00:00 必须能算出来",
                ClockAdjust.epochMillisOf(2026, 1, 1, 0, 0, 0) > 0L);
    }

    @Test
    public void epochMillisOfShiftsMonthByOne() {
        // 两次只差一个月的输入，差值必须落在 28~31 天之间：
        // 若实现里忘了 -1，两次会算成同一个月（差 0），这条就会红。
        long january = ClockAdjust.epochMillisOf(2026, 1, 15, 12, 0, 0);
        long february = ClockAdjust.epochMillisOf(2026, 2, 15, 12, 0, 0);
        long days = (february - january) / (24L * 60L * 60L * 1000L);
        assertTrue("1 月到 2 月必须差 28~31 天，实际 " + days, days >= 28L && days <= 31L);
    }

    // ---------------- 读日志：没权限时走老路 ----------------

    @Test
    public void noPrivilegeFallsBackToAppFile() {
        assertEquals("没 READ_LOGS 时必须走「只读自家文件」那条老路",
                LogDumpPolicy.SOURCE_APP_FILE, LogDumpPolicy.sourceOf(false));
    }

    @Test
    public void privilegeSelectsLogcat() {
        assertEquals("有 READ_LOGS 才读系统日志",
                LogDumpPolicy.SOURCE_LOGCAT, LogDumpPolicy.sourceOf(true));
    }

    @Test
    public void onlyLogcatSourceNeedsPrivilege() {
        assertTrue(LogDumpPolicy.needsPrivilege(LogDumpPolicy.SOURCE_LOGCAT));
        assertFalse("自家文件这条路不需要任何权限", 
                LogDumpPolicy.needsPrivilege(LogDumpPolicy.SOURCE_APP_FILE));
    }

    @Test
    public void logDumpNeverTouchesStartupOrUpload() {
        assertFalse("红线：不进启动路径", LogDumpPolicy.touchesStartupPath());
        assertFalse("红线：不上传", LogDumpPolicy.uploadsAnywhere());
    }

    @Test
    public void clampLinesKeepsRequestInRange() {
        assertEquals("0 行钳到 1", 1, LogDumpPolicy.clampLines(0));
        assertEquals("负数钳到 1", 1, LogDumpPolicy.clampLines(-5));
        assertEquals("超上限钳到上限", LogDumpPolicy.MAX_LINES, 
                LogDumpPolicy.clampLines(LogDumpPolicy.MAX_LINES + 1));
        assertEquals("范围内的值原样返回", 100, LogDumpPolicy.clampLines(100));
    }

    // ---------------- 能力门：三个新号的路由 ----------------

    @Test
    public void newFeaturesAreProbeOnlyAndDenyWhenProbeMissing() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        assertFalse("探针没注入时三条一律 false（宁可置灰也不误放行）",
                gate.can(ICapabilityGate.FEATURE_KILL_BACKGROUND));
        assertFalse(gate.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME));
        assertFalse(gate.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_ZONE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_READ_LOGS));
    }

    @Test
    public void probeDrivesTheThreeNewFeatures() {
        CapabilityGate allGranted = CapabilityGate.forTest(19, new FixedProbe(
                true, true, true, true));
        assertTrue(allGranted.can(ICapabilityGate.FEATURE_KILL_BACKGROUND));
        assertTrue(allGranted.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME));
        assertTrue(allGranted.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_ZONE));
        assertTrue(allGranted.can(ICapabilityGate.FEATURE_READ_LOGS));

        CapabilityGate allDenied = CapabilityGate.forTest(19, new FixedProbe(
                false, false, false, false));
        assertFalse(allDenied.can(ICapabilityGate.FEATURE_KILL_BACKGROUND));
        assertFalse(allDenied.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME));
        assertFalse(allDenied.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_ZONE));
        assertFalse(allDenied.can(ICapabilityGate.FEATURE_READ_LOGS));
    }

    @Test
    public void privilegeTravelsThroughFeatureFlags() {
        // 三条新权限各自对应一个 FeatureFlags 入口门（BASE）与一个能力号（100 段）。
        // 入口恒真、能力看探针——两层分开才能做到「页面进得去、按钮按得动才另说」。
        assertEquals(1040, com.lykeke.launcher.domain.FeatureFlags.FEATURE_MEMORY_CLEAN);
        assertEquals(1041, com.lykeke.launcher.domain.FeatureFlags.FEATURE_OFFLINE_CLOCK);
        assertEquals(113, ICapabilityGate.FEATURE_KILL_BACKGROUND);
        assertEquals(114, ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME);
        assertEquals(115, ICapabilityGate.FEATURE_OFFLINE_CLOCK_ZONE);
        assertEquals(116, ICapabilityGate.FEATURE_READ_LOGS);
    }

    @Test
    public void reasonsDifferPerFeature() {
        CapabilityGate denied = CapabilityGate.forTest(19, new FixedProbe(
                false, false, false, false));
        String kill = denied.reasonOf(ICapabilityGate.FEATURE_KILL_BACKGROUND);
        String time = denied.reasonOf(ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME);
        String zone = denied.reasonOf(ICapabilityGate.FEATURE_OFFLINE_CLOCK_ZONE);
        String logs = denied.reasonOf(ICapabilityGate.FEATURE_READ_LOGS);
        assertNotNull(kill);
        assertFalse("三条各有各的降级说明，不许共用一句", kill.equals(time));
        assertFalse("时间与时区也各说各的（两条权限可能只放行一个）", time.equals(zone));
        assertFalse("读日志有自己的退路", logs.equals(kill));
    }

    // ---------------- 辅助 ----------------

    private static List<BackgroundKillPlan.Candidate> candidates(String... packages) {
        List<BackgroundKillPlan.Candidate> list = new ArrayList<BackgroundKillPlan.Candidate>();
        for (String packageName : packages) {
            list.add(new BackgroundKillPlan.Candidate(packageName, "", 1024L));
        }
        return list;
    }

    private static List<BackgroundKillPlan.Candidate> candidates(String packageName, int ignored) {
        return candidates(packageName);
    }

    private static List<BackgroundKillPlan.Candidate> candidates(String a, int ignoredA,
                                                                String b, int ignoredB) {
        return candidates(a, b);
    }

    /** 只回答四条新权限的探针替身；其余能力一律 false（不影响本套断言）。 */
    private static final class FixedProbe implements IPlatformProbe {

        private final boolean kill;
        private final boolean time;
        private final boolean zone;
        private final boolean logs;

        FixedProbe(boolean kill, boolean time, boolean zone, boolean logs) {
            this.kill = kill;
            this.time = time;
            this.zone = zone;
            this.logs = logs;
        }

        @Override
        public boolean hasKillBackgroundPrivilege() {
            return kill;
        }

        @Override
        public boolean hasSetTimePrivilege() {
            return time;
        }

        @Override
        public boolean hasSetTimeZonePrivilege() {
            return zone;
        }

        @Override
        public boolean hasReadLogsPrivilege() {
            return logs;
        }

        // ---- 其余接口：本套用例不需要，一律收紧成 false ----

        @Override public boolean hasEcarxVehicleSdk() { return false; }
        @Override public int vehicleSdkCandidateIndex() { return VEHICLE_SDK_NONE; }
        @Override public String vehicleSdkCandidateClassName() { return null; }
        @Override public boolean hasEcarxXuiAdaptapi() { return false; }
        @Override public boolean hasAndroidCar() { return false; }
        @Override public boolean hasNaviBinder() { return false; }
        @Override public boolean hasOpenService() { return false; }
        @Override public boolean hasRadioService() { return false; }
        @Override public boolean canToggle360Camera() { return false; }
        @Override public boolean canVoiceCommand() { return false; }
        @Override public boolean canDriveMode() { return false; }
        @Override public int naviCastOutlet() { return NAVI_CAST_NONE; }
        @Override public String vehicleType() { return "unknown"; }
        @Override public com.lykeke.launcher.domain.PlatformType platformType() {
            return com.lykeke.launcher.domain.PlatformType.UNKNOWN;
        }
    }
}
