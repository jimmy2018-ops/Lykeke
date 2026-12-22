package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import com.lykeke.launcher.camera360.AvmEntryResolver;
import com.lykeke.launcher.camera360.AvmTestContext;
import com.lykeke.launcher.camera360.Camera360Controller;
import com.lykeke.launcher.camera360.FakeAvmEnv;
import com.lykeke.launcher.domain.INaviCastSwitch;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.keys.ICustomKeyManager;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * 方向盘按键拦截管理器单元测试。
 * 验证按键拦截、映射落盘与车载动作派发。
 *
 * 所以 {@link #setUp()} 装一份假环境（协议接收方由外部包声明），
 * 并新增一条用例守住「什么都没有时不许假装开了」。
 */
public class CustomKeyManagerTest {

    private StorageRepository storage;
    private Camera360Controller cameraController;
    private CustomKeyManager keyManager;

    @Before
    public void setUp() {
        new FakeAvmEnv().withExternalReceiver("com.somevendor.roundview").install();
        storage = new StorageRepository(new InMemorySharedPreferences());
        cameraController = new Camera360Controller(new AvmTestContext(), storage, null);
        cameraController.setDebounceMs(0L);
        keyManager = new CustomKeyManager(new AvmTestContext(), storage, cameraController);
    }

    @After
    public void tearDown() {
        AvmEntryResolver.resetForTest();
    }

    @Test
    public void testDefaultMappings() {
        assertEquals(ICustomKeyManager.ACTION_MUTE,
                keyManager.getKeyAction(KeyEvent.KEYCODE_VOLUME_MUTE));
        assertEquals(ICustomKeyManager.ACTION_NEXT_TRACK,
                keyManager.getKeyAction(KeyEvent.KEYCODE_MEDIA_NEXT));
        assertEquals(ICustomKeyManager.ACTION_PREV_TRACK,
                keyManager.getKeyAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        assertEquals(ICustomKeyManager.ACTION_TOGGLE_360,
                keyManager.getKeyAction(KeyEvent.KEYCODE_CAMERA));
    }

    @Test
    public void testSetAndPersistKeyAction() {
        int customKeyCode = 220; // 车载自定义方控按键
        assertEquals(0, keyManager.getKeyAction(customKeyCode));

        keyManager.setKeyAction(customKeyCode, ICustomKeyManager.ACTION_HOME);
        assertEquals(ICustomKeyManager.ACTION_HOME, keyManager.getKeyAction(customKeyCode));

        // 验证即时落盘
        CustomKeyManager newManager = new CustomKeyManager(null, storage, cameraController);
        assertEquals(ICustomKeyManager.ACTION_HOME, newManager.getKeyAction(customKeyCode));
    }

    @Test
    public void testHandleKeyEventConsumption() {
        // 映射按键应被拦截消费（返回 true）
        assertTrue(keyManager.handleKeyEvent(KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.ACTION_DOWN));
        assertTrue(keyManager.handleKeyEvent(KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.ACTION_UP));

        // 未配置动作的按键不拦截（返回 false，放行给系统）
        int unmappedKey = 999;
        assertFalse(keyManager.handleKeyEvent(unmappedKey, KeyEvent.ACTION_DOWN));
        assertFalse(keyManager.handleKeyEvent(unmappedKey, KeyEvent.ACTION_UP));
    }

    @Test
    public void testToggle360ActionExecution() {
        assertFalse(cameraController.isCameraOpen());

        // 触发 360 动作
        keyManager.executeAction(ICustomKeyManager.ACTION_TOGGLE_360);
        assertTrue(cameraController.isCameraOpen());

        // 再次触发切换关闭
        keyManager.executeAction(ICustomKeyManager.ACTION_TOGGLE_360);
        assertFalse(cameraController.isCameraOpen());
    }

    @Test
    public void toggle360DoesNotPretendToOpenWhenNothingIsAvailable() {
        // 换一台「没有环视」的机器：没有协议接收方，候选包也一个都没装
        AvmEntryResolver.resetForTest();
        new FakeAvmEnv().install();

        keyManager.executeAction(ICustomKeyManager.ACTION_TOGGLE_360);

        assertFalse("没有可用入口时，按下去不许把自己标成「已打开」——那正是本机置灰的同一个判据",
                cameraController.isCameraOpen());
    }


    @Test
    public void retiredActionIsNotValid() {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            assertFalse("退役号 " + retired + " 必须判为非法", keyManager.isValidAction(retired));
        }
        // 两侧的活动作不受影响
        assertTrue(keyManager.isValidAction(ICustomKeyManager.ACTION_DRIVE_MODE));
        assertTrue(keyManager.isValidAction(ICustomKeyManager.ACTION_NAVI_CAST));
        assertTrue(keyManager.isValidAction(ICustomKeyManager.ACTION_NONE));
        assertFalse("越界仍要被拦", keyManager.isValidAction(ICustomKeyManager.ACTION_MAX + 1));
        assertFalse(keyManager.isValidAction(-1));
    }

    @Test
    public void setKeyActionRefusesRetiredActionAndWritesNothing() {
        // 220 是没有出厂默认的自定义方控码，读回来只可能是「落盘值」或 0，不会被默认值干扰
        int keyCode = 220;
        keyManager.setKeyAction(keyCode, 8);

        // 不落盘：换一个实例（模拟重启）读回来拿不到 8。
        // 注意先查清单再查值——getKeyAction 会把键放进内存缓存，那本身不算「落过盘」。
        CustomKeyManager reopened = new CustomKeyManager(null, storage, cameraController);
        assertFalse("这个键仍是「从没配过」，不该因为一次被拒的写入出现在清单里",
                reopened.configuredKeyCodes().contains(Integer.valueOf(keyCode)));
        assertEquals("被拒的动作一个字节都不该写进存储",
                ICustomKeyManager.ACTION_NONE, reopened.getKeyAction(keyCode));
    }

    @Test
    public void persistedRetiredActionMigratesToNoneAndKeepsTheKeyConfigured() {
        // 老设备现场：这个键当初配成了 8（熄屏）
        int keyCode = 220;
        storage.putInt("custom_key_action_" + keyCode, 8);

        CustomKeyManager reopened = new CustomKeyManager(null, storage, cameraController);

        assertEquals("读盘必须把退役号迁移成「不动作」",
                ICustomKeyManager.ACTION_NONE, reopened.getKeyAction(keyCode));
        assertTrue("迁移后这个键仍在已配置清单里——它是「配过但功能没了」，不是「没配过」",
                reopened.configuredKeyCodes().contains(Integer.valueOf(keyCode)));
    }

    @Test
    public void migrationIsWrittenBackSoTheStaleValueLeavesTheDisk() {
        // 迁移必须落盘：盘上那个 8 留着，将来若有人误启用 8，老设备会「自己动起来」
        int keyCode = 220;
        storage.putInt("custom_key_action_" + keyCode, 8);

        CustomKeyManager reopened = new CustomKeyManager(null, storage, cameraController);
        assertEquals(ICustomKeyManager.ACTION_NONE, reopened.getKeyAction(keyCode));

        assertEquals("盘上存的必须已经是 0，不再是退役号 8",
                ICustomKeyManager.ACTION_NONE, storage.getInt("custom_key_action_" + keyCode, -99));
    }

    @Test
    public void migratedKeyIsNotOverwrittenByFactoryDefault() {
        // 关键区别：ABSENT（没配过）才装默认值；退役号是「配过」。
        // 拿一个本来有出厂默认的键来试：KEYCODE_VOLUME_MUTE 默认是静音。
        int keyCode = KeyEvent.KEYCODE_VOLUME_MUTE;
        storage.putInt("custom_key_action_" + keyCode, 8);

        CustomKeyManager reopened = new CustomKeyManager(null, storage, cameraController);

        assertEquals("配过退役动作的键不许被装回出厂默认（那等于系统替用户改了设置）",
                ICustomKeyManager.ACTION_NONE, reopened.getKeyAction(keyCode));
        assertFalse("也不许变回静音",
                reopened.getKeyAction(keyCode) == ICustomKeyManager.ACTION_MUTE);
    }

    @Test
    public void genuineAbsentKeyStillGetsFactoryDefault() {
        // 反向守：迁移逻辑不能把「真的没配过」也一起吃成 0
        int keyCode = KeyEvent.KEYCODE_MEDIA_NEXT;
        CustomKeyManager reopened = new CustomKeyManager(null, storage, cameraController);
        assertEquals(ICustomKeyManager.ACTION_NEXT_TRACK, reopened.getKeyAction(keyCode));
    }

    @Test
    public void retiredActionNeverExecutesAnything() {
        // 直接调 executeAction(8) 不该崩、也不该改任何状态（它落到 default 分支只记一条日志）
        keyManager.executeAction(8);
        assertFalse(cameraController.isCameraOpen());
    }


    /**
     * 没注入投屏开关时，导航投屏动作<b>不调任何东西</b>、不崩。
     *
     * <p>本机没能力时页面会置灰（探测侧判），但用户可能早就把某个键配成 9 了——
     * 那种情况下按下去必须安静跳过，而不是抛空指针。
     */
    @Test
    public void naviCastWithoutInjectedSwitchDoesNothing() {
        CustomKeyManager bare = new CustomKeyManager(new AvmTestContext(), storage, cameraController);
        bare.executeAction(ICustomKeyManager.ACTION_NAVI_CAST);
        // 没有注入时不动作，也不改任何落盘值：拿一个本来配着别的动作的键来回读一遍即可
        assertEquals("执行导航投屏不该顺手改别的键的映射",
                ICustomKeyManager.ACTION_NEXT_TRACK,
                bare.getKeyAction(KeyEvent.KEYCODE_MEDIA_NEXT));
    }

    /**
     * 注入一个「开关失败」的投屏开关：动作必须如实落到失败，<b>不许把失败报成成功</b>。
     *
     * <p>判据是 {@link ICustomKeyManager} 的动作执行不带返回值，所以「不许吞」在这里表现为
     * 两次 {@code isCasting()} 前后一致——真正的失败日志由 {@code DashboardCastHost} 记。
     * 本用例钉住的是「管理类没有自作聪明地自己翻状态」这条边界。
     */
    @Test
    public void naviCastFailureDoesNotFlipItsOwnState() {
        FailingCastSwitch castSwitch = new FailingCastSwitch();
        keyManager.bindNaviCastSwitch(castSwitch);

        keyManager.executeAction(ICustomKeyManager.ACTION_NAVI_CAST);

        assertEquals("必须真的调了一次开关", 1, castSwitch.toggles);
        assertFalse("失败就是失败，不许说成开着", castSwitch.isCasting());
    }

    @Test
    public void naviCastSuccessIsPassedThrough() {
        SucceedingCastSwitch castSwitch = new SucceedingCastSwitch();
        keyManager.bindNaviCastSwitch(castSwitch);

        keyManager.executeAction(ICustomKeyManager.ACTION_NAVI_CAST);
        assertEquals(1, castSwitch.toggles);
        assertTrue(castSwitch.isCasting());

        keyManager.executeAction(ICustomKeyManager.ACTION_NAVI_CAST);
        assertEquals(2, castSwitch.toggles);
        assertFalse("再按一次是关", castSwitch.isCasting());
    }

    /** 不可用时不调 toggle，一次都不许拨。 */
    @Test
    public void unavailableNaviCastIsNeverToggled() {
        FailingCastSwitch castSwitch = new FailingCastSwitch();
        castSwitch.available = false;
        keyManager.bindNaviCastSwitch(castSwitch);

        keyManager.executeAction(ICustomKeyManager.ACTION_NAVI_CAST);
        assertEquals(0, castSwitch.toggles);
    }

    /** 失败形态：{@code toggle()} 返回 false 且状态不翻。 */
    private static class FailingCastSwitch implements INaviCastSwitch {
        boolean available = true;
        int toggles;
        boolean casting;

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public boolean isCasting() {
            return casting;
        }

        @Override
        public boolean toggle() {
            toggles++;
            return casting;
        }
    }

    /** 成功形态：{@code toggle()} 真的翻状态。 */
    private static final class SucceedingCastSwitch extends FailingCastSwitch {
        @Override
        public boolean toggle() {
            toggles++;
            casting = !casting;
            return casting;
        }
    }
}
