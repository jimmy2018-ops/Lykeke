package com.lykeke.launcher.cloud;

/**
 * 云盘操作的失败原因（domain 层，零 {@code android.*}）。
 *
 * <p><b>为什么用错误码而不是异常</b>：车机上"连不上云盘"是<b>常态</b>（家里 NAS 没开机、
 * 密码改了、Wi-Fi 断了），它不是一个异常情况，而是界面必须正常显示的一种状态。
 * 全工程统一用 {@link CloudError} 传结果，{@code cloud} 包对外<b>不抛检查异常</b>，
 * 理由是：一旦有异常抛出，某处忘了 catch 就是一次崩溃，而"云盘连不上"绝不该崩 UI。
 *
 * <p>每个码都对应一句已经写好的人话（{@link #message()}），界面直接显示，不在 UI 层拼字符串。
 */
public final class CloudError {

    /** 没有错误。 */
    public static final int NONE = 0;
    /** 没配置云盘地址。 */
    public static final int NOT_CONFIGURED = 1;
    /** 地址非法（非 http(s) / 没有主机 / 明文未放行）。 */
    public static final int BAD_URL = 2;
    /** DNS 解析失败 / 连不上主机。 */
    public static final int UNREACHABLE = 3;
    /** TLS 握手失败（车机根证书库过旧）。 */
    public static final int TLS_FAILED = 4;
    /** 服务端返回 401 / 403：用户名或密码不对。 */
    public static final int UNAUTHORIZED = 5;
    /** 服务端返回 404：目录不存在。 */
    public static final int NOT_FOUND = 6;
    /** 服务端返回 405 / 501：该服务端不支持 WebDAV（不是 WebDAV 端点）。 */
    public static final int NOT_WEBDAV = 7;
    /** 服务端返回其它 4xx / 5xx。 */
    public static final int SERVER_ERROR = 8;
    /** 读超时 / 连接超时。 */
    public static final int TIMEOUT = 9;
    /** 响应内容解析不了（不是合法 PROPFIND 响应）。 */
    public static final int BAD_RESPONSE = 10;
    /** 目录条目超过上限。 */
    public static final int TOO_MANY = 11;
    /** 密码解密失败（换车机 / 密文损坏），需要重新输入。 */
    public static final int BAD_CREDENTIAL = 12;
    /** 本机存储不足 / 缓存写入失败。 */
    public static final int STORAGE = 13;
    /** 播放内核拒绝了这个文件（格式不支持 / 文件损坏）。 */
    public static final int PLAYBACK = 14;
    /** 已取消（用户切走了）。 */
    public static final int CANCELLED = 15;
    /** 其它未分类失败。 */
    public static final int UNKNOWN = 99;

    /** 错误码。 */
    public final int code;
    /** 附加信息（HTTP 状态码 / 主机名等），可能为空串；**不含凭证**。 */
    public final String detail;

    public CloudError(int code, String detail) {
        this.code = code;
        this.detail = detail == null ? "" : detail;
    }

    /** 无错误。 */
    public static CloudError none() {
        return new CloudError(NONE, "");
    }

    /** 是否成功。 */
    public boolean ok() {
        return code == NONE;
    }

    /**
     * 人话说明（界面直接显示这句）。
     *
     * <p>用查表而不是 {@code switch}：17 个分支的 switch 圈复杂度 18，撞
     * {@code 项目约定.md} §2 的「≤10」门槛；查表把分档逻辑搬到数据里，方法本体只剩
     * 一次取值。{@link #SERVER_ERROR} 因为要拼 {@link #detail} 单独处理。
     *
     * @return 已本地化的说明，永不为空
     */
    public String message() {
        if (code == SERVER_ERROR) {
            return detail.isEmpty() ? "云盘服务端出错" : "云盘服务端出错（" + detail + "）";
        }
        String text = MESSAGES.get(Integer.valueOf(code));
        return text == null ? "云盘出错了，请稍后再试" : text;
    }

    /** 错误码 → 人话。{@link #NONE} / {@link #CANCELLED} 是空串（不该被显示）。 */
    private static final java.util.Map<Integer, String> MESSAGES = buildMessages();

    private static java.util.Map<Integer, String> buildMessages() {
        java.util.Map<Integer, String> table = new java.util.HashMap<Integer, String>(24);
        table.put(Integer.valueOf(NONE), "");
        table.put(Integer.valueOf(NOT_CONFIGURED), "还没配置云盘地址，请到设置里填 WebDAV 地址");
        table.put(Integer.valueOf(BAD_URL), "云盘地址格式不对，请以 https:// 开头");
        table.put(Integer.valueOf(UNREACHABLE), "连不上云盘，请检查网络或地址是否可访问");
        table.put(Integer.valueOf(TLS_FAILED), "云盘证书不被本车机信任，换成 http 或换一份证书再试");
        table.put(Integer.valueOf(UNAUTHORIZED), "用户名或密码不对");
        table.put(Integer.valueOf(NOT_FOUND), "这个目录不存在");
        table.put(Integer.valueOf(NOT_WEBDAV), "该地址不支持 WebDAV");
        table.put(Integer.valueOf(TIMEOUT), "连接云盘超时，请稍后再试");
        table.put(Integer.valueOf(BAD_RESPONSE), "云盘返回的内容看不懂，换个 WebDAV 服务端试试");
        table.put(Integer.valueOf(TOO_MANY), "这个目录文件太多，请把根目录设得更具体一些");
        table.put(Integer.valueOf(BAD_CREDENTIAL), "保存的密码已失效（可能是换了车机），请重新输入");
        table.put(Integer.valueOf(STORAGE), "本机存储空间不足，已停止缓存");
        table.put(Integer.valueOf(PLAYBACK), "这个文件播不了（格式不支持或已损坏）");
        table.put(Integer.valueOf(CANCELLED), "");
        return java.util.Collections.unmodifiableMap(table);
    }

    /** 是否属于"认证类"错误（界面据此引导用户去改密码，而不是提示重试）。 */
    public boolean isAuthProblem() {
        return code == UNAUTHORIZED || code == BAD_CREDENTIAL;
    }

    /** 是否值得重试（网络类）。 */
    public boolean isRetryable() {
        return code == UNREACHABLE || code == TIMEOUT || code == SERVER_ERROR;
    }

    /**
     * 把 HTTP 状态码映射成错误码。
     *
     * @param status HTTP 状态码
     * @return 对应的错误码；2xx/207 返回 {@link #NONE}
     */
    public static int fromHttpStatus(int status) {
        if (status >= 200 && status < 300) {
            return NONE;
        }
        switch (status) {
            case 401:
            case 403:
                return UNAUTHORIZED;
            case 404:
                return NOT_FOUND;
            case 405:
            case 501:
                return NOT_WEBDAV;
            case 408:
                return TIMEOUT;
            default:
                return status >= 400 ? SERVER_ERROR : UNKNOWN;
        }
    }

    @Override
    public String toString() {
        return ok() ? "OK" : "CloudError{" + code + (detail.isEmpty() ? "" : ", " + detail) + "}";
    }
}
