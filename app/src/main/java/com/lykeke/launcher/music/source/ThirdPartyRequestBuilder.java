package com.lykeke.launcher.music.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把「配置里的地址模板 + 参数表」拼成一次真实可发的请求。
 *
 * <p><b>为什么单独一个类</b>：拼地址是这个模块唯一有规则、也最容易写错的一步——
 * 占位符换值、中文编码、query 与 form 的差别、有没有遗留未替换的占位符。
 * 它不碰网络、不碰 JSON、不碰 Android，所以可以在 JVM 上直接单测；
 * {@link ThirdPartyMusicProvider} 只负责取回响应与解析返回值。
 *
 * <p><b>编码规则</b>：占位符替换好之后，对<b>替换值</b>做 {@code UTF-8} 表单编码，
 * 不对整个地址串编码——整串编码会把 {@code ://} 与 {@code ?} 一起转义。
 * 地址里写死的部分（主机、路径、写死的 query）由配置作者自己负责，只能原样使用。
 */
public final class ThirdPartyRequestBuilder {

    /** 表单编码的字符集。 */
    private static final String UTF8 = "UTF-8";

    private final String apiUrl;
    private final Map<String, String> params;

    /**
     * @param apiUrl 地址模板（可含占位符）
     * @param params 参数表（值可含占位符）；{@code null} 视为空表
     */
    public ThirdPartyRequestBuilder(@Nullable String apiUrl, @Nullable Map<String, String> params) {
        this.apiUrl = apiUrl == null ? "" : apiUrl;
        this.params = params == null ? new LinkedHashMap<String, String>() : params;
    }

    /**
     * 一项替换值：占位符名 → 真实文本。
     *
     * @param id      曲目在各平台的标识
     * @param title   曲名
     * @param artist  歌手
     * @param quality 音质代号
     */
    @NonNull
    public static Map<String, String> valuesFor(@Nullable String id, @Nullable String title,
                                                @Nullable String artist, @Nullable String quality) {
        Map<String, String> v = new LinkedHashMap<>();
        put(v, "mid", id);
        put(v, "songmid", id);
        put(v, "songId", id);
        put(v, "quality", quality);
        put(v, "songName", title);
        put(v, "title", title);
        put(v, "singer", artist);
        return v;
    }

    /**
     * 拼 GET 地址：地址模板替换占位符 + 参数表按 query 追加。
     *
     * @param values 替换值（{@link #valuesFor} 的产物）
     * @return 完整地址；地址模板里还留着未知名占位符时返回 {@code null}
     */
    @Nullable
    public String buildGetUrl(@NonNull Map<String, String> values) {
        String base = encodeValues(apiUrl, values);
        if (base == null || hasPlaceholder(base)) {
            return null;
        }
        String query = buildEncodedBody(values);
        if (query.isEmpty()) {
            return base;
        }
        StringBuilder out = new StringBuilder(base);
        if (base.indexOf('?') < 0) {
            out.append('?');
        } else if (!base.endsWith("&") && !base.endsWith("?")) {
            out.append('&');
        }
        out.append(query);
        return out.toString();
    }

    /**
     * 拼 POST 表单体。
     *
     * @param values 替换值
     * @return {@code key=value&key=value} 形式；参数表为空时返回空串
     */
    @NonNull
    public String buildEncodedBody(@NonNull Map<String, String> values) {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            String key = e.getKey();
            if (key == null || key.isEmpty()) {
                continue;
            }
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(encode(key)).append('=').append(encode(resolve(e.getValue(), values)));
        }
        return body.toString();
    }

    /**
     * 把文本里的占位符换成对应的<b>未编码</b>原值。
     *
     * @param template 含占位符的文本；{@code null} 视为空串
     * @param values   替换值
     * @return 替换后的文本；未知占位符原样保留
     */
    @NonNull
    public static String resolve(@Nullable String template, @NonNull Map<String, String> values) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        String out = template;
        for (Map.Entry<String, String> e : values.entrySet()) {
            String token = "{" + e.getKey() + "}";
            if (out.contains(token)) {
                out = out.replace(token, e.getValue() == null ? "" : e.getValue());
            }
        }
        return out;
    }

    /**
     * 表单编码：空格转 {@code +}、中文转 {@code %XX}，与 {@code application/x-www-form-urlencoded} 一致。
     *
     * @param text 原值；{@code null} 视为空串
     */
    @NonNull
    static String encode(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        try {
            return URLEncoder.encode(text, UTF8);
        } catch (UnsupportedEncodingException e) {
            return text;
        }
    }

    /** 文本里是否还有 {@code {...}} 形态的占位符。 */
    static boolean hasPlaceholder(@NonNull String text) {
        int open = text.indexOf('{');
        return open >= 0 && text.indexOf('}', open) > open;
    }

    /** 地址模板换值：为了只编码替换值，先按占位符切段，再逐段编码。 */
    @Nullable
    private static String encodeValues(@NonNull String template,
                                       @NonNull Map<String, String> values) {
        if (!hasPlaceholder(template)) {
            return template;
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < template.length()) {
            int open = template.indexOf('{', i);
            if (open < 0) {
                out.append(template.substring(i));
                break;
            }
            int close = template.indexOf('}', open);
            if (close < 0) {
                return null;
            }
            out.append(template, i, open);
            String name = template.substring(open + 1, close);
            String value = values.get(name);
            if (value == null) {
                return null;
            }
            out.append(encode(value));
            i = close + 1;
        }
        return out.toString();
    }

    private static void put(Map<String, String> target, String key, String value) {
        target.put(key, value == null ? "" : value);
    }
}
