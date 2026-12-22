package com.lykeke.launcher.navi;

import java.util.Map;

/**
 * 高德车机版「信号灯广播」→ {@link TrafficLight} 的纯函数解包（零 android import）。
 *
 * <p><b>这些字段名与码值一个都不是编的</b>：取自高德车机版标准广播的公开报文记录
 * （{@code AUTONAVI_STANDARD_BROADCAST_SEND}，{@code KEY_TYPE = 60073} 即 {@code 0xEAA9}，
 * 携带 {@code trafficLightStatus} / {@code redLightCountDownSeconds} /
 * {@code greenLightLastSecond} / {@code waitRound} / {@code dir}）；实测红灯包
 * {@code status=1, countdown=14}、绿灯包 {@code status=4}。协议号与灯色码的复核出处见
 * 已存档的接口实读记录。
 *
 * <p><b>为什么不解析 {@code lightsData}</b>：那是第三方补丁的巡航数组格式（灯色 0/1/2、
 * 另有 {@code dir} 方向编码），不是高德官方广播，本机也没有实测包。同理，<b>黄灯没有实测码值
 * 就不映射</b>——少画一档胜过拿猜的码值去点亮。</p>
 *
 * <p><b>为什么把解包放在 Map 上</b>：{@code Bundle} 在 JVM 单测里是返回默认值的空桩，
 * 解包若留在取值的类里，这条协议就一条断言都写不出来。取值归
 * {@code navi/AmapTrafficLightSource}，解包归本类。
 */
public final class AmapTrafficLightParser {

    /** 信号灯广播的 {@code KEY_TYPE}（0xEAA9 = 60073）。 */
    public static final int KEY_TYPE_TRAFFIC_LIGHT = 60073;

    /** 广播类型 extra（与高德其它帧共用同一个 key）。 */
    public static final String KEY_KEY_TYPE = "KEY_TYPE";
    /** 灯态码值：实测 1 = 红、4 = 绿。 */
    public static final String KEY_STATUS = "trafficLightStatus";
    /** 读秒秒数；<b>实测绿灯包也会带这个字段</b>，所以要连灯色一起读。 */
    public static final String KEY_RED_COUNTDOWN = "redLightCountDownSeconds";
    /** 绿灯剩余秒数；更新规则未核实，因此只收下不用它反推总时长。 */
    public static final String KEY_GREEN_LAST_SECOND = "greenLightLastSecond";
    /** 清空灯态（高德离开路口时发）。 */
    public static final String KEY_CLEAR = "clearLights";
    /** 清空灯态的第二种写法。 */
    public static final String KEY_CLEAR_ALT = "EXTRA_CLEAR_LIGHTS";

    /** 红灯码值（实测）。 */
    public static final int STATUS_RED = 1;
    /** 绿灯码值（实测）。 */
    public static final int STATUS_GREEN = 4;

    private AmapTrafficLightParser() {
    }

    /**
     * 解一帧信号灯广播。
     *
     * @param extras 广播 extras 快照，可为 null
     * @return 灯态；不是信号灯帧、灯色判不出、秒数无效、或这一帧要求清空时返回 null
     */
    public static TrafficLight parse(Map<String, Object> extras) {
        if (extras == null || !isTrafficLightFrame(extras)) {
            return null;
        }
        if (isClear(extras)) {
            return null;
        }
        TrafficLight.Lamp lamp = lampOf(intOf(extras.get(KEY_STATUS), 0));
        if (lamp == TrafficLight.Lamp.UNKNOWN) {
            return null;
        }
        int seconds = intOf(extras.get(KEY_RED_COUNTDOWN), 0);
        TrafficLight light = new TrafficLight(lamp, seconds, totalOf(lamp, extras, seconds));
        return light.isDrawable() ? light : null;
    }

    /** 这一帧是不是信号灯广播（{@code KEY_TYPE} 实测只有 60073 一种形态）。 */
    public static boolean isTrafficLightFrame(Map<String, Object> extras) {
        return extras != null && intOf(extras.get(KEY_KEY_TYPE), 0) == KEY_TYPE_TRAFFIC_LIGHT;
    }

    /** 这一帧是否要求把灯态清掉。 */
    public static boolean isClear(Map<String, Object> extras) {
        return extras != null
                && (boolOf(extras.get(KEY_CLEAR)) || boolOf(extras.get(KEY_CLEAR_ALT)));
    }

    /**
     * 灯态码值 → 灯色。只认实测到的两个码值，其余一律 {@link TrafficLight.Lamp#UNKNOWN}。
     *
     * @param status 广播里的 {@code trafficLightStatus}
     * @return 灯色；未知码值返回 UNKNOWN（视图不画）
     */
    public static TrafficLight.Lamp lampOf(int status) {
        if (status == STATUS_RED) {
            return TrafficLight.Lamp.RED;
        }
        if (status == STATUS_GREEN) {
            return TrafficLight.Lamp.GREEN;
        }
        return TrafficLight.Lamp.UNKNOWN;
    }

    /**
     * 本轮读秒总长。
     *
     * <p>高德这一帧<b>不携带总时长</b>：{@code redLightCountDownSeconds} 是「还剩几秒」，
     * {@code greenLightLastSecond} 是绿灯侧的另一组读数、更新规则还没核实。因此总长只能
     * 取「本帧剩余秒数」当分母——这恰好让圆环在只有一条读数时按满环呈现，
     * 不假装自己知道配时周期。真有信号源给出总长时（{@link TrafficLight} 的构造入参），
     * 分母就换成它，本方法不需要改。
     */
    private static int totalOf(TrafficLight.Lamp lamp, Map<String, Object> extras, int seconds) {
        if (lamp == TrafficLight.Lamp.GREEN) {
            int green = intOf(extras.get(KEY_GREEN_LAST_SECOND), 0);
            return green > 0 ? Math.max(green, seconds) : seconds;
        }
        return seconds;
    }

    /** 任意形态取整：数字直接用，字符串按十进制解，解不出返回默认值。 */
    static int intOf(Object value, int defValue) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return defValue;
            }
        }
        return defValue;
    }

    /** 任意形态取布尔：布尔直接用，数字按非 0，字符串按 {@code "true"}。 */
    static boolean boolOf(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        if (value instanceof String) {
            return "true".equalsIgnoreCase(((String) value).trim());
        }
        return false;
    }
}
