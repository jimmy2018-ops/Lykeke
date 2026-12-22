package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.BackgroundKillPlan;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>这套不碰 Android 控件（本工程没有 Robolectric），它证的是
 * <b>{@code ui/MemoryCleanPage} 里那两个决定「这一步能不能杀」的判据</b>，
 * 并且用源码扫描钉住两条结构约束：
 * <ol>
 *   <li>执行口 {@code sink.kill(...)} 在页面里<b>只有一处调用</b>，
 *       且那一处位于「第二次按下」之后的分支；</li>
 *   <li>{@code data/BackgroundKiller} <b>没有</b> {@code killAll} /
 *       {@code killOnLowMemory} / {@code killBackground} 之类「一个参数就能杀」的公开入口。</li>
 * </ol>
 *
 * <p>把它们写成源码断言而不是「靠人记得」：这一页最危险的退化方式是
 * 后来有人为了「省一次点击」在 {@code refreshList()} 后面补一句
 * {@code sink.kill(plan)} —— 那种改动编译得过、功能也「更好用」，
 * 只有这条断言会当场变红。
 */
public class MemoryCleanPageTest {

    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/MemoryCleanPage.java";
    private static final String KILLER =
            "app/src/main/java/com/lykeke/launcher/data/BackgroundKiller.java";

    @Test
    public void pageCallsTheKillSinkExactlyOnce() throws Exception {
        String source = read(PAGE);
        int calls = countOf(source, "sink.kill(");
        assertEquals("执行口只许有一处调用（第二下确认之后）——多一处就意味着存在「没提示就杀」的路径",
                1, calls);
    }

    @Test
    public void firstPressOnlyListsNeverKills() throws Exception {
        String source = read(PAGE);
        int confirmBranch = source.indexOf("setConfirmText(BackgroundKillPlan.confirmationText(plan));");
        int killCall = source.indexOf("sink.kill(");
        assertTrue("确认提示那段必须存在（这就是「杀前列出会杀谁」）", confirmBranch > 0);
        assertTrue("执行必须在确认提示**之后**", killCall > confirmBranch);
    }

    @Test
    public void killSinkHasNoConvenienceEntryPoints() throws Exception {
        String source = read(KILLER);
        // 只按「方法声明」判，不按裸字符串：类注释里出现的 `killAll()` 是在说明
        // 「本类**没有**这个入口」，按字符串判会把它自己算成违规（第一版就这么红了）。
        assertFalse("不许有 killAll 这类一键清空",
                declaresMethod(source, "killAll"));
        assertFalse("不许有按内存压力自动杀的入口",
                declaresMethod(source, "killOnLowMemory"));
        assertFalse("不许有「传包名就杀」的公开入口",
                declaresMethod(source, "killBackground"));
    }

    @Test
    public void killerDoesNotTouchBootPath() throws Exception {
        String source = read(KILLER);
        assertFalse("不许在开机广播里杀后台", source.contains("BOOT_COMPLETED"));
        assertFalse("不许注册任何接收器", source.contains("BroadcastReceiver"));
        assertFalse("不许起后台线程周期扫描", source.contains("Handler"));
    }

    @Test
    public void pageDoesNotImportBuild() throws Exception {
        String source = read(PAGE);
        assertFalse("UI 层不得 import android.os.Build（版本判定只许走能力门）",
                source.contains("android.os.Build"));
    }

    // ---------------- 判据本身（与 OfflineCapabilityTest 互补） ----------------

    @Test
    public void twoStepConfirmIsStrictlyRequired() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(
                candidates("com.example.a", "com.example.b"));
        plan.setAllChecked(true);
        // 第一下：用户还没确认
        assertFalse("第一下只许提示，不许杀", BackgroundKillPlan.canKill(true, false, plan));
        // 第二下：确认过
        assertTrue("第二下才能杀", BackgroundKillPlan.canKill(true, true, plan));
    }

    @Test
    public void uncheckingEverythingDisablesTheKillAgain() {
        BackgroundKillPlan.Plan plan = BackgroundKillPlan.of(candidates("com.example.a"));
        plan.setAllChecked(true);
        assertTrue(BackgroundKillPlan.canKill(true, true, plan));
        plan.setAllChecked(false);
        assertFalse("取消勾选之后不能再杀（否则就变成「点过一次就永远能杀」）",
                BackgroundKillPlan.canKill(true, true, plan));
    }

    // ---------------- 工具 ----------------

    private static List<BackgroundKillPlan.Candidate> candidates(String... packages) {
        List<BackgroundKillPlan.Candidate> list = new ArrayList<BackgroundKillPlan.Candidate>();
        for (String packageName : packages) {
            list.add(new BackgroundKillPlan.Candidate(packageName, "", 2048L));
        }
        return list;
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    /** 源码里有没有声明这个方法（{@code 返回类型 名字(}），注释与字符串里的提及不算。 */
    private static boolean declaresMethod(String source, String name) {
        return source.contains(" int " + name + "(")
                || source.contains(" void " + name + "(")
                || source.contains(" boolean " + name + "(")
                || source.contains(" long " + name + "(");
    }

    private static String read(String relative) throws Exception {
        java.io.File file = new java.io.File(relative);
        if (!file.isFile()) {
            file = new java.io.File("..", relative);
        }
        return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }
}
