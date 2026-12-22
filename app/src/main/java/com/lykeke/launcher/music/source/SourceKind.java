package com.lykeke.launcher.music.source;

/**
 * 远端音乐来源的种类（Subsonic / Navidrome / Emby 三种 HTTP 来源）。
 *
 * <p><b>为什么另立一个枚举，不往 {@code music/Source} 或 {@code cloud/CloudPlaySource} 里塞</b>：
 * 那两个枚举各自直接驱动界面——{@code Source.values()} 会被音乐搜索页的来源下拉逐项列出来
 * （{@code MusicSearchHelper.bindSourcePicker}），{@code CloudPlaySource.values()} 的顺序就是
 * 音乐页来源片的顺序。往它们里加值等于**在本轮改界面**（多出三个下拉项、多出三个来源片），
 * 而这几档此刻还没有「添加来源」的配置页、也没有流式播放，加进去就是「画出来按了没反应」。
 * 本枚举把三家收在一起，界面接线（配置页 + 来源片）统一走 {@link #all()}。
 *
 * <p><b>Navidrome 与 Subsonic 是同一个协议</b>：Navidrome 官方声明实现 Subsonic API，
 * 所以两者共用 {@link Protocol#SUBSONIC} 那条解析与 URL 拼装，差异只有默认端口与显示名。
 * 把它写成 {@link #protocol()} 而不是到处 {@code if (kind == …)}，是为了让「再来一个兼容
 * Subsonic 的服务器（如 Airsonic / Gonic）」时只加一个枚举值、不改任何解析代码。
 *
 * <p><b>纯数据，零 {@code android.*}</b>：本类与同包其余类都能在 JVM 上直接单测。
 */
public enum SourceKind {

    /** Subsonic（含 Airsonic 等兼容实现）。默认端口 4040。 */
    SUBSONIC("subsonic", "Subsonic", Protocol.SUBSONIC, 4040),

    /**
     * Navidrome：复用 Subsonic 协议。
     *
     * <p>默认端口 4533 是 Navidrome 的出厂值（它不像 Subsonic 那样默认 4040），
     * 用户在地址栏不写端口时按它补上，少一次「为什么连不上」。
     */
    NAVIDROME("navidrome", "Navidrome", Protocol.SUBSONIC, 4533),

    /** Emby（Jellyfin 的 {@code /Items} 接口与此同形，路径前缀不同）。默认端口 8096。 */
    EMBY("emby", "Emby", Protocol.EMBY, 8096);

    /** 线路协议：决定用哪套获取与解析。 */
    public enum Protocol {
        /** {@code /rest/*.view?…} + {@code f=json}。 */
        SUBSONIC,
        /** {@code /emby/Items?…} + Basic 认证头。 */
        EMBY
    }

    /** 落盘用的稳定 token，不随枚举改名而变。 */
    private final String id;
    /** 显示名（界面 / 提示里用；改文案不影响落盘）。 */
    private final String label;
    private final Protocol protocol;
    /** 用户不写端口时补的默认值。 */
    private final int defaultPort;

    SourceKind(String id, String label, Protocol protocol, int defaultPort) {
        this.id = id;
        this.label = label;
        this.protocol = protocol;
        this.defaultPort = defaultPort;
    }

    /** 落盘 token。 */
    public String id() {
        return id;
    }

    /** 显示名。 */
    public String label() {
        return label;
    }

    /** 线路协议。 */
    public Protocol protocol() {
        return protocol;
    }

    /** 地址里没写端口时补的默认端口。 */
    public int defaultPort() {
        return defaultPort;
    }

    /**
     * 从落盘 token 还原。
     *
     * @param id 存过的 token（大小写不敏感，容忍首尾空白）
     * @return 对应枚举；{@code null} / 空 / 不认识的值（含历史 {@code "samba"}）返回 {@code null}
     */
    public static SourceKind parse(String id) {
        if (id == null) {
            return null;
        }
        String token = id.trim();
        for (SourceKind kind : values()) {
            if (kind.id.equalsIgnoreCase(token)) {
                return kind;
            }
        }
        return null;
    }

    /**
     * 可添加的来源清单（顺序即「添加来源」页的顺序）。
     *
     * <p>与 {@link #values()} 同序，但返回<b>不可变表</b>而不是数组：数组可以被调用方改掉，
     * 而这张清单是「本工程支持哪几种服务器」的唯一答案，不该被某处顺手改乱。
     *
     * @return 三家（Subsonic / Navidrome / Emby）
     */
    public static java.util.List<SourceKind> all() {
        return java.util.Collections.unmodifiableList(
                java.util.Arrays.asList(SUBSONIC, NAVIDROME, EMBY));
    }
}

