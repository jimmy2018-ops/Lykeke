package com.lykeke.launcher.tire;

import com.lykeke.launcher.desktop.CardStateMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ELM327 的 AT 命令与 PID 请求 / 响应解析（纯 Java，可直接 JVM 单测）。
 *
 * <p>只覆盖胎压所需的最小协议面，不做全协议栈：
 * <ol>
 *   <li>初始化：ATZ（复位）、ATE0（关回显）、ATSP0（协议自动）——见 {@link #INIT_SEQUENCE}；</li>
 *   <li>链路探针：模式 01 读 PID 05。SAE J1979 里 0105 的定义是<b>发动机冷却液温度</b>
 *       （字面 A-40 ℃），本项目只用它回答「适配器能不能跟车说话」，不显示这个值；
 *       胎压轮位与它的关系仅为「同一辆车同一条 OBD 链路」。</li>
 *   <li>胎压读数：模式 22（增强诊断）逐个轮位读 0222 / 0223 / 0224 / 0225，
 *       顺序与卡片族一致：左前 / 右前 / 左后 / 右后。</li>
 * </ol>
 *
 * <p><b>精度与量纲</b>：模式 22 的胎压 PID 不是国标强制项，各车厂字节定义不一。
 * 本类的口径是「2 字节大端、单位 kPa」，这是 ELM327 适配器与多数车厂采用的一种约定；
 * 因此解析结果一律过合理性筛（{@link #MIN_BAR} ~ {@link #MAX_BAR}），
 * 越界即判「读不到」，由编排层降级到演示态 —— <b>宁可不显示，也不编造数值</b>。
 *
 * <p>响应文本处理：ELM327 可能带回显（ATE0 前的 ATZ）、可能回
 * {@code NO DATA / UNABLE TO CONNECT / ? / BUS INIT: ...}，也可能多 ECU 多行回复。
 * 本类只做「取第一行能对上 PID 头的合法数据」，其余一律返回 null。
 */
public final class ObdCommand {

    /** 复位适配器。 */
    public static final String AT_RESET = "ATZ";

    /** 关闭回显，否则响应里混着请求原文。 */
    public static final String AT_ECHO_OFF = "ATE0";

    /** 协议自动选择，兼容 CAN / K 线车机。 */
    public static final String AT_PROTOCOL_AUTO = "ATSP0";

    /** 初始化命令序列，按顺序发送。 */
    private static final String[] INIT_SEQUENCE = {AT_RESET, AT_ECHO_OFF, AT_PROTOCOL_AUTO};

    /**
     * 链路探针 PID：模式 01 PID 05。
     *
     * <p>按 SAE J1979 该 PID 是冷却液温度；本项目只拿它探「OBD 链路通不通」。
     */
    public static final String PID_LINK_PROBE = "0105";

    /** 胎压 PID，索引即轮位（0 左前 / 1 右前 / 2 左后 / 3 右后）。 */
    private static final String[] TIRE_PIDS = {"0222", "0223", "0224", "0225"};

    /** 胎压 PIDs 的模式前缀（模式 22 的肯定响应头是 62）。 */
    private static final String MODE_ENHANCED = "02";

    /** 模式 01 的肯定响应头。 */
    private static final String MODE_CURRENT = "01";

    /** 合理胎压下限（bar），低于此值判读不到。 */
    public static final float MIN_BAR = 0.5f;

    /** 合理胎压上限（bar），高于此值判读不到。 */
    public static final float MAX_BAR = 6.0f;

    /** 胎压数据字节数：2 字节大端 kPa。 */
    private static final int PRESSURE_HEX_DIGITS = 4;

    /** 适配器/OBD 层报错关键字（原文去空白并转大写后比对）。 */
    private static final String[] ERROR_MARKERS = {
            "NODATA", "UNABLETOCONNECT", "BUSINIT", "CANERROR", "ERROR",
            "STOPPED", "NOCONNECTION", "BUFFULL", "?"
    };

    private static final String[] NO_LINES = new String[0];

    private ObdCommand() {
    }

    // ---------------- 请求 ----------------

    /** 初始化命令序列副本（调用方不得改内部数组）。 */
    public static String[] initSequence() {
        return INIT_SEQUENCE.clone();
    }

    /** 四个轮位的胎压 PID 副本，顺序即轮位顺序。 */
    public static String[] tirePids() {
        return TIRE_PIDS.clone();
    }

    /** 是否是本类支持的胎压 PID。 */
    public static boolean isTirePid(String pid) {
        return wheelOfPid(pid) >= 0;
    }

    /** PID → 轮位索引；不是胎压 PID 返回 -1。 */
    public static int wheelOfPid(String pid) {
        if (pid == null) {
            return -1;
        }
        for (int i = 0; i < TIRE_PIDS.length; i++) {
            if (TIRE_PIDS[i].equals(pid)) {
                return i;
            }
        }
        return -1;
    }

    // ---------------- 响应 ----------------

    /**
     * 响应里是否出现该 PID 的肯定回复头（模式 01 → {@code 41 xx}，模式 22 → {@code 62 xx}），
     * 且带至少一个数据字节。用于判断「车到底认不认这条 PID」。
     */
    public static boolean matchesPid(String raw, String pid) {
        String header = responseHeader(pid);
        if (header == null) {
            return false;
        }
        for (String line : cleanLines(raw)) {
            String data = dataAfter(line, header);
            if (data != null && !data.isEmpty() && isHex(data)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析某轮胎压。
     *
     * @param raw 该 PID 的原始响应（可含回显、多行、提示符 {@code >}）
     * @param pid 胎压 PID，见 {@link #tirePids()}
     * @return 单位 bar 的读数；非胎压 PID、无数据、格式不对或数值越界一律返回 null
     */
    public static Float parseTirePressureBar(String raw, String pid) {
        if (wheelOfPid(pid) < 0) {
            return null;
        }
        String header = responseHeader(pid);
        for (String line : cleanLines(raw)) {
            Float bar = pressureOf(line, header);
            if (bar != null) {
                return bar;
            }
        }
        return null;
    }

    /** 适配器是否给了建设性回复（非空，且不只是报错行）。 */
    public static boolean isAlive(String raw) {
        for (String line : cleanLines(raw)) {
            if (!isErrorLine(line)) {
                return true;
            }
        }
        return false;
    }

    /** 响应是否完全无法解读（空响应，或全部是 NO DATA / UNABLE TO CONNECT 之类的报错行）。 */
    public static boolean isError(String raw) {
        String[] lines = cleanLines(raw);
        if (lines.length == 0) {
            return true;
        }
        for (String line : lines) {
            if (!isErrorLine(line)) {
                return false;
            }
        }
        return true;
    }

    /**
     * PID 肯定响应的头，例如 {@code 0222 → 6222}、{@code 0105 → 4105}；
     * 非法 PID 或不支持的模式返回 null。
     */
    public static String responseHeader(String pid) {
        if (pid == null || pid.length() < 4 || !isHex(pid)) {
            return null;
        }
        String mode = pid.substring(0, 2);
        String rest = pid.substring(2);
        if (MODE_CURRENT.equals(mode)) {
            return "41" + rest;
        }
        if (MODE_ENHANCED.equals(mode)) {
            return "62" + rest;
        }
        return null;
    }

    // ---------------- 内部 ----------------

    /** 单行解析：取下 2 字节大端 kPa，换算成 bar 后过合理性筛。 */
    private static Float pressureOf(String line, String header) {
        String data = dataAfter(line, header);
        if (data == null || data.length() < PRESSURE_HEX_DIGITS || !isHex(data)) {
            return null;
        }
        int kpa = Integer.parseInt(data.substring(0, PRESSURE_HEX_DIGITS), 16);
        float bar = CardStateMapper.convertToBar(kpa, CardStateMapper.UNIT_KPA);
        if (bar < MIN_BAR || bar > MAX_BAR) {
            return null;
        }
        return Float.valueOf(bar);
    }

    /** 取响应头之后的数据段；头对不上返回 null。 */
    private static String dataAfter(String line, String header) {
        if (header == null || line == null || !line.startsWith(header)) {
            return null;
        }
        return line.substring(header.length());
    }

    /** 响应是否只由报错行组成（含空响应）。 */
    private static boolean isErrorLine(String line) {
        for (int i = 0; i < ERROR_MARKERS.length; i++) {
            if (line.contains(ERROR_MARKERS[i])) {
                return true;
            }
        }
        return false;
    }

    /**
     * 切行 + 归一化：统一大写、去掉全部空白与提示符 {@code >}。
     * 回显行（不带 PID 响应头）天然对不上 header，不会污染解析结果。
     */
    private static String[] cleanLines(String raw) {
        if (raw == null) {
            return NO_LINES;
        }
        String text = raw.replace('\r', '\n').replace('>', '\n').toUpperCase(Locale.US);
        List<String> kept = new ArrayList<String>();
        String[] pieces = text.split("\n");
        for (int i = 0; i < pieces.length; i++) {
            String line = compact(pieces[i]);
            if (!line.isEmpty()) {
                kept.add(line);
            }
        }
        return kept.toArray(new String[kept.size()]);
    }

    /** 去空白。 */
    private static String compact(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 是否全为十六进制字符（空串返回 false）。 */
    private static boolean isHex(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }
}
