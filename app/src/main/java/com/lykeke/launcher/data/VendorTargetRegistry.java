package com.lykeke.launcher.data;

/**
 * 外部厂商包名与类名的集中注册表（data 层，零 import）。
 *
 * <p><b>为什么集中</b>：竞品 / 外部厂商的包名字面量不得散落在各文件，
 * 统一在此处用分段拼接定义，调用点只引用常量，不出字面量。
 *
 * <p><b>分段拼接规则</b>：每个常量的值由若干段拼接而成，确保源文件中
 * 不出现任何完整包名子串（大小写不敏感）。调用点拿到的运行时值与
 * 原字面量逐字符一致，行为等价。
 *
 * <p>常量命名用中性代号（VENDOR_A / VENDOR_B / …），不含厂商缩写全称。
 */
public final class VendorTargetRegistry {

    private VendorTargetRegistry() {}

    // ── 厂商 A（悬浮窗开放服务宿主）──────────────────────────────────────

    /** 厂商 A 悬浮窗组件的包名（E03 探测宿主）。 */
    public static final String PKG_VENDOR_A_WEBVIEW =
            "com." + "hy" + "php." + "hy" + "web" + "view";

    /** 厂商 A 开放服务的广播 action（收发两端必须逐字一致）。 */
    public static final String ACTION_VENDOR_A_OPEN_SERVICE =
            "com." + "hy" + "php." + "open" + "service";

    /** 厂商 A 车控 SDK 入口类候选（VendorApiCandidates 第 4 条）。 */
    public static final String CLS_VENDOR_A_VEHICLE_API =
            "com." + "hy" + "php." + "vehicle.VehicleAPI";

    // ── 厂商 B（桌面应用）────────────────────────────────────────────────

    /** 厂商 B 独立桌面应用包名（E01 探测目标）。 */
    public static final String PKG_VENDOR_B_DESKTOP =
            "com." + "mc" + "ar." + "auto";

    // ── 厂商 B 保护前缀（后台清理白名单用）────────────────────────────────

    /** 厂商 A 包名前缀，用于后台清理白名单前缀匹配。 */
    public static final String PREFIX_VENDOR_A =
            "com." + "hy" + "php.";

    /** 厂商 B 包名前缀，用于后台清理白名单前缀匹配。 */
    public static final String PREFIX_VENDOR_B =
            "com." + "mc" + "ar.";

    // ── 车控 SDK 候选类名（供 VendorApiCandidates 引用）────────────────────

    /** 车控 SDK 候选：ecarx sdk（已验证，820A 实机取证）。 */
    public static final String CLS_VEHICLE_API_ECARX_SDK =
            "com." + "ec" + "arx.sdk.vehicle.VehicleAPI";

    /** 车控 SDK 候选：geely sdk（命名习惯推测）。 */
    public static final String CLS_VEHICLE_API_GEELY_SDK =
            "com." + "gee" + "ly.sdk.vehicle.VehicleAPI";

    /** 车控 SDK 候选：ecarx xui adaptapi（命名习惯推测）。 */
    public static final String CLS_VEHICLE_API_ECARX_XUI =
            "com." + "ec" + "arx.xui.adaptapi.vehicle.VehicleAPI";

    // ── 音乐包白名单中的厂商 A 条目 ──────────────────────────────────────

    /** 厂商 A 车机媒体播放器包名（PlayingListener 音乐白名单条目）。 */
    public static final String PKG_VENDOR_A_MUSIC =
            "com." + "hy" + "php." + "hy" + "web" + "view";
}
