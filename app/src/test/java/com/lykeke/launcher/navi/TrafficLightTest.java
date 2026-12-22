package com.lykeke.launcher.navi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p>钉四件事，全部能在桌面 JVM 上跑（{@code Bundle} 在这套单测里是空桩，所以解包一律
 * 喂 {@code Map}）：
 * <ol>
 *   <li>{@link TrafficLight#progressPercent(int, int)} 的边界：除零、负数、越界、四舍五入；</li>
 *   <li>{@link TrafficLightSource#shouldShow(TrafficLightSource)} 的四条前置条件；</li>
 *   <li>{@link AmapTrafficLightParser} 的解包：实测码值 1 红 / 4 绿、清空帧、脏数据；</li>
 *   <li>「无信号不占位」的判据链：{@code isReady() == false} 时 {@code current()} 必为 null。</li>
 * </ol>
 */
public class TrafficLightTest {

    // ---------------- 进度纯函数 ----------------

    @Test
    public void progressIsHalfWhenRemainingIsHalfOfTotal() {
        assertEquals(50, TrafficLight.progressPercent(15, 30));
        assertEquals(100, TrafficLight.progressPercent(30, 30));
        assertEquals(0, TrafficLight.progressPercent(0, 30));
    }

    @Test
    public void progressTreatsMissingTotalAsFullRing() {
        // 总长取不到（<=0）时不能画出空环：满环 + 读秒数字仍然是有用信息
        assertEquals(100, TrafficLight.progressPercent(14, 0));
        assertEquals(100, TrafficLight.progressPercent(14, -3));
    }

    @Test
    public void progressIsClampedToZeroThroughHundred() {
        // 剩余秒数大于总长（配时被改短了，或两帧错位）时不许出现 >100 的扫过角
        assertEquals(100, TrafficLight.progressPercent(40, 30));
        assertEquals(0, TrafficLight.progressPercent(-5, 30));
    }

    @Test
    public void progressRoundsInsteadOfTruncating() {
        // 29/30 = 96.67%：截断会算成 96，四舍五入才是 97；两位读秒的圆环差一格看得出来
        assertEquals(97, TrafficLight.progressPercent(29, 30));
        // 1/30 = 3.33%：四舍五入到 3；同时钉住「不向上取整成 4」
        assertEquals(3, TrafficLight.progressPercent(1, 30));
    }

    // ---------------- 快照本体 ----------------

    @Test
    public void unknownLampIsNotDrawable() {
        TrafficLight light = new TrafficLight(TrafficLight.Lamp.UNKNOWN, 14, 30);
        assertFalse(light.isDrawable());
    }

    @Test
    public void zeroSecondsIsNotDrawable() {
        // 读秒归零那一瞬间高德仍可能连发一帧：画出来就是一个 0，等于留空壳
        assertFalse(new TrafficLight(TrafficLight.Lamp.RED, 0, 30).isDrawable());
        assertTrue(new TrafficLight(TrafficLight.Lamp.RED, 1, 30).isDrawable());
    }

    @Test
    public void secondsAreClampedToSaneRange() {
        TrafficLight light = new TrafficLight(TrafficLight.Lamp.RED, 5000, -9);
        assertEquals(TrafficLight.MAX_SECONDS, light.remainingSeconds());
        assertEquals(0, light.totalSeconds());
    }

    @Test
    public void nullLampNormalisesToUnknown() {
        assertEquals(TrafficLight.Lamp.UNKNOWN, new TrafficLight(null, 5, 10).lamp());
    }

    // ---------------- shouldShow：无信号不占位 ----------------

    @Test
    public void unavailableSourceNeverShows() {
        assertFalse(TrafficLightSource.shouldShow(TrafficLightSource.UNAVAILABLE));
        assertFalse(TrafficLightSource.UNAVAILABLE.isReady());
        assertNull(TrafficLightSource.UNAVAILABLE.current());
    }

    @Test
    public void nullSourceNeverShows() {
        assertFalse(TrafficLightSource.shouldShow(null));
    }

    @Test
    public void readyButNullLightDoesNotShow() {
        assertFalse(TrafficLightSource.shouldShow(source(true, null)));
    }

    @Test
    public void notReadyDoesNotShowEvenWhenLightExists() {
        // 源自报未就绪时，即便手上还留着一份快照也不许显示
        assertFalse(TrafficLightSource.shouldShow(
                source(false, new TrafficLight(TrafficLight.Lamp.RED, 14, 30))));
    }

    @Test
    public void readyWithDrawableLightShows() {
        assertTrue(TrafficLightSource.shouldShow(
                source(true, new TrafficLight(TrafficLight.Lamp.GREEN, 12, 30))));
    }

    @Test
    public void readyWithZeroSecondsDoesNotShow() {
        assertFalse(TrafficLightSource.shouldShow(
                source(true, new TrafficLight(TrafficLight.Lamp.GREEN, 0, 30))));
    }

    // ---------------- 高德解包 ----------------

    @Test
    public void parsesMeasuredRedFrame() {
        TrafficLight light = AmapTrafficLightParser.parse(frame(1, 14));
        assertTrue("实测红灯包必须解析出来", light != null);
        assertEquals(TrafficLight.Lamp.RED, light.lamp());
        assertEquals(14, light.remainingSeconds());
    }

    @Test
    public void parsesMeasuredGreenFrame() {
        // 实测绿灯包同样带 redLightCountDownSeconds=30，灯色必须按 status=4 判
        TrafficLight light = AmapTrafficLightParser.parse(frame(4, 30));
        assertTrue(light != null);
        assertEquals(TrafficLight.Lamp.GREEN, light.lamp());
        assertEquals(30, light.remainingSeconds());
    }

    @Test
    public void statusCodesOutsideMeasuredSetYieldNothing() {
        // 黄灯没有实测码值：不猜，直接不显示（宁可不画，也不拿猜的码值点亮）
        assertNull(AmapTrafficLightParser.parse(frame(2, 9)));
        assertNull(AmapTrafficLightParser.parse(frame(0, 9)));
        assertNull(AmapTrafficLightParser.parse(frame(-1, 9)));
        assertEquals(TrafficLight.Lamp.UNKNOWN, AmapTrafficLightParser.lampOf(2));
    }

    @Test
    public void zeroCountdownFrameYieldsNothing() {
        assertNull(AmapTrafficLightParser.parse(frame(1, 0)));
    }

    @Test
    public void clearFrameClearsTheLight() {
        Map<String, Object> extras = frame(1, 14);
        extras.put(AmapTrafficLightParser.KEY_CLEAR, Boolean.TRUE);
        assertNull("clearLights=true 必须把灯态清掉", AmapTrafficLightParser.parse(extras));

        Map<String, Object> alt = frame(1, 14);
        alt.put(AmapTrafficLightParser.KEY_CLEAR_ALT, 1);
        assertNull("EXTRA_CLEAR_LIGHTS 是同一件事的另一种写法", AmapTrafficLightParser.parse(alt));
    }

    @Test
    public void otherBroadcastFramesAreIgnored() {
        // 引导帧（KEY_TYPE 10001）带同名 key 也不能被当成信号灯帧
        Map<String, Object> guide = frame(1, 14);
        guide.put(AmapTrafficLightParser.KEY_KEY_TYPE, 10001);
        assertFalse(AmapTrafficLightParser.isTrafficLightFrame(guide));
        assertNull(AmapTrafficLightParser.parse(guide));
        assertNull(AmapTrafficLightParser.parse(null));
        assertFalse(AmapTrafficLightParser.isTrafficLightFrame(null));
    }

    @Test
    public void stringTypedExtrasStillResolve() {
        // Bundle 里 extra 的装箱类型不一定稳定：字符串形态同样要解得出来
        Map<String, Object> extras = new HashMap<String, Object>();
        extras.put(AmapTrafficLightParser.KEY_KEY_TYPE, "60073");
        extras.put(AmapTrafficLightParser.KEY_STATUS, "1");
        extras.put(AmapTrafficLightParser.KEY_RED_COUNTDOWN, "14");
        TrafficLight light = AmapTrafficLightParser.parse(extras);
        assertTrue(light != null);
        assertEquals(14, light.remainingSeconds());
    }

    @Test
    public void trafficLightKeyTypeMatchesMeasuredProtocolNumber() {
        // 0xEAA9 = 60073：反编译常量与实测报文同一个协议号，改了这条就两头都对不上
        assertEquals(0xEAA9, AmapTrafficLightParser.KEY_TYPE_TRAFFIC_LIGHT);
        assertEquals(60073, AmapTrafficLightParser.KEY_TYPE_TRAFFIC_LIGHT);
    }

    // ---------------- 工具 ----------------

    /** 一帧实测形态的信号灯广播（KEY_TYPE 60073 + 状态 + 读秒）。 */
    private static Map<String, Object> frame(int status, int countdown) {
        Map<String, Object> extras = new HashMap<String, Object>();
        extras.put(AmapTrafficLightParser.KEY_KEY_TYPE,
                AmapTrafficLightParser.KEY_TYPE_TRAFFIC_LIGHT);
        extras.put(AmapTrafficLightParser.KEY_STATUS, status);
        extras.put(AmapTrafficLightParser.KEY_RED_COUNTDOWN, countdown);
        return extras;
    }

    /** 一支可控的假信号源。 */
    private static TrafficLightSource source(final boolean ready, final TrafficLight light) {
        return new TrafficLightSource() {
            @Override
            public boolean isReady() {
                return ready;
            }

            @Override
            public TrafficLight current() {
                return ready ? light : null;
            }

            @Override
            public void addListener(Listener listener) {
            }

            @Override
            public void removeListener(Listener listener) {
            }
        };
    }
}
