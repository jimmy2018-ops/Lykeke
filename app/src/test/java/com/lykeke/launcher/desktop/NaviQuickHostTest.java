package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.navi.INaviCommander;
import com.lykeke.launcher.navi.NaviCommand;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 导航快捷接线单测（纯 JVM，不实例化 View / Activity）。
 *
 * <p>锁住接线层三件事：
 * <ul>
 *   <li><b>能力门</b>：{@code gate.can(FEATURE_NAVI_BINDER)} 是唯一判定点，gate 为 null
 *       或返回 false 时一律按「不支持」处理（宁可隐藏也不误放行）；</li>
 *   <li><b>枚举 → 方法</b>：4 个枚举常量各自只翻成对应的方法调用，不串门、不多调；</li>
 *   <li><b>空判</b>：commander 为 null（能力门不过）时 {@code onNaviAction} 不调用任何方法、
 *       不抛异常；返回 false 时由调用方提示，接线层自己不吞。</li>
 * </ul>
 *
 * <p>手写桩（不依赖 Mockito / Robolectric，与 {@code CapabilityGatePlatformTest} 同范式）。
 */
public class NaviQuickHostTest {

    /** 记录被调用了哪个方法；可配置返回值模拟「广播没发出去」。 */
    private static final class RecordingCommander implements INaviCommander {
        final List<String> calls = new ArrayList<String>();
        boolean result = true;

        @Override
        public boolean goHome() {
            calls.add("goHome");
            return result;
        }

        @Override
        public boolean goCompany() {
            calls.add("goCompany");
            return result;
        }

        @Override
        public boolean stopNavi() {
            calls.add("stopNavi");
            return result;
        }

        @Override
        public boolean toggleMute() {
            calls.add("toggleMute");
            return result;
        }
    }

    /** 只回答导航能力的门；其余能力一律 false。 */
    private static final class StubGate implements ICapabilityGate {
        private final boolean navi;

        StubGate(boolean navi) {
            this.navi = navi;
        }

        @Override
        public boolean can(int feature) {
            return feature == FEATURE_NAVI_BINDER && navi;
        }

        @Override
        public int sdkInt() {
            return 28;
        }

        @Override
        public String reasonOf(int feature) {
            return navi ? "支持" : "不支持";
        }

        @Override
        public String unsupportedToast() {
            return "不支持";
        }
    }

    // ---------------- 能力门 ----------------

    /** gate 放行 → 入口可见。 */
    @Test
    public void gateAllowsNavi() {
        assertTrue(NaviQuickHost.canUseNavi(new StubGate(true)));
    }

    /** gate 拒绝 → 入口整组隐藏（不是置灰）。 */
    @Test
    public void gateRejectsNavi() {
        assertFalse(NaviQuickHost.canUseNavi(new StubGate(false)));
    }

    /** gate 未注入 → 按不支持处理，不放行。 */
    @Test
    public void nullGateIsUnsupported() {
        assertFalse(NaviQuickHost.canUseNavi(null));
    }

    /** 判定只看 FEATURE_NAVI_BINDER：别的平台能力为 true 也不放行。 */
    @Test
    public void onlyNaviFeatureOpensTheGate() {
        ICapabilityGate allButNavi = new ICapabilityGate() {
            @Override
            public boolean can(int feature) {
                return feature != FEATURE_NAVI_BINDER;
            }

            @Override
            public int sdkInt() {
                return 28;
            }

            @Override
            public String reasonOf(int feature) {
                return "";
            }

            @Override
            public String unsupportedToast() {
                return "";
            }
        };
        assertFalse("车控/投屏能力不能顺带放行导航快捷", NaviQuickHost.canUseNavi(allButNavi));
    }

    // ---------------- 枚举 → 方法 ----------------

    /** 4 个枚举各自只翻成对应方法，且只调一次。 */
    @Test
    public void dispatchMapsEachCommandToItsMethod() {
        String[][] expected = {
                {"GO_HOME", "goHome"},
                {"GO_COMPANY", "goCompany"},
                {"STOP_NAVI", "stopNavi"},
                {"TOGGLE_MUTE", "toggleMute"},
        };
        for (String[] row : expected) {
            RecordingCommander commander = new RecordingCommander();
            NaviCommand command = NaviCommand.valueOf(row[0]);
            assertTrue(row[0] + " 应下发成功", NaviQuickHost.dispatch(commander, command));
            assertEquals(row[0] + " 只调一次", 1, commander.calls.size());
            assertEquals(row[0] + " 映射错位", row[1], commander.calls.get(0));
        }
    }

    /** Commander 返回 false → 接线层原样透出 false（提示由调用方弹）。 */
    @Test
    public void dispatchPropagatesFalse() {
        RecordingCommander commander = new RecordingCommander();
        commander.result = false;
        for (NaviCommand command : NaviCommand.values()) {
            assertFalse(command.name() + " 失败应透出 false",
                    NaviQuickHost.dispatch(commander, command));
        }
        assertEquals("4 个动作都试过", 4, commander.calls.size());
    }

    /** commander 为 null（能力门不过）→ 返回 false 且不抛异常。 */
    @Test
    public void dispatchWithoutCommanderIsNoOp() {
        for (NaviCommand command : NaviCommand.values()) {
            assertFalse("无 Commander 时不得下发", NaviQuickHost.dispatch(null, command));
        }
    }

    /** command 为 null → 返回 false，不调用任何方法。 */
    @Test
    public void dispatchWithoutCommandIsNoOp() {
        RecordingCommander commander = new RecordingCommander();
        assertFalse(NaviQuickHost.dispatch(commander, null));
        assertEquals("空动作不得调进 Commander", 0, commander.calls.size());
    }

    /** 一个动作失败不影响下一个（无状态、无重试、无退避）。 */
    @Test
    public void failureDoesNotStickToNextCommand() {
        RecordingCommander commander = new RecordingCommander();
        commander.result = false;
        assertFalse(NaviQuickHost.dispatch(commander, NaviCommand.GO_HOME));
        commander.result = true;
        assertTrue(NaviQuickHost.dispatch(commander, NaviCommand.GO_COMPANY));
        assertEquals(2, commander.calls.size());
    }

    // ---------------- 界面文案映射 ----------------

    /** 4 个入口文案与枚举顺序一一对应（回家 / 去公司 / 停止导航 / 导航静音）。 */
    @Test
    public void naviLabelsFollowEnumOrder() {
        assertEquals(NaviCommand.values().length, 4);
        assertEquals(R.string.quick_menu_navi_home, QuickMenuView.naviLabelResOf(0));
        assertEquals(R.string.quick_menu_navi_company, QuickMenuView.naviLabelResOf(1));
        assertEquals(R.string.quick_menu_navi_stop, QuickMenuView.naviLabelResOf(2));
        assertEquals(R.string.quick_menu_navi_mute, QuickMenuView.naviLabelResOf(3));
    }

    /** 越界下标返回 0，不抛 ArrayIndexOutOfBounds。 */
    @Test
    public void naviLabelOutOfRangeIsZero() {
        assertEquals(0, QuickMenuView.naviLabelResOf(-1));
        assertEquals(0, QuickMenuView.naviLabelResOf(4));
    }

    /** 4 条文案互不相同：错位或复用会让人看不出点的是哪个动作。 */
    @Test
    public void naviLabelsAreDistinct() {
        for (int i = 0; i < NaviCommand.values().length; i++) {
            for (int j = i + 1; j < NaviCommand.values().length; j++) {
                assertFalse("第 " + i + " 与第 " + j + " 个入口文案重复",
                        QuickMenuView.naviLabelResOf(i) == QuickMenuView.naviLabelResOf(j));
            }
        }
    }
}
