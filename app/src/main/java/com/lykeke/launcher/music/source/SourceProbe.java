package com.lykeke.launcher.music.source;

/**
 * 「测试连接」的响应解析（纯函数，零 {@code android.*}，<b>不发请求</b>）。
 *
 * <p><b>它补的是哪一步</b>：用户填完地址点「测试连接」，需要立刻知道「这台服务器认不认这套凭据」。
 * 没有这一步，只能先保存、再进曲库、再看「加载失败」——而那句失败来自另一种请求，
 * 报的错也未必是认证问题。本类是我们这一侧的纯函数部分：
 * 地址由 {@link SourceUrl#ping} 拼，本类只负责<b>把响应翻成人话</b>。
 *
 * <p><b>为什么错误码要一条条翻译</b>：Subsonic 的状态码里，
 * <b>40</b> 是「密码错了」（用户改密码）、<b>41</b> 是「LDAP 用户不支持令牌认证」（用户切认证档）、
 * <b>50</b> 是「这个账号没被授权做这件事」（用户去服务端加权限）、
 * <b>60</b> 是「试用期到了」（用户去买 Subsonic Premium）。
 * 四件事的下一步动作完全不同，混成一句「连接失败」等于把排查推给车主。
 * 码表原文见 {@code subsonic.org/pages/api.jsp} 的 Error handling 一节。
 *
 * <p><b>两家协议分开判</b>：Subsonic 的失败是 HTTP 200 + 正文里 {@code status:failed}，
 * Emby 的失败是真 HTTP 状态码。所以先看 HTTP 层，再按协议解析正文。
 *
 * <p>纯函数：可 JVM 单测，不需要网络。
 */
public final class SourceProbe {

    /** Subsonic 错误码 → 人话（官方 Error handling 码表里与「连得上但用不了」有关的四档）。 */
    private static final int CODE_LDAP = 41;
    private static final int CODE_BAD_CREDENTIALS = 40;
    private static final int CODE_FORBIDDEN = 50;
    private static final int CODE_TRIAL_OVER = 60;
    private static final int CODE_NOT_FOUND = 70;

    private SourceProbe() {
    }

    /** 一次测试连接的结果。 */
    public static final class Result {

        /** 连得上且这套凭据可用。 */
        private final boolean ok;
        /** Subsonic 错误码；Emby / HTTP 失败时为 0。 */
        private final int code;
        /** 给人看的一句话；成功时是服务器回的那句问候（也可能为空串）。 */
        private final String message;

        private Result(boolean ok, int code, String message) {
            this.ok = ok;
            this.code = code;
            this.message = message == null ? "" : message;
        }

        /** 成功。 */
        static Result ok(String message) {
            return new Result(true, 0, message);
        }

        /** 失败（无错误码）。 */
        static Result fail(String message) {
            return new Result(false, 0, message);
        }

        /** 失败（带 Subsonic 错误码）。 */
        static Result fail(int code, String message) {
            return new Result(false, code, message);
        }

        /** 是否连通。 */
        public boolean ok() {
            return ok;
        }

        /** Subsonic 错误码；没有时为 0。 */
        public int code() {
            return code;
        }

        /** 一句话（可直接显示）。 */
        public String message() {
            return message;
        }

        @Override
        public String toString() {
            return (ok ? "ok" : "fail(" + code + ")") + (message.isEmpty() ? "" : " " + message);
        }
    }

    /**
     * 解析一次探测的响应。
     *
     * <p>判定顺序（每一档对应界面上一句不同的话）：
     * <ol>
     *   <li>HTTP 层失败（连不上 / 超时 / 4xx / 5xx）→ 直接说网络层那句话；</li>
     *   <li>Subsonic：{@code subsonic-response.status} 是 {@code ok} → 连通；
     *       是 {@code failed} → 取 {@code error.code} 翻成人话；</li>
     *   <li>Emby：正文能解析成 JSON 且有 {@code ServerName} / {@code Version} / {@code Id}
     *       任一 → 连通；否则说「回的不是 Emby 的信息」。</li>
     * </ol>
     *
     * @param config 来源配置（决定按哪家解析）；{@code null} 视为配置没填完
     * @param reply  网络层结果；{@code null} 视为「没有响应」
     * @return 结果，永不为 {@code null}
     */
    public static Result parse(SourceConfig config, JsonFetcher.Reply reply) {
        if (config == null) {
            return Result.fail("来源配置没填完");
        }
        if (reply == null) {
            return Result.fail("没有任何响应，请检查地址与网络");
        }
        if (!reply.ok()) {
            // 有状态码说明对话已经建立、只是被拒：要先说清是哪一类拒绝。
            // 顺序反了会把 401 说成「Unauthorized」——同一件事，但用户看不出该改密码。
            if (reply.status > 0) {
                return Result.fail("服务器返回 HTTP " + reply.status + httpHint(reply.status));
            }
            return Result.fail(reply.error.isEmpty() ? "连不上服务器" : reply.error);
        }
        return config.kind().protocol() == SourceKind.Protocol.EMBY
                ? parseEmby(reply.body)
                : parseSubsonic(reply.body);
    }

    // ---------------- Subsonic ----------------

    /**
     * 解析 {@code /rest/ping} 的正文（<b>只在 HTTP 成功后调用</b>）。
     *
     * <p>成功时正文是「an empty {@code <subsonic-response>} element」——换成 JSON 就是
     * {@code {"subsonic-response":{"status":"ok","version":"1.16.1"}}}。
     * 失败时 HTTP 仍是 200，正文里是 {@code status:failed} + {@code error{code,message}}。
     *
     * @param body 响应正文
     * @return 结果
     */
    static Result parseSubsonic(String body) {
        CatalogJson.Node root = CatalogJson.parseObject(body);
        CatalogJson.Node response = root == null ? null : root.child("subsonic-response");
        if (response == null) {
            // 常见原因：地址指向了别的服务（路由器首页 / 另一个 Web 应用），或者漏了路径前缀
            return Result.fail("回的不是 Subsonic 响应，请确认地址指向的是 Subsonic / Navidrome");
        }
        String status = response.string("status").trim();
        if (!"failed".equalsIgnoreCase(status)) {
            String version = response.string("version").trim();
            return Result.ok(version.isEmpty() ? "" : "服务器版本 " + version);
        }
        return subsonicError(response.child("error"));
    }

    /**
     * {@code error{code,message}} → 人话。
     *
     * <p><b>没有 {@code error} 节点时不编码</b>：官方失败形态必然带 {@code <error code message/>}，
     * 缺了它说明是别的失败（反向代理插了一段、或服务端改过响应）。此时若按默认值 0 去查码表，
     * 会得到「服务器报了一个通用错误」——把一个「我看不懂」说成「服务器自己出错了」，
     * 排查方向直接被带偏。所以这一档只说「拒绝了，且没给原因」。
     */
    private static Result subsonicError(CatalogJson.Node error) {
        if (error == null) {
            return Result.fail("服务器拒绝了这次请求，但没给错误码");
        }
        int code = (int) error.longValue("code", 0L);
        String serverSays = error.string("message").trim();
        String plain = subsonicCodeText(code);
        if (plain.isEmpty()) {
            // 码表里没有的码：把服务端原话带出去，别自己编一句
            return Result.fail(code, serverSays.isEmpty()
                    ? "服务器拒绝了这次请求（错误码 " + code + "）" : serverSays);
        }
        return Result.fail(code, serverSays.isEmpty() ? plain : plain + "（" + serverSays + "）");
    }

    /**
     * Subsonic 错误码 → 人话。
     *
     * <p>码表原文（{@code api.jsp}，Error handling）：
     * 40 Wrong username or password / 41 Token authentication not supported for LDAP users /
     * 50 User is not authorized for the given operation / 60 The trial period for the Subsonic
     * server is over / 70 The requested data was not found。
     *
     * <p><b>翻译时带上「下一步该做什么」</b>，因为界面上只放一句话：
     * 40 → 改用户名或密码；41 → 把认证方式换成「密码」档；50 → 去服务端给这个账号开权限；
     * 60 → 服务端试用期结束，与本应用无关。
     *
     * @param code 错误码
     * @return 一句话；码表里没有的码返回空串（由调用方带上服务端原话）
     */
    public static String subsonicCodeText(int code) {
        switch (code) {
            case 0:
                return "服务器报了一个通用错误";
            case 10:
                return "请求缺参数，多半是地址拼错了";
            case 20:
                return "服务端要求这个客户端升级协议版本";
            case 30:
                return "服务端协议版本太低，请升级服务器";
            case CODE_BAD_CREDENTIALS:
                return "用户名或密码不对";
            case CODE_LDAP:
                return "这台服务器是 LDAP 账号，不支持令牌认证，请把认证方式换成「密码」";
            case CODE_FORBIDDEN:
                return "这个账号没有被授予该操作权限";
            case CODE_TRIAL_OVER:
                return "服务器试用期已结束，需要服务端自身升级到 Subsonic Premium";
            case CODE_NOT_FOUND:
                return "服务端找不到请求的内容";
            default:
                return "";
        }
    }

    // ---------------- Emby ----------------

    /**
     * 解析 {@code /emby/System/Info} 的正文。
     *
     * <p>这三个字段是本工程**实际用到**的那几个（{@code ServerName} 用来在界面上说
     * 「连上了谁」）；三个都没有就说明回的不是 Emby 的服务器信息。
     *
     * @param body 响应正文
     * @return 结果
     */
    static Result parseEmby(String body) {
        CatalogJson.Node root = CatalogJson.parseObject(body);
        if (root == null) {
            return Result.fail("回的不是 Emby 的服务器信息，请确认地址指向的是 Emby");
        }
        String name = root.string("ServerName").trim();
        String version = root.string("Version").trim();
        String id = root.string("Id").trim();
        if (name.isEmpty() && version.isEmpty() && id.isEmpty()) {
            return Result.fail("回的不是 Emby 的服务器信息，请确认地址指向的是 Emby");
        }
        if (!name.isEmpty()) {
            return Result.ok(version.isEmpty() ? name : name + " " + version);
        }
        return Result.ok(version);
    }

    /** HTTP 状态码的补充提示（401/403 与「能连上但用不了」有关，其余留给状态码自己说话）。 */
    static String httpHint(int status) {
        if (status == 401) {
            return "（用户名或密码不对）";
        }
        if (status == 403) {
            return "（这个账号没有权限）";
        }
        if (status == 404) {
            return "（地址路径不对，试试带端口或去掉多余路径）";
        }
        return "";
    }
}

