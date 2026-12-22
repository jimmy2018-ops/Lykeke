package com.lykeke.launcher.domain;

import com.lykeke.launcher.log.LogSanitizer;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 诊断包的<b>纯逻辑</b>部分（domain 层，零 Android import，可 JVM 单测）。
 *
 * <p><b>本类只做三件事</b>，一件也不多做：
 * <ol>
 *   <li>决定包里放哪几个条目、叫什么名字（{@link #entryNames}）；</li>
 *   <li>拼 {@code manifest.txt} 的正文（{@link #manifestText}）——车型 / 系统版本 /
 *       应用版本名与版本号 / 随机安装号 / 生成时刻 / 条目清单，全在这一处；</li>
 *   <li>把要进包的文本过一遍既有脱敏（{@link #scrub}）。</li>
 * </ol>
 *
 * <p><b>脱敏不重写</b>：{@link #scrub} 只有一行——委托 {@link LogSanitizer#sanitize}。
 * 那是 {@code FileLogger} 每次写盘都在跑的同一份规则（车架号 / 经纬度 / 手机号 / 邮箱 /
 * 带字段名的账号口令）。重写第二份必然与第一份漂移，所以本轮一个脱敏正则都没新加。
 *
 * <p><b>身份字段里绝不出现 VIN</b>：{@link #manifestText} 只从入参取五段
 * {@link Identity}。{@code Identity} 的构造器本身就把车架号形状的字符串挡在门外，
 * 拼装方法也不读任何 {@code ro.*} 属性——车型与系统版本由调用方按白名单挑好再传进来。
 *
 * <p><b>为什么在 domain 而不在 data</b>：{@code data} 层负责跑 {@code getprop}、读写文件，
 * 这些在 JVM 单测里跑不了；把「放什么、叫什么、怎么写」抽到这里，四条验收标准
 * （条目命名 / 清单 / 脱敏 / 不含 VIN）全都能被纯 JUnit 钉住。
 */
public final class DiagnosticPackage {

    /** 包里 manifest 的条目名。 */
    public static final String MANIFEST_NAME = "manifest.txt";

    /** 主日志在包里的条目名。 */
    public static final String LOG_NAME = "logs/log.txt";

    /** 轮转旧档在包里的条目名。 */
    public static final String LOG_OLD_NAME = "logs/log.old.txt";

    /** 探针快照在包里的目录前缀。 */
    public static final String PROBE_DIR = "probe/";

    /**
     * 环境自检读数在包里的条目名。
     *
     * <p><b>为什么单独一个目录</b>：{@code env/} 与 {@code logs/} / {@code probe/} 并列，
     * 车主在解压工具里一眼能认出「这是这台车的环境」，不必点进 {@code logs/} 里找。
     * 正文由 {@code data/SelfCheckSource} 装配、{@code data/DiagnosticExporter} 写入。
     */
    public static final String ENV_NAME = "env/selfcheck.txt";

    /**
     *
     * <p>记三类接口的可用状态：第三方软件接口（键位厂商通道 / 媒体会话 API）、
     * 系统接口（adaptapi 三核心类 / 车辆信号绑定器 / 车控能力门）、协同应用（导航广播）。
     * 正文由 {@code domain/InterfaceReadings} 拼装、{@code data/InterfaceSnapshotSource}
     * 装配、{@code data/DiagnosticExporter} 写入；摘要多行值经 {@link #scrub} 脱敏。
     */
    public static final String VEHICLE_NAME = "vehicle/probe.txt";

    /** 探针快照的扩展名（{@code data/GetpropSource} 落盘时用的同一个）。 */
    private static final String PROBE_SUFFIX = ".txt";

    /** 最多带几份探针快照：车主一般只采一两次，多带只会撑大包。 */
    public static final int MAX_PROBE_FILES = 3;

    /** 单份日志 / 快照进包的最大字节数；超出只带末尾这一段（现场最近的部分最有用）。 */
    public static final long MAX_TEXT_BYTES = 512L * 1024L;

    /** UTF-8：与日志、探针快照落盘时同一个编码。 */
    private static final Charset UTF8 = Charset.forName("UTF-8");

    /**
     * 车架号形状：17 位、不含 I/O/Q 的<b>独立</b>字母数字串（两端有词边界）。
     *
     * <p><b>为什么这里另有一条正则</b>：{@link LogSanitizer} 那条的职责是「抹掉文本里
     * 出现的 VIN」（替换）；这里要判的是「这个字符串本身就像个 VIN，不许当车型写进
     * manifest」（拒收）。判据与用途不同，脱敏本体仍然只有 {@link LogSanitizer} 一份。
     *
     * <p><b>词边界不能省</b>：写成裸的 {@code {17}} 会把 20 位十六进制、64 位一串字母这种
     * 正常的构建指纹当成 VIN 整段丢成 {@code unknown}——那等于用「多删」换安全，
     * 诊断包就白打了。加了边界之后，判据与 {@code LogSanitizer} 完全同形。
     */
    private static final Pattern VIN_LIKE = Pattern.compile(
            "\\b[A-HJ-NPR-Z0-9]{17}\\b", Pattern.CASE_INSENSITIVE);

    private DiagnosticPackage() {
    }

    /**
     * 设备与应用身份（写进 manifest 的五段）。
     *
     * <p><b>五段各是什么</b>：
     * <ul>
     *   <li>{@code model}：车型 / 系统型号，取自 {@code ro.product.model} 一类的只读属性；</li>
     *   <li>{@code systemVersion}：系统版本串，取自 {@code ro.build.display.id} 一类；</li>
     *   <li>{@code appVersionName}：本应用版本名（如 {@code 0.1.0}），来源是
     *       {@code domain/AboutInfo} 的版本取值口——它是本工程版本名的唯一读取点，
     *       本类<b>不自己再拼一份</b>；</li>
     *   <li>{@code appVersionCode}：本应用版本号（如 {@code 1}），同一取材口；</li>
     *   <li>{@code installId}：首次启动生成的随机安装号，落盘后不再变（见
     *       {@link InstallIdStore}），用来把同一台车的两份诊断包对上，<b>不含任何车辆信息</b>。</li>
     * </ul>
     *
     * <p><b>为什么维护者要这两段应用版本</b>：同一台车机、同一个系统版本，
     * 装的是修过 bug 的包还是没修的包，行为完全不同；包里没有应用版本时，
     * 第一句追问永远是「你这是哪个版本」。
     *
     * <p><b>构造器就是守卫</b>：任一字段像车架号就整段丢弃（退化成 {@code unknown}），
     * 而不是「先记下来再脱敏」——VIN 一个字节都不该进这个对象。
     */
    public static final class Identity {

        /** 取不到时的兜底值。 */
        public static final String UNKNOWN = "unknown";

        private final String model;
        private final String systemVersion;
        private final String appVersionName;
        private final String appVersionCode;
        private final String installId;

        /**
         * @param model          车型；null / 空白 / 像车架号都退化成 {@link #UNKNOWN}
         * @param systemVersion  系统版本；同上
         * @param installId      随机安装号；同上（正常取值是 16 位小写十六进制）
         */
        public Identity(String model, String systemVersion, String installId) {
            this(model, systemVersion, null, null, installId);
        }

        /**
         * 带应用版本的两段构造：诊断包用这一条，其余老调用点沿用三段那条。
         *
         * @param model          车型；null / 空白 / 像车架号都退化成 {@link #UNKNOWN}
         * @param systemVersion  系统版本；同上
         * @param appVersionName 应用版本名；同上
         * @param appVersionCode 应用版本号；同上
         * @param installId      随机安装号；同上
         */
        public Identity(String model, String systemVersion, String appVersionName,
                        String appVersionCode, String installId) {
            this.model = clean(model);
            this.systemVersion = clean(systemVersion);
            this.appVersionName = clean(appVersionName);
            this.appVersionCode = clean(appVersionCode);
            this.installId = clean(installId);
        }

        /** 车型（已过 VIN 守卫）。 */
        public String model() {
            return model;
        }

        /** 系统版本（已过 VIN 守卫）。 */
        public String systemVersion() {
            return systemVersion;
        }

        /** 应用版本名（已过 VIN 守卫）。 */
        public String appVersionName() {
            return appVersionName;
        }

        /** 应用版本号（已过 VIN 守卫）。 */
        public String appVersionCode() {
            return appVersionCode;
        }

        /** 随机安装号（已过 VIN 守卫）。 */
        public String installId() {
            return installId;
        }

        /**
         * 归一化一个身份字段：去空白、截断、挡掉像车架号的串。
         *
         * <p>截断到 64 字符：系统属性偶尔带一长串构建指纹，整段写进 manifest 既没用
         * 也会把清单撑乱。
         */
        private static String clean(String raw) {
            if (raw == null) {
                return UNKNOWN;
            }
            String value = raw.trim();
            if (value.isEmpty() || VIN_LIKE.matcher(value).find()) {
                return UNKNOWN;
            }
            return value.length() > 64 ? value.substring(0, 64) : value;
        }
    }

    // ---------------- 条目命名 ----------------

    /**
     * 包内条目名清单（顺序即 zip 里的写入顺序）。
     *
     * <p>命名口径：目录一律小写（{@code logs/} / {@code probe/} / {@code env/}），文件名沿用
     * 源文件的英文名（不翻译，车主在解压工具里看到的与车机上一致），manifest 永远排第一。
     *
     * <p><b>环境自检排在哪</b>：紧跟日志之后、探针快照之前。理由是阅读顺序——
     * 维护者先看清单，再看日志，接着就是「这台车是什么环境」，最后才是属性快照。
     * 老调用点因此不受影响。
     *
     * @param hasOldLog      是否有轮转旧档
     * @param probeFileNames 探针快照文件名（可空）；只收 {@link #isSafeProbeName} 放行的，
     *                       最多 {@link #MAX_PROBE_FILES} 个
     * @param hasEnv         是否带环境自检读数（{@link #ENV_NAME}）
     * @return 条目名列表，首项恒为 {@link #MANIFEST_NAME}；永不返回 null
     */
    public static List<String> entryNames(boolean hasOldLog, List<String> probeFileNames,
                                          boolean hasEnv) {
        return entryNames(hasOldLog, probeFileNames, hasEnv, false);
    }

    /**
     *
     * <p>{@link #VEHICLE_NAME} 排在探针快照之前：阅读顺序是「环境 → 接口探测 → 属性快照」，
     * 维护者先确认接口可用状态，再翻属性明细。
     *
     * @param hasOldLog      是否有轮转旧档
     * @param probeFileNames 探针快照文件名（可空）；只收合法名，最多 {@link #MAX_PROBE_FILES} 个
     * @param hasEnv         是否带环境自检读数（{@link #ENV_NAME}）
     * @param hasVehicle     是否带接口探测读数（{@link #VEHICLE_NAME}）
     * @return 条目名列表，首项恒为 {@link #MANIFEST_NAME}；永不返回 null
     */
    public static List<String> entryNames(boolean hasOldLog, List<String> probeFileNames,
                                          boolean hasEnv, boolean hasVehicle) {
        List<String> names = new ArrayList<String>();
        names.add(MANIFEST_NAME);
        names.add(LOG_NAME);
        if (hasOldLog) {
            names.add(LOG_OLD_NAME);
        }
        if (hasEnv) {
            names.add(ENV_NAME);
        }
        if (hasVehicle) {
            names.add(VEHICLE_NAME);
        }
        int taken = 0;
        if (probeFileNames != null) {
            for (String name : probeFileNames) {
                if (taken >= MAX_PROBE_FILES) {
                    break;
                }
                if (isSafeProbeName(name)) {
                    names.add(PROBE_DIR + name);
                    taken++;
                }
            }
        }
        return Collections.unmodifiableList(names);
    }

    /**
     * 探针快照文件名是否可进包：只放行「纯数字 + {@code .txt}」。
     *
     * <p>合法名形如 {@code 1761700000000.txt}（采集毫秒值，见 {@code data/GetpropSource}）。
     * 其它名字一律不进包——包里出现一个外部命名，等于允许别人往包里塞任意路径。
     *
     * @param name 磁盘上的文件名；null / 空返回 false
     * @return 是否可作为 {@code probe/} 下的条目
     */
    public static boolean isSafeProbeName(String name) {
        if (name == null || !name.endsWith(PROBE_SUFFIX)) {
            return false;
        }
        int digits = name.length() - PROBE_SUFFIX.length();
        if (digits <= 0) {
            return false;
        }
        for (int i = 0; i < digits; i++) {
            char c = name.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * 从目录里挑要进包的探针快照：只认合法名，按<b>采集时刻的数值</b>倒序（新的在前）。
     *
     * <p><b>为什么不直接按字符串倒序</b>：文件名是毫秒时间戳，现在都是 13 位所以字符串序
     * 恰好等于数值序；但位数一旦不同（早期版本、手改过的文件），字符串序就会把
     * {@code 50.txt} 排到 {@code 400.txt} 前面。按数值比较没有这个前提，改个数位也不会错。
     *
     * @param all 目录里列到的文件名（可含子目录名与半成品）；可空
     * @return 最多 {@link #MAX_PROBE_FILES} 个文件名，新的在前；永不返回 null
     */
    public static List<String> pickProbeNames(String[] all) {
        List<String> safe = new ArrayList<String>();
        if (all == null) {
            return safe;
        }
        for (String name : all) {
            if (isSafeProbeName(name)) {
                safe.add(name);
            }
        }
        Collections.sort(safe, NEWEST_FIRST);
        return safe.size() > MAX_PROBE_FILES ? safe.subList(0, MAX_PROBE_FILES) : safe;
    }

    /** 采集时刻倒序；数值相同（不会发生，但保底）再按名字倒序，保证结果稳定。 */
    private static final Comparator<String> NEWEST_FIRST = new Comparator<String>() {
        @Override
        public int compare(String left, String right) {
            long l = millisOf(left);
            long r = millisOf(right);
            if (l != r) {
                return l > r ? -1 : 1;
            }
            return right.compareTo(left);
        }
    };

    /** 从合法文件名里取采集毫秒值；超长 / 溢出按 0 处理（这样它一定排到最后）。 */
    private static long millisOf(String name) {
        try {
            return Long.parseLong(name.substring(0, name.length() - PROBE_SUFFIX.length()));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 落盘包的默认文件名：{@code diagnostic-<毫秒>.zip}。
     *
     * <p>只用数字，不用车型 / 安装号拼名——文件名会出现在文件管理器、传输助手、
     * issue 附件里，越少身份越好。
     *
     * @param atMs 生成时刻（毫秒）
     * @return 文件名（不含目录）
     */
    public static String fileNameOf(long atMs) {
        return String.format(Locale.US, "diagnostic-%d.zip", atMs);
    }

    // ---------------- manifest 正文 ----------------

    /**
     * 拼 {@code manifest.txt} 的正文。
     *
     * <p><b>逐条写清包里是什么</b>：车主把包发到 issue 之后，维护者第一眼看的就这个文件。
     * 所以每一行都带一句人话说明，而不是光秃秃的键值对。
     *
     * <p><b>不含 VIN / 坐标 / 账号</b>：本方法只读 {@link Identity} 五段与入参条目名
     * （条目名由 {@link #entryNames} 生成，只可能是固定字面量 + 数字文件名）。
     * 正文再整体过一遍 {@link #scrub} 兜底。
     *
     * @param identity   身份五段；null 时按全 {@code unknown}
     * @param atMs       生成时刻（毫秒）
     * @param entryNames 包内条目名，见 {@link #entryNames}；null 按空表
     * @return manifest 正文，以 {@code \n} 结尾；永不返回 null
     */
    public static String manifestText(Identity identity, long atMs, List<String> entryNames) {
        Identity who = identity == null
                ? new Identity(null, null, null, null, null) : identity;
        StringBuilder sb = new StringBuilder();
        sb.append("# Lykeke 诊断包\n");
        sb.append("# 这个文件只记车型、系统版本、应用版本、随机安装号，"
                + "不含车架号、定位、账号。\n");
        sb.append("\n");
        sb.append("generated_at_ms=").append(atMs).append('\n');
        sb.append("model=").append(who.model()).append('\n');
        sb.append("system_version=").append(who.systemVersion()).append('\n');
        sb.append("app_version_name=").append(who.appVersionName()).append('\n');
        sb.append("app_version_code=").append(who.appVersionCode()).append('\n');
        sb.append("install_id=").append(who.installId()).append('\n');
        sb.append("\n");
        sb.append("# 包内条目（按写入顺序）\n");
        int index = 0;
        if (entryNames != null) {
            for (String name : entryNames) {
                index++;
                sb.append(name).append("   # ").append(describe(name)).append('\n');
            }
        }
        sb.append("\n");
        sb.append("# 条目数=").append(index).append('\n');
        return scrub(sb.toString());
    }

    /** 一条条目名的人话说明；认不出的按「附加文本」处理，不留空。 */
    private static String describe(String name) {
        if (MANIFEST_NAME.equals(name)) {
            return "本清单";
        }
        if (LOG_NAME.equals(name)) {
            return "应用运行日志（已脱敏）";
        }
        if (LOG_OLD_NAME.equals(name)) {
            return "上一份轮转日志（已脱敏）";
        }
        if (ENV_NAME.equals(name)) {
            return "环境自检读数（不含定位坐标、不含车架号、不含账号）";
        }
        if (VEHICLE_NAME.equals(name)) {
            return "接口探测读数（键位/媒体会话/adaptapi/车辆信号，已脱敏）";
        }
        if (name != null && name.startsWith(PROBE_DIR)) {
            return "接口侦察快照（getprop 全量属性，已脱敏）";
        }
        return "附加文本";
    }

    // ---------------- 脱敏 ----------------

    /**
     * 脱敏：<b>直接委托既有</b> {@link LogSanitizer#sanitize}。
     *
     * <p>这是本类唯一一行与隐私相关的代码，{@code FileLogger} 每次写盘跑的也是它。
     * 覆盖：17 位车架号、{@code vin=/user=/token=} 一类带字段名的键值、经纬度字段与
     * 裸坐标对、中国大陆手机号、邮箱。本类<b>不新加任何脱敏正则</b>。
     *
     * @param text 原始文本；null 返回空串（与 {@code sanitize} 同口径）
     * @return 脱敏后的文本
     */
    public static String scrub(String text) {
        return LogSanitizer.sanitize(text);
    }

    /**
     * 读一个文本文件（最多 {@link #MAX_TEXT_BYTES}，超了只取末尾一段）并脱敏。
     *
     * <p><b>为什么取末尾</b>：日志是追加写的，现场最近的那段最有价值，头部是被轮转掉的
     * 陈年记录；包体积也因此有上界，不会把老车机的小卡写满。
     *
     * @param file 源文件；null / 不存在 / 空文件都返回空串
     * @return 已脱敏的文本；读失败返回空串，不抛异常
     */
    public static String readScrubbed(File file) {
        if (file == null || !file.isFile()) {
            return "";
        }
        long length = file.length();
        if (length <= 0L) {
            return "";
        }
        long skip = length > MAX_TEXT_BYTES ? length - MAX_TEXT_BYTES : 0L;
        byte[] buffer = new byte[(int) (length - skip)];
        RandomAccessFile in = null;
        try {
            in = new RandomAccessFile(file, "r");
            in.seek(skip);
            in.readFully(buffer);
        } catch (IOException e) {
            return "";
        } finally {
            closeQuietly(in);
        }
        String text = new String(buffer, UTF8);
        // 截断点可能落在多字节字符中间：去掉开头那半个字符（解码失败会变成 U+FFFD）
        if (skip > 0L && !text.isEmpty() && text.charAt(0) == '\uFFFD') {
            text = text.substring(1);
        }
        return scrub(text);
    }

    private static void closeQuietly(RandomAccessFile file) {
        if (file == null) {
            return;
        }
        try {
            file.close();
        } catch (IOException ignored) {
            // 已经读完了，收尾阶段关不掉也没有别的补救动作
        }
    }
}
