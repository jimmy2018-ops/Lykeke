package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>守三条派单硬性要求中可测的那两条：
 * <ol>
 *   <li><b>首帧必须有颜色</b>——注册即回调当前色，不许等用户手动切档；</li>
 *   <li><b>销毁必须摘回调</b>——{@code ThemeApplier} 是进程单例，不摘就是 Activity 泄漏。</li>
 * </ol>
 *
 * <p><b>为什么不用 {@link ThemeApplier} 本体</b>：它的 {@code getInstance()} 要
 * {@code CapabilityGate}，而 {@link PageThemeBinder} 收的是构造注入的应用器。
 * 所以这里用只实现 {@link IThemeApplier} 的假应用器——被测的仍然是生产代码里那一个
 * {@code bind / release / onThemeChanged}，不是另写一份等价逻辑再自己测自己。
 *
 * <p>换档出口用可数的假 sink，核对「档位确实被转给了页面」而不是「方法被调过」。
 */
public class PageThemeBinderTest {

    // ---------------- 1. 首帧就有颜色 ----------------

    @Test
    public void bindImmediatelyDeliversTheCurrentMode() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_NIGHT);
        SpySink sink = new SpySink();

        newBinder(applier, sink).bind();

        assertEquals("注册必须立刻回调一次：首帧不能没颜色", 1, sink.notes.size());
        assertEquals(DayNightHelper.MODE_NIGHT, sink.notes.get(0).intValue());
        assertEquals("应用器必须收到本页的回调", 1, applier.listeners.size());
    }

    @Test
    public void bindDeliversDayModeWhenTheApplierIsOnDay() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        SpySink sink = new SpySink();

        newBinder(applier, sink).bind();

        assertEquals(DayNightHelper.MODE_DAY, sink.notes.get(0).intValue());
    }

    @Test
    public void themeChangesAreForwardedToThePage() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        SpySink sink = new SpySink();
        newBinder(applier, sink).bind();
        sink.notes.clear();

        applier.switchTo(DayNightHelper.MODE_NIGHT);

        assertEquals(1, sink.notes.size());
        assertEquals("切到夜间档必须转给页面", DayNightHelper.MODE_NIGHT,
                sink.notes.get(0).intValue());
    }

    @Test
    public void bindIsIdempotentAndDoesNotDoubleRegister() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        SpySink sink = new SpySink();
        PageThemeBinder binder = newBinder(applier, sink);

        binder.bind();
        binder.bind();

        assertEquals("重复 bind 不许重复登记", 1, applier.listeners.size());
    }

    // ---------------- 2. 销毁必须摘回调（Activity 泄漏红线） ----------------

    @Test
    public void releaseRemovesTheListener() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        PageThemeBinder binder = newBinder(applier, new SpySink());
        binder.bind();

        binder.release();

        assertEquals("销毁必须摘回调，否则 ThemeApplier 一直持有本页", 0,
                applier.listeners.size());
    }

    @Test
    public void releasedBinderStopsReceivingThemeChanges() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        SpySink sink = new SpySink();
        PageThemeBinder binder = newBinder(applier, sink);
        binder.bind();
        binder.release();
        sink.notes.clear();

        applier.switchTo(DayNightHelper.MODE_NIGHT);

        assertTrue("已销毁的页面不许再被回调", sink.notes.isEmpty());
    }

    @Test
    public void releaseIsRepeatableAndSafeWithoutBind() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        PageThemeBinder binder = newBinder(applier, new SpySink());

        binder.release();      // 没 bind 就 release
        binder.release();

        binder.bind();
        binder.release();
        binder.release();

        assertEquals(0, applier.listeners.size());
    }

    // ---------------- 3. 缺件降级，不许崩 ----------------

    @Test
    public void nullHostStillDeliversTheMode() {
        // 没有宿主就没有视图可刷，但换档出口照常（页面自己知道该怎么上色）
        SpySink sink = new SpySink();
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_NIGHT);
        PageThemeBinder binder = new PageThemeBinder(null, 0, sink, applier);
        binder.bind();

        assertEquals(1, sink.notes.size());
        assertEquals(DayNightHelper.MODE_NIGHT, sink.notes.get(0).intValue());
        binder.release();
        assertEquals(0, applier.listeners.size());
    }

    @Test
    public void missingApplierFallsBackToDayWithoutThrowing() {
        // 应用器拿不到（极端情况）：不许崩，档位按日间（与 ThemeApplier 同一口径）。
        // 观察点是页面真正收到的档位（出口回调），不是任何内部状态读取方法——
        // binder 不为「看一眼档位」多开一个零调用的 API。
        SpySink sink = new SpySink();
        PageThemeBinder binder = new PageThemeBinder(null, 0, sink, null);
        binder.bind();
        binder.release();

        assertEquals("没有应用器时必须按日间档刷一次，不能整页没颜色", 1, sink.notes.size());
        assertEquals(DayNightHelper.MODE_DAY, sink.notes.get(0).intValue());
    }

    @Test
    public void nullSinkDoesNotCrash() {
        FakeApplier applier = new FakeApplier(DayNightHelper.MODE_DAY);
        PageThemeBinder binder = new PageThemeBinder(null, 0, null, applier);
        binder.bind();
        applier.switchTo(DayNightHelper.MODE_NIGHT);
        binder.release();
    }

    // ---------------- 工具 ----------------

    private static PageThemeBinder newBinder(FakeApplier applier, SpySink sink) {
        // 宿主传 null：JVM 上拿不到真 Activity，本类对 null 宿主本就退化为「只走出口」
        return new PageThemeBinder(null, 0, sink, applier);
    }

    /**
     * 假应用器：只实现 {@link IThemeApplier}，不进单例、不碰能力门。
     *
     * <p>{@code addListener} 与生产实现同一契约：注册即回调当前色。
     */
    private static final class FakeApplier implements IThemeApplier {

        private final List<Listener> listeners = new ArrayList<Listener>();
        private int mode;
        private ThemeColors colors;

        FakeApplier(int mode) {
            this.mode = mode;
            this.colors = colorsOf(mode);
        }

        void switchTo(int newMode) {
            mode = newMode;
            colors = colorsOf(newMode);
            for (Listener l : new ArrayList<Listener>(listeners)) {
                l.onThemeChanged(colors);
            }
        }

        private static ThemeColors colorsOf(int mode) {
            return DayNightHelper.isNightMode(mode)
                    ? ThemeColors.nightColors() : ThemeColors.dayColors();
        }

        @Override
        public void apply() {
            // 本测试不关心重算
        }

        @Override
        public ThemeColors currentColors() {
            return colors;
        }

        /**
         *
         * <p>假实现按自己记着的档位回答，<b>不</b>按 {@code colors} 是否等于夜间常量去反推——
         * 那正是本轮从生产代码里拔掉的那个根因：色板一换，颜色就不再等于任何常量。
         */
        @Override
        public boolean isNight() {
            return DayNightHelper.isNightMode(mode);
        }

        @Override
        public int paletteIndex() {
            return 0;                      // 本测试不涉及色板，固定出厂档
        }

        @Override
        public void onDayNightChanged(int newMode) {
            if (DayNightHelper.isValidMode(newMode)) {
                switchTo(newMode);
            }
        }

        @Override
        public void addListener(Listener l) {
            if (l == null || listeners.contains(l)) {
                return;
            }
            listeners.add(l);
            l.onThemeChanged(colors);
        }

        @Override
        public void removeListener(Listener l) {
            listeners.remove(l);
        }
    }

    /** 可数出口：记下每次收到的档位。 */
    private static final class SpySink implements PageThemeBinder.ModeSink {

        private final List<Integer> notes = new ArrayList<Integer>();

        @Override
        public void applyDayNight(int dayNightMode) {
            notes.add(dayNightMode);
        }
    }
}
