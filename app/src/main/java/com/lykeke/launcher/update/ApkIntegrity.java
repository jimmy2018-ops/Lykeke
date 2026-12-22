package com.lykeke.launcher.update;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * 安装包完整性校验（domain 层，纯 Java + 文件 IO，零 Android 依赖）。
 *
 * <p>下载完成到「可以交给系统安装器」之间必须有一道闸：车机网络不稳，
 * 半截文件被 {@code 下载成功} 认下来，交到安装器就是一次必然失败的安装，
 * 用户看到的只有「解析包出现问题」，排查成本远高于在这里拦下。
 *
 * <p>校验顺序「先便宜后昂贵」：
 * <ol>
 *   <li><b>字节数</b>：发布清单几乎总有 {@code size}，一次 {@code length()} 就能挡住截断；</li>
 *   <li><b>摘要</b>：清单带 {@code sha256:…} / {@code sha256=…} / {@code md5:…} 时按对应算法算，
 *       流式读，不把整个包读进内存（车机堆很小，15 MB 的包一次性
 *       {@code readAllBytes} 会直接 OOM）。</li>
 * </ol>
 *
 * 那是把「清单没写」当成「包没问题」——体积相同、内容被换过的包照样放行，
 * 等于整条校验形同虚设。GitHub Releases 从 2024 起给每个资产都带
 * {@code digest: "sha256:…"}，所以这条收紧不会误伤正常发布。
 * 确实需要放行的场景（比如内网自建分发没有摘要）必须走
 * {@link #verifyAllowMissingDigest(File, String, long)} 并显式记一条告警，
 * 不能靠「没写摘要」静默通过。
 */
public final class ApkIntegrity {

    /** 流式读块大小：8KB，与工程既有文件读取口径一致。 */
    private static final int BUFFER_BYTES = 8192;

    /** 摘要算法：SHA-256。GitHub Releases 的 {@code digest} 字段当前就只用这个。 */
    public static final String ALGO_SHA256 = "sha256";

    /** 摘要算法：MD5。保留兼容——早期发布清单与第三方分发源仍在用。 */
    public static final String ALGO_MD5 = "md5";

    /** 一个已归一化的期望摘要：算法 + 小写十六进制。 */
    public static final class Expected {

        /** {@link ApkIntegrity#ALGO_SHA256} 或 {@link ApkIntegrity#ALGO_MD5}。 */
        public final String algorithm;

        /** 小写十六进制摘要值。 */
        public final String hex;

        private Expected(String algorithm, String hex) {
            this.algorithm = algorithm;
            this.hex = hex;
        }

        /** 该算法下的正确长度（SHA-256 = 64 / MD5 = 32）。 */
        public int expectedLength() {
            return ALGO_SHA256.equals(algorithm) ? 64 : 32;
        }

        /** 长度符合算法要求才可能比对成功；长度不对直接判失败，不必算哈希。 */
        public boolean isWellFormed() {
            return hex.length() == expectedLength() && isHex(hex);
        }

        @Override
        public String toString() {
            return algorithm + ":" + hex;
        }
    }

    private ApkIntegrity() {
    }

    /**
     * 校验下载完成的安装包（严格口径：摘要缺失即失败）。
     *
     * @param file     落盘的安装包
     * @param digest   发布清单给的摘要，可带 {@code sha256:} / {@code md5:} 前缀；
     *                 null 或空表示清单没带摘要 —— <b>判失败</b>
     * @param expectedSize 发布清单给的字节数；{@code <= 0} 表示未知，不比体积
     * @return true 表示可以交给安装器
     */
    public static boolean verify(File file, String digest, long expectedSize) {
        return check(file, digest, expectedSize);
    }

    /**
     * 校验，但允许「清单没带摘要」时放行（<b>仅限显式选择宽松口径的场景</b>）。
     *
     * <p>为什么留这个口子：内网自建分发、或者用户手工放的 APK 可能压根没有摘要字段。
     * 把它和「摘要不符」区别对待是对的——前者是「清单没写」，后者是「包不对」。
     * 但调用方必须自己把 {@code missingDigest} 的情况告警出去，不能当成校验通过。
     *
     * @return true 表示体积对了且（摘要存在时）摘要也对
     */
    public static boolean verifyAllowMissingDigest(File file, String digest, long expectedSize) {
        return check(file, digest, expectedSize) || (file != null && file.isFile()
                && sizeMatches(file, expectedSize) && !hasDigest(digest));
    }

    /** 两条路径的公共实现：体积 → 摘要。摘要缺失按失败处理。 */
    private static boolean check(File file, String digest, long expectedSize) {
        if (file == null || !file.isFile() || !sizeMatches(file, expectedSize)) {
            return false;
        }
        Expected expected = parse(digest);
        if (expected == null || !expected.isWellFormed()) {
            // 没有摘要、或摘要畸形（截断 / 非十六进制 / 算法不认识）：都不能放行
            return false;
        }
        String actual = hexOfFile(file, expected.algorithm);
        return !actual.isEmpty() && actual.equals(expected.hex);
    }

    private static boolean sizeMatches(File file, long expectedSize) {
        // expectedSize <= 0 表示清单没给体积，这一项不参与判定
        return expectedSize <= 0L || file.length() == expectedSize;
    }

    private static boolean hasDigest(String digest) {
        return parse(digest) != null;
    }

    /**
     * 解析清单摘要。
     *
     * <p>接受的写法（大小写不敏感、允许首尾空白）：
     * <ul>
     *   <li>{@code sha256:<64 hex>} —— GitHub Releases 的 {@code digest} 格式</li>
     *   <li>{@code sha256=<64 hex>} —— 部分清单用等号</li>
     *   <li>{@code md5:<32 hex>} / {@code md5=<32 hex>} —— 老清单</li>
     *   <li>裸 {@code <32 hex>} —— 只当 MD5（32 位十六进制没有歧义）</li>
     *   <li>裸 {@code <64 hex>} —— 只当 SHA-256（64 位十六进制同理）</li>
     * </ul>
     *
     * <p><b>不认识的不猜</b>：算法名不认识（比如将来 GitHub 加 {@code sha512:}）或
     * 裸串长度既不是 32 也不是 64 时返回 null，由调用方判失败并提示「摘要格式不支持」。
     * 宁可拦下让人看一眼，也不要拿一个猜出来的算法去比。
     *
     * @return 归一化后的期望摘要；无法识别时返回 null
     */
    public static Expected parse(String digest) {
        if (digest == null) {
            return null;
        }
        String text = digest.trim();
        if (text.isEmpty()) {
            return null;
        }
        int split = Math.max(text.indexOf(':'), text.indexOf('='));
        if (split > 0) {
            String algorithm = text.substring(0, split).trim().toLowerCase(Locale.US);
            String hex = text.substring(split + 1).trim().toLowerCase(Locale.US);
            if (!ALGO_SHA256.equals(algorithm) && !ALGO_MD5.equals(algorithm)) {
                return null;
            }
            return new Expected(algorithm, hex);
        }
        // 裸十六进制：按长度认算法，长度不对就不认
        String hex = text.toLowerCase(Locale.US);
        if (hex.length() == 64) {
            return new Expected(ALGO_SHA256, hex);
        }
        if (hex.length() == 32) {
            return new Expected(ALGO_MD5, hex);
        }
        return null;
    }

    /**
     * 流式计算文件摘要（小写十六进制）。
     *
     * @param file      目标文件
     * @param algorithm {@link #ALGO_SHA256} / {@link #ALGO_MD5}；其它值按 MD5 处理
     * @return 摘要；文件读不了或算法不可用时返回空串，不抛异常
     */
    public static String hexOfFile(File file, String algorithm) {
        if (file == null) {
            return "";
        }
        InputStream in = null;
        try {
            MessageDigest md = MessageDigest.getInstance(javaName(algorithm));
            in = new FileInputStream(file);
            byte[] buffer = new byte[BUFFER_BYTES];
            int read = in.read(buffer);
            while (read > 0) {
                md.update(buffer, 0, read);
                read = in.read(buffer);
            }
            return toHex(md.digest());
        } catch (Exception e) {
            // IO 失败 / 运行时不带该算法：统一收敛成「算不出来」，由调用方判失败
            return "";
        } finally {
            closeQuietly(in);
        }
    }

    /**
     * 文件 SHA-256（64 位小写十六进制）。
     *
     * @param file 目标文件
     * @return 摘要；读不了返回空串
     */
    public static String sha256OfFile(File file) {
        return hexOfFile(file, ALGO_SHA256);
    }

    /**
     * 文件 MD5（32 位小写十六进制）。保留给既有单测与本地比对工具。
     *
     * @param file 目标文件
     * @return 摘要；读不了返回空串
     */
    public static String md5OfFile(File file) {
        return hexOfFile(file, ALGO_MD5);
    }

    /** 算法常量 → {@link MessageDigest} 认的名字。 */
    private static String javaName(String algorithm) {
        return ALGO_SHA256.equals(algorithm) ? "SHA-256" : "MD5";
    }

    /** 摘要字节转小写十六进制。 */
    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            // 摘要最多 32 字节，逐位 forDigit 的开销可忽略；这样也不必再维护一份查表，
            // 十六进制表全仓只在 domain.HexDigest 里有一份
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /** 是否全是十六进制字符（长度由 {@link Expected#isWellFormed()} 单独判）。 */
    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
                // 关闭失败不影响已经算完的摘要
            }
        }
    }
}
