package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.LauncherMode;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>派单四条验收逐条对应：
 * <ol>
 *   <li>目标值能存能读 → {@code targetIsPersistedAndReadableAfterReopen}；</li>
 *   <li>目标界面判断正确（当前在 / 不在目标界面）→
 *       {@code currentModeEqualToTargetMeansStay} 与 {@code differentModeMeansSwitch}；</li>
 *   <li>拦截不可用时走引导分支，不崩、不假装成功 →
 *       {@code cannotInterceptGoesToGuideBranch} 与其后两条；</li>
 *   <li>与既有按键路由（{@code keys/GlobalKeyRouter}）协同、不抢已有映射 →
 *       {@code homeStaysAProtectedKeyInTheGlobalPolicy} 与
 *       {@code decisionLayerNeverTalksAboutConsumingTheKey}。</li>
 * </ol>
 *
 * <p><b>本类同时是「能力边界」的守卫</b>：{@code HomeKeyTarget} 的档位里
 * <b>没有</b>「设成系统默认桌面」这一档，也不许有人加回来——
 * API 19 拿不到 {@code SET_PREFERRED_APPLICATIONS}，加了就是假装能做到。
 */
public class HomeKeyDecisionTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private HomeKeyDecision decision;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        decision = new HomeKeyDecision(SettingsStores.adapt(storage));
    }

    // ---------------- 验收 1：能存能读 ----------------

    @Test
    public void targetIsPersistedAndReadableAfterReopen() {
        assertTrue(decision.setTarget(HomeKeyTarget.TARGET_MAP));
        assertTrue("写入必须真的 commit 过", prefs.getCommitCount() > 0);

        HomeKeyDecision reopened = new HomeKeyDecision(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertEquals("换一个读口也必须读到同一个档",
                HomeKeyTarget.TARGET_MAP, reopened.target());
    }

    @Test
    public void defaultTargetKeepsTheExistingHomeBehaviour() {
        assertEquals("出厂档必须与既有那条 HOME → 壁纸模式逐字等价",
                HomeKeyTarget.TARGET_WALLPAPER, decision.target());
        assertEquals("出厂档必须映射到壁纸模式",
                LauncherMode.MODE_WALLPAPER, HomeKeyTarget.modeOf(decision.target()));
    }

    /** 落盘里的脏值（手改 / 旧版本残留）必须被收敛，不许让界面拿到非法档。 */
    @Test
    public void dirtyStoredValueIsNormalized() {
        storage.putInt(HomeKeyDecision.KEY_HOME_TARGET, 99);
        assertEquals(HomeKeyTarget.DEFAULT_TARGET, decision.target());
        storage.putInt(HomeKeyDecision.KEY_HOME_TARGET, -3);
        assertEquals(HomeKeyTarget.DEFAULT_TARGET, decision.target());
    }

    @Test
    public void cycleWalksEveryOptionAndWrapsAround() {
        int start = decision.target();
        int seen = 1;
        int current = decision.cycleTarget();
        while (current != start && seen <= HomeKeyTarget.options().length) {
            current = decision.cycleTarget();
            seen++;
        }
        assertEquals("四个档位应当循环一圈回到起点",
                HomeKeyTarget.options().length, seen);
    }

    // ---------------- 验收 2：当前在 / 不在目标界面 ----------------

    @Test
    public void currentModeEqualToTargetMeansStay() {
        decision.setTarget(HomeKeyTarget.TARGET_VEHICLE);
        assertEquals(HomeKeyDecision.RESULT_STAY,
                decision.decide(true, LauncherMode.MODE_VEHICLE));
    }

    @Test
    public void differentModeMeansSwitch() {
        decision.setTarget(HomeKeyTarget.TARGET_VEHICLE);
        assertEquals(HomeKeyDecision.RESULT_SWITCH,
                decision.decide(true, LauncherMode.MODE_WALLPAPER));
        assertEquals(HomeKeyDecision.RESULT_SWITCH,
                decision.decide(true, LauncherMode.MODE_MAP));
    }

    /** 「交给系统」这一档永远不切页（包括当前页不是它的时候）。 */
    @Test
    public void handOverTargetNeverSwitches() {
        decision.setTarget(HomeKeyTarget.TARGET_SYSTEM_HOME);
        assertEquals(HomeKeyDecision.RESULT_HAND_OVER,
                decision.decide(true, LauncherMode.MODE_MAP));
    }

    /** 三个档位的模式号必须与 {@code LauncherMode} 的真实常量逐一对上。 */
    @Test
    public void modeNumbersMatchTheRealLauncherModeConstants() {
        assertEquals(LauncherMode.MODE_WALLPAPER,
                HomeKeyTarget.modeOf(HomeKeyTarget.TARGET_WALLPAPER));
        assertEquals(LauncherMode.MODE_VEHICLE,
                HomeKeyTarget.modeOf(HomeKeyTarget.TARGET_VEHICLE));
        assertEquals(LauncherMode.MODE_MAP,
                HomeKeyTarget.modeOf(HomeKeyTarget.TARGET_MAP));
        assertEquals("「交给系统」没有对应页面", -1,
                HomeKeyTarget.modeOf(HomeKeyTarget.TARGET_SYSTEM_HOME));
    }

    // ---------------- 验收 3：拦不到时走引导分支 ----------------

    /**
     * <b>本类最重要的一条</b>：拦不到就走引导，绝不返回「切换成功」。
     */
    @Test
    public void cannotInterceptGoesToGuideBranch() {
        decision.setTarget(HomeKeyTarget.TARGET_VEHICLE);
        assertEquals(HomeKeyDecision.RESULT_GUIDE_ONLY,
                decision.decide(false, LauncherMode.MODE_WALLPAPER));
        assertTrue("引导分支必须给出人话（要用户去系统设置）",
                HomeKeyDecision.describe(HomeKeyDecision.RESULT_GUIDE_ONLY).length() > 0);
    }

    /** 本应用不在前台＝拦不到。这条能力判定不许乐观。 */
    @Test
    public void interceptionIsHonestAboutTheForegroundRequirement() {
        assertTrue(HomeKeyDecision.interceptionAvailable(true));
        assertFalse("后台拦不到 HOME，这是事实不是保守", HomeKeyDecision.interceptionAvailable(false));
    }

    /** 所有结果码都有一句人话，且互不相同（不拿一句话糊弄所有状态）。 */
    @Test
    public void everyResultHasItsOwnSentence() {
        String switchText = HomeKeyDecision.describe(HomeKeyDecision.RESULT_SWITCH);
        String stayText = HomeKeyDecision.describe(HomeKeyDecision.RESULT_STAY);
        String handOver = HomeKeyDecision.describe(HomeKeyDecision.RESULT_HAND_OVER);
        String guide = HomeKeyDecision.describe(HomeKeyDecision.RESULT_GUIDE_ONLY);
        assertFalse(switchText.equals(stayText));
        assertFalse(stayText.equals(handOver));
        assertFalse(handOver.equals(guide));
        assertFalse(switchText.equals(guide));
    }

    // ---------------- 验收 4：不抢既有按键映射 ----------------

    /**
     * HOME 在既有全局策略里仍是<b>受保护键</b>。
     *
     * <p>本轮的改动只发生在桌面自己前台的 {@code onKeyDown} 里那条既有分支上，
     * 全局通道一个字没动。这条断言是那段「没动」的证据。
     */
    @Test
    public void homeStaysAProtectedKeyInTheGlobalPolicy() {
        assertTrue("HOME 必须仍是受保护键，全局通道一律放行",
                com.lykeke.launcher.keys.GlobalKeyPolicy.isProtectedKey(
                        android.view.KeyEvent.KEYCODE_HOME));
    }

    /**
     * 判定层不许出现「消费按键」这个概念：它只回答「跳到哪」。
     *
     * <p>用源码扫描钉住——{@code HomeKeyDecision} 里一旦出现 {@code consume} 或
     * {@code abortBroadcast} 之类的字样，就说明有人把「要不要吃掉这个键」的职责
     * 从 {@code GlobalKeyPolicy} 搬到了这里，两处判据必然漂。
     */
    @Test
    public void decisionLayerNeverTalksAboutConsumingTheKey() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/domain/HomeKeyDecision.java");
        String code = withoutComments(source);
        assertFalse("本类不该出现 consume", code.contains("consume"));
        assertFalse("本类不该出现 abortBroadcast", code.contains("abortBroadcast"));
        assertFalse("本类不该 import android.view", code.contains("android.view"));
        assertFalse("本类不该 import android.content", code.contains("android.content"));
    }

    /** 档位里不许出现「设成默认桌面」——那件事 API 19 做不到。 */
    @Test
    public void thereIsNoSetDefaultHomeOption() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/domain/HomeKeyTarget.java");
        String code = withoutComments(source);
        assertFalse("不许出现代设默认桌面的档位",
                code.contains("addPreferredActivity"));
        assertFalse(code.contains("RoleManager"));
        assertFalse(code.contains("SET_PREFERRED_APPLICATIONS"));
        assertEquals("档位数必须是四档（交给系统 + 三个模式页）",
                4, HomeKeyTarget.options().length);
    }

    /** 每个档位都有一句人话，且都非空。 */
    @Test
    public void everyTargetHasADescription() {
        for (int option : HomeKeyTarget.options()) {
            String text = HomeKeyTarget.describe(option);
            assertNotNull(text);
            assertTrue("档位 " + option + " 没有描述", text.length() > 0);
        }
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws Exception {
        java.io.File direct = new java.io.File(relativePath);
        if (!direct.isFile()) {
            direct = new java.io.File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        return new String(java.nio.file.Files.readAllBytes(direct.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
