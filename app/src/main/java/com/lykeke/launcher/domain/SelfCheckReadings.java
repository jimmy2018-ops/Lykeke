package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 环境自检读数（domain 层，不可变值对象，<b>零 Android import</b>，可 JVM 单测）。
 *
 * <p><b>它解决的问题</b>：车机自检页（{@code probe/SelfCheckActivity}）只在 debug 源集里，
 * release 包根本没有那一页；而车主报故障时打出来的诊断包里，也从来不带「这台车的
 * 环境到底长什么样」。结果就是维护者拿到包，还得再问一遍「什么系统、什么屏、签的哪个名」。
 * 本类把那些读数收成一个纯 Java 对象，由 {@code data/SelfCheckSource} 装配、
 * {@code data/DiagnosticExporter} 写进包里。
 *
 * <p><b>红线（写在这里，改的时候照它复核）</b>：
 * <ul>
 *   <li><b>不含经纬度、不含海拔数值</b>：定位只报三态（可用 / 未授权 / 无读数）；</li>
 *   <li><b>不含 SSID、不含 IP</b>：网络只报「通不通 + 什么接入方式」；</li>
 *   <li><b>不含车架号、不含账号、不含口令</b>：本类所有字段都是环境读数，
 *       由 {@link #toText()} 输出的每一行都不可能出现这些值；</li>
 *   <li><b>不做外联</b>：本类是纯数据，一个网络 API 都没有（装配在 data 层，只读系统状态）。</li>
 * </ul>
 *
 * <p><b>为什么字段全是字符串</b>：读不到就是 {@link #UNKNOWN}。若用 {@code int} / {@code long}，
 * 「取不到」只能借 {@code -1} 一类的哨兵值，界面上就会显示成「-1 MB」——
 * 那是在撒谎说读到了一个数。字符串让「没读到」这件事本身可表达。
 *
 * <p><b>为什么文本用中文键名</b>：诊断包是给车主和维护者看的，
 * {@code 屏幕像素宽=1024} 比 {@code screen_w_px=1024} 少一次翻译。
 */
public final class SelfCheckReadings {

    /** 取不到时统一写这个（与 {@link DiagnosticPackage.Identity#UNKNOWN} 同一个字面量）。 */
    public static final String UNKNOWN = "unknown";

    /** 定位三态：能用。 */
    public static final String LOCATION_AVAILABLE = "可用";

    /** 定位三态：能用但没授权。 */
    public static final String LOCATION_DENIED = "未授权";

    /** 定位三态：授权了但没读到（或本机没有定位服务）。 */
    public static final String LOCATION_NO_READING = "无读数";

    private final String platformName;
    private final String systemVersion;
    private final String sdkInt;
    private final String deviceModel;
    private final String screenWidthPx;
    private final String screenHeightPx;
    private final String densityDpi;
    private final String screenWidthDp;
    private final String screenHeightDp;
    private final String signatureState;
    private final String platformSigned;
    private final String privilegedAvailable;
    private final String storageFree;
    private final String storageTotal;
    private final String heapLimit;
    private final String heapUsed;
    private final String networkConnected;
    private final String networkType;
    private final String castDevices;
    private final String locationState;
    private final String buildFingerprint;

    private SelfCheckReadings(Builder builder) {
        this.platformName = text(builder.platformName);
        this.systemVersion = text(builder.systemVersion);
        this.sdkInt = text(builder.sdkInt);
        this.deviceModel = text(builder.deviceModel);
        this.screenWidthPx = text(builder.screenWidthPx);
        this.screenHeightPx = text(builder.screenHeightPx);
        this.densityDpi = text(builder.densityDpi);
        this.screenWidthDp = text(builder.screenWidthDp);
        this.screenHeightDp = text(builder.screenHeightDp);
        this.signatureState = text(builder.signatureState);
        this.platformSigned = text(builder.platformSigned);
        this.privilegedAvailable = text(builder.privilegedAvailable);
        this.storageFree = text(builder.storageFree);
        this.storageTotal = text(builder.storageTotal);
        this.heapLimit = text(builder.heapLimit);
        this.heapUsed = text(builder.heapUsed);
        this.networkConnected = text(builder.networkConnected);
        this.networkType = text(builder.networkType);
        this.castDevices = text(builder.castDevices);
        this.locationState = locationOf(builder.locationState);
        this.buildFingerprint = text(builder.buildFingerprint);
    }

    // ---------------- 字段读取 ----------------

    /** 平台类型显示名（如「CS11 安卓车机」）；识别不到是 {@link #UNKNOWN}。 */
    public String platformName() {
        return platformName;
    }

    /** 系统版本串（如 {@code 4.4.2}）。 */
    public String systemVersion() {
        return systemVersion;
    }

    /** SDK 号（如 {@code 19}）。 */
    public String sdkInt() {
        return sdkInt;
    }

    /** 机型（{@code Build.MODEL} 一类的只读属性）。 */
    public String deviceModel() {
        return deviceModel;
    }

    /** 屏幕像素宽。 */
    public String screenWidthPx() {
        return screenWidthPx;
    }

    /** 屏幕像素高。 */
    public String screenHeightPx() {
        return screenHeightPx;
    }

    /** 屏幕密度（dpi）。 */
    public String densityDpi() {
        return densityDpi;
    }

    /** 屏幕逻辑宽（dp）。 */
    public String screenWidthDp() {
        return screenWidthDp;
    }

    /** 屏幕逻辑高（dp）。 */
    public String screenHeightDp() {
        return screenHeightDp;
    }

    /** 签名状态的人话（是否读得到证书）。 */
    public String signatureState() {
        return signatureState;
    }

    /** 是否平台签名（「是」/「否」/ {@link #UNKNOWN}）。 */
    public String platformSigned() {
        return platformSigned;
    }

    /** 关键特权是否可用的人话（几条 signature 级权限的授予结论）。 */
    public String privilegedAvailable() {
        return privilegedAvailable;
    }

    /** 内部存储可用容量（人话 MB）。 */
    public String storageFree() {
        return storageFree;
    }

    /** 内部存储总容量（人话 MB）。 */
    public String storageTotal() {
        return storageTotal;
    }

    /** 可分配堆上限（人话 MB）。 */
    public String heapLimit() {
        return heapLimit;
    }

    /** 已用堆（人话 MB）。 */
    public String heapUsed() {
        return heapUsed;
    }

    /** 网络是否连通（「是」/「否」/ {@link #UNKNOWN}）。 */
    public String networkConnected() {
        return networkConnected;
    }

    /** 接入方式（WIFI / 以太网 / 无 / {@link #UNKNOWN}）。 */
    public String networkType() {
        return networkType;
    }

    /** 投屏发现到的设备数量（或「不可用」）。 */
    public String castDevices() {
        return castDevices;
    }

    /** 定位三态之一。 */
    public String locationState() {
        return locationState;
    }

    /**
     * 系统构建指纹（{@code Build.FINGERPRINT} 那一串）。
     *
     * <p><b>为什么不写「系统版本」就够了</b>：同一台车机刷不同固件、同一版本号打不同补丁，
     * 系统版本串（如 {@code 4.4.2}）完全一样，行为却可能不同——指纹里带
     * {@code build id / incremental}，才是「这台车到底跑的哪一版固件」的答案。
     */
    public String buildFingerprint() {
        return buildFingerprint;
    }

    // ---------------- 文本输出 ----------------

    /** 一行「键=值」的固定顺序表；顺序改了就要同步改单测与文档。 */
    private static final String[] KEYS = {
            "平台类型",
            "系统版本",
            "SDK号",
            "机型",
            "屏幕像素宽",
            "屏幕像素高",
            "屏幕密度dpi",
            "屏幕宽dp",
            "屏幕高dp",
            "签名状态",
            "平台签名",
            "关键特权",
            "存储可用",
            "存储总量",
            "堆上限",
            "堆已用",
            "网络连通",
            "网络类型",
            "投屏设备数",
            "定位状态",
            "构建指纹",
    };

    /**
     * 输出「键=值」逐行文本。
     *
     * <p><b>字段顺序固定</b>（见 {@link #KEYS}）：诊断包会被维护者用 diff 对比两份，
     * 顺序稳定才能一眼看出哪一行变了。
     *
     * <p><b>行尾一律 {@code \n}</b>（包括最后一行），编辑器与 {@code diff} 都不会
     * 因为缺最后一行的换行而报「no newline at end of file」。
     *
     * @return 逐行文本，永不为 null（最坏是本类 21 行全 {@code unknown}）
     */
    public String toText() {
        StringBuilder sb = new StringBuilder(384);
        sb.append("# 环境自检（不含定位坐标、不含车架号、不含账号）\n");
        List<String> values = values();
        for (int i = 0; i < KEYS.length && i < values.size(); i++) {
            sb.append(KEYS[i]).append('=').append(values.get(i)).append('\n');
        }
        return sb.toString();
    }

    /** 与 {@link #KEYS} 一一对应的取值表（顺序即输出顺序）。 */
    private List<String> values() {
        List<String> list = new ArrayList<String>(KEYS.length);
        list.add(platformName);
        list.add(systemVersion);
        list.add(sdkInt);
        list.add(deviceModel);
        list.add(screenWidthPx);
        list.add(screenHeightPx);
        list.add(densityDpi);
        list.add(screenWidthDp);
        list.add(screenHeightDp);
        list.add(signatureState);
        list.add(platformSigned);
        list.add(privilegedAvailable);
        list.add(storageFree);
        list.add(storageTotal);
        list.add(heapLimit);
        list.add(heapUsed);
        list.add(networkConnected);
        list.add(networkType);
        list.add(castDevices);
        list.add(locationState);
        list.add(buildFingerprint);
        return Collections.unmodifiableList(list);
    }

    /**
     * 空读数：全部字段 {@link #UNKNOWN}，定位是「无读数」。
     *
     * <p>打包时若装配整块失败，仍能落一份说得清的条目，而不是让整包失败。
     *
     * @return 全 unknown 的读数，永不为 null
     */
    public static SelfCheckReadings empty() {
        return new Builder().build();
    }

    /** {@code null} / 空白一律折成 {@link #UNKNOWN}。 */
    private static String text(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? UNKNOWN : trimmed;
    }

    /** 定位只认三态；别的一律折成「无读数」（宁可说没读到，也不报一个像坐标的东西）。 */
    private static String locationOf(String value) {
        if (LOCATION_AVAILABLE.equals(value)) {
            return LOCATION_AVAILABLE;
        }
        if (LOCATION_DENIED.equals(value)) {
            return LOCATION_DENIED;
        }
        return LOCATION_NO_READING;
    }

    // ---------------- 构造 ----------------

    /** 构造器：每个 setter 都只是存一个字符串，取不到的留 null 即可（会折成 unknown）。 */
    public static final class Builder {

        private String platformName;
        private String systemVersion;
        private String sdkInt;
        private String deviceModel;
        private String screenWidthPx;
        private String screenHeightPx;
        private String densityDpi;
        private String screenWidthDp;
        private String screenHeightDp;
        private String signatureState;
        private String platformSigned;
        private String privilegedAvailable;
        private String storageFree;
        private String storageTotal;
        private String heapLimit;
        private String heapUsed;
        private String networkConnected;
        private String networkType;
        private String castDevices;
        private String locationState;
        private String buildFingerprint;

        public Builder platformName(String value) {
            this.platformName = value;
            return this;
        }

        public Builder systemVersion(String value) {
            this.systemVersion = value;
            return this;
        }

        public Builder sdkInt(String value) {
            this.sdkInt = value;
            return this;
        }

        public Builder deviceModel(String value) {
            this.deviceModel = value;
            return this;
        }

        public Builder screenWidthPx(String value) {
            this.screenWidthPx = value;
            return this;
        }

        public Builder screenHeightPx(String value) {
            this.screenHeightPx = value;
            return this;
        }

        public Builder densityDpi(String value) {
            this.densityDpi = value;
            return this;
        }

        public Builder screenWidthDp(String value) {
            this.screenWidthDp = value;
            return this;
        }

        public Builder screenHeightDp(String value) {
            this.screenHeightDp = value;
            return this;
        }

        public Builder signatureState(String value) {
            this.signatureState = value;
            return this;
        }

        public Builder platformSigned(String value) {
            this.platformSigned = value;
            return this;
        }

        public Builder privilegedAvailable(String value) {
            this.privilegedAvailable = value;
            return this;
        }

        public Builder storageFree(String value) {
            this.storageFree = value;
            return this;
        }

        public Builder storageTotal(String value) {
            this.storageTotal = value;
            return this;
        }

        public Builder heapLimit(String value) {
            this.heapLimit = value;
            return this;
        }

        public Builder heapUsed(String value) {
            this.heapUsed = value;
            return this;
        }

        public Builder networkConnected(String value) {
            this.networkConnected = value;
            return this;
        }

        public Builder networkType(String value) {
            this.networkType = value;
            return this;
        }

        public Builder castDevices(String value) {
            this.castDevices = value;
            return this;
        }

        public Builder locationState(String value) {
            this.locationState = value;
            return this;
        }

        public Builder buildFingerprint(String value) {
            this.buildFingerprint = value;
            return this;
        }

        public SelfCheckReadings build() {
            return new SelfCheckReadings(this);
        }
    }
}
