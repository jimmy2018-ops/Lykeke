package com.lykeke.launcher.amap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 高德 HUD 数据桥（差距表 #84）：把广播 extras 变成结构化对象，<b>纯函数</b>。
 *
 * <p><b>为什么要有这一层</b>：{@code AmapBridge} 原来把「从 Bundle 取值」与「解包」写在一起，
 * 而 {@code Bundle} 在 JVM 单测里是空实现桩（{@code unitTests.returnDefaultValues = true}
 * 只会返回 0 / null），于是整条解析链一条断言都写不出来，只能靠真机上跑一遍看看有没有崩。
 * 现在取值与解包拆成两段：
 * <ul>
 *   <li>{@code AmapBridge} 只负责把 {@code Bundle} 拍平成 {@code Map<String,Object>}
 *       （{@link #fromBundleValues(Map)} 那一侧由它调用）；</li>
 *   <li>本类只认 {@code Map} / {@code Object} / {@code byte[]} / {@code String}，
 *       <b>零 android import</b>，因此可以直接在桌面 JVM 上喂数据打分。</li>
 * </ul>
 *
 * <p><b>字段名一个都不许编</b>：下面所有 {@code KEY_*} 都来自本工程已经用过的 key
 * （{@code AmapBridge} 的 TMC / 车道 / 引导三段，见各自 javadoc）。高德真实广播里
 * 除此之外还有什么，未在真机验证过 —— 没验证的东西不进来。
 *
 * <p><b>两个 handler</b>：
 * <ul>
 *   <li>{@link #handleTmc(Object)} —— 路况段载荷（四形态容错），输出等级整数序列；</li>
 *   <li>{@link #handleDriveWay(Object)} —— 车道载荷（JSON 串 / 原始字节对 / 三个并列 extra），
 *       输出车道数 + 各车道类型与状态。</li>
 * </ul>
 */
public final class AmapHudBridge {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    // ---------------- TMC（路况段） ----------------

    /** 路况段载荷的 extra 名（与 {@code AmapBridge.EXTRA_TMC_SEGMENT} 同值，唯一口径在那里）。 */
    public static final String KEY_TMC_SEGMENT = "EXTRA_TMC_SEGMENT";
    /** 单条广播最多接受的路况段数，超出截断（与 {@code AmapBridge.MAX_TMC_SEGMENTS} 同值）。 */
    public static final int MAX_TMC_SEGMENTS = 64;

    // ---------------- 车道 ----------------

    /** 车道载荷的 extra 名（JSON 串或原始字节对）。 */
    public static final String KEY_DRIVE_WAY = "EXTRA_DRIVE_WAY";
    /** 车道数。 */
    public static final String KEY_LANE_COUNT = "lane_count";
    /** 各车道类型 / 动作图标代码。 */
    public static final String KEY_LANE_TYPES = "lane_types";
    /** 各车道推荐状态。 */
    public static final String KEY_LANE_STATUS = "lane_status";

    /** 车道 JSON 里的总车道数（两种写法都出现过）。 */
    public static final String KEY_DRIVE_WAY_SIZE = "drive_way_size";
    /** 车道 JSON 里的车道数（旧写法）。 */
    public static final String KEY_DRIVE_WAY_NUMBER = "drive_way_number";
    /** 车道 JSON 里的正向图标数组。 */
    public static final String KEY_LANE_BACK_ICON = "drive_way_lane_back_icon";
    /** 车道 JSON 里的反向图标数组。 */
    public static final String KEY_LANE_FRONT_ICON = "drive_way_lane_front_icon";

    /** 单个车道原始字节的步长：每车道 2 字节（type + status）。 */
    private static final int LANE_STRIDE = 2;

    private AmapHudBridge() {
    }

    // ================================================================ 结构化结果

    /**
     * 车道的结构化结果（不可变）。
     *
     * <p>三个数组长度恒等于 {@link #count}，调用方不必再取 {@code min}。
     */
    public static final class Lanes {
        /** 车道数；恒大于 0（0 表示「这条广播没有车道信息」，此时由调用方返回 null）。 */
        public final int count;
        /** 各车道类型 / 动作图标代码。 */
        public final int[] types;
        /** 各车道推荐状态（1 推荐 / 0 普通）。 */
        public final int[] status;

        Lanes(int count, int[] types, int[] status) {
            this.count = count;
            this.types = types;
            this.status = status;
        }

        /** 车道载荷是否没有内容。 */
        public static boolean isEmpty(Lanes lanes) {
            return lanes == null || lanes.count <= 0;
        }

        @Override
        public String toString() {
            return "Lanes{count=" + count + '}';
        }
    }

    // ================================================================ handleTmc

    /**
     * 解一条路况段载荷（{@link #handleTmc(Object)} 的 Map 入口）。
     *
     * @param extras 广播 extras 快照，可为 null
     * @return 等级序列；extras 里没有该 key、或解不出数字时返回 null
     */
    public static int[] handleTmc(Map<String, Object> extras) {
        if (extras == null || !extras.containsKey(KEY_TMC_SEGMENT)) {
            return null;
        }
        return handleTmc(extras.get(KEY_TMC_SEGMENT));
    }

    /**
     * 解一条路况段载荷。
     *
     * <p>四种形态都认，因为真实广播到底发哪种没在真机上核过：
     * {@code int[]} / {@code byte[]}（按无符号字节展开）/
     * 以 {@code [} 开头的 JSON 数组串 / 其它分隔串（逗号、竖线、空格都当分隔符）。
     *
     * <p>段值<b>原样透传</b>，不在这里钳制等级：等级语义属于 {@code hud/Tmc}，
     * 本类只做语法解析。
     *
     * @param raw extra 里的原始值，可为 null
     * @return 等级序列，长度不超过 {@link #MAX_TMC_SEGMENTS}；解不出时返回 null
     */
    public static int[] handleTmc(Object raw) {
        int[] levels = null;
        if (raw instanceof int[]) {
            levels = (int[]) raw;
        } else if (raw instanceof byte[]) {
            levels = tmcFromBytes((byte[]) raw);
        } else if (raw instanceof String) {
            levels = fromText((String) raw);
        }
        if (levels == null || levels.length == 0) {
            return null;
        }
        return truncate(levels);
    }

    // ================================================================ handleDriveWay

    /**
     * 解一条车道载荷（{@link #handleDriveWay(Object)} 的 Map 入口）。
     *
     * <p>三种来源按优先级判：
     * <ol>
     *   <li>{@code lane_count} 存在 → 配 {@code lane_types} / {@code lane_status} 两个并列数组；</li>
     *   <li>{@code EXTRA_DRIVE_WAY} 是 JSON 串 → 走 {@code drive_way_*} 那套字段；</li>
     *   <li>{@code EXTRA_DRIVE_WAY} 是原始字节 → 每车道 2 字节。</li>
     * </ol>
     *
     * @param extras 广播 extras 快照，可为 null
     * @return 车道结构；没有车道信息时返回 null
     */
    public static Lanes handleDriveWay(Map<String, Object> extras) {
        if (extras == null) {
            return null;
        }
        if (extras.containsKey(KEY_LANE_COUNT)) {
            return fromLaneArrays(extras);
        }
        if (!extras.containsKey(KEY_DRIVE_WAY)) {
            return null;
        }
        return handleDriveWay(extras.get(KEY_DRIVE_WAY));
    }

    /**
     * 解一条车道载荷。
     *
     * @param raw {@code EXTRA_DRIVE_WAY} 的原始值：{@code byte[]} / {@code String}，其余形态忽略
     * @return 车道结构；解不出时返回 null
     */
    public static Lanes handleDriveWay(Object raw) {
        if (raw instanceof byte[]) {
            return fromBytes((byte[]) raw);
        }
        if (raw instanceof String) {
            return fromJson((String) raw);
        }
        return null;
    }

    /** {@code lane_count} + {@code lane_types} + {@code lane_status} 三个并列 extra。 */
    private static Lanes fromLaneArrays(Map<String, Object> extras) {
        int count = intOf(extras.get(KEY_LANE_COUNT), 0);
        if (count <= 0) {
            return null;
        }
        int[] types = toIntArray(extras.get(KEY_LANE_TYPES), count);
        int[] status = toIntArray(extras.get(KEY_LANE_STATUS), count);
        return new Lanes(count, types, status);
    }

    /**
     * 原始字节形态：每车道 2 字节（type + status）。
     *
     * @param bytes 原始载荷；{@code null}、空、或不足 2 字节时返回 null
     */
    public static Lanes fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length < LANE_STRIDE) {
            return null;
        }
        // 先当文本试一次：有些固件把 JSON 塞进 byte[] 里发
        String text = new String(bytes, UTF8).trim();
        if (isJsonObject(text)) {
            return fromJson(text);
        }
        int count = bytes.length / LANE_STRIDE;
        int[] types = new int[count];
        int[] status = new int[count];
        for (int i = 0; i < count; i++) {
            types[i] = bytes[i * LANE_STRIDE] & 0xFF;
            status[i] = bytes[i * LANE_STRIDE + 1] & 0xFF;
        }
        return new Lanes(count, types, status);
    }

    /**
     * JSON 形态：{@code drive_way_size} / {@code drive_way_number} / 图标数组长度三选一定车道数。
     *
     * <p>车道数为 0 但有图标数组时用数组长度兜底 —— 真实载荷里两者不一定同时出现。
     *
     * @param json JSON 串；null、空、不是 JSON 对象、或车道数为 0 时返回 null
     */
    public static Lanes fromJson(String json) {
        if (json == null) {
            return null;
        }
        String text = json.trim();
        if (!isJsonObject(text)) {
            return null;
        }
        try {
            JsonObject root = new JsonParser().parse(text).getAsJsonObject();
            int count = intOf(jsonInt(root, KEY_DRIVE_WAY_SIZE), 0);
            if (count <= 0) {
                count = intOf(jsonInt(root, KEY_DRIVE_WAY_NUMBER), 0);
            }
            JsonArray back = jsonArray(root, KEY_LANE_BACK_ICON);
            JsonArray front = jsonArray(root, KEY_LANE_FRONT_ICON);
            if (count <= 0 && back != null) {
                count = back.size();
            }
            if (count <= 0) {
                return null;
            }
            return new Lanes(count, toIntArray(back, count), toIntArray(front, count));
        } catch (RuntimeException e) {
            // 脏 JSON 只影响这一条广播，不能让它把整条分发链带崩
            return null;
        }
    }

    // ================================================================ 内部工具

    /** TMC 的字节形态：每字节一个整数（无符号），与车道「每 2 字节一条」不是一回事。 */
    private static int[] tmcFromBytes(byte[] bytes) {
        if (bytes.length == 0) {
            return null;
        }
        int[] out = new int[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            out[i] = bytes[i] & 0xFF;
        }
        return out;
    }

    private static int[] fromText(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.charAt(0) == '[') {
            return fromJsonArray(trimmed);
        }
        return fromDelimited(trimmed);
    }

    private static int[] fromJsonArray(String json) {
        try {
            JsonArray array = new JsonParser().parse(json).getAsJsonArray();
            int[] out = new int[array.size()];
            for (int i = 0; i < out.length; i++) {
                JsonElement el = array.get(i);
                out[i] = el.isJsonPrimitive() ? el.getAsInt() : 0;
            }
            return out.length > 0 ? out : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 非 JSON 的字符串按非数字字符切分，逗号 / 竖线 / 空格均可。 */
    private static int[] fromDelimited(String text) {
        String[] parts = text.split("[^0-9-]+");
        int[] buf = new int[parts.length];
        int size = 0;
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            try {
                buf[size++] = Integer.parseInt(part);
            } catch (NumberFormatException ignored) {
                // 单个片段不是整数就当它不存在，不因为一格脏值丢掉整条序列
            }
        }
        if (size == 0) {
            return null;
        }
        int[] out = new int[size];
        System.arraycopy(buf, 0, out, 0, size);
        return out;
    }

    private static int[] truncate(int[] levels) {
        if (levels.length <= MAX_TMC_SEGMENTS) {
            return levels;
        }
        int[] cut = new int[MAX_TMC_SEGMENTS];
        System.arraycopy(levels, 0, cut, 0, MAX_TMC_SEGMENTS);
        return cut;
    }

    private static boolean isJsonObject(String text) {
        return text != null && !text.isEmpty() && text.charAt(0) == 123;
    }

    /** 任意形态取整：数字直接用，字符串按十进制解，解不出返回默认值。 */
    private static int intOf(Object value, int defValue) {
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

    private static Integer jsonInt(JsonObject root, String key) {
        if (!root.has(key)) {
            return null;
        }
        try {
            JsonElement el = root.get(key);
            return el != null && el.isJsonPrimitive() ? el.getAsInt() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JsonArray jsonArray(JsonObject root, String key) {
        if (!root.has(key)) {
            return null;
        }
        try {
            JsonElement el = root.get(key);
            return el != null && el.isJsonArray() ? el.getAsJsonArray() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 任意形态 → 定长 int 数组：数组取前 {@code length} 个，标量 / null 填充 0。 */
    private static int[] toIntArray(Object value, int length) {
        int[] out = new int[Math.max(0, length)];
        if (value instanceof int[]) {
            int[] src = (int[]) value;
            System.arraycopy(src, 0, out, 0, Math.min(src.length, out.length));
            return out;
        }
        if (value instanceof JsonArray) {
            return toIntArray((JsonArray) value, length);
        }
        return out;
    }

    private static int[] toIntArray(JsonArray array, int length) {
        int[] out = new int[Math.max(0, length)];
        if (array == null) {
            return out;
        }
        int size = Math.min(array.size(), out.length);
        for (int i = 0; i < size; i++) {
            JsonElement el = array.get(i);
            out[i] = el != null && el.isJsonPrimitive() ? el.getAsInt() : 0;
        }
        return out;
    }

    /**
     * 把「键 → 值」快照包成只读 Map（便于调用方在给自己一份稳定视图）。
     *
     * @param values 原始视图，可为 null
     * @return 只读副本；入参为 null 时返回空表
     */
    public static Map<String, Object> snapshot(Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<String, Object>(values));
    }
}
