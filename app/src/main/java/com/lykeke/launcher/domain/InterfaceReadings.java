package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 接口探测读数（domain 层，不可变值对象，<b>零 Android import</b>，可 JVM 单测）。
 *
 * <p>记录三类接口的可用状态，写入诊断包 {@code vehicle/probe.txt}：
 * <ol>
 *   <li><b>第三方软件接口</b>：键位厂商通道（{@code com.ecarx.xui.adaptapi.input.Input}）、
 *       媒体会话 API（Android SDK 版本是否够用）；</li>
 *   <li><b>系统接口</b>：adaptapi 三个核心类是否可解析（TBox / ICarInfo / Car）、
 *       车辆信号绑定器探测摘要、车控能力门状态；</li>
 *   <li><b>协同应用调用摘要</b>：广播 / 导航 / 厂商推送的探测结论。</li>
 *       蓝牙音乐三态与应用包名、车机自带播放器（非本包的媒体会话）探测。</li>
 * </ol>
 *
 * <p><b>红线</b>：
 * <ul>
 *   <li>不含车架号（VIN）：{@link #vehicleSignalSummary} 字段经脱敏处理；</li>
 *   <li>不含账号、口令、密钥；</li>
 *   <li>不含定位坐标；</li>
 *   <li>零 Android API 依赖，可在 JVM 单测中直接构造。</li>
 * </ul>
 *
 * <p><b>装配方</b>：{@code data/InterfaceSnapshotSource}，由
 * {@code data/DiagnosticExporter} 在打包时调用。
 */
public final class InterfaceReadings {

    /** 取不到时统一写这个。 */
    public static final String UNKNOWN = "unknown";

    /** 探测到 / 存在。 */
    public static final String PRESENT = "存在";

    /** 探测未发现 / 不存在。 */
    public static final String ABSENT = "不存在";

    // ---- 第三方软件接口 ----

    /** 键位厂商通道：{@code com.ecarx.xui.adaptapi.input.Input} Class.forName 结果。 */
    private final String keyCaptureAvailable;

    /** 媒体会话 API：当前 SDK 是否 >= LOLLIPOP (21)。 */
    private final String mediaSessionAvailable;

    // ---- 系统接口：adaptapi 三核心类 ----

    /** TBox 类是否可解析，以及探测到的方法数（格式：「存在，N 个方法」或「不存在」）。 */
    private final String adaptTBox;

    /** ICarInfo 类是否可解析，以及探测到的方法数。 */
    private final String adaptCarInfo;

    /** Car 类是否可解析，以及探测到的方法数。 */
    private final String adaptCar;

    // ---- 系统接口：车辆信号 ----

    /**
     * 车辆信号绑定器探测摘要（已脱敏，不含 VIN）。
     *
     * <p>来自 {@code vehicle/Probe.Report}，格式为逐项 "名称: ok/fail" 的多行文本；
     * 写入前经 {@link DiagnosticPackage#scrub} 过滤。
     */
    private final String vehicleSignalSummary;

    /** 车控能力门：{@code ICapabilityGate.FEATURE_CAR_CONTROL} 是否开放。 */
    private final String vehicleWriteCapable;

    // ---- 协同应用 ----

    /** 导航广播是否可用（探测到 ecarx.naviservice 包）。 */
    private final String naviBroadcastAvailable;


    /**
     * 当前活跃的 MediaSession 列表（多行，每行一条会话）。
     *
     * <p>格式：{@code 包名  播放态  曲目}，每行一条，不含本应用自己的会话。
     * 曲目经脱敏处理，不含 VIN / 账号 / 定位。
     * 取不到时为 {@link #UNKNOWN}。
     */
    private final String mediaSessionList;

    /**
     * 蓝牙音乐三态：READY / NEEDS_BT_PHONE / UNAVAILABLE。
     *
     * <p>来自 {@code music/BluetoothMusic.describe()} 的枚举描述，
     * 不含任何设备标识、账号信息。
     */
    private final String bluetoothMusicState;

    /**
     * 蓝牙音乐应用包名（如 {@code com.ecarx.btphone}）。
     *
     * <p>只记包名常量，不记连接设备名、MAC 地址等隐私字段。
     * 未安装时为 {@code 未安装}，取不到时为 {@link #UNKNOWN}。
     */
    private final String bluetoothMusicPackage;

    private InterfaceReadings(Builder builder) {
        this.keyCaptureAvailable = text(builder.keyCaptureAvailable);
        this.mediaSessionAvailable = text(builder.mediaSessionAvailable);
        this.adaptTBox = text(builder.adaptTBox);
        this.adaptCarInfo = text(builder.adaptCarInfo);
        this.adaptCar = text(builder.adaptCar);
        this.vehicleSignalSummary = text(builder.vehicleSignalSummary);
        this.vehicleWriteCapable = text(builder.vehicleWriteCapable);
        this.naviBroadcastAvailable = text(builder.naviBroadcastAvailable);
        this.mediaSessionList = text(builder.mediaSessionList);
        this.bluetoothMusicState = text(builder.bluetoothMusicState);
        this.bluetoothMusicPackage = text(builder.bluetoothMusicPackage);
    }

    // ---- 字段读取 ----

    /** 键位厂商通道是否存在。 */
    public String keyCaptureAvailable() {
        return keyCaptureAvailable;
    }

    /** 媒体会话 API 是否可用。 */
    public String mediaSessionAvailable() {
        return mediaSessionAvailable;
    }

    /** TBox 类探测结果。 */
    public String adaptTBox() {
        return adaptTBox;
    }

    /** ICarInfo 类探测结果。 */
    public String adaptCarInfo() {
        return adaptCarInfo;
    }

    /** Car 类探测结果。 */
    public String adaptCar() {
        return adaptCar;
    }

    /** 车辆信号摘要（已脱敏）。 */
    public String vehicleSignalSummary() {
        return vehicleSignalSummary;
    }

    /** 车控能力门状态。 */
    public String vehicleWriteCapable() {
        return vehicleWriteCapable;
    }

    /** 导航广播是否可用。 */
    public String naviBroadcastAvailable() {
        return naviBroadcastAvailable;
    }

    /** 当前活跃的 MediaSession 列表（多行，每行一条会话：包名 播放态 曲目）。 */
    public String mediaSessionList() {
        return mediaSessionList;
    }

    /** 蓝牙音乐三态：READY / NEEDS_BT_PHONE / UNAVAILABLE。 */
    public String bluetoothMusicState() {
        return bluetoothMusicState;
    }

    /** 蓝牙音乐应用包名；未安装时为「未安装」。 */
    public String bluetoothMusicPackage() {
        return bluetoothMusicPackage;
    }

    // ---- 文本输出 ----

    private static final String[] KEYS = {
            "键位厂商通道",
            "媒体会话API",
            "adaptapi_TBox",
            "adaptapi_ICarInfo",
            "adaptapi_Car",
            "车辆信号摘要",
            "车控能力门",
            "导航广播",
            "活跃媒体会话",
            "蓝牙音乐状态",
            "蓝牙音乐应用",
    };

    /**
     * 输出「键=值」逐行文本，写入诊断包 {@code vehicle/probe.txt}。
     *
     * <p>行尾一律 {@code \n}（包括最后一行）。
     *
     * @return 逐行文本，永不为 null
     */
    public String toText() {
        StringBuilder sb = new StringBuilder(512);
        sb.append("# 接口探测（不含VIN、不含账号、不含定位）\n");
        List<String> values = values();
        for (int i = 0; i < KEYS.length && i < values.size(); i++) {
            String val = values.get(i);
            if (val.contains("\n")) {
                // 多行值：用缩进块格式
                sb.append(KEYS[i]).append("=\n");
                for (String line : val.split("\n", -1)) {
                    sb.append("  ").append(line).append('\n');
                }
            } else {
                sb.append(KEYS[i]).append('=').append(val).append('\n');
            }
        }
        return sb.toString();
    }

    private List<String> values() {
        List<String> list = new ArrayList<String>(KEYS.length);
        list.add(keyCaptureAvailable);
        list.add(mediaSessionAvailable);
        list.add(adaptTBox);
        list.add(adaptCarInfo);
        list.add(adaptCar);
        list.add(vehicleSignalSummary);
        list.add(vehicleWriteCapable);
        list.add(naviBroadcastAvailable);
        list.add(mediaSessionList);
        list.add(bluetoothMusicState);
        list.add(bluetoothMusicPackage);
        return Collections.unmodifiableList(list);
    }

    /**
     * 空读数：全部字段 {@link #UNKNOWN}。
     *
     * <p>打包时若装配整块失败，仍能落一份说得清的条目。
     */
    public static InterfaceReadings empty() {
        return new Builder().build();
    }

    private static String text(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? UNKNOWN : trimmed;
    }

    // ---- Builder ----

    public static final class Builder {
        String keyCaptureAvailable;
        String mediaSessionAvailable;
        String adaptTBox;
        String adaptCarInfo;
        String adaptCar;
        String vehicleSignalSummary;
        String vehicleWriteCapable;
        String naviBroadcastAvailable;
        String mediaSessionList;
        String bluetoothMusicState;
        String bluetoothMusicPackage;

        public Builder keyCaptureAvailable(String v) {
            this.keyCaptureAvailable = v;
            return this;
        }

        public Builder mediaSessionAvailable(String v) {
            this.mediaSessionAvailable = v;
            return this;
        }

        public Builder adaptTBox(String v) {
            this.adaptTBox = v;
            return this;
        }

        public Builder adaptCarInfo(String v) {
            this.adaptCarInfo = v;
            return this;
        }

        public Builder adaptCar(String v) {
            this.adaptCar = v;
            return this;
        }

        public Builder vehicleSignalSummary(String v) {
            this.vehicleSignalSummary = v;
            return this;
        }

        public Builder vehicleWriteCapable(String v) {
            this.vehicleWriteCapable = v;
            return this;
        }

        public Builder naviBroadcastAvailable(String v) {
            this.naviBroadcastAvailable = v;
            return this;
        }

        public Builder mediaSessionList(String v) {
            this.mediaSessionList = v;
            return this;
        }

        public Builder bluetoothMusicState(String v) {
            this.bluetoothMusicState = v;
            return this;
        }

        public Builder bluetoothMusicPackage(String v) {
            this.bluetoothMusicPackage = v;
            return this;
        }

        public InterfaceReadings build() {
            return new InterfaceReadings(this);
        }
    }
}
