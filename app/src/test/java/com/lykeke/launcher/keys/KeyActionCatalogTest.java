package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>守的是什么</b>：本轮把 8 号动作（熄屏）退役，编号烧掉不再复用。
 * 所以除了原有的「探测驱动」真值表，本轮新增三条硬约束：
 * <ol>
 *   <li><b>退役编号是空洞</b>：{@code isAvailable(8)} 恒 false，可选清单与置灰清单
 *       都<b>不含 8</b>——它不是「本机做不到」，而是「这个功能不存在」；</li>
 *   <li><b>下标不许前移</b>：9 号取到的文案必须仍是「导航投屏」那一格，7 号仍是「驾驶模式」。
 *       数组整体前移一格的后果是所有动作名错位，这是本轮最容易犯的错；</li>
 *   <li>四个探测动作的真值表照旧，不受退役影响。</li>
 * </ol>
 */
public class KeyActionCatalogTest {

    /** 全不可用的探测：模拟「什么外部条件都不满足」的本机。 */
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

    /** 配置化的假探测：四个动作分别作答，用来遍历组合。 */
    private static final class StubProbe extends AllOffProbe {

        private final boolean camera;
        private final boolean voice;
        private final boolean drive;
        private final int cast;

        StubProbe(boolean camera, boolean voice, boolean drive, int cast) {
            this.camera = camera;
            this.voice = voice;
            this.drive = drive;
            this.cast = cast;
        }

        @Override
        public boolean canToggle360Camera() {
            return camera;
        }

        @Override
        public boolean canVoiceCommand() {
            return voice;
        }

        @Override
        public boolean canDriveMode() {
            return drive;
        }

        @Override
        public int naviCastOutlet() {
            return cast;
        }
    }

    /** 全部外部条件满足的探测。 */
    private static IPlatformProbe allOn() {
        return new StubProbe(true, true, true, IPlatformProbe.NAVI_CAST_SWITCHABLE);
    }

    /** 全部外部条件不满足的探测。 */
    private static IPlatformProbe allOff() {
        return new AllOffProbe();
    }

    // ---------------- 目录骨架 ----------------

    @Test
    public void catalogCoversEveryContractAction() {
        assertEquals("目录必须覆盖 ACTION_NONE..ACTION_MAX 全枚举",
                ICustomKeyManager.ACTION_MAX + 1, KeyActionCatalog.size());
    }

    @Test
    public void everyLiveActionHasALabelResource() {
        for (int actionId = ICustomKeyManager.ACTION_NONE;
             actionId <= ICustomKeyManager.ACTION_MAX; actionId++) {
            if (KeyActionCatalog.isRetiredAction(actionId)) {
                continue;
            }
            assertTrue("动作 " + actionId + " 没有文案资源",
                    KeyActionCatalog.labelResOf(actionId) != 0);
        }
    }

    @Test
    public void liveLabelResourcesAreDistinctSoActionsStayTellableApart() {
        for (int a = ICustomKeyManager.ACTION_NONE; a <= ICustomKeyManager.ACTION_MAX; a++) {
            for (int b = a + 1; b <= ICustomKeyManager.ACTION_MAX; b++) {
                if (KeyActionCatalog.isRetiredAction(a) || KeyActionCatalog.isRetiredAction(b)) {
                    continue;
                }
                assertTrue("动作 " + a + " 与 " + b + " 的文案是同一个资源",
                        KeyActionCatalog.labelResOf(a) != KeyActionCatalog.labelResOf(b));
            }
        }
    }

    @Test
    public void outOfRangeActionFallsBackInsteadOfReturningZero() {
        // 页面直接拿这个 id 取字符串，返回 0 会抛 Resources$NotFoundException
        assertTrue(KeyActionCatalog.labelResOf(-1) != 0);
        assertTrue(KeyActionCatalog.labelResOf(ICustomKeyManager.ACTION_MAX + 1) != 0);
    }

    // ---------------- 退役编号（本轮核心） ----------------

    @Test
    public void retiredActionIsRejectedEvenThoughItIsWithinRange() {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            assertTrue("退役号必须在合法范围内，否则这条测试就没意义了",
                    retired >= ICustomKeyManager.ACTION_NONE
                            && retired <= ICustomKeyManager.ACTION_MAX);
            assertTrue("退役号 " + retired + " 必须被判为退役",
                    KeyActionCatalog.isRetiredAction(retired));
            assertFalse("退役号 " + retired + " 不许可用",
                    KeyActionCatalog.isAvailable(retired, allOn()));
        }
    }

    @Test
    public void retiredActionAppearsInNoListAtAll() {
        // 8 既不能进可选清单，也不能进置灰清单：置灰区是给「本该能用但本机不行」的动作
        List<Integer> options = KeyActionCatalog.configurable(allOn());
        List<Integer> greyed = KeyActionCatalog.unavailable(allOn());
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            assertFalse("退役号 " + retired + " 不许出现在可选清单",
                    options.contains(Integer.valueOf(retired)));
            assertFalse("退役号 " + retired + " 不许出现在置灰清单",
                    greyed.contains(Integer.valueOf(retired)));
        }
    }

    @Test
    public void retiredActionNeedsNoUnavailableReason() {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            assertEquals("退役号不是「不可用」，它没有原因文案",
                    0, KeyActionCatalog.unavailableReasonResOf(retired));
        }
    }

    @Test
    public void retiredSlotStillHasAFallbackLabel() {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            assertTrue("退役空位也必须有兜底文案，否则页面取不到字符串",
                    KeyActionCatalog.labelResOf(retired) != 0);
        }
    }

    // ---------------- 下标对齐（本轮核心之二） ----------------

    @Test
    public void labelIndicesStayAlignedWithActionNumbers() {
        // 用「文案资源彼此不同」反推下标没前移：8 号退役后 9 号必须还留在下标 9
        assertEquals("文案表长度必须等于 ACTION_MAX + 1，压短就说明有人把空位删了",
                ICustomKeyManager.ACTION_MAX + 1, KeyActionCatalog.labelTableLength());
        for (int a = ICustomKeyManager.ACTION_NONE; a <= ICustomKeyManager.ACTION_MAX; a++) {
            if (KeyActionCatalog.isRetiredAction(a)) {
                assertEquals("退役空位必须原地留空（原始值 0），不许被填、也不许被删",
                        0, KeyActionCatalog.rawLabelResAt(a));
                continue;
            }
            assertTrue("动作 " + a + " 在自己的下标上必须有真实文案",
                    KeyActionCatalog.rawLabelResAt(a) != 0);
            assertEquals("动作 " + a + " 的文案必须只由它自己的那一格给出",
                    KeyActionCatalog.rawLabelResAt(a), KeyActionCatalog.labelResOf(a));
        }
    }

    @Test
    public void retiredGapDidNotShiftTheNeighbouringSlots() {
        // 本轮最容易犯的错：删掉 8 号那一格让数组整体前移。那会让 9 落到下标 8。
        int slot7 = KeyActionCatalog.rawLabelResAt(ICustomKeyManager.ACTION_DRIVE_MODE);
        int slot9 = KeyActionCatalog.rawLabelResAt(ICustomKeyManager.ACTION_NAVI_CAST);
        assertTrue("7 号（驾驶模式）与 9 号（导航投屏）必须是两格不同的文案",
                slot7 != 0 && slot9 != 0 && slot7 != slot9);
        assertEquals("9 号必须仍在下标 9",
                9, ICustomKeyManager.ACTION_NAVI_CAST);
        assertEquals("7 号必须仍在下标 7",
                7, ICustomKeyManager.ACTION_DRIVE_MODE);
    }

    // ---------------- 探测驱动 ----------------

    @Test
    public void driveModeIsAvailableAsSoonAsProbeSaysSo() {
        IPlatformProbe probe = new StubProbe(false, false, true, IPlatformProbe.NAVI_CAST_NONE);
        assertTrue("探测说驾驶模式可用，就必须出现在可选清单里",
                KeyActionCatalog.configurable(probe)
                        .contains(Integer.valueOf(ICustomKeyManager.ACTION_DRIVE_MODE)));
    }

    @Test
    public void driveModeDropsOutWhenProbeSaysNo() {
        assertFalse(KeyActionCatalog.isAvailable(ICustomKeyManager.ACTION_DRIVE_MODE, allOff()));
    }

    @Test
    public void everyProbedActionFollowsItsProbeBit() {
        // 真值表：四个动作逐个开关，清单必须逐个跟着变
        int[] ids = {
                ICustomKeyManager.ACTION_TOGGLE_360,
                ICustomKeyManager.ACTION_VOICE,
                ICustomKeyManager.ACTION_DRIVE_MODE,
                ICustomKeyManager.ACTION_NAVI_CAST
        };
        IPlatformProbe[] probes = {
                new StubProbe(true, false, false, IPlatformProbe.NAVI_CAST_NONE),
                new StubProbe(false, true, false, IPlatformProbe.NAVI_CAST_NONE),
                new StubProbe(false, false, true, IPlatformProbe.NAVI_CAST_NONE),
                new StubProbe(false, false, false, IPlatformProbe.NAVI_CAST_SWITCHABLE)
        };
        for (int i = 0; i < ids.length; i++) {
            assertEquals("第 " + i + " 个动作必须只听自己那一位探测",
                    1, countAvailable(probes[i], ids));
        }
    }

    /** 这批动作里有几个可用（真值表用）。 */
    private static int countAvailable(IPlatformProbe probe, int[] ids) {
        int count = 0;
        for (int id : ids) {
            if (KeyActionCatalog.isAvailable(id, probe)) {
                count++;
            }
        }
        return count;
    }

    @Test
    public void naviCastRequiresASwitchableOutletNotJustReadOnly() {
        IPlatformProbe readOnly = new StubProbe(false, false, false,
                IPlatformProbe.NAVI_CAST_READ_ONLY);
        assertFalse("只能收、不能发不算可用——列出来按下去没反应",
                KeyActionCatalog.isAvailable(ICustomKeyManager.ACTION_NAVI_CAST, readOnly));

        IPlatformProbe switchable = new StubProbe(false, false, false,
                IPlatformProbe.NAVI_CAST_SWITCHABLE);
        assertTrue("有可下发出口就必须可用",
                KeyActionCatalog.isAvailable(ICustomKeyManager.ACTION_NAVI_CAST, switchable));
    }

    // ---------------- 不变式 ----------------

    @Test
    public void actionsWithoutExternalConditionsAreAlwaysAvailable() {
        int[] always = {
                ICustomKeyManager.ACTION_NONE,
                ICustomKeyManager.ACTION_MUTE,
                ICustomKeyManager.ACTION_NEXT_TRACK,
                ICustomKeyManager.ACTION_PREV_TRACK,
                ICustomKeyManager.ACTION_HOME
        };
        for (int id : always) {
            assertTrue("动作 " + id + " 只调平台公开 API，任何探测组合下都必须可用",
                    KeyActionCatalog.isAvailable(id, allOff()));
            assertTrue("动作 " + id + " 在全可用探测下也必须可用",
                    KeyActionCatalog.isAvailable(id, allOn()));
        }
    }

    @Test
    public void noneIsSelectableEvenWhenEveryProbeIsOff() {
        assertTrue("设回「不动作」是清除映射的唯一入口，必须永远可选",
                KeyActionCatalog.configurable(allOff())
                        .contains(Integer.valueOf(ICustomKeyManager.ACTION_NONE)));
        assertTrue("探测结果缺失时也必须还能清除映射",
                KeyActionCatalog.configurable(null)
                        .contains(Integer.valueOf(ICustomKeyManager.ACTION_NONE)));
    }

    @Test
    public void nullProbeGreysOutEveryProbedAction() {
        List<Integer> options = KeyActionCatalog.configurable(null);
        for (int id = ICustomKeyManager.ACTION_NONE;
             id <= ICustomKeyManager.ACTION_MAX; id++) {
            if (KeyActionCatalog.needsProbe(id)) {
                assertFalse("动作 " + id + " 需要探测，probe 为 null 时不许列出",
                        options.contains(Integer.valueOf(id)));
            }
        }
    }

    @Test
    public void probedActionsHaveAReasonResourceSoGreyingIsExplained() {
        for (int id = ICustomKeyManager.ACTION_NONE;
             id <= ICustomKeyManager.ACTION_MAX; id++) {
            if (KeyActionCatalog.needsProbe(id)) {
                assertTrue("会探测的动作 " + id + " 必须配一句具体原因文案",
                        KeyActionCatalog.unavailableReasonResOf(id) != 0);
            } else {
                assertEquals("恒可用动作 " + id + " 不该有「不可用原因」",
                        0, KeyActionCatalog.unavailableReasonResOf(id));
            }
        }
    }

    @Test
    public void optionsAreAscendingAndFreeOfDuplicates() {
        List<Integer> options = KeyActionCatalog.configurable(allOn());
        int previous = -1;
        for (Integer option : options) {
            assertTrue("可选清单必须升序且不重复", option.intValue() > previous);
            previous = option.intValue();
        }
    }

    @Test
    public void unavailableIsTheExactComplementOfProbedActions() {
        IPlatformProbe probe = new StubProbe(true, false, true, IPlatformProbe.NAVI_CAST_READ_ONLY);
        List<Integer> greyed = KeyActionCatalog.unavailable(probe);
        for (int actionId = ICustomKeyManager.ACTION_NONE;
             actionId <= ICustomKeyManager.ACTION_MAX; actionId++) {
            boolean available = KeyActionCatalog.isAvailable(actionId, probe);
            boolean listed = greyed.contains(Integer.valueOf(actionId));
            if (KeyActionCatalog.isRetiredAction(actionId)) {
                assertFalse("退役号既不在可选也不在置灰", listed);
            } else {
                assertEquals("动作 " + actionId + " 的「可用」与「置灰清单」必须互补",
                        available, !listed);
            }
        }
    }

    @Test
    public void outOfRangeIsNeverAvailable() {
        assertFalse(KeyActionCatalog.isAvailable(-1, allOn()));
        assertFalse(KeyActionCatalog.isAvailable(ICustomKeyManager.ACTION_MAX + 1, allOn()));
        assertEquals(0, KeyActionCatalog.unavailableReasonResOf(-1));
    }

    @Test
    public void configurableReturnsAFreshListSoCallersCannotBreakTheCatalog() {
        List<Integer> first = KeyActionCatalog.configurable(allOn());
        assertNotNull(first);
        first.clear();
        assertFalse("调用方改返回值不该影响目录自己的判据",
                KeyActionCatalog.configurable(allOn()).isEmpty());
    }
}
