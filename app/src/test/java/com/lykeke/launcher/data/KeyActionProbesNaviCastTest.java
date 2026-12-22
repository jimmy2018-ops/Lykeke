package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;

import com.lykeke.launcher.domain.IPlatformProbe;

import org.junit.Test;

/**
 *
 * <p>这一轮最要紧的修正就在这里：{@code ACTION_NAVI_CAST} 要执行的是「拨动仪表画面」，
 * 而 {@code naviCastOutlet()} 以前只问「能不能推数据」。两者被当成一回事的结果，
 * 就是页面说能用、按下去没反应。
 *
 * <p><b>为什么测的是 {@code outletOf} 而不是 {@code naviCastOutlet(Context)}</b>：
 * 后者要 {@code new DimCastClient(context)}，那会去连真实的 OEM binder——JVM 里造不出来。
 * 所以把三档判准抽成纯函数 {@code outletOf(canSwitch, canPush, hasReceiver)}，
 * 生产路径与单测调的是<b>同一个方法</b>，不是「各自判一遍、但愿结论一致」。
 */
public class KeyActionProbesNaviCastTest {

    /**
     * 出口一或出口二在类层面存在 ⇒ {@code SWITCHABLE}，其余两个入参无关。
     *
     * <p>这是本轮唯一允许判「可选」的形态。
     */
    @Test
    public void canSwitchMeansSwitchableWhateverElseSays() {
        assertEquals(IPlatformProbe.NAVI_CAST_SWITCHABLE,
                KeyActionProbes.outletOf(true, true, true));
        assertEquals(IPlatformProbe.NAVI_CAST_SWITCHABLE,
                KeyActionProbes.outletOf(true, true, false));
        assertEquals(IPlatformProbe.NAVI_CAST_SWITCHABLE,
                KeyActionProbes.outletOf(true, false, false));
        assertEquals(IPlatformProbe.NAVI_CAST_SWITCHABLE,
                KeyActionProbes.outletOf(true, false, true));
    }

    /**
     * <b>本轮的核心修正</b>：能推数据、但两条开关出口都没有 ⇒ {@code READ_ONLY}。
     *
     * <p>老逻辑在这里返回 {@code SWITCHABLE}（它问的就是 {@code isSupported()}），
     * 于是「能推数据」被误报成「能开关」。这条断言钉住的就是那个错误的移除。
     */
    @Test
    public void pushOnlyIsReadOnlyNotSwitchable() {
        assertEquals("能推数据不等于能开关",
                IPlatformProbe.NAVI_CAST_READ_ONLY, KeyActionProbes.outletOf(false, true, false));
        assertEquals("有没有广播都改变不了「开不了画面」这个事实",
                IPlatformProbe.NAVI_CAST_READ_ONLY, KeyActionProbes.outletOf(false, true, true));
    }

    /**
     * 都不行，但有高德广播外部接收方 ⇒ 仍算只读（收得到数据，拨不动画面）。
     */
    @Test
    public void externalAmapReceiverAloneIsReadOnly() {
        assertEquals(IPlatformProbe.NAVI_CAST_READ_ONLY,
                KeyActionProbes.outletOf(false, false, true));
    }

    /**
     * 三样全无 ⇒ {@code NONE}。页面据此说「一处都没查到」。
     */
    @Test
    public void nothingAtAllMeansNone() {
        assertEquals(IPlatformProbe.NAVI_CAST_NONE,
                KeyActionProbes.outletOf(false, false, false));
    }

    /**
     * 四格穷举：2×2×2 共 8 种组合，档位只由前两个布尔决定（第三个只在都失败时才起作用）。
     *
     * <p>写成穷举而不是逐条断言，是为了让「换一种真假组合会不会掉进 else 分支」这件事
     * 一次说清——三档是一个全覆盖划分，没有第四种可能。
     */
    @Test
    public void allEightCombinationsLandInExactlyThreeBuckets() {
        int switchable = 0;
        int readOnly = 0;
        int none = 0;
        for (int i = 0; i < 8; i++) {
            boolean canSwitch = (i & 4) != 0;
            boolean canPush = (i & 2) != 0;
            boolean hasReceiver = (i & 1) != 0;
            int outlet = KeyActionProbes.outletOf(canSwitch, canPush, hasReceiver);
            if (outlet == IPlatformProbe.NAVI_CAST_SWITCHABLE) {
                switchable++;
            } else if (outlet == IPlatformProbe.NAVI_CAST_READ_ONLY) {
                readOnly++;
            } else {
                none++;
                assertEquals("只有三样全无才落到 NONE", 0, i);
            }
        }
        assertEquals("能开关的四种组合全部落到 SWITCHABLE", 4, switchable);
        assertEquals("其余三种组合都是只读", 3, readOnly);
        assertEquals("只有全无那一格是 NONE", 1, none);
    }
}
