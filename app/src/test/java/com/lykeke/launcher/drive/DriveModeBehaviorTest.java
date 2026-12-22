package com.lykeke.launcher.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * 而是「保存了没人回读」——三条承诺一条不对应任何代码。本轮把真做得到的那一条
 * （关闭动画）接到动效总闸上，本类逐条钉住它：
 * <ol>
 *   <li>打开开关 → 动效立即停（{@link MotionGate#canAnimate()} 为 false）；</li>
 *   <li>关掉开关 → 动效恢复；</li>
 *   <li><b>重启后仍然生效</b>：构造时读到 {@code drive_mode_enabled=true} 就要立刻停，
 *       不许等用户再进一次设置页点一遍；</li>
 *   <li>两个开关取「或」：系统动画关着时，业务侧放开也不能播。</li>
 * </ol>
 *
 * <p><b>为什么这几条必须是运行期断言，不能只扫源码</b>：扫源码只能证明「写了这句调用」，
 * 证明不了「调用之后那个读它的地方真的变了」——而后者才是用户看到的事实。
 */
public class DriveModeBehaviorTest {

    private static final String GATE =
            "app/src/main/java/com/lykeke/launcher/motion/MotionGate.java";

    @After
    public void tearDown() {
        // 静态总闸：漏回去会把后面所有用例的动效都关掉（同一 JVM 顺序执行）。
        MotionGate.setBusinessCeilingOff(false);
    }

    private static DriveModeController controller() {
        return new DriveModeController(new StorageRepository(new InMemorySharedPreferences()));
    }

    /** 1. 打开开关 → 动效停。 */
    @Test
    public void enablingDriveModeStopsAnimations() {
        DriveModeController mode = controller();
        assertTrue("出厂默认动效是开的（系统开关没关、业务侧也没要求关）",
                MotionGate.canAnimate());

        mode.enable();

        assertFalse("驾驶模式一开，本应用内的过渡动效必须立刻停",
                MotionGate.canAnimate());
        assertTrue("动效总闸要能报出是业务侧要求关的（排障用）",
                MotionGate.businessCeilingOff());
    }

    /** 2. 关掉开关 → 动效恢复。 */
    @Test
    public void disablingDriveModeRestoresAnimations() {
        DriveModeController mode = controller();
        mode.enable();
        assertFalse(MotionGate.canAnimate());

        mode.disable();

        assertTrue("关掉驾驶模式，动效要回来（不许一关就回不来）", MotionGate.canAnimate());
        assertFalse(MotionGate.businessCeilingOff());
    }

    /** 3. 重启后读到旧值也要立刻生效——这一条是「只写不读」病灶的真正判据。 */
    @Test
    public void theSwitchTakesEffectOnRestartWithoutTouchingItAgain() {
        StorageRepository storage = new StorageRepository(new InMemorySharedPreferences());
        new DriveModeController(storage).enable();      // 熄火前开着，已落盘
        MotionGate.setBusinessCeilingOff(false);        // 模拟进程重启：静态总闸归零

        DriveModeController restored = new DriveModeController(storage);

        assertTrue("落盘的开关必须被读到", restored.isEnabled());
        assertFalse("读到「开着」的那一刻动效就该停，不许等用户再点一次",
                MotionGate.canAnimate());
    }

    /**
     * 两个开关取「或」：业务侧不能把系统那一侧顶掉。
     *
     * <p><b>为什么这条扫源码而不是跑起来</b>：造「系统动画缩放 = 0」这个态要走
     * {@code Settings.Global}，纯 JVM 上没有那个服务（本工程不跑 Robolectric）。
     * 而这里要钉的恰恰是<b>那一行的写法</b>——{@code scale > 0f && !businessOverride}
     * 是「与」，写成 {@code scale > 0f || !businessOverride} 就会在系统关掉动画时
     * 被业务侧一句话重新打开，那是把用户的系统设置顶掉。
     */
    @Test
    public void businessSwitchCannotOverrideTheSystemSwitch() throws IOException {
        String gate = read(GATE);

        assertTrue("canAnimate 必须同时要求「系统未关」与「业务未关」（与关系）",
                gate.contains("return scale > 0f && !businessOverride;"));
        assertFalse("不许写成或关系——那会让业务侧把系统「关动画」顶掉",
                gate.contains("scale > 0f || !businessOverride"));
    }

    /** 落盘口径不变：开关仍是一次同步写。 */
    @Test
    public void theSwitchIsStillPersistedImmediately() {
        StorageRepository storage = new StorageRepository(new InMemorySharedPreferences());
        DriveModeController mode = new DriveModeController(storage);

        mode.enable();

        assertEquals("开关必须即时落盘（熄火即断电）",
                true, storage.getBoolean(DriveModeController.KEY_DRIVE_MODE, false));
    }

    /** 取源码文本（相对工程根；与 DriveModePageHonestyTest 同一口径）。 */
    private static String read(String relative) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        File file = new File(dir == null ? new File(".") : dir, relative);
        assertTrue("找不到文件（本测试需在工程根目录下跑）: " + file.getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
