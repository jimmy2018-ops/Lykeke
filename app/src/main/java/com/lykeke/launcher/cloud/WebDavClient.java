package com.lykeke.launcher.cloud;

import com.lykeke.launcher.log.AppLog;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.util.List;

/**
 * WebDAV 只读客户端（数据与平台层）。
 *
 * <p><b>只实现三个动作</b>：列目录（{@code PROPFIND Depth:1}）、读文件（{@code GET}）、
 * 探测可用性（{@code PROPFIND Depth:0}）。**不实现** PUT / DELETE / MKCOL / MOVE /
 * COPY / LOCK —— 本工程对云盘<strong>只读</strong>，写能力多一行代码就多一份误删用户曲库的
 * 风险，且本工程没有这个需求（`docs/云盘音乐接入方案.md` §4.4 明确只读模式）。
 *
 * <p><b>为什么不用 OkHttp</b>：本工程已移除 OkHttp 依赖（原引入的 OkHttp 3.12 仅用于在线歌词，
 * 实测车机上连接池与拦截器链多占内存，而收益只有在线歌词一条路径）。WebDAV 这里请求只有三种、
 * 不需要连接复用，直接用 {@link HttpURLConnection}（与 `net/Http` 同一姿势）并复用 `net/Tls12`
 * 的 TLS 1.2 适配。传输入口（连接 / 重定向 / 读写字节）在 {@link WebDavEndpoint}。
 *
 * <p><b>安全口径</b>（对应 `docs/WebDAV 密码存储方案.md` §6.2）：
 * <ol>
 *   <li>scheme 校验全在 {@link WebDavAuth#normalizeBaseUrl}，本类不自己拼字符串；</li>
 *   <li>{@code Authorization} 头只在<b>同源</b>请求上带；重定向换主机就丢头（见
 *       {@link WebDavEndpoint#open}），绝不把 Basic 凭证交给第三方主机；</li>
 *   <li>日志只记方法、状态码、条目数、耗时；**不记 URL 全串、不记用户名、不记密码**。</li>
 * </ol>
 */
public class WebDavClient {

    private static final String TAG = "WebDav";

    /** PROPFIND 请求体：只要这五个属性，不要 DISPLAYNAME 等其余属性（省带宽与解析）。 */
    private static final String PROPFIND_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                    + "<d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/>"
                    + "</d:prop></d:propfind>";

    private final CloudConfig config;
    /** 密码明文；每次请求用完即清，不长期驻留（{@link #close()} 会清零）。 */
    private char[] password;
    private final String baseUrl;
    private final String authorization;
    private final WebDavEndpoint endpoint;

    /**
     * @param config   配置快照；{@code baseUrl} 必须已规范化
     * @param password 密码明文；可为 null（匿名）
     */
    public WebDavClient(CloudConfig config, char[] password) {
        this.config = config == null ? CloudConfig.EMPTY : config;
        this.baseUrl = WebDavAuth.normalizeBaseUrl(this.config.baseUrl, this.config.allowPlainHttp);
        this.password = password;
        this.authorization = WebDavAuth.basicHeader(this.config.userName, password);
        this.endpoint = new WebDavEndpoint(baseUrl, authorization);
    }

    /** 基地址是否可用（配置完整且 scheme 合法）。 */
    public boolean isUsable() {
        return baseUrl != null && !baseUrl.isEmpty();
    }

    /** 立即清零手里的密码副本（页面关闭 / 连接结束后调用）。 */
    public void close() {
        if (password != null) {
            CloudCredentialCodec.wipe(password);
            password = null;
        }
    }

    /**
     * 列一个目录。
     *
     * @param dir 目录路径（{@code /} 或 {@code /music}）
     * @return 结果；成功时 {@code result.entries} 非 null
     */
    public Result<List<CloudEntry>> list(String dir) {
        if (!isUsable()) {
            return failure(CloudError.NOT_CONFIGURED);
        }
        String norm = WebDavPath.normalize(dir);
        if (norm == null || !WebDavPath.isInside(config.rootPath, norm)) {
            // 越出用户配的根目录：拒绝，不静默钳制
            return failure(CloudError.NOT_FOUND);
        }
        String url = WebDavAuth.url(baseUrl, WebDavPath.propfindHref(norm));
        if (url == null) {
            return failure(CloudError.BAD_URL);
        }
        long started = System.currentTimeMillis();
        WebDavEndpoint.Response response = endpoint.send("PROPFIND", url, PROPFIND_BODY, false);
        if (!response.ok()) {
            return new Result<List<CloudEntry>>(null, response.error);
        }
        List<WebDavPropfind.Item> items = WebDavPropfind.parse(response.body, 0);
        if (items.isEmpty() && response.status != 207 && response.status != 200) {
            return failure(CloudError.BAD_RESPONSE);
        }
        List<CloudEntry> entries = toEntries(items, norm);
        AppLog.w(TAG, "list 目录深度=" + depthOf(norm) + " 条目=" + entries.size()
                + " 状态=" + response.status + " 耗时=" + (System.currentTimeMillis() - started) + "ms");
        return new Result<List<CloudEntry>>(entries, CloudError.none());
    }

    /**
     * 探测连接是否真的可用（设置页「测试连接」与"开机能不能用"都走这一条）。
     *
     * @return 成功 / 失败原因
     */
    public CloudError probe() {
        if (!isUsable()) {
            return new CloudError(CloudError.BAD_URL, "");
        }
        String url = WebDavAuth.url(baseUrl, WebDavPath.propfindHref(config.rootPath));
        if (url == null) {
            return new CloudError(CloudError.BAD_URL, "");
        }
        WebDavEndpoint.Response response = endpoint.send("PROPFIND", url, PROPFIND_BODY, true);
        return response.ok() ? CloudError.none() : response.error;
    }

    /**
     * 把 PROPFIND 条目转成界面用的 {@link CloudEntry}。
     *
     * <p>三条规则：
     * <ol>
     *   <li>跳过 {@code depth-0} 自己（PROPFIND 总会回一条指向自己的 href）；</li>
     *   <li>跳过越出根目录的条目（服务端/中间人把链接指到别处的守卫）；</li>
     *   <li>{@code <d:collection>} 一律当目录，<b>不按扩展名猜</b>。</li>
     * </ol>
     */
    List<CloudEntry> toEntries(List<WebDavPropfind.Item> items, String currentDir) {
        List<CloudEntry> out = new java.util.ArrayList<CloudEntry>(items == null ? 0 : items.size());
        if (items == null) {
            return out;
        }
        String self = WebDavPath.normalize(currentDir);
        String normSelf = self == null ? "/" : self;
        for (WebDavPropfind.Item item : items) {
            String path = WebDavPath.fromHref(item.href, basePathOf());
            if (path == null || path.isEmpty() || path.equals(normSelf)) {
                continue;                    // 目录自己
            }
            if (!WebDavPath.isInside(config.rootPath, path)) {
                continue;                    // 越界条目直接丢
            }
            String name = WebDavPath.nameOf(path);
            int kind = item.collection ? CloudEntry.KIND_DIR : CloudMediaKind.kindOfFile(name);
            out.add(new CloudEntry(path, name, kind, item.contentLength, item.lastModifiedMs));
            if (out.size() >= CloudMediaKind.MAX_ENTRIES) {
                break;
            }
        }
        return CloudMediaKind.sorted(out);
    }

    /**
     * 下载一个文件到目标文件（先写 {@code .tmp} 再改名，断电不残留半截）。
     *
     * @param path   服务器路径
     * @param target 目标文件（父目录必须已存在）
     * @return 成功 / 失败原因
     */
    public CloudError download(String path, java.io.File target) {
        if (!isUsable()) {
            return new CloudError(CloudError.NOT_CONFIGURED, "");
        }
        if (!WebDavPath.isInside(config.rootPath, path)) {
            return new CloudError(CloudError.NOT_FOUND, "");
        }
        String url = WebDavAuth.url(baseUrl, path);
        if (url == null) {
            return new CloudError(CloudError.BAD_URL, "");
        }
        long started = System.currentTimeMillis();
        java.io.File tmp = new java.io.File(target.getAbsolutePath() + ".tmp");
        HttpURLConnection conn = null;
        try {
            conn = endpoint.open(url);
            conn.setRequestMethod("GET");
            int status = conn.getResponseCode();
            if (status != 200) {
                return new CloudError(CloudError.fromHttpStatus(status), String.valueOf(status));
            }
            long written = WebDavEndpoint.copyTo(conn.getInputStream(),
                    conn.getContentEncoding(), tmp);
            if (written <= 0L) {
                WebDavEndpoint.deleteQuietly(tmp);
                return new CloudError(CloudError.BAD_RESPONSE, "empty");
            }
            CloudError renamed = promote(tmp, target);
            if (!renamed.ok()) {
                return renamed;
            }
            AppLog.w(TAG, "download 完成 字节=" + written
                    + " 耗时=" + (System.currentTimeMillis() - started) + "ms");
            return CloudError.none();
        } catch (SocketTimeoutException e) {
            WebDavEndpoint.deleteQuietly(tmp);
            return new CloudError(CloudError.TIMEOUT, "");
        } catch (IOException e) {
            WebDavEndpoint.deleteQuietly(tmp);
            return WebDavEndpoint.classify(e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * 返回给播放内核的完整地址（用于 ExoPlayer 直连流播）。
     *
     * <p><b>不外泄</b>：这个 URL 只交给同进程的 ExoPlayer，不打印、不落盘、不放进 Intent。
     *
     * @param path 服务器路径
     * @return 完整 URL；非法返回 null
     */
    public String mediaUrl(String path) {
        if (!isUsable() || !WebDavPath.isInside(config.rootPath, path)) {
            return null;
        }
        return WebDavAuth.url(baseUrl, path);
    }

    /**
     * 取认证头（供 ExoPlayer 的 {@code DefaultHttpDataSource} 注入）。
     *
     * @return {@code Basic xxx}；匿名返回 null
     */
    public String authorizationHeader() {
        return authorization;
    }

    // ---------------- 内部 ----------------

    /**
     * 把写完的 {@code .tmp} 提升成正式文件。
     *
     * <p>某些 ROM 上 {@code renameTo} 会因为目标已存在而失败，所以先删目标再试一次；
     * 两次都失败才报 {@link CloudError#STORAGE}，且不留下半截 {@code .tmp}。
     */
    private static CloudError promote(java.io.File tmp, java.io.File target) {
        if (tmp.renameTo(target)) {
            return CloudError.none();
        }
        WebDavEndpoint.deleteQuietly(target);
        if (tmp.renameTo(target)) {
            return CloudError.none();
        }
        WebDavEndpoint.deleteQuietly(tmp);
        return new CloudError(CloudError.STORAGE, "rename");
    }

    private static Result<List<CloudEntry>> failure(int code) {
        return new Result<List<CloudEntry>>(null, new CloudError(code, ""));
    }

    /** 基地址里的路径前缀（{@code https://nas/dav} → {@code /dav}），用于剥 href 前缀。 */
    private String basePathOf() {
        if (baseUrl == null) {
            return "";
        }
        int schemeEnd = baseUrl.indexOf("://");
        int pathStart = schemeEnd < 0 ? -1 : baseUrl.indexOf('/', schemeEnd + 3);
        return pathStart < 0 ? "" : baseUrl.substring(pathStart);
    }

    private static int depthOf(String path) {
        if (path == null || "/".equals(path)) {
            return 1;
        }
        int depth = 1;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') {
                depth++;
            }
        }
        return depth;
    }

    /**
     * 一次操作的结果（成功值 + 错误）。
     *
     * <p>为什么不用"抛异常"：见 {@link CloudError} 类注释。调用方拿到的永远是
     * 一个可判定的对象，`value` 与 `error.ok()` 之间只有一种合法组合
     * （成功 ⇒ value 非 null、error 为 NONE）。
     */
    public static final class Result<T> {
        public final T value;
        public final CloudError error;

        public Result(T value, CloudError error) {
            this.value = value;
            this.error = error == null ? new CloudError(CloudError.UNKNOWN, "") : error;
        }

        public boolean ok() {
            return error.ok();
        }
    }
}
