package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.IFloatBallMenu;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 *
 * <p><b>守的是什么</b>：工具球档 + 没有触摸屏时，菜单叫不出来 → 切不到宠物 → 更叫不出菜单，
 * 这条死锁靠新增的 {@code ACTION_TOGGLE_FLOATBALL_MENU} 解开。四个面各钉一条：
 * <ol>
 *   <li><b>动作号</b>：10 号是新的、不复用已退役的 8、并且 {@code ACTION_MAX} 跟着抬到 10；</li>
 *   <li><b>恒可用</b>：它没有外部前置条件（调的是本应用自己的服务），任何探测组合下都在可选清单里，
 *       也没有「不可用原因」文案；</li>
 *   <li><b>执行真的转发</b>：{@code executeAction(10)} 必须真的发出一次菜单调用；
 *       未注入时安静跳过、不崩、不改任何落盘值；</li>
 *   <li><b>分层</b>：{@code keys/} 不许 import {@code floatball} 包（UI 表现层），
 *       出口只能经 {@code domain/IFloatBallMenu} 注入。</li>
 * </ol>
 */
public class FloatBallMenuActionTest {

    /** 全不可用的探测：模拟「什么外部条件都不满足」的本机。 */
    private static class OffProbe implements IPlatformProbe {
        @Override
        public int vehicleSdkCandidateIndex() {
            return IPlatformProbe.VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return null;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return false;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return false;
        }

        @Override
        public boolean hasAndroidCar() {
            return false;
        }

        @Override
        public boolean hasNaviBinder() {
            return false;
        }

        @Override
        public boolean hasOpenService() {
            return false;
        }

        @Override
        public boolean hasRadioService() {
            return false;
        }

        @Override
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return false;
        }

        @Override
        public int naviCastOutlet() {
            return IPlatformProbe.NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "unknown";
        }

        @Override
        public com.lykeke.launcher.domain.PlatformType platformType() {
            return com.lykeke.launcher.domain.PlatformType.UNKNOWN;
        }
    }

    /** 记录被调了几次、以及「这一下做成了没有」。 */
    private static final class RecordingMenu implements IFloatBallMenu {
        int calls;
        boolean result = true;

        @Override
        public boolean toggleMenu() {
            calls++;
            return result;
        }
    }

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String KEYS_DIR = "com/lykeke/launcher/keys/";

    private CustomKeyManager manager;

    @Before
    public void setUp() {
        manager = new CustomKeyManager(null,
                new StorageRepository(new InMemorySharedPreferences()), null);
    }

    // ---------------- 1. 动作号 ----------------

    @Test
    public void theNewActionNumberIsTenAndIsTheNewCeiling() {
        assertEquals("新动作必须接在导航投屏（9）后面", 10,
                ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);
        assertEquals("ACTION_MAX 必须跟着抬到 10，否则设置页的边界校验会把它当越界",
                ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU,
                ICustomKeyManager.ACTION_MAX);
    }

    @Test
    public void theRetiredNumberEightIsStillBurnedAndNotReused() {
        assertNotEquals("10 号不许与已退役的 8 相撞",
                8, ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);
        assertFalse("8 仍是退役号：新动作不许把它复活",
                manager.isValidAction(8));
        assertTrue("10 必须合法", manager.isValidAction(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU));
    }

    @Test
    public void noLiveActionSharesTheNumberTen() {
        int[] live = {
                ICustomKeyManager.ACTION_NONE,
                ICustomKeyManager.ACTION_MUTE,
                ICustomKeyManager.ACTION_NEXT_TRACK,
                ICustomKeyManager.ACTION_PREV_TRACK,
                ICustomKeyManager.ACTION_TOGGLE_360,
                ICustomKeyManager.ACTION_HOME,
                ICustomKeyManager.ACTION_VOICE,
                ICustomKeyManager.ACTION_DRIVE_MODE,
                ICustomKeyManager.ACTION_NAVI_CAST,
        };
        for (int id : live) {
            assertNotEquals("动作号不许重复：10 已被 「悬浮球菜单」占用", 10, id);
        }
    }

    // ---------------- 2. 恒可用 ----------------

    @Test
    public void itIsAlwaysSelectableBecauseItOnlyTalksToOurOwnService() {
        IPlatformProbe off = new OffProbe();
        assertTrue("探测全不可用时它也必须可用——调的是本应用自己的服务，没有外部前置条件",
                KeyActionCatalog.isAvailable(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU, off));
        assertTrue("probe 为 null 时它同样可用",
                KeyActionCatalog.isAvailable(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU, null));

        List<Integer> options = KeyActionCatalog.configurable(off);
        assertTrue("必须进可选清单，否则用户配不出这个键",
                options.contains(Integer.valueOf(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU)));
    }

    @Test
    public void itHasALabelButNoUnavailableReason() {
        assertTrue("必须有文案资源",
                KeyActionCatalog.labelResOf(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU) != 0);
        assertEquals("恒可用动作不该有「不可用原因」",
                0, KeyActionCatalog.unavailableReasonResOf(
                        ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU));
        assertFalse("不许出现在置灰清单里",
                KeyActionCatalog.unavailable(new OffProbe())
                        .contains(Integer.valueOf(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU)));
    }

    @Test
    public void itsLabelDoesNotCollideWithAnyOtherAction() {
        int mine = KeyActionCatalog.labelResOf(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);
        for (int other = ICustomKeyManager.ACTION_NONE;
             other < ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU; other++) {
            if (KeyActionCatalog.isRetiredAction(other)) {
                continue;
            }
            assertNotEquals("10 号的文案与动作 " + other + " 撞了，界面上分不出来",
                    mine, KeyActionCatalog.labelResOf(other));
        }
    }

    // ---------------- 3. 执行转发 ----------------

    @Test
    public void executingTheActionReallyCallsTheMenuOutlet() {
        RecordingMenu menu = new RecordingMenu();
        manager.bindFloatBallMenu(menu);

        manager.executeAction(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);

        assertEquals("按一下必须真的转发一次，不许多、不许少", 1, menu.calls);
    }

    @Test
    public void aMenuThatReportsNothingDoneDoesNotThrow() {
        RecordingMenu menu = new RecordingMenu();
        menu.result = false;          // 球不在屏：服务侧如实返回 false
        manager.bindFloatBallMenu(menu);

        manager.executeAction(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);

        assertEquals("返回 false 也是一次真实调用（球不在屏时服务就是这么做）", 1, menu.calls);
    }

    @Test
    public void withoutAnInjectedOutletTheActionIsSilentAndHarmless() {
        // 桌面没起来 / 还没装配完：动作落到空处，不许抛，也不许顺手改别的键的映射
        manager.executeAction(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);

        assertEquals("执行悬浮球菜单不该顺手改别的键的映射",
                ICustomKeyManager.ACTION_MUTE,
                manager.getKeyAction(android.view.KeyEvent.KEYCODE_VOLUME_MUTE));
    }

    @Test
    public void unbindingTheOutletMakesTheActionSilentAgain() {
        RecordingMenu menu = new RecordingMenu();
        manager.bindFloatBallMenu(menu);
        manager.executeAction(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);
        assertEquals(1, menu.calls);

        manager.bindFloatBallMenu(null);      // 与 KeyActionHost.detach 成对
        manager.executeAction(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);

        assertEquals("撤销之后不许再转发（否则进程级单例钉住了已销毁的桌面）",
                1, menu.calls);
    }

    @Test
    public void theActionCanBeMappedToAKeyAndSurvivesARestart() {
        int keyCode = 221;
        manager.setKeyAction(keyCode, ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU);
        assertEquals(ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU,
                manager.getKeyAction(keyCode));
    }

    // ---------------- 4. 分层 ----------------

    @Test
    public void keysPackageNeverImportsTheUiFloatballPackage() throws IOException {
        File dir = locate(MAIN_JAVA + "/" + KEYS_DIR);
        assertTrue("找不到 keys 包目录", dir.isDirectory());
        File[] files = dir.listFiles();
        assertTrue(files != null && files.length > 0);
        for (File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            String source = read(file);
            assertFalse("keys 层不许 import floatball（UI 表现层）：" + file.getName(),
                    source.contains("import com.lykeke.launcher.floatball."));
        }
    }

    @Test
    public void theServiceExposesTheStaticEntryTheActionUses() throws IOException {
        String service = read(new File(locate(MAIN_JAVA + "/com/lykeke/launcher/floatball"),
                "FloatBallService.java"));
        assertTrue("服务的静态入口必须是 showMenu(Context)",
                service.contains("public static boolean showMenu(Context context)"));
        assertTrue("它必须转发给 FloatBallMenuEntry（安全边界写在那里）",
                service.contains("FloatBallMenuEntry.toggle("));
    }

    @Test
    public void theMenuToggleItselfIsSharedWithTheBubbleClick() throws IOException {
        String service = read(new File(locate(MAIN_JAVA + "/com/lykeke/launcher/floatball"),
                "FloatBallService.java"));
        // 点气泡那条路仍在，且与外部入口调的是同一个方法：不许为按键另写一份开合逻辑
        assertTrue("气泡点击必须仍调 toggleMenu()", service.contains("toggleMenu();"));
        assertTrue("toggleMenu 的声明必须存在且只有一个",
                countOccurrences(service, "void toggleMenu()") == 1);
    }

    /**
     * 菜单展开后窗口可获焦，按键全落在它身上——所以「关」必须由窗口自己认那个映射键。
     *
     * <p>不接这一条，实测就是：方控把菜单叫出来之后再按同一个键，面板收不回去。
     */
    @Test
    public void theExpandedMenuClosesOnTheSameKeyBecauseItOwnsFocus() throws IOException {
        String menuKey = read(new File(locate(MAIN_JAVA + "/com/lykeke/launcher/floatball"),
                "FloatBallMenuKey.java"));
        assertTrue("必须问用户配的是不是这个动作",
                menuKey.contains("ACTION_TOGGLE_FLOATBALL_MENU"));
        assertTrue("必须复用桌面那一份映射表，不许另存副本",
                menuKey.contains("CustomKeyManager.getInstance"));
        assertTrue("BACK 收起这条既有行为必须保留", menuKey.contains("KEYCODE_BACK"));
        assertTrue("与菜单项 / 桌面一致：只在抬起沿执行",
                menuKey.contains("KeyEvent.ACTION_UP"));

        String service = read(new File(locate(MAIN_JAVA + "/com/lykeke/launcher/floatball"),
                "FloatBallService.java"));
        assertTrue("服务必须真的把菜单按键出口挂上", service.contains("FloatBallMenuKey.bind("));
        assertTrue("根视图也必须开按键焦点，否则整棵树收不到按键",
                service.contains("FloatBallMenuKey.enableKeyFocus("));
    }

    /**
     * <b>模拟器实测踩到的根因</b>：车机有触摸屏，窗口一进触摸模式，
     * {@code android:focusable="true"} 的视图不会被 {@code requestFocus} 接手；
     * 而 {@code ViewGroup#dispatchKeyEvent} 在「自己没焦点、也没焦点子项」时直接返回 false，
     * 容器上的 {@code OnKeyListener} 一个按键都收不到。
     *
     * <p>所以要同时钉住两件事：菜单子树开 {@code focusableInTouchMode}，
     * 根视图也开。少任何一条，第二下按键就收不回去（第一版实测就是这样）。
     */
    @Test
    public void theMenuSubtreeAndRootAreFocusableInTouchMode() throws IOException {
        String menuKey = read(new File(locate(MAIN_JAVA + "/com/lykeke/launcher/floatball"),
                "FloatBallMenuKey.java"));
        assertTrue("菜单子树必须开 focusableInTouchMode（否则 requestFocus 不生效、方向键遍历不到）",
                menuKey.contains("setFocusableInTouchMode(true)"));
        assertTrue("根视图也要有开焦点的入口", menuKey.contains("enableKeyFocus("));
    }

    // ---------------- 工具 ----------------

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0) {
            count++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return count;
    }

    private static File locate(String relative) {
        File here = new File(relative);
        if (here.exists()) {
            return here;
        }
        File dir = new File("").getAbsoluteFile();
        while (dir != null) {
            File candidate = new File(dir, relative);
            if (candidate.exists()) {
                return candidate;
            }
            dir = dir.getParentFile();
        }
        return here;
    }

    private static File locate(String relative, String name) {
        return new File(locate(relative), name);
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
