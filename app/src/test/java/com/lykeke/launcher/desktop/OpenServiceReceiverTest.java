package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import com.lykeke.launcher.data.VendorTargetRegistry;

/**
 * 开放服务派发单测（纯 JVM）。
 *
 * <p>本工程只有 JUnit 4，没有 Robolectric / Mockito，{@code BroadcastReceiver} 在 JVM 上
 * 构造即抛 {@code Stub!}，所以测的是被抽出来的纯逻辑：action 白名单 + 防抖 + 派发，
 * 派发目标用假 {@link OpenServiceReceiver.Host} 记账。
 * {@code onReceive} 里的 Context / startService / startActivity 交真机联调（架构文档 §7.3）。
 */
public class OpenServiceReceiverTest {

    /** 记账用的假派发目标。 */
    private static final class FakeHost implements OpenServiceReceiver.Host {
        int show;
        int hide;
        int desktop;
        int drawer;
        int switchMode;
        int music;
        Integer lastMode;
        boolean showing;

        @Override
        public void showFloatBall() {
            show++;
            showing = true;
        }

        @Override
        public void hideFloatBall() {
            hide++;
            showing = false;
        }

        @Override
        public boolean isFloatBallShowing() {
            return showing;
        }

        @Override
        public void openDesktop() {
            desktop++;
        }

        @Override
        public void openAppDrawer() {
            drawer++;
        }

        @Override
        public void switchMode(int mode) {
            switchMode++;
            lastMode = mode;
        }

        @Override
        public void openMusic() {
            music++;
        }

        int total() {
            return show + hide + desktop + drawer + switchMode + music;
        }
    }

    private FakeHost host;
    private ActionDebouncer debouncer;

    @Before
    public void setUp() {
        host = new FakeHost();
        debouncer = new ActionDebouncer(OpenServiceReceiver.DEBOUNCE_MS);
    }

    @Test
    public void allProtocolActionsKnown() {
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_SHOW_FLOATBALL));
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_HIDE_FLOATBALL));
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_TOGGLE_FLOATBALL));
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_OPEN_DESKTOP));
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_OPEN_APP_DRAWER));
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_SWITCH_MODE));
        assertTrue(OpenServiceReceiver.isKnownAction(OpenServiceReceiver.ACTION_OPEN_MUSIC));
    }

    /** 外来 action 一律不认：尤其不能借道触发开机逻辑。 */
    @Test
    public void foreignActionsRejected() {
        assertFalse(OpenServiceReceiver.isKnownAction(
                VendorTargetRegistry.ACTION_VENDOR_A_OPEN_SERVICE));
        assertFalse(OpenServiceReceiver.isKnownAction("android.intent.action.BOOT_COMPLETED"));
        assertFalse(OpenServiceReceiver.isKnownAction("com.lykeke.launcher.action.NOT_EXIST"));
        assertFalse(OpenServiceReceiver.isKnownAction(""));
        assertFalse(OpenServiceReceiver.isKnownAction(null));
    }

    /** 7 常量互不相等且同前缀，防复制粘贴改错。 */
    @Test
    public void actionsUniqueAndPrefixed() {
        String[] all = {
                OpenServiceReceiver.ACTION_SHOW_FLOATBALL,
                OpenServiceReceiver.ACTION_HIDE_FLOATBALL,
                OpenServiceReceiver.ACTION_TOGGLE_FLOATBALL,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP,
                OpenServiceReceiver.ACTION_OPEN_APP_DRAWER,
                OpenServiceReceiver.ACTION_SWITCH_MODE,
                OpenServiceReceiver.ACTION_OPEN_MUSIC,
        };
        for (int i = 0; i < all.length; i++) {
            assertTrue(all[i].startsWith("com.lykeke.launcher.action."));
            for (int j = i + 1; j < all.length; j++) {
                assertFalse(all[i].equals(all[j]));
            }
        }
    }

    /** A1 显示：派发到 show，不碰其他入口。 */
    @Test
    public void showFloatBallDispatched() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_SHOW_FLOATBALL, 0L, null));
        assertEquals(1, host.show);
        assertEquals(0, host.hide + host.desktop + host.drawer + host.switchMode);
    }

    /** A2 隐藏：派发到 hide。 */
    @Test
    public void hideFloatBallDispatched() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_HIDE_FLOATBALL, 0L, null));
        assertEquals(1, host.hide);
    }

    /** A3 切换：不在屏 → start；在屏 → stop。状态取自 Host，不另存副本。 */
    @Test
    public void toggleFollowsShowingState() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_TOGGLE_FLOATBALL, 0L, null));
        assertEquals(1, host.show);
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_TOGGLE_FLOATBALL, 1_000L, null));
        assertEquals(1, host.hide);
    }

    /** A4 拉起桌面。 */
    @Test
    public void openDesktopDispatched() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP, 0L, null));
        assertEquals(1, host.desktop);
    }

    /** A5 打开抽屉。 */
    @Test
    public void openAppDrawerDispatched() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_APP_DRAWER, 0L, null));
        assertEquals(1, host.drawer);
    }

    /** A6 切模式：合法值原样下发。 */
    @Test
    public void switchModeDispatchedWithValidExtra() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_SWITCH_MODE, 0L, LauncherMode.MODE_MAP));
        assertEquals(1, host.switchMode);
        assertEquals(Integer.valueOf(LauncherMode.MODE_MAP), host.lastMode);
    }

    /** A6 越界值被 clamp 钳制，不写脏值。 */
    @Test
    public void switchModeClamped() {
        OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_SWITCH_MODE, 0L, 99);
        assertEquals(Integer.valueOf(LauncherMode.MODE_MAP), host.lastMode);
        OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_SWITCH_MODE, 1_000L, -5);
        assertEquals(Integer.valueOf(LauncherMode.MODE_WALLPAPER), host.lastMode);
    }

    /** A6 缺 extra / 类型不符：整条忽略，不动作、不崩。 */
    @Test
    public void switchModeWithoutExtraIgnored() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_SWITCH_MODE, 0L, null));
        assertEquals(0, host.switchMode);
        assertNull(host.lastMode);
    }

    @Test
    public void openMusicDispatchedAlone() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_MUSIC, 0L, null));
        assertEquals(1, host.music);
        assertEquals(0, host.show + host.hide + host.desktop + host.drawer + host.switchMode);
    }

    /** A7 不读模式 extra：传了也不影响，仍然只开音乐页。 */
    @Test
    public void openMusicIgnoresModeExtra() {
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_MUSIC, 0L, LauncherMode.MODE_MAP));
        assertEquals(1, host.music);
        assertEquals(0, host.switchMode);
        assertNull(host.lastMode);
    }

    /** 防抖集成：500ms 内重复 action 只派发一次。 */
    @Test
    public void repeatedActionDebounced() {
        OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP, 0L, null);
        assertFalse(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP, 300L, null));
        assertEquals(1, host.desktop);
        assertTrue(OpenServiceReceiver.handle(host, debouncer,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP, 500L, null));
        assertEquals(2, host.desktop);
    }

    /** 未知 action：不派发、不崩。 */
    @Test
    public void unknownActionIgnored() {
        assertFalse(OpenServiceReceiver.handle(host, debouncer,
                "com.lykeke.launcher.action.NOT_EXIST", 0L, null));
        assertFalse(OpenServiceReceiver.handle(host, debouncer, null, 0L, null));
        assertEquals(0, host.total());
    }

    /** null 依赖不崩：进程刚起、宿主未装配时的防御。 */
    @Test
    public void nullDependenciesIgnored() {
        assertFalse(OpenServiceReceiver.handle(null, debouncer,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP, 0L, null));
        assertFalse(OpenServiceReceiver.handle(host, null,
                OpenServiceReceiver.ACTION_OPEN_DESKTOP, 0L, null));
        OpenServiceReceiver.dispatch(null, OpenServiceReceiver.ACTION_OPEN_DESKTOP, null);
        assertEquals(0, host.total());
    }
}
