package com.lykeke.launcher.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 应用自更新检查（domain 层）。
 *
 * <p>数据来源是 GitHub Releases 的公开接口
 * {@code https://api.github.com/repos/<owner>/<repo>/releases/latest}
 * （A 类公开 API，无需鉴权）。请求走 {@link Http}，因此 API 19 上的 TLS 1.2
 * 由 {@link com.lykeke.launcher.net.Tls12} 统一补齐；响应解析走 {@link Json}。
 *
 * <p>取回的 {@code tag_name} 与 {@link UpdateInfo#versionName} 做<b>语义版本</b>比较
 * （见 {@link #compareVersions}），比 versionCode 更贴合发布时打 tag 的实际做法。
 * 只有上游版本严格更新时才回调 {@link Callback#onUpdateAvailable}。
 *
 * <p>线程：{@link #check} 自己不阻塞调用方，取回结果后在主线程回调，界面可直接改控件。
 * 后台线程随进程存活（本检查器由 {@link UpdateManager} 持有进程单例，无需手工释放）。
 *
 * 的 {@code buildConfigField} 从 {@code -PgithubOwner} / {@code gradle.properties} 注入，
 * 本类只经 {@link #GITHUB_OWNER} / {@link #GITHUB_REPO} 读一次。没配置时
 * {@link #endpointConfigured()} 为 false，检查更新直接回报「尚未配置发布仓库」，
 * <b>不发请求</b>——拿一个占位假名去问 GitHub 只会换回一个 404，被误报成网络故障。
 */
public class UpdateChecker implements IUpdateChecker {

    private static final String TAG = "LykekeUpdate";

    /**
     * 上游仓库所有者。<b>不再写死在源码里</b>——由 {@code app/build.gradle} 的
     * {@code buildConfigField} 从根工程的 {@code -PgithubOwner} / {@code gradle.properties}
     * 注入 {@link com.lykeke.launcher.BuildConfig#GITHUB_OWNER}。
     *
     * <p>留成 {@code public static final String} 而不是直接引用 BuildConfig，是为了让
     * JVM 单测（不加载 BuildConfig）也能拿到；{{@link #GITHUB_REPO}} 同理。
     * 两者都从 {@link #ownerFromBuild()} 取值，取不到就给空串——<b>空串会让
     * {@link #endpointConfigured()} 返回 false，检查更新直接报「尚未配置发布仓库」，
     * 绝不拿一个假账号去发请求</b>。
     */
    public static final String GITHUB_OWNER = ownerFromBuild();

    /** 上游仓库名，来源见 {@link #GITHUB_OWNER}。 */
    public static final String GITHUB_REPO = repoFromBuild();

    /** 发布资产里只认后缀为 .apk 的那个。 */
    private static final String APK_SUFFIX = ".apk";

    /** 版本段内允许的最大十进制位数；更长的畸形串按饱和值处理，避免解析溢出。 */
    private static final int MAX_VERSION_DIGITS = 9;

    private static final String API_BASE = "https://api.github.com/repos/";

    /**
     * 从 BuildConfig 读仓库所有者（反射读，避免单测环境加载不到 BuildConfig 时崩）。
     *
     * <p>用反射而不是直接 {@code BuildConfig.GITHUB_OWNER}：JVM 单测里 {@code BuildConfig}
     * 是 AGP 生成的类，只在 {@code assemble} 之后才存在；直接引用会让所有单测编译不过。
     * 反射取不到就返回空串——那是「未配置」的诚实表达，不是错误。
     *
     * @return 仓库所有者；未配置时为空串
     */
    private static String ownerFromBuild() {
        return buildConfigString("GITHUB_OWNER");
    }

    /** 同 {@link #ownerFromBuild()}，取仓库名。 */
    private static String repoFromBuild() {
        return buildConfigString("GITHUB_REPO");
    }

    /**
     * 反射读 {@code BuildConfig} 里的一个字符串常量。
     *
     * @param field 字段名
     * @return 值；类或字段不存在、值为空时返回空串
     */
    private static String buildConfigString(String field) {
        try {
            Class<?> buildConfig = Class.forName(
                    UpdateChecker.class.getPackage().getName().replace(".update", "") + ".BuildConfig");
            Object value = buildConfig.getField(field).get(null);
            return value == null ? "" : value.toString().trim();
        } catch (Exception e) {
            // 单测 / 极简构建下没有 BuildConfig：按「未配置」处理，不抛异常
            return "";
        }
    }

    /**
     * 发布仓库是否已配置（owner 与 repo 都不为空）。
     *
     * <p>{@link #check} 在未配置时<b>不发请求</b>，直接回报「尚未配置发布仓库」——
     * 拿一个假账号去问 GitHub 只会得到一个 404，车主看到的是「网络不可用」，
     * 而真实原因是「这个包不是正式发布的」。
     */
    public static boolean endpointConfigured() {
        return !GITHUB_OWNER.isEmpty() && !GITHUB_REPO.isEmpty();
    }

    /** 组装 latest release 接口地址；未配置时返回空串。 */
    static String apiUrl() {
        return endpointConfigured()
                ? API_BASE + GITHUB_OWNER + "/" + GITHUB_REPO + "/releases/latest" : "";
    }

    /**
     * 发布清单的取材口。
     *
     * <p>抽出来是为了让单测注入固定 JSON，不联网、不依赖真仓库；生产实现走 {@link Http}。
     */
    public interface ReleaseSource {
        /** @return 发布清单 JSON 原文；网络失败抛 {@link IOException} */
        String latestReleaseJson() throws IOException;
    }

    private final String currentVersionName;
    private final ReleaseSource source;

    private ExecutorService io;
    private Handler main;

    /**
     * 生产构造。
     *
     * @param currentVersionName 本机当前版本号（见 {@link #currentVersionName(Context)}）
     */
    public UpdateChecker(String currentVersionName) {
        this(currentVersionName, null);
    }

    /**
     * 可注入构造：单测与后续换发布源用。
     *
     * @param currentVersionName 本机当前版本号
     * @param source             发布清单来源；传 null 走 GitHub Releases
     */
    public UpdateChecker(String currentVersionName, ReleaseSource source) {
        this.currentVersionName = normalizeVersion(currentVersionName);
        this.source = source != null ? source : httpSource();
    }

    @Override
    public void check(final Callback cb) {
        if (cb == null) {
            return;
        }
        executor().execute(new Runnable() {
            @Override
            public void run() {
                final Outcome outcome = fetch();
                mainHandler().post(new Runnable() {
                    @Override
                    public void run() {
                        dispatch(cb, outcome);
                    }
                });
            }
        });
    }

    // ---------------- 检查 ----------------

    /** 后台执行：取清单 → 解析 → 与当前版本比大小。任何异常都收敛成一次错误回调。 */
    private Outcome fetch() {
        if (!endpointConfigured()) {
            // 未配置时连请求都不发：假地址换来的 404 会被误报成「网络不可用」
            return Outcome.error("尚未配置发布仓库，检查更新不可用");
        }
        try {
            UpdateInfo info = parse(source.latestReleaseJson());
            if (info == null) {
                return Outcome.error("发布源没有可用的版本信息");
            }
            if (compareVersions(info.versionName, currentVersionName) <= 0) {
                return Outcome.upToDate();
            }
            return Outcome.available(info);
        } catch (IOException e) {
            // 只记异常类型，不记地址与响应内容
            Log.w(TAG, "检查更新失败: " + e.getClass().getSimpleName());
            return Outcome.error("网络不可用，检查更新失败");
        } catch (RuntimeException e) {
            Log.w(TAG, "发布源响应异常: " + e.getClass().getSimpleName());
            return Outcome.error("发布源响应异常，检查更新失败");
        }
    }

    private static void dispatch(Callback cb, Outcome outcome) {
        if (outcome.info != null) {
            cb.onUpdateAvailable(outcome.info);
        } else if (outcome.upToDate) {
            cb.onUpToDate();
        } else {
            cb.onError(outcome.error);
        }
    }

    private static ReleaseSource httpSource() {
        return new ReleaseSource() {
            @Override
            public String latestReleaseJson() throws IOException {
                return Http.get(apiUrl());
            }
        };
    }

    // ---------------- 解析（纯函数，可单测） ----------------

    /**
     * 解析 GitHub Releases 的 latest 响应。
     *
     * <p>只取需要的字段：{@code tag_name} / {@code body} / {@code published_at}
     * 与 {@code assets} 里第一个 {@code .apk} 资产的下载地址、体积、摘要。
     *
     * {@code digest: "sha256:<hex>"} 字段。旧实现只认 {@code md5:} 前缀，把 sha256 直接丢掉，
     * 于是下载校验退化成「只比体积」——等于没校验。现在原样透传 {@code <算法>:<hex>}，
     * 由 {@link ApkIntegrity} 按算法名分派；算法不认识时同样原样透传，让
     * {@link ApkIntegrity} 判「格式不支持」并拦下，而不是在这里静默丢弃。
     *
     * <p>没有 tag 或 JSON 非法时返回 null（调用方按「没有可用版本」处理，不当成崩溃）。
     *
     * @param json 响应原文
     * @return 版本描述；无法解析时返回 null
     */
    public static UpdateInfo parse(String json) {
        JsonObject root = Json.obj(json);
        if (root == null) {
            return null;
        }
        String version = normalizeVersion(Json.str(root, "tag_name"));
        if (version.isEmpty()) {
            return null;
        }
        JsonObject apk = apkAsset(Json.arr(root, "assets"));
        // size 是资产字节数，发布包按项目约定 ≤ 15 MB，远小于 int 上限
        return new UpdateInfo(version,
                Json.str(apk, "browser_download_url"),
                Json.str(root, "body"),
                Json.str(root, "published_at"),
                Json.i(apk, "size"),
                apkDigest(apk));
    }

    /**
     * 从资产的 {@code digest} 字段取摘要，原样保留算法前缀。
     *
     * <p>GitHub 的格式是 {@code "<algo>:<hex>"}。这里**不做算法白名单**：
     * 只把 {@code :} 换成 {@code =} 之外的空白清掉再交给 {@link ApkIntegrity#parse}，
     * 由那一边统一判定「认不认识」。在这边丢弃不认识算法的后果是
     * 「校验静默失效」，比拦下来严重得多。
     *
     * @return 形如 {@code sha256:<hex>}；没有 digest 字段时为空串
     */
    private static String apkDigest(JsonObject apk) {
        String digest = Json.str(apk, "digest").trim();
        if (digest.isEmpty()) {
            return "";
        }
        // 少数发布清单用 `sha256 = <hex>` 写法，统一成 `sha256:<hex>`
        int eq = digest.indexOf('=');
        if (eq > 0 && digest.indexOf(':') < 0) {
            digest = digest.substring(0, eq).trim() + ":" + digest.substring(eq + 1).trim();
        }
        return digest;
    }

    /** 资产清单里第一个 .apk；没有则返回 null。 */
    private static JsonObject apkAsset(JsonArray assets) {
        for (JsonElement element : assets) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject asset = element.getAsJsonObject();
            if (Json.str(asset, "name").toLowerCase(Locale.US).endsWith(APK_SUFFIX)) {
                return asset;
            }
        }
        return null;
    }

    // ---------------- 版本比较（纯函数，可单测） ----------------

    /**
     * 语义版本比较：按 {@code .} 分段，逐段比数值，缺段按 0 补齐。
     *
     * <p>规则：
     * <ul>
     *   <li>{@code 0.1.0 < 0.2.0 < 0.10.0}——逐段比数值，不做字符串比较；</li>
     *   <li>{@code 0.2 == 0.2.0}——缺的段按 0 算；</li>
     *   <li>{@code 1.0.0-beta < 1.0.0}——同数字段时，带预发布后缀的算更旧；</li>
     *   <li>前缀 {@code v} 与 {@code +} 之后的构建元数据不参与比较。</li>
     * </ul>
     *
     * @return 左比右新返回正数，相同返回 0，更旧返回负数
     */
    public static int compareVersions(String left, String right) {
        String[] a = splitVersion(left);
        String[] b = splitVersion(right);
        int count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            int cmp = comparePart(i < a.length ? a[i] : "0", i < b.length ? b[i] : "0");
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    /** 去前缀、切段。空串或 null 视作 {@code 0}。 */
    private static String[] splitVersion(String version) {
        String v = normalizeVersion(version);
        int plus = v.indexOf('+');
        if (plus >= 0) {
            v = v.substring(0, plus);
        }
        if (v.isEmpty()) {
            return new String[]{"0"};
        }
        return v.split("\\.");
    }

    /** 比单段：先比前导数字，数字相同时「无后缀」比「有后缀」新。 */
    private static int comparePart(String a, String b) {
        long numA = leadingNumber(a);
        long numB = leadingNumber(b);
        if (numA != numB) {
            return numA < numB ? -1 : 1;
        }
        String qualifierA = a.substring(digitCount(a));
        String qualifierB = b.substring(digitCount(b));
        if (qualifierA.isEmpty() != qualifierB.isEmpty()) {
            return qualifierA.isEmpty() ? 1 : -1;
        }
        int cmp = qualifierA.compareToIgnoreCase(qualifierB);
        return cmp == 0 ? 0 : (cmp < 0 ? -1 : 1);
    }

    /** 前导十进制数字的数值；没有数字返回 0，超长按饱和值处理。 */
    private static long leadingNumber(String part) {
        int digits = digitCount(part);
        if (digits == 0) {
            return 0L;
        }
        if (digits > MAX_VERSION_DIGITS) {
            return Long.MAX_VALUE;
        }
        return Long.parseLong(part.substring(0, digits));
    }

    private static int digitCount(String s) {
        int n = 0;
        while (n < s.length() && s.charAt(n) >= '0' && s.charAt(n) <= '9') {
            n++;
        }
        return n;
    }

    /**
     * 去掉 tag 的 {@code v} 前缀与首尾空白（{@code "v0.2.0 "} → {@code "0.2.0"}）。
     *
     * <p>只有「v 后面是版本号」才当前缀剥：{@code v} 单独一个字母视为空版本，
     * {@code version2} 这类名字原样保留（它本来就不是前缀）。
     */
    public static String normalizeVersion(String tag) {
        if (tag == null) {
            return "";
        }
        String v = tag.trim();
        if (v.isEmpty() || (v.charAt(0) != 'v' && v.charAt(0) != 'V')) {
            return v;
        }
        String rest = v.substring(1).trim();
        if (rest.isEmpty() || Character.isDigit(rest.charAt(0))) {
            return rest;
        }
        return v;
    }

    /**
     * 读本机版本号。取不到时返回空串，检查更新会按「本机版本未知」保守处理
     * （上游任何版本都视为更新，由用户自己判断）。
     *
     * @param context 任意 Context；只读本机包信息，不联网
     */
    public static String currentVersionName(Context context) {
        if (context == null) {
            return "";
        }
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return normalizeVersion(info.versionName);
        } catch (Exception e) {
            Log.w(TAG, "读取本机版本号失败: " + e.getClass().getSimpleName());
            return "";
        }
    }

    private ExecutorService executor() {
        if (io == null) {
            io = Executors.newSingleThreadExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "lykeke-update");
                    t.setPriority(Thread.MIN_PRIORITY + 2);
                    return t;
                }
            });
        }
        return io;
    }

    private Handler mainHandler() {
        if (main == null) {
            main = new Handler(Looper.getMainLooper());
        }
        return main;
    }

    /** 一次检查的结果：三选一，恰好一个字段有效。 */
    private static final class Outcome {
        final UpdateInfo info;
        final boolean upToDate;
        final String error;

        private Outcome(UpdateInfo info, boolean upToDate, String error) {
            this.info = info;
            this.upToDate = upToDate;
            this.error = error == null ? "" : error;
        }

        static Outcome available(UpdateInfo info) {
            return new Outcome(info, false, "");
        }

        static Outcome upToDate() {
            return new Outcome(null, true, "");
        }

        static Outcome error(String reason) {
            return new Outcome(null, false, reason);
        }
    }
}
