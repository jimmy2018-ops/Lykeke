package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.pip.VirtualDisplayTier;

import org.junit.Test;

/**
 *
 * <p><b>要钉住什么</b>：三档不是三个数字，是三句不同的话 + 三个不同的下一步。
 * 混成一句「本机不支持」会让用户对着一个「换个签名就能用」的窗口干瞪眼；
 * 反过来把「差授权」说成「版本太低」，会让老车机用户白找一遍签名。
 * 所以每一档都必须：
 * <ol>
 *   <li>判得对（档位正确）；</li>
 *   <li>有唯一的下一步（{@link LiveScreenTier#fallsBackToFullScreen}）；</li>
 *   <li>有稳定的名字（诊断与日志不写用户那些字）。</li>
 * </ol>
 *
 * <p><b>为什么这些用例能跑在 JVM 上</b>：{@link LiveScreenTier} 零 Android import，
 * 入参全是布尔与整数。这正是把判定抽出来的理由——三档在真机上要三种签名 + 三种版本
 * 才凑齐，靠手工验永远凑不全。
 */
public class LiveScreenTierTest {

    // ---------------- 1. 三档各自成立 ----------------

    /** 26+ / 门放行 / 有平台签名 → 活画面。 */
    @Test
    public void signedModernDeviceGetsLiveScreen() {
        int tier = LiveScreenTier.of(VirtualDisplayTier.TIER_FOREIGN_APP, true, true);

        assertEquals(LiveScreenTier.TIER_LIVE, tier);
        assertTrue("活画面这一档必须判成活的", LiveScreenTier.isLive(tier));
        assertFalse("活画面不再需要整屏打开那条退路", LiveScreenTier.fallsBackToFullScreen(tier));
        assertEquals("live", LiveScreenTier.nameOf(tier));
    }

    /** API 19~20 → 「系统版本太低」，与有没有签名无关。 */
    @Test
    public void api19IsReportedAsTooOld() {
        for (int sdk = 15; sdk <= 20; sdk++) {
            int tier = LiveScreenTier.of(VirtualDisplayTier.of(sdk), true, true);
            assertEquals("API " + sdk + " 必须落「版本太低」", LiveScreenTier.TIER_TOO_OLD, tier);
            assertFalse(LiveScreenTier.isLive(tier));
            assertTrue("版本太低也要给退路", LiveScreenTier.fallsBackToFullScreen(tier));
            assertEquals("too_old", LiveScreenTier.nameOf(tier));
        }
    }

    /**
     * 版本太低这一档<b>不许</b>被平台签名掩盖。
     *
     * <p>这是本类最容易写错的一处：先判签名再判版本，会让 API 19 的调试包报
     * 「没有平台签名授权」——用户去折腾签名，改完还是一样跑不了。
     */
    @Test
    public void versionIsCheckedBeforeSignature() {
        assertEquals("19 上有签名也建不出屏", LiveScreenTier.TIER_TOO_OLD,
                LiveScreenTier.of(VirtualDisplayTier.TIER_UNSUPPORTED, true, true));
        assertEquals("19 上没签名同样是版本太低", LiveScreenTier.TIER_TOO_OLD,
                LiveScreenTier.of(VirtualDisplayTier.TIER_UNSUPPORTED, true, false));
        assertEquals("门关着也先报版本", LiveScreenTier.TIER_TOO_OLD,
                LiveScreenTier.of(VirtualDisplayTier.TIER_UNSUPPORTED, false, false));
    }

    /** 版本够、门放行，但没有平台签名 → 「没有平台签名授权」。 */
    @Test
    public void unsignedModernDeviceGetsNoPrivilege() {
        int tier = LiveScreenTier.of(VirtualDisplayTier.TIER_FOREIGN_APP, true, false);

        assertEquals(LiveScreenTier.TIER_NO_PRIVILEGE, tier);
        assertFalse(LiveScreenTier.isLive(tier));
        assertTrue("差授权必须退到整屏打开", LiveScreenTier.fallsBackToFullScreen(tier));
        assertEquals("no_privilege", LiveScreenTier.nameOf(tier));
    }

    /** 门被收窄（车型档 / 用户在设置里关掉）→ 同样按「差授权」报，那是用户能改的一档。 */
    @Test
    public void closedGateIsReportedAsNoPrivilege() {
        assertEquals(LiveScreenTier.TIER_NO_PRIVILEGE,
                LiveScreenTier.of(VirtualDisplayTier.TIER_FOREIGN_APP, false, true));
    }

    // ---------------- 2. 21~25 那一档 ----------------

    /**
     * 21~25：建得出屏但装不进别人 → 必须落「差授权 / 放不进」而不是「版本太低」。
     *
     * <p>这一档最容易被写成「版本太低」——它<b>确实</b>建得出屏，只是
     * {@code setLaunchDisplayId} 是 26 才有的。文案要说清「放不进浮窗」，
     * 说成「版本太低，建不了屏」是事实错误。
     */
    @Test
    public void api21To25CannotEmbedForeignApp() {
        for (int sdk = 21; sdk <= 25; sdk++) {
            int tier = LiveScreenTier.of(VirtualDisplayTier.of(sdk), true, true);
            assertEquals("API " + sdk + " 建得出屏但装不进他 App",
                    LiveScreenTier.TIER_NO_PRIVILEGE, tier);
        }
    }

    // ---------------- 3. 覆盖全部版本区间 ----------------

    /**
     * 15~40 每一个版本都必须落进三档之一，且「活画面」只在 26+ 出现。
     *
     * <p>这条用例是防「某个版本区间漏判」的——漏判的后果不是崩溃，而是
     * 某个 sdkInt 落进了一个没写文案的分支，界面上出现空字符串。
     */
    @Test
    public void everySdkFallsIntoExactlyOneTier() {
        for (int sdk = 15; sdk <= 40; sdk++) {
            int tier = LiveScreenTier.of(VirtualDisplayTier.of(sdk), true, true);
            assertTrue("API " + sdk + " 落到了越界档 " + tier,
                    tier == LiveScreenTier.TIER_LIVE || tier == LiveScreenTier.TIER_TOO_OLD
                            || tier == LiveScreenTier.TIER_NO_PRIVILEGE);
            assertEquals("活画面只应在 26+ 出现（API " + sdk + "）",
                    sdk >= VirtualDisplayTier.MIN_LAUNCH_DISPLAY_ID,
                    LiveScreenTier.isLive(tier));
        }
    }

    /** 越界档位名不许抛，一律按「版本太低」报（日志里出现越界值只能是 bug，不能崩）。 */
    @Test
    public void unknownTierNameIsStable() {
        assertEquals("too_old", LiveScreenTier.nameOf(-1));
        assertEquals("too_old", LiveScreenTier.nameOf(99));
    }

    /** 只有活画面这一档「不回落到整屏」；其余两档都必须给退路。 */
    @Test
    public void onlyLiveSkipsTheFallback() {
        assertFalse(LiveScreenTier.fallsBackToFullScreen(LiveScreenTier.TIER_LIVE));
        assertTrue(LiveScreenTier.fallsBackToFullScreen(LiveScreenTier.TIER_TOO_OLD));
        assertTrue(LiveScreenTier.fallsBackToFullScreen(LiveScreenTier.TIER_NO_PRIVILEGE));
    }


    /**
     * 建不了活画面的两档，<b>都能</b>改挂第三方小部件。
     *
     * <p>用户的原话是「改成悬浮窗挂第三方小部件，不就行了吗，功能都有，大家都能用，
     * 不要老是想着功能取消」。这条用例把「别只给 API 19 挂、把没签名那档忘了」
     * 这类半截实现钉死：两档一视同仁。
     */
    @Test
    public void bothFallbackTiersCanHostAWidget() {
        assertTrue("版本太低那档必须能挂小部件（API 19 是主打场景）",
                LiveScreenTier.canFallBackToWidget(LiveScreenTier.TIER_TOO_OLD));
        assertTrue("没平台签名那档同样要能挂",
                LiveScreenTier.canFallBackToWidget(LiveScreenTier.TIER_NO_PRIVILEGE));
    }

    /** 活画面那一档不走小部件：它本来就该显示真画面。 */
    @Test
    public void liveTierDoesNotUseTheWidgetFallback() {
        assertFalse(LiveScreenTier.canFallBackToWidget(LiveScreenTier.TIER_LIVE));
    }

    /**
     * 每一个版本、每一种签名组合下，「能挂小部件」与「能活画面」互斥且覆盖全集。
     *
     * <p>也就是说：任何一台车机开浮窗，<b>要么</b>是真画面，<b>要么</b>有一条真东西
     * 在跑（小部件），不存在「两样都没有、只剩一句灰字」的档位。
     */
    @Test
    public void everyDeviceGetsEitherLiveScreenOrWidget() {
        for (int sdk = 15; sdk <= 40; sdk++) {
            for (int signed = 0; signed <= 1; signed++) {
                for (int gate = 0; gate <= 1; gate++) {
                    int tier = LiveScreenTier.of(VirtualDisplayTier.of(sdk), gate == 1,
                            signed == 1);
                    boolean live = LiveScreenTier.isLive(tier);
                    boolean widget = LiveScreenTier.canFallBackToWidget(tier);
                    assertTrue("API " + sdk + " 签=" + signed + " 门=" + gate
                            + " 落进了一个两样都没有的档", live || widget);
                    assertFalse("API " + sdk + " 两档同时成立", live && widget);
                }
            }
        }
    }

    /**
     * 退路文案仍在：降级档依旧允许「整屏打开」。
     *
     * <p>本轮是<b>加一条路</b>，不是拆掉一条路——小部件挂不上时（本机一个都没有、
     * 或能力门被用户关掉）用户必须有别的出口。
     */
    @Test
    public void fullScreenFallbackIsStillOffered() {
        assertTrue(LiveScreenTier.fallsBackToFullScreen(LiveScreenTier.TIER_TOO_OLD));
        assertTrue(LiveScreenTier.fallsBackToFullScreen(LiveScreenTier.TIER_NO_PRIVILEGE));
    }
}
