package com.lykeke.launcher.music.source;

/**
 *
 * <p><b>不可变</b>：改一个字段就造一个新对象（{@link #withPassword} / {@link #renamed} /
 * {@link #withAuthMode}）。理由不是「函数式好看」，而是这份对象会被曲库页、同步线程、
 * 落盘三方同时持有：可变对象在「用户改了端口、同步线程还在用旧值」时会出现半旧半新的地址，
 * 那类 bug 在老车机上表现为「偶尔连错服务器」，查起来极费劲。
 *
 * <p><b>密码不在这里加密</b>：本类只负责「拿着明文去拼请求」，
 * 「落盘时怎么混淆」是 {@link SecretCodec} 的事、由 {@link SourceStore} 调用。
 * 分开的好处是：本类可以在测试里随便构造，也能在内存里只活到一次请求结束。
 *
 * <p><b>纯数据，零 {@code android.*}</b>：可 JVM 单测。
 */
public final class SourceConfig {

    /** 地址一栏能接受的最大长度；超长的多半是粘贴错了一段文档。 */
    public static final int MAX_ADDRESS = 255;
    /** 名称最大长度。 */
    public static final int MAX_NAME = 40;

    /**
     *
     * <p><b>为什么必须有两档</b>——官方 API 文档（{@code subsonic.org/pages/api.jsp}）原文：
     * 1.12.0 及更早的认证是「clear text or hex-encoded」的密码（{@code p} 参数），
     * 从 1.13.0 起「the recommended authentication scheme is to send an authentication token」
     * （{@code t} + {@code s}）。而错误码 <b>41 = "Token authentication not supported for
     * LDAP users."</b>——LDAP 后端的服务器根本不认令牌，老版本服务器也只认 {@code p}。
     * 只做令牌一档，遇到这两种服务器就<b>永远连不上</b>，且界面上看不出为什么。
     *
     * <p>本工程<b>只发 {@code p=enc:<hex>} 这一种密码形态</b>，永远不发明文 {@code p=}：
     * 明文密码进 URL 就会被日志、反向代理、错误上报抄走。
     *
     * <p>对 Emby 无意义（Emby 走 {@code Authorization: Basic} 请求头），保持默认档即可。
     */
    public enum AuthMode {

        /** 令牌认证：{@code t=md5(密码 + 盐)} + {@code s=盐}（协议 1.13.0 起推荐，默认档）。 */
        TOKEN("token", "令牌"),

        /**
         * 密码认证：{@code p=enc:<密码 UTF-8 字节的十六进制>}。
         *
         * <p>给两种服务器用：①LDAP 账号（令牌认证直接返回错误码 41）；
         * ②只实现了 1.12.0 及更早协议的老服务端。
         */
        PASSWORD("password", "密码");

        /** 落盘用的稳定 token，不随枚举改名而变。 */
        private final String id;
        /** 界面文字。 */
        private final String label;

        AuthMode(String id, String label) {
            this.id = id;
            this.label = label;
        }

        /** 落盘 token。 */
        public String id() {
            return id;
        }

        /** 界面文字。 */
        public String label() {
            return label;
        }

        /**
         * 从落盘 token 还原。
         *
         * 而当年的行为就是令牌认证；手改坏的值同理。回落成「不认证」或空值只会造出
         * 一个谁都连不上的配置，而回流到老行为最多是「这台 LDAP 服务器仍然连不上」。
         *
         * @param id 存过的 token（大小写不敏感，容忍首尾空白）
         * @return 对应档位；{@code null} / 空 / 不认识的值返回 {@link #TOKEN}
         */
        public static AuthMode parse(String id) {
            if (id != null) {
                String token = id.trim();
                for (AuthMode mode : values()) {
                    if (mode.id.equalsIgnoreCase(token)) {
                        return mode;
                    }
                }
            }
            return TOKEN;
        }
    }

    private final SourceKind kind;
    private final String name;
    private final String address;
    private final int port;
    private final String user;
    private final String password;
    private final AuthMode authMode;

    /**
     * 用默认认证档（{@link AuthMode#TOKEN}）造一份配置。
     *
     * <p>保留这个签名，是为了让不关心认证档的调用方（含第 160~162 轮写下的界面与单测）
     * 一行都不用改，行为与本轮之前逐字相同。
     *
     * @param kind     来源类型，不可为 {@code null}
     * @param name     显示名；空白时用类型显示名
     * @param address  主机名或 IP（可带 {@code http://} / {@code https://} 前缀与路径前缀）；
     *                 空白视为「还没配好」
     * @param port     端口；{@code <= 0} 表示用 {@link SourceKind#defaultPort()}
     * @param user     用户名，可空（匿名访问）
     * @param password 密码明文，可空
     */
    public SourceConfig(SourceKind kind, String name, String address, int port,
                        String user, String password) {
        this(kind, name, address, port, user, password, AuthMode.TOKEN);
    }

    /**
     * @param kind     来源类型，不可为 {@code null}
     * @param name     显示名；空白时用类型显示名
     * @param address  主机名或 IP，空白视为「还没配好」
     * @param port     端口；{@code <= 0} 表示用类型默认端口
     * @param user     用户名，可空（匿名访问）
     * @param password 密码明文，可空
     * @param authMode 认证档位；{@code null} 视为 {@link AuthMode#TOKEN}
     */
    public SourceConfig(SourceKind kind, String name, String address, int port,
                        String user, String password, AuthMode authMode) {
        if (kind == null) {
            throw new IllegalArgumentException("kind 不能为 null");
        }
        this.kind = kind;
        this.name = clip(name == null || name.trim().isEmpty() ? kind.label() : name.trim(), MAX_NAME);
        this.address = clip(address == null ? "" : address.trim(), MAX_ADDRESS);
        this.port = port;
        this.user = user == null ? "" : user.trim();
        this.password = password == null ? "" : password;
        this.authMode = authMode == null ? AuthMode.TOKEN : authMode;
    }

    /** 同一类型 + 空地址的骨架（「添加来源」页刚打开时的初值）。 */
    public static SourceConfig blank(SourceKind kind) {
        return new SourceConfig(kind, null, "", 0, "", "");
    }

    public SourceKind kind() {
        return kind;
    }

    public String name() {
        return name;
    }

    public String address() {
        return address;
    }

    /** 配置里的端口原值；{@code <= 0} 表示没写。 */
    public int port() {
        return port;
    }

    /** 实际要连的端口：没写就用类型默认值。 */
    public int effectivePort() {
        return port > 0 ? port : kind.defaultPort();
    }

    public String user() {
        return user;
    }

    /** 密码明文。<b>只在拼请求时用，不要写日志、不要落盘</b>（落盘走 {@link SecretCodec}）。 */
    public String password() {
        return password;
    }

    /** 认证档位；永不为 {@code null}。 */
    public AuthMode authMode() {
        return authMode;
    }

    /** 地址是否填过（没填的来源不进同步队列）。 */
    public boolean configured() {
        return !address.isEmpty();
    }

    /** 是否需要带凭据（用户名非空）。 */
    public boolean needsCredentials() {
        return !user.isEmpty();
    }

    /**
     * 同一份配置的身份键：类型 + 地址 + 端口。
     *
     * <p>用作「重复地址」的判据：同一个 Navidrome 加两次没有意义，
     * 而同一台机器上的 Subsonic 与 Navidrome（不同端口）应当允许并存。
     *
     * <p><b>刻意不含认证档</b>：换认证方式是对同一台服务器换一种登录形态，
     * 不是「另一台服务器」。把它算进身份键会让「Subsonic 令牌改密码」变成
     * 一条新增来源 + 一条孤儿来源（索引、Emby 设备标识、更新定位全跟着变）。
     *
     * @return 形如 {@code subsonic|192.168.1.2|4040}；大小写不敏感（地址已统一小写）
     */
    public String identity() {
        return kind.id() + "|" + address.toLowerCase(java.util.Locale.US) + "|" + effectivePort();
    }

    /** 换密码（用户重新输入）。 */
    public SourceConfig withPassword(String newPassword) {
        return new SourceConfig(kind, name, address, port, user, newPassword, authMode);
    }

    /** 换显示名。 */
    public SourceConfig renamed(String newName) {
        return new SourceConfig(kind, newName, address, port, user, password, authMode);
    }

    /**
     * 换认证档位（界面上「令牌 / 密码」二选一）。
     *
     * @param mode 新档位；与当前相同则原样返回 {@code this}（不做无意义的复制）
     * @return 换过档位的配置
     */
    public SourceConfig withAuthMode(AuthMode mode) {
        AuthMode next = mode == null ? AuthMode.TOKEN : mode;
        if (next == authMode) {
            return this;
        }
        return new SourceConfig(kind, name, address, port, user, password, next);
    }

    @Override
    public String toString() {
        // 刻意不含 password：这个对象的 toString 会进日志
        return name + " (" + kind.id() + " " + address + ":" + effectivePort()
                + (user.isEmpty() ? "" : " as " + user)
                + (authMode == AuthMode.TOKEN ? "" : " " + authMode.id()) + ")";
    }

    /** 截断到上限（地址 / 名称都不是长文本，超长一律按粘贴事故处理）。 */
    private static String clip(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
