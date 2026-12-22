package com.lykeke.launcher.dlna;

/**
 * DIDL-Lite 媒体元数据 XML 的构造（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p>{@code SetAVTransportURI} 的 {@code CurrentURIMetaData} 里要放一段 DIDL-Lite，
 * 告诉接收端「这是一首什么歌、从哪拉、多长」。本轮只传标题 / 艺术家 / 专辑 / 时长，
 * 歌词与封面元数据明确不做（见派单 §3）。
 *
 * <p>本类同时是 {@code dlna} 包里 XML 文本转义的唯一实现处：
 * {@link SoapAction} 构造信封时也复用 {@link #escape(String)}，
 * 避免两处各写一份转义规则、改一处忘另一处。
 */
public final class DidlLite {

    /** DIDL-Lite 命名空间。 */
    public static final String DIDL_NS = "urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/";

    /** Dublin Core 命名空间。 */
    public static final String DC_NS = "http://purl.org/dc/elements/1.1/";

    /** UPnP 元数据命名空间。 */
    public static final String UPNP_NS = "urn:schemas-upnp-org:metadata-1-0/upnp/";

    /** 音频轨道的对象类。 */
    public static final String AUDIO_CLASS = "object.item.audioItem.musicTrack";

    /** 拉取协议信息前缀。 */
    private static final String PROTOCOL_INFO = "http-get:*:";

    /** 找不到 MIME 时的回落值。 */
    private static final String DEFAULT_MIME = "audio/mpeg";

    private DidlLite() {
    }

    /** 一首待投歌曲的元数据。字段可为 {@code null}，渲染时按空处理。 */
    public static final class Track {

        private final String title;
        private final String artist;
        private final String album;
        private final String uri;
        private final String mimeType;
        private final long durationSeconds;

        public Track(String title, String artist, String album, String uri,
                     String mimeType, long durationSeconds) {
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.uri = uri;
            this.mimeType = mimeType;
            this.durationSeconds = durationSeconds;
        }

        public String title() {
            return title;
        }

        public String artist() {
            return artist;
        }

        public String album() {
            return album;
        }

        public String uri() {
            return uri;
        }

        public String mimeType() {
            return mimeType;
        }

        public long durationSeconds() {
            return durationSeconds;
        }

        /** 换掉拉取地址，其余元数据原样保留（投屏时地址要指向本机媒体服务）。 */
        public Track withUri(String newUri) {
            return new Track(title, artist, album, newUri, mimeType, durationSeconds);
        }
    }

    /**
     * 渲染一段 DIDL-Lite。
     *
     * <p>结构固定为一个 {@code item}：{@code dc:title}、可选 {@code dc:creator} /
     * {@code upnp:album}、{@code upnp:class}、以及带 {@code protocolInfo} 与
     * 可选 {@code duration} 的 {@code res}。所有文本与属性值都经 {@link #escape}。
     *
     * @param track 歌曲元数据；{@code null} 时返回空串
     * @return 合法的 DIDL-Lite XML
     */
    public static String render(Track track) {
        if (track == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(512);
        sb.append("<DIDL-Lite xmlns:dc=\"").append(DC_NS).append("\" ")
                .append("xmlns:upnp=\"").append(UPNP_NS).append("\" ")
                .append("xmlns=\"").append(DIDL_NS).append("\">");
        sb.append("<item id=\"0\" parentID=\"0\" restricted=\"1\">");
        sb.append("<dc:title>").append(escape(track.title())).append("</dc:title>");
        if (notBlank(track.artist())) {
            sb.append("<dc:creator>").append(escape(track.artist())).append("</dc:creator>");
        }
        if (notBlank(track.album())) {
            sb.append("<upnp:album>").append(escape(track.album())).append("</upnp:album>");
        }
        sb.append("<upnp:class>").append(AUDIO_CLASS).append("</upnp:class>");
        sb.append("<res protocolInfo=\"").append(PROTOCOL_INFO)
                .append(escape(mimeOrDefault(track.mimeType()))).append(":*\"");
        if (track.durationSeconds() > 0L) {
            sb.append(" duration=\"").append(formatDuration(track.durationSeconds())).append("\"");
        }
        sb.append(">").append(escape(track.uri())).append("</res>");
        sb.append("</item></DIDL-Lite>");
        return sb.toString();
    }

    /**
     * 把秒数格式化成 DLNA 的 {@code HH:MM:SS}（不足两位补零）。
     *
     * @param seconds 秒；负数按 0 处理
     */
    public static String formatDuration(long seconds) {
        long total = Math.max(0L, seconds);
        return pad(total / 3600L) + ":" + pad((total % 3600L) / 60L) + ":" + pad(total % 60L);
    }

    /**
     * XML 文本 / 属性值转义：{@code & < > " '} 五个字符换成实体，其余原样。
     *
     * <p>这是 {@code dlna} 包唯一的转义实现，{@link SoapAction} 构造信封时复用。
     *
     * @param value 原文；{@code null} 返回空串
     */
    static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&apos;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String pad(long value) {
        String text = Long.toString(value);
        return text.length() < 2 ? "0" + text : text;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String mimeOrDefault(String mimeType) {
        return notBlank(mimeType) ? mimeType.trim() : DEFAULT_MIME;
    }
}
