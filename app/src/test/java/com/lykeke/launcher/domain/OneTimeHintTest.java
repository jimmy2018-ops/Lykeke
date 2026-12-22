package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>守的是什么</b>：三条提示的判定与落盘全靠这一个类——
 * <ul>
 *   <li>没看过才出现、看过（落盘 + 回读）之后永不再出现（验收 3/5 的逻辑面）；</li>
 *   <li>写失败 / 回读不上要如实报告，不许假装记住了（熄火即断电的车机上，
 *       假装记住 = 用户天天被同一句话骚扰）；</li>
 *   <li>没有存储源时宁可不提示；</li>
 *   <li>首启默认桌面那条的判据只认 {@link DefaultHomeState#NO}——
 *       {@link DefaultHomeState#UNKNOWN} 不许被当成 NO（契约），YES 更不弹。</li>
 * </ul>
 *
 * <p><b>为什么是纯 JVM</b>：判定与落盘语义不依赖 Android 框架，桩一个
 * {@link ISettingsStore} 就能在毫秒级验完；宿主接线（谁在什么时机调它）
 * 另有读源码的守卫（见 {@code ui/HintBarContractTest}）。
 */
public class OneTimeHintTest {

    // ---------------- 键名：三条各自一把钥匙，且永不漂移 ----------------

    @Test
    public void theThreeHintsEachHaveTheirOwnKey() {
        assertEquals("hint_default_desktop_seen", OneTimeHint.KEY_DEFAULT_DESKTOP_SEEN);
        assertEquals("hint_drawer_long_press_seen", OneTimeHint.KEY_DRAWER_LONG_PRESS_SEEN);
        assertEquals("hint_toolbox_dpad_seen", OneTimeHint.KEY_TOOLBOX_DPAD_SEEN);

        // 三个工厂各管各的键：写串了的话，「看过了抽屉提示」会把桌面提示也关掉
        MemoryStore store = new MemoryStore();
        assertFalse(OneTimeHint.defaultDesktop(store).seen());
        assertFalse(OneTimeHint.drawerLongPress(store).seen());
        assertFalse(OneTimeHint.toolboxDpad(store).seen());
        OneTimeHint.drawerLongPress(store).markSeen();
        assertFalse("抽屉提示看过，不许波及另外两条",
                OneTimeHint.defaultDesktop(store).seen());
        assertFalse(OneTimeHint.toolboxDpad(store).seen());
    }

    // ---------------- 首次判定 + 落盘回读 ----------------

    /** 验收 3 的逻辑面：第一次显示，确认（落盘并回读）之后不再显示。 */
    @Test
    public void showsOnceThenNeverAgain() {
        OneTimeHint hint = OneTimeHint.drawerLongPress(new MemoryStore());
        assertTrue(hint.shouldShow());
        assertTrue(hint.markSeen());
        assertTrue(hint.seen());
        assertFalse("看过了就不再提示", hint.shouldShow());
    }

    /** 写失败要如实报告： {@code markSeen} 返回 false，且下次仍会提示。 */
    @Test
    public void failedWriteIsReportedHonestly() {
        MemoryStore store = new MemoryStore();
        store.failWrites = true;
        OneTimeHint hint = OneTimeHint.toolboxDpad(store);
        assertTrue(hint.shouldShow());
        assertFalse("写没写进去要说实话", hint.markSeen());
        assertFalse("没写成、回读也拿不到 → 下次还要提示", hint.seen());
        assertTrue(hint.shouldShow());
    }

    /**
     * 回读不上也要如实报告：写调用成功但存储不可信（回读拿不回 true）时，
     * 不许把「看过」当成已成立。
     */
    @Test
    public void unreadableWriteIsReportedHonestly() {
        MemoryStore store = new MemoryStore();
        store.loseWrites = true;
        OneTimeHint hint = OneTimeHint.defaultDesktop(store);
        assertFalse("写成功但回读不到 → 不算记住", hint.markSeen());
        assertTrue(hint.shouldShow());
    }

    /** 没有存储源时宁可不提示： {@code null} 存储下既不显示也不算看过。 */
    @Test
    public void withoutStorageItStaysQuiet() {
        OneTimeHint hint = OneTimeHint.drawerLongPress(null);
        assertFalse(hint.shouldShow());
        assertFalse(hint.markSeen());
        assertFalse(hint.seen());
    }

    // ---------------- 首启默认桌面提示的判据（验收 1/2 的逻辑面） ----------------

    /** 已是默认桌面：开机直接进本桌面，提示毫无信息量，永不弹。 */
    @Test
    public void noNagWhenAlreadyTheDefaultHome() {
        OneTimeHint hint = OneTimeHint.defaultDesktop(new MemoryStore());
        assertFalse(OneTimeHint.shouldShowDefaultDesktop(hint, DefaultHomeState.yes()));
    }

    /** 不是默认桌面且没看过：该弹（这是唯一会弹的一格）。 */
    @Test
    public void nudgesOnlyWhenNotTheDefaultHomeAndUnseen() {
        OneTimeHint hint = OneTimeHint.defaultDesktop(new MemoryStore());
        assertTrue(OneTimeHint.shouldShowDefaultDesktop(hint, DefaultHomeState.no()));
        hint.markSeen();
        assertFalse("看过之后不再弹（验收 3）",
                OneTimeHint.shouldShowDefaultDesktop(hint, DefaultHomeState.no()));
    }

    /**
     * 系统不让查（UNKNOWN）不弹：{@code DefaultHomeState} 的契约是
     * 「UNKNOWN 不许被当成 NO」——用户可能早就设好了，对他喊「你还没设」是错的。
     */
    @Test
    public void unknownHomeStateIsNeverTreatedAsNo() {
        OneTimeHint hint = OneTimeHint.defaultDesktop(new MemoryStore());
        assertFalse(OneTimeHint.shouldShowDefaultDesktop(hint, DefaultHomeState.unknown()));
    }

    /** 入参残缺时不弹：null 提示 / null 状态都是「不该弹」。 */
    @Test
    public void incompleteInputsNeverNag() {
        assertTrue(OneTimeHint.shouldShowDefaultDesktop(
                OneTimeHint.defaultDesktop(new MemoryStore()), DefaultHomeState.no()));
        assertFalse(OneTimeHint.shouldShowDefaultDesktop(null, DefaultHomeState.no()));
        assertFalse(OneTimeHint.shouldShowDefaultDesktop(
                OneTimeHint.defaultDesktop(new MemoryStore()), null));
    }


    /** 键名独立：`float_ball_enabled` 那些落盘键一个都不许被这条提示蹭用。 */
    @Test
    public void overlayPermissionHintHasItsOwnKey() {
        assertEquals("hint_overlay_permission_seen", OneTimeHint.KEY_OVERLAY_PERMISSION_SEEN);
        MemoryStore store = new MemoryStore();
        OneTimeHint.overlayPermission(store).markSeen();
        assertFalse("看过授权提示，不许波及另外三条",
                OneTimeHint.defaultDesktop(store).seen());
        assertFalse(OneTimeHint.drawerLongPress(store).seen());
        assertFalse(OneTimeHint.toolboxDpad(store).seen());
        assertTrue(OneTimeHint.overlayPermission(store).seen());
    }

    /** 只有「开着球 + 画不出悬浮窗 + 没看过」三件全成立才弹。 */
    @Test
    public void nudgesOnlyWhenEnabledButBlocked() {
        OneTimeHint hint = OneTimeHint.overlayPermission(new MemoryStore());
        assertTrue(OneTimeHint.shouldShowOverlayPermission(hint, true, false));
    }

    /** 用户关掉了球：他不需要授权，对他喊「球没了」是错的。 */
    @Test
    public void neverNagsWhenTheUserTurnedTheBallOff() {
        OneTimeHint hint = OneTimeHint.overlayPermission(new MemoryStore());
        assertFalse(OneTimeHint.shouldShowOverlayPermission(hint, false, false));
        assertFalse(OneTimeHint.shouldShowOverlayPermission(hint, false, true));
    }

    /** 已授权（含 API 19~22 那三档恒 true）：球画得出来，不弹。 */
    @Test
    public void neverNagsWhenOverlayIsAlreadyAllowed() {
        OneTimeHint hint = OneTimeHint.overlayPermission(new MemoryStore());
        assertFalse(OneTimeHint.shouldShowOverlayPermission(hint, true, true));
    }

    /** 看过之后不再弹：一次性就是一次性（与另外三条同一口径）。 */
    @Test
    public void overlayNudgeDisappearsOnceSeen() {
        OneTimeHint hint = OneTimeHint.overlayPermission(new MemoryStore());
        assertTrue(hint.markSeen());
        assertFalse(OneTimeHint.shouldShowOverlayPermission(hint, true, false));
    }

    /** 入参残缺时不弹：null 提示恒 false。 */
    @Test
    public void overlayNudgeWithNullHintNeverShows() {
        assertFalse(OneTimeHint.shouldShowOverlayPermission(null, true, false));
    }

    // ---------------- 桩 ----------------

    /** 内存存储：可注入「写失败」与「写完即丢」，验落盘语义的两条诚实路径。 */
    private static final class MemoryStore implements ISettingsStore {

        final Map<String, Object> values = new HashMap<String, Object>();
        boolean failWrites;
        boolean loseWrites;

        @Override
        public boolean putString(String key, String value) {
            if (failWrites) {
                return false;
            }
            if (!loseWrites) {
                values.put(key, value);
            }
            return true;
        }

        @Override
        public String getString(String key, String defaultValue) {
            Object val = values.get(key);
            return val instanceof String ? (String) val : defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            if (failWrites) {
                return false;
            }
            if (!loseWrites) {
                values.put(key, value);
            }
            return true;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Object val = values.get(key);
            return val instanceof Integer ? (Integer) val : defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            if (failWrites) {
                return false;
            }
            if (!loseWrites) {
                values.put(key, value);
            }
            return true;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            Object val = values.get(key);
            return val instanceof Boolean ? (Boolean) val : defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            if (failWrites) {
                return false;
            }
            if (!loseWrites) {
                values.put(key, value);
            }
            return true;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            Object val = values.get(key);
            return val instanceof Long ? (Long) val : defaultValue;
        }

        @Override
        public boolean remove(String key) {
            values.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            values.clear();
            return true;
        }
    }
}
