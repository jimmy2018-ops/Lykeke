package com.lykeke.launcher.domain;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 方控码值诊断的纯文本格式化（业务领域层，零 android import）。
 *
 * <p>本类只回答「这个码值该显示成什么」：键名、厂商码标注、相对时间、空闲提示、
 * 剪贴板正文。不碰 View、不读存储、不判版本、不做 IO，因此可在 JVM 上直接单测。
 *
 * <p>键名来源分三级，结果永远非空：
 * <ol>
 *   <li>注入的 {@link NameResolver}（生产环境走 {@code KeyEvent.keyCodeToString}）；</li>
 *   <li>反射成功但返回 null（厂商自定义码在 AOSP 上就是这样）→ 内置标准键名表；</li>
 *   <li>仍然没有 → {@code KEYCODE_<n>}。</li>
 * </ol>
 *
 * <p>为什么反射而不是 {@code import android.view.KeyEvent}：本类要被 JVM 单测直接跑。
 * import 框架类后，单测读到的只是桩实现的返回值；反射把这条依赖收在一处，
 * 失败时静默降级到内置键名表。键码常量因此按 AOSP 公开值写字面量。
 */
public final class KeyCodeFormatter {

    /** 空闲提示阈值：距上一次按键超过这个时长就提示「可能被系统接管」。全工程唯一来源。 */
    public static final int IDLE_TIMEOUT_MS = 10_000;

    public static final int MAX_RECORDS = 20;

    /**
     * 触发方式位（与 {@code keys/KeyGestureGate.MODE_*} 同值）。
     *
     * <p>domain 层不 import {@code keys} 包（那是业务层），位值按公开约定写字面量，
     * 与 {@code GlobalKeyPolicy} 里那套「键码按 AOSP 公开值写字面量」同一口径。
     */
    public static final int TRIGGER_SINGLE = 1;
    public static final int TRIGGER_DOUBLE = 1 << 1;
    public static final int TRIGGER_LONG = 1 << 2;

    /** 厂商自定义码下界：200087 / 200088 / 200231 / 400001 均不小于此值。 */
    public static final int VENDOR_CODE_BASE = 200_000;

    /** 厂商码标注文案。 */
    public static final String VENDOR_TAG = "厂商自定义码";

    /** 空闲提示文案：明说「可能被系统接管」，否则用户会以为功能坏了。 */
    public static final String IDLE_HINT = "已 10 秒未收到按键，该键可能被系统接管";

    /** 剪贴板正文首行，方便开发者一眼认出反馈内容。 */
    public static final String CLIPBOARD_HEADER = "方控码值诊断（keyCode / 键名 / 偏移 / 映射）";

    /** 一条记录都没有时的剪贴板正文。 */
    public static final String CLIPBOARD_EMPTY = "方控码值诊断：还没有抓到按键";

    /** 键名解析接缝：生产实现走 KeyEvent，单测注入假实现。 */
    public interface NameResolver {
        String nameOf(int keyCode);
    }

    // ---- 导航键码（AOSP 公开常量值）：这些键要放行给 Dialog，否则无触摸屏车机按不到按钮 ----
    private static final int KEY_BACK = 4;
    private static final int KEY_HOME = 3;
    private static final int KEY_DPAD_UP = 19;
    private static final int KEY_DPAD_DOWN = 20;
    private static final int KEY_DPAD_LEFT = 21;
    private static final int KEY_DPAD_RIGHT = 22;
    private static final int KEY_DPAD_CENTER = 23;
    private static final int KEY_TAB = 61;
    private static final int KEY_ENTER = 66;
    private static final int KEY_MENU = 82;
    private static final int KEY_ESCAPE = 111;
    private static final int KEY_NUMPAD_ENTER = 160;

    private static final Set<Integer> NAVIGATION_KEYS = createNavigationKeys();

    /** 常用键名兜底表：反射不可用（或厂商 ROM 返回 null）时仍能显示人话键名。 */
    private static final Map<Integer, String> STANDARD_NAMES = createStandardNames();

    /**
     * 动作 ID → 展示名，<b>下标即方控映射表的动作常量值</b>（0~9）。
     *
     * 编号已烧掉。数组原地留空而不是整体前移——前移一格的后果是所有配成 9 的键
     * 都会显示成别的名字，那是静默错位。空位由 {@link #mappingLabel(int)} 兜成
     * 「未知」，不给退役编号编一个「熄屏」的名字，免得诊断页又把一个不存在的功能说出来。
     */
    private static final String[] ACTION_LABELS = {
            "无", "静音", "下一曲", "上一曲", "360 环视",
            "回主页", "语音助手", "驾驶模式", null, "导航投屏"
    };

    private final NameResolver resolver;

    /** 生产构造：键名走 KeyEvent.keyCodeToString，失败回落内置表。 */
    public KeyCodeFormatter() {
        this(null);
    }

    /** 便于单测替换键名解析。传 null 等同默认实现。 */
    public KeyCodeFormatter(NameResolver resolver) {
        this.resolver = resolver != null ? resolver : reflectResolver();
    }

    /**
     * keyCode → 显示名。
     *
     * @param keyCode 物理按键键码，任意 int
     * @return 永不为 null、永不为空；厂商码固定 {@code KEYCODE_<n>}
     */
    public String displayName(int keyCode) {
        if (keyCode >= VENDOR_CODE_BASE) {
            return numericName(keyCode);
        }
        String name = resolver == null ? null : trimToNull(resolver.nameOf(keyCode));
        if (name == null) {
            name = STANDARD_NAMES.get(Integer.valueOf(keyCode));
        }
        return name != null ? name : numericName(keyCode);
    }

    /**
     * 厂商自定义码标注。
     *
     * @return 不小于 {@link #VENDOR_CODE_BASE} 时返回「厂商自定义码」，否则 null
     */
    public String vendorTag(int keyCode) {
        return keyCode >= VENDOR_CODE_BASE ? VENDOR_TAG : null;
    }

    /**
     * 距页面打开的相对时间文本。
     *
     * @param sinceOpenMs 毫秒，负数按 0 处理
     * @return 形如 {@code "12.4s"}，不会返回 null
     */
    public String elapsedLabel(long sinceOpenMs) {
        long safe = sinceOpenMs < 0L ? 0L : sinceOpenMs;
        return String.format(Locale.US, "%.1fs", safe / 1000.0d);
    }

    /**
     * 空闲提示判定：未到阈值返回 null，到点返回提示文案（只提示，不退出页面）。
     *
     * @param sinceLastKeyMs 距上一次按键的毫秒数
     */
    public String idleHint(long sinceLastKeyMs) {
        return sinceLastKeyMs >= IDLE_TIMEOUT_MS ? IDLE_HINT : null;
    }

    /**
     * 映射动作 ID → 展示名。
     *
     * <p>越界与退役空位（8）一律显示「未知(n)」：那两处都没有可信的名字，
     * 编一个出来只会让人以为这个动作还能配。
     */
    public String mappingLabel(int actionId) {
        if (actionId >= 0 && actionId < ACTION_LABELS.length) {
            String label = ACTION_LABELS[actionId];
            if (label != null) {
                return label;
            }
        }
        return "未知(" + actionId + ")";
    }

    /**
     * 导航类按键：记录但不消费。
     *
     * <p>诊断页要能长时间停在原地观察，所以业务键（媒体 / 音量 / 厂商码）只记录不派发；
     * 但方向键 / 确认键 / 返回键必须放行，否则无触摸屏车机上「复制」「清空」按不到。
     */
    public boolean isNavigationKey(int keyCode) {
        return NAVIGATION_KEYS.contains(Integer.valueOf(keyCode));
    }

    /** 单行记录文本：{@code 87  KEYCODE_MEDIA_NEXT  +1.2s  映射：下一曲}。 */
    public String recordLine(int keyCode, long elapsedMs, int actionId) {
        StringBuilder sb = new StringBuilder(48);
        sb.append(keyCode).append("  ").append(displayName(keyCode));
        String tag = vendorTag(keyCode);
        if (tag != null) {
            sb.append("  ").append(tag);
        }
        sb.append("  +").append(elapsedLabel(elapsedMs));
        sb.append("  映射：").append(mappingLabel(actionId));
        return sb.toString();
    }

    /**
     * 剪贴板正文：首行说明 + 最多 {@link #MAX_RECORDS} 行记录，一行一条。
     *
     * @param lines 已排好序（最新在前）的记录行
     */
    public String toClipboardText(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return CLIPBOARD_EMPTY;
        }
        int count = Math.min(lines.size(), MAX_RECORDS);
        StringBuilder sb = new StringBuilder(64 + count * 40);
        sb.append(CLIPBOARD_HEADER);
        for (int i = 0; i < count; i++) {
            sb.append('\n').append(lines.get(i));
        }
        return sb.toString();
    }

    /**
     *
     * <p><b>为什么要在诊断页补这一行</b>：分档之后「按一下」到「执行动作」之间多了
     * 一个时间窗口，用户与质检都看不到中间发生了什么。没有这一行，出问题时只能猜
     * 「是没收到按下、还是收到了但判成了双击」。所以记录里要同时有：
     * 这一下是<b>按下还是松开</b>、这个键<b>配了哪几档</b>、此刻<b>判成了什么</b>。
     *
     * <p>全部是整数与短字符串，不含任何车辆信息 / 账号 / 定位。
     *
     * <p><b>前缀沿用老记录格式</b>（{@code 码值  键名  厂商标注  +偏移}）：诊断页的
     * 「厂商自定义码」标注、剪贴板正文与既有单测都认这几段，改顺序会让它们一起失效。
     * 新信息只追加在末尾。
     *
     * @param keyCode  键码
     * @param down     true 表示按下
     * @param elapsedMs 相对页面打开的偏移
     * @param actionId 单击档的动作号（沿用既有记录口径）
     * @param modes    这个键配了哪几档（位掩码），0 表示一档都没配
     * @param decision 截至此刻的判定结果人话名；空串表示「还在等窗口」
     * @return 一行文本，永不为 null
     */
    public String gestureRecordLine(int keyCode, boolean down, long elapsedMs, int actionId,
                                    int modes, String decision) {
        StringBuilder sb = new StringBuilder(recordLine(keyCode, elapsedMs, actionId));
        sb.append("  ").append(down ? "按下" : "松开");
        sb.append("  触发：").append(triggerLabel(modes));
        sb.append("  判定：").append(decision == null || decision.isEmpty() ? "待定" : decision);
        return sb.toString();
    }

    /**
     * 触发方式位掩码 → 人话（「单击」「单击+双击」「未配置」）。
     *
     * <p>位名只在这里写一次：诊断页、剪贴板、映射页都读它，避免三处各写一份中文。
     *
     * @param modes 位掩码，取值见 {@code KeyGestureGate.MODE_*}
     * @return 永不为 null、永不为空
     */
    public String triggerLabel(int modes) {
        String single = (modes & TRIGGER_SINGLE) != 0 ? "单击" : "";
        String doubleTap = (modes & TRIGGER_DOUBLE) != 0 ? "双击" : "";
        String longPress = (modes & TRIGGER_LONG) != 0 ? "长按" : "";
        String joined = joinNonEmpty(single, doubleTap, longPress);
        return joined.isEmpty() ? "未配置" : joined;
    }

    private static String joinNonEmpty(String first, String second, String third) {
        StringBuilder sb = new StringBuilder(12);
        appendPart(sb, first);
        appendPart(sb, second);
        appendPart(sb, third);
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (part == null || part.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('+');
        }
        sb.append(part);
    }

    // ---------------- 内部 ----------------

    private static String numericName(int keyCode) {
        return "KEYCODE_" + keyCode;
    }

    private static String trimToNull(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 反射拿 {@code KeyEvent.keyCodeToString}；任何 Throwable 一律降级，不影响诊断页。 */
    private static NameResolver reflectResolver() {
        try {
            Method toName = Class.forName("android.view.KeyEvent").getMethod("keyCodeToString", int.class);
            return new NameResolver() {
                @Override
                public String nameOf(int keyCode) {
                    try {
                        Object name = toName.invoke(null, Integer.valueOf(keyCode));
                        return name instanceof String ? (String) name : null;
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            };
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Set<Integer> createNavigationKeys() {
        Set<Integer> keys = new HashSet<Integer>();
        int[] codes = {KEY_BACK, KEY_HOME, KEY_DPAD_UP, KEY_DPAD_DOWN, KEY_DPAD_LEFT,
                KEY_DPAD_RIGHT, KEY_DPAD_CENTER, KEY_TAB, KEY_ENTER, KEY_MENU, KEY_ESCAPE,
                KEY_NUMPAD_ENTER};
        for (int code : codes) {
            keys.add(Integer.valueOf(code));
        }
        return keys;
    }

    private static Map<Integer, String> createStandardNames() {
        Map<Integer, String> map = new HashMap<Integer, String>();
        put(map, KEY_BACK, "KEYCODE_BACK");
        put(map, KEY_HOME, "KEYCODE_HOME");
        put(map, KEY_DPAD_UP, "KEYCODE_DPAD_UP");
        put(map, KEY_DPAD_DOWN, "KEYCODE_DPAD_DOWN");
        put(map, KEY_DPAD_LEFT, "KEYCODE_DPAD_LEFT");
        put(map, KEY_DPAD_RIGHT, "KEYCODE_DPAD_RIGHT");
        put(map, KEY_DPAD_CENTER, "KEYCODE_DPAD_CENTER");
        put(map, KEY_ENTER, "KEYCODE_ENTER");
        put(map, KEY_MENU, "KEYCODE_MENU");
        put(map, 24, "KEYCODE_VOLUME_UP");
        put(map, 25, "KEYCODE_VOLUME_DOWN");
        put(map, 26, "KEYCODE_POWER");
        put(map, 27, "KEYCODE_CAMERA");
        put(map, 79, "KEYCODE_HEADSETHOOK");
        put(map, 84, "KEYCODE_SEARCH");
        put(map, 85, "KEYCODE_MEDIA_PLAY_PAUSE");
        put(map, 86, "KEYCODE_MEDIA_STOP");
        put(map, 87, "KEYCODE_MEDIA_NEXT");
        put(map, 88, "KEYCODE_MEDIA_PREVIOUS");
        put(map, 89, "KEYCODE_MEDIA_REWIND");
        put(map, 90, "KEYCODE_MEDIA_FAST_FORWARD");
        put(map, 91, "KEYCODE_MUTE");
        put(map, 164, "KEYCODE_VOLUME_MUTE");
        put(map, 219, "KEYCODE_ASSIST");
        put(map, 231, "KEYCODE_VOICE_ASSIST");
        put(map, 240, "KEYCODE_VOICE_ASSIST");
        return map;
    }

    private static void put(Map<Integer, String> map, int keyCode, String name) {
        map.put(Integer.valueOf(keyCode), name);
    }
}
