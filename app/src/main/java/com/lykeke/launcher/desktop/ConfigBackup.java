package com.lykeke.launcher.desktop;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：用户要「出问题时能导出一份配置、报个码给你复现」。
 * 所以这里做的是<b>本地</b>那一半：把一个 JSON 文件写出来、读回来，
 * 并给这份 JSON 算一个 8 位短码供人工核对。<b>不做云端预设</b>——那要服务端，
 * 与「离线优先」冲突。
 *
 * <p><b>只装桌面配置</b>：卡片清单 / 顺序 / 每行几张、Dock 槽位、壁纸选择、日夜档、
 * 各页开关。这些都是 {@code ISettingsStore} 里的键值，本类按<b>白名单</b>挑，
 * 不从闪存里全量 dump——那会把云盘凭据一类的东西一起导出去。
 *
 * <p><b>不写任何账号 / 定位 / 车架号</b>：白名单里一个 {@code cloud_*}、
 * 一个坐标、一个 VIN 相关键都没有；{@link #isSafeKey} 再兜一道，
 * 命中敏感前缀的键即使被人加进白名单也导不出去。
 *
 * <p><b>版本不匹配就报错，不覆盖</b>：{@link #parse} 只接受
 * {@link #FORMAT_VERSION} 完全相等的文件，其它一律返回失败原因。半截忽略会造成
 * 「导进来一半、另一半还是旧的」这种最难排查的状态。
 *
 * <p><b>短码是什么、不是什么</b>：SHA-256 前 8 位大写十六进制。
 * 它<b>只用于人工核对「两份配置是不是同一份」</b>，不是签名、不是校验和、
 * 更不能拿来防篡改。导入时<b>不校验</b>它——一份被手改过的配置只要版本对、结构对，
 * 照样导得进去（排障时这正是我们想要的能力）。
 *
 * <p>不碰 View、不碰文件、不碰 SharedPreferences：IO 在 {@link ConfigBackupFiles}。
 */
public final class ConfigBackup {

    /** 格式版本：结构一改就必须 +1，旧文件随之被明确拒绝。 */
    static final int FORMAT_VERSION = 1;

    /** 短码长度。 */
    static final int SHARE_CODE_LENGTH = 8;

    /** 导出文件名的前缀（文件名带时间戳，多次导出不互相覆盖）。 */
    static final String FILE_PREFIX = "desktop-config-";

    /** 导出文件的扩展名。 */
    static final String FILE_SUFFIX = ".json";

    /** 版本字段名。 */
    static final String KEY_VERSION = "version";

    /** 短码字段名（导出时写进去，导入时不校验）。 */
    static final String KEY_SHARE_CODE = "shareCode";

    /** 配置正文的字段名。 */
    static final String KEY_SETTINGS = "settings";

    /**
     * 可导出键的白名单。
     *
     * <p><b>为什么是白名单而不是黑名单</b>：黑名单漏一个新键就等于悄悄导出了它。
     * 白名单漏一个新键只是「这份备份少一项」，代价反过来——排障靠的是「够用」，
     * 不是「全量」。
     *
     * <p>分三组只为可读：卡片版式 / 底栏与壁纸 / 页面开关。
     */
    private static final String[] KEYS_LAYOUT = {
            "desktop_tile_columns",
            "launcher_mode",
            "default_launcher_mode",
    };

    private static final String[] KEYS_DOCK_LOOK = {
            "nav_bar_slots",
            "nav_bar_height_tier",
            "dock_app_slots",
            "launcher_dock_apps",
            "desktop_shortcuts",
            "wallpaper_kind",
            "wallpaper_index",
            "wallpaper_video_path",
            "wallpaper_custom_path",
            "wallpaper_dim_enabled",
            "wallpaper_dim_alpha",
            "theme_palette_index",
            "blur_enabled",
            "daynight_day_hour",
            "daynight_day_minute",
            "daynight_night_hour",
            "daynight_night_minute",
            "daynight_schedule_mode",
            "daynight_last_mode",
            "screen_brightness_percent",
    };

    private static final String[] KEYS_APP = {
            "camera360_auto_trigger_enabled",
            "camera360_open_on_d",
            "camera360_close_on_np",
            "camera360_open_on_radar",
            "camera360_trigger_delay_ms",
            "camera360_open_on_turn_signal",
            "hvac_blowing_mode",
            "hvac_park_exit_policy",
            "drive_mode_enabled",
            "tire_obd_address",
            "tire_thresholds",
            "tire_unit",
            "float_ball_enabled",
            "float_ball_smart_hide",
            "pet_enabled",
            "lan_transfer_enabled",
            "car_model_tier",
    };

    /**
     * 敏感键前缀：即便被误加进白名单也导不出去。
     *
     * <p>云盘凭据与厂商接口文档是最要紧的两类；安装标识与安全模式计数属工程记账，
     * 导出它们只会让「这份配置是什么」更难说清。
     */
    private static final String[] BLOCKED_PREFIXES = {
            "cloud_",
            "music_library_",
            "safety_",
            "update.",
            "keepalive_",
            "diagnostic_install_id",
    };

    private ConfigBackup() {
    }

    /** 全部可导出键（白名单展开，按组顺序；只读副本）。 */
    static List<String> whitelistedKeys() {
        List<String> out = new ArrayList<String>();
        Collections.addAll(out, KEYS_LAYOUT);
        Collections.addAll(out, KEYS_DOCK_LOOK);
        Collections.addAll(out, KEYS_APP);
        return out;
    }

    /**
     * 这个键能不能导出去。
     *
     * <p>两条同时成立才算：① 在白名单里；② 没命中敏感前缀。
     *
     * @param key 键名
     * @return true 表示可导出
     */
    static boolean isSafeKey(String key) {
        if (key == null || key.trim().isEmpty() || isBlocked(key)) {
            return false;
        }
        for (String allowed : whitelistedKeys()) {
            if (allowed.equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** 命中敏感前缀即判不安全（白名单也压不住它，理由见字段处注释）。 */
    private static boolean isBlocked(String key) {
        for (String prefix : BLOCKED_PREFIXES) {
            if (key.startsWith(prefix) || prefix.equals(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把「键 → 值」序列化成一个 JSON 串。
     *
     * <p><b>键按字典序排</b>：同一份配置无论读的顺序如何，导出的字节都一样，
     * 短码因此稳定（同输入同码）。不排序的话 {@code HashMap} 的遍历顺序一变，
     * 内容完全相同也算出两个码，人工核对立刻失真。
     *
     * @param settings 键值表（值转成字符串存）；null 视为空
     * @return JSON 串，永不为 null
     */
    static String serialize(Map<String, String> settings) {
        TreeMap<String, String> sorted = new TreeMap<String, String>();
        if (settings != null) {
            for (Map.Entry<String, String> entry : settings.entrySet()) {
                if (isSafeKey(entry.getKey()) && entry.getValue() != null) {
                    sorted.put(entry.getKey(), entry.getValue());
                }
            }
        }
        JsonObject body = new JsonObject();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            body.addProperty(entry.getKey(), entry.getValue());
        }
        JsonObject root = new JsonObject();
        root.addProperty(KEY_VERSION, FORMAT_VERSION);
        root.addProperty(KEY_SHARE_CODE, shareCodeOf(sorted));
        root.add(KEY_SETTINGS, body);
        return new Gson().toJson(root);
    }

    /**
     * 解析一份导出文件。
     *
     * <p><b>版本不等就拒绝</b>：不尝试猜测旧格式，不半截导入。
     *
     * @param json 文件正文
     * @return 结果；成功时 {@link Result#settings()} 是键值表（值都是字符串）
     */
    static Result parse(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Result.failure(Reason.EMPTY_FILE);
        }
        JsonObject root;
        try {
            JsonElement parsed = new JsonParser().parse(json);
            if (parsed == null || !parsed.isJsonObject()) {
                return Result.failure(Reason.NOT_A_CONFIG_FILE);
            }
            root = parsed.getAsJsonObject();
        } catch (JsonSyntaxException e) {
            return Result.failure(Reason.NOT_A_CONFIG_FILE);
        } catch (RuntimeException e) {
            return Result.failure(Reason.NOT_A_CONFIG_FILE);
        }
        Reason versionFailure = versionFailureOf(root);
        if (versionFailure != null) {
            return Result.failure(versionFailure);
        }
        return Result.success(readSettings(root));
    }

    /**
     * 版本判定：缺字段 / 不是数字 / 不相等都要有各自的原因。
     *
     * @param root 已确认是对象的根
     * @return 失败原因；版本正确时返回 null
     */
    private static Reason versionFailureOf(JsonObject root) {
        JsonElement version = root.get(KEY_VERSION);
        if (version == null || !version.isJsonPrimitive()) {
            return Reason.NO_VERSION;
        }
        int value;
        try {
            value = version.getAsInt();
        } catch (RuntimeException e) {
            return Reason.NO_VERSION;
        }
        if (value == FORMAT_VERSION) {
            return null;
        }
        return value > FORMAT_VERSION ? Reason.VERSION_TOO_NEW : Reason.VERSION_TOO_OLD;
    }

    /** 读回配置正文：只收白名单里、且值确实是字符串的项。 */
    private static Map<String, String> readSettings(JsonObject root) {
        TreeMap<String, String> out = new TreeMap<String, String>();
        JsonElement body = root.get(KEY_SETTINGS);
        if (body == null || !body.isJsonObject()) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : body.getAsJsonObject().entrySet()) {
            JsonElement value = entry.getValue();
            if (value == null || !value.isJsonPrimitive()) {
                continue;
            }
            if (isSafeKey(entry.getKey())) {
                out.put(entry.getKey(), value.getAsString());
            }
        }
        return out;
    }

    /**
     * 8 位短码：SHA-256 前 8 位的大写十六进制。
     *
     * <p><b>为什么取前 8 位</b>：人工核对要在电话里念得出来。8 位十六进制有 32 位熵，
     * 两份不同配置撞码的概率约 1/43 亿——对「核对是不是同一份」这件事足够，
     * 对「防篡改」远远不够（那是签名的事，本功能不做）。
     *
     * @param settings 键值表（按字典序排过的那一份）
     * @return 8 位大写十六进制
     */
    static String shareCodeOf(Map<String, String> settings) {
        return shareCodeOf(canonicalText(settings));
    }

    /**
     * 8 位短码：对一段文本算 SHA-256 前 8 位。
     *
     * @param text 参与计算的正规化文本
     * @return 8 位大写十六进制；算法缺席时返回空串（绝不编一个假码）
     */
    static String shareCodeOf(String text) {
        byte[] digest = sha256(text == null ? "" : text);
        if (digest == null || digest.length < 4) {
            return "";
        }
        StringBuilder out = new StringBuilder(SHARE_CODE_LENGTH);
        for (int i = 0; i < 4; i++) {
            out.append(String.format(Locale.US, "%02X", digest[i] & 0xFF));
        }
        return out.toString();
    }

    /**
     * 参与短码计算的正规化文本：键按字典序、每行 {@code key=value}。
     *
     * <p><b>为什么不用 JSON 原文</b>：JSON 里多一个空格短码就变，那会把「同一份配置」
     * 判成两份。正规化文本只保留键与值，格式化差异一律不计。
     *
     * @param settings 键值表
     * @return 正规化文本；null 视为空串
     */
    static String canonicalText(Map<String, String> settings) {
        if (settings == null || settings.isEmpty()) {
            return "";
        }
        TreeMap<String, String> sorted = new TreeMap<String, String>(settings);
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || !isSafeKey(entry.getKey())) {
                continue;
            }
            out.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        return out.toString();
    }

    /**
     * SHA-256 摘要。
     *
     * <p>{@code MessageDigest} 是 JDK / Android 都有的平台 API（API 1 起），
     * 不引第三方库。取不到（某些裁剪固件没有这个算法）时返回 null，由调用方给空码。
     *
     * @param text UTF-8 正文
     * @return 32 字节摘要；算法不可用时 null
     */
    private static byte[] sha256(String text) {
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
            return digest.digest(text.getBytes(java.nio.charset.Charset.forName("UTF-8")));
        } catch (java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }

    /** 导出文件名：前缀 + 时间戳 + 扩展名（重复导出不互相覆盖）。 */
    static String fileNameOf(long nowMs) {
        return FILE_PREFIX + nowMs + FILE_SUFFIX;
    }

    /** 导入失败的几档原因。 */
    public enum Reason {

        /** 文件是空的 / 只有空白。 */
        EMPTY_FILE(0),

        /** 读得到内容，但不是本功能认的 JSON 结构。 */
        NOT_A_CONFIG_FILE(1),

        /** 缺版本字段，或版本字段不是数字。 */
        NO_VERSION(2),

        /** 文件版本比本机老：结构已经变了，导进来会缺项。 */
        VERSION_TOO_OLD(3),

        /** 文件版本比本机新：本机还不认识那些字段。 */
        VERSION_TOO_NEW(4),

        /** 写盘 / 读盘失败（IO 层回报）。 */
        IO_FAILED(5),

        /** 文件不存在（导入时用户选错了路径）。 */
        NOT_FOUND(6),

        /** 版本对、结构对，但一个可导出的键都没有。 */
        NO_SETTINGS(7);

        private final int code;

        Reason(int code) {
            this.code = code;
        }

        /** 稳定编号（落日志用，不落盘）。 */
        int code() {
            return code;
        }
    }

    /** 解析结果：成功带键值表，失败带原因。 */
    public static final class Result {

        private final Map<String, String> settings;
        private final Reason reason;

        private Result(Map<String, String> settings, Reason reason) {
            this.settings = settings;
            this.reason = reason;
        }

        public static Result success(Map<String, String> settings) {
            return new Result(settings, null);
        }

        public static Result failure(Reason reason) {
            return new Result(null, reason);
        }

        /** 是否成功。 */
        public boolean ok() {
            return reason == null;
        }

        /** 失败原因；成功时为 null。 */
        public Reason reason() {
            return reason;
        }

        /** 键值表；失败时是空表（调用方不该据此写入）。 */
        public Map<String, String> settings() {
            return settings == null
                    ? new TreeMap<String, String>()
                    : new TreeMap<String, String>(settings);
        }
    }
}
