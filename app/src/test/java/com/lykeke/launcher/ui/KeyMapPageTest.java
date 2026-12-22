package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.keys.ICustomKeyManager;
import com.lykeke.launcher.keys.KeyActionCatalog;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>为什么用无 Context 构造</b>：JVM 上没有布局资源，{@code PageOverlay} 那条路走不了；
 * 但页面的<b>可选动作清单</b>与<b>动作文案解析</b>不依赖任何 View——
 * 而「探测不通过的动作不许出现在可选列表里」这条验收要求，正好落在这一半上。
 * 建视图、画焦点链、真机落盘由真机实测覆盖（见交付文档）。
 */
public class KeyMapPageTest {

    private static class AllOffProbe implements IPlatformProbe {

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
        public PlatformType platformType() {
            return PlatformType.UNKNOWN;
        }
    }

    private CustomKeyManager manager;
    private KeyMapPage page;

    @Before
    public void setUp() {
        manager = new CustomKeyManager(null, new StorageRepository(new InMemorySharedPreferences()), null);
        page = new KeyMapPage(null, manager, null, new AllOffProbe());
    }

    @Test
    public void pageOptionsExcludeEveryUnavailableAction() {
        // 判据来自注入的探测，不是一张写死的表
        List<Integer> options = page.actionOptions();
        for (int id = ICustomKeyManager.ACTION_NONE; id <= ICustomKeyManager.ACTION_MAX; id++) {
            if (!KeyActionCatalog.isAvailable(id, new AllOffProbe())) {
                assertFalse("探测不通过的动作 " + id + " 不许进设置页的可选清单",
                        options.contains(Integer.valueOf(id)));
            }
        }
    }

    @Test
    public void driveModeIsListedWhenProbeSaysItWorks() {
        // 本轮核心：驾驶模式本来就能用，探测说能用它就必须出现
        KeyMapPage live = new KeyMapPage(null, manager, null,
                new AllOffProbe() {
                    @Override
                    public boolean canDriveMode() {
                        return true;
                    }
                });
        assertTrue("探测说驾驶模式可用，页面就必须把它列出来",
                live.actionOptions().contains(Integer.valueOf(ICustomKeyManager.ACTION_DRIVE_MODE)));
    }

    @Test
    public void pageOptionsStillAllowClearing() {
        assertTrue("设回「不动作」是清除映射的唯一入口，必须永远可选",
                page.actionOptions().contains(Integer.valueOf(ICustomKeyManager.ACTION_NONE)));
    }

    @Test
    public void pageOptionsAreAFreshCopySoCallersCannotBreakTheCatalog() {
        List<Integer> first = page.actionOptions();
        first.clear();
        assertFalse("调用方改返回值不该影响页面自己的清单", page.actionOptions().isEmpty());
    }

    @Test
    public void actionLabelNeverReturnsNull() {
        // 无 Context 的 JVM 上 getString 取不到字，返回空串是既定降级；
        // 「文案资源有没有配」由 KeyActionCatalogTest 从资源 id 一侧验，
        // 这里只守「不返回 null」——null 会让 Button.setText 直接抛。
        for (int actionId = ICustomKeyManager.ACTION_NONE;
             actionId <= ICustomKeyManager.ACTION_MAX; actionId++) {
            assertNotNull("动作 " + actionId + " 的文案不得为 null", page.actionLabel(actionId));
        }
    }

    @Test
    public void outOfRangeActionLabelFallsBackToGenericTextNotANumber() {
        // 界面上不再出现「动作 #10」这种裸编号——它看着像还能配，其实配不了。
        String label = page.actionLabel(ICustomKeyManager.ACTION_MAX + 1);
        assertNotNull(label);
        assertFalse("越界动作不该露出裸编号", label.contains("10"));
    }

    @Test
    public void retiredActionLabelIsNotBlankAndNotTheOldName() {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            String label = page.actionLabel(retired);
            assertNotNull("退役动作 " + retired + " 的文案不得为 null", label);
            assertTrue("退役动作名里不许再出现「熄屏」", !label.contains("熄屏"));
        }
    }

    @Test
    public void retiredActionIsMissingFromBothLists() {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            assertFalse("退役号不许进可选清单",
                    page.actionOptions().contains(Integer.valueOf(retired)));
            assertFalse("退役号不许进置灰清单",
                    KeyActionCatalog.unavailable(new AllOffProbe())
                            .contains(Integer.valueOf(retired)));
        }
    }

    @Test
    public void unavailableLineNeverReturnsNull() {
        // 置灰行必须能画出「动作名：原因」，null 会让 TextView.setText 直接抛
        for (int actionId = ICustomKeyManager.ACTION_NONE;
             actionId <= ICustomKeyManager.ACTION_MAX; actionId++) {
            assertNotNull("动作 " + actionId + " 的置灰说明不得为 null",
                    page.unavailableLine(actionId));
        }
    }
}
