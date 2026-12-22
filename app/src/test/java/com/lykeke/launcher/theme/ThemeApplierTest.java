package com.lykeke.launcher.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 主题色应用器单元测试（主题系统模块）。
 *
 * <p>主题只有日夜两档，覆盖接线关心的四件事：
 * <ol>
 *   <li>未收到日夜通知前按日间取色，日间 = {@link ThemeColors#dayColors()}；</li>
 *   <li>日夜联动：日 / 夜各一套色，来回切都跟着换、不漂；</li>
 *   <li>回调去重：颜色没变不重复通知，新注册者立刻拿到当前色；</li>
 *   <li>能力门缺失时读照常、不抛异常。</li>
 * </ol>
 *
 * <p>全部跑在 JVM 上，不需要 Context、不需要车机。
 */
public class ThemeApplierTest {

    /** 记录全部回调色，断言次数与顺序。 */
    private static final class RecordingListener implements IThemeApplier.Listener {
        final List<ThemeColors> colors = new ArrayList<ThemeColors>();

        @Override
        public void onThemeChanged(ThemeColors newColors) {
            colors.add(newColors);
        }
    }

    /** API 19 起主题色属 FEATURE_BASE，恒可用。 */
    private static ICapabilityGate baseAvailable() {
        return CapabilityGate.forTest(19);
    }

    private ThemeApplier applier() {
        return new ThemeApplier(baseAvailable());
    }

    // ---------------- 日夜取色 ----------------

    @Test
    public void startsWithDayColorsBeforeAnyNotification() {
        ThemeApplier a = applier();
        assertNotNull(a.currentColors());
        assertEquals(ThemeColors.dayColors(), a.currentColors());
        // 观察点用「新注册者立刻拿到的当前色」代替读档位：注册即回调一次当前色，
        // 拿到的必须是日间那套——这就是「未收到通知前按日间」的可观测证据。
        RecordingListener l = new RecordingListener();
        a.addListener(l);
        assertEquals(1, l.colors.size());
        assertEquals(ThemeColors.dayColors(), l.colors.get(0));
    }

    @Test
    public void dayNightSwitchPicksDayOrNightColors() {
        ThemeApplier a = applier();

        a.onDayNightChanged(DayNightHelper.MODE_DAY);
        assertEquals(ThemeColors.dayColors(), a.currentColors());

        a.onDayNightChanged(DayNightHelper.MODE_NIGHT);
        assertEquals(ThemeColors.nightColors(), a.currentColors());

        // 来回切回日间必须还原成同一套，不能漂
        a.onDayNightChanged(DayNightHelper.MODE_DAY);
        assertEquals(ThemeColors.dayColors(), a.currentColors());
    }

    @Test
    public void dayAndNightColorsDifferInBackgroundAndText() {
        ThemeColors day = ThemeColors.dayColors();
        ThemeColors night = ThemeColors.nightColors();
        assertFalse(day.equals(night));
        // 日间浅底深字、夜间深底浅字：两档的底色与主文字都不能相同
        assertFalse(day.background() == night.background());
        assertFalse(day.textPrimary() == night.textPrimary());
    }

    @Test
    public void unknownDayNightModeFallsBackToClock() {
        ThemeApplier a = applier();
        a.onDayNightChanged(DayNightHelper.MODE_UNSET);
        // 观察点改成「实际取到的色」：非法档（-1 未判定）必须按墙钟落到日间或夜间其中一套，
        // 既不能停留在未判定状态，也不能抛异常。期望值在断言前一刻按同一墙钟推出，
        // 只有恰好跨 06:00 / 18:00 那一瞬间才可能翻档。
        ThemeColors expected = DayNightHelper.isNightMode(
                DayNightHelper.resolveMode(DayNightHelper.MODE_UNSET))
                ? ThemeColors.nightColors() : ThemeColors.dayColors();
        assertEquals(expected, a.currentColors());
    }

    // ---------------- 回调 ----------------

    @Test
    public void listenerGetsCurrentColorOnRegisterAndOnlyOnChange() {
        ThemeApplier a = applier();

        RecordingListener l = new RecordingListener();
        a.addListener(l);
        assertEquals(1, l.colors.size());
        assertEquals(a.currentColors(), l.colors.get(0));

        // 同一日夜档重复通知：颜色没变，不重复回调
        a.onDayNightChanged(DayNightHelper.MODE_NIGHT);
        assertEquals(2, l.colors.size());
        a.onDayNightChanged(DayNightHelper.MODE_NIGHT);
        assertEquals(2, l.colors.size());

        a.removeListener(l);
        a.onDayNightChanged(DayNightHelper.MODE_DAY);
        assertEquals(2, l.colors.size());
    }

    @Test
    public void repeatedRegistrationDoesNotDuplicateCallbacks() {
        ThemeApplier a = applier();
        RecordingListener l = new RecordingListener();
        a.addListener(l);
        a.addListener(l);
        assertEquals(1, l.colors.size());
    }

    // ---------------- 能力门 ----------------

    @Test
    public void missingGateKeepsReadsAvailable() {
        ThemeApplier a = new ThemeApplier(null);
        assertFalse(a.supported());
        assertNotNull(a.currentColors());
        assertEquals(ThemeColors.dayColors(), a.currentColors());
    }
}
