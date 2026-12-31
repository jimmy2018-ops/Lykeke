package com.lykeke.launcher.music.source.js;

import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;

/**
 * 脚本取流的<b>纯协议层</b>：把一首歌装配成脚本认得的请求 JSON，把脚本的回话解析成播放地址。
 *
 * <p><b>为什么单独一层</b>：真正的取流要跑在 QuickJS 的 native 运行时里，而 JNI 库是
 * Android 专属产物，JVM 单测既加载不了也不该加载它。把「发什么、怎么读回话」收在这里，
 * 引擎那一侧只负责「把这份 JSON 交给脚本，把脚本给的 JSON 拿回来」，
 * 于是协议、字段映射、超时、错误分类全部可以在纯 JVM 上测。
 *
 * <p><b>为什么不用 {@code org.json}</b>：它在 Android 运行时里是系统实现，但在 JVM 单测里
 * （依赖 android.jar 的桩）全是空实现，于是这一层的断言会集体退化成 null 比较失败——
 * 一个可测的层就这么变成不可测的层。所以这里自给自足：写出用 {@link JsonWriter}，
 * 读回话用字符串定位（脚本回话的形态只有三种，见 {@link #parseStreamUrl}）。
 *
 * <p><b>脚本契约（实测对齐，不是猜的）</b>：
 * <ul>
 *   <li>请求事件形如
 *       {@code {action:'musicUrl', source:'tx', info:{type:'320k', musicInfo:{...}}}}；</li>
 *   <li>脚本从 {@code musicInfo} 里读 {@code name}/{@code singer}/{@code albumName}/
 *       {@code songmid}/{@code hash}/{@code songId}/{@code interval} 等字段，
 *       缺了关键标识就抛出「歌曲缺少平台标识」；</li>
 *   <li>脚本成功时 resolve 一个播放地址字符串，失败时 reject 一个带 {@code message} 的错误。</li>
 * </ul>
 *
 * <p><b>线程</b>：本类无状态、纯函数，可在任意线程调用。
 */
public final class JsSourceProtocol {

    /** 脚本认得的音质代号（与音源配置页同一套口径）。 */
    public static final String DEFAULT_QUALITY = "320k";

    private JsSourceProtocol() {
    }

    /**
     * 业务来源 → 脚本平台代号。
     *
     * <p>与 {@code ThirdPartyMusicSource} 的平台映射同源：{@code tx} 腾讯、{@code wy} 网易、
     * {@code kg} 酷狗。本类不引用那个类，避免协议层反向依赖业务层。
     *
     * @param source 业务来源
     * @return 平台代号；无法映射时返回 {@code null}
     */
    public static String platformOf(Source source) {
        if (source == null) {
            return null;
        }
        if (source == Source.QQ) {
            return "tx";
        }
        if (source == Source.NETEASE) {
            return "wy";
        }
        if (source == Source.KUGOU) {
            return "kg";
        }
        return null;
    }

    /**
     * 把一首歌装配成脚本要求的 {@code musicInfo} 对象（JSON 文本）。
     *
     * <p>字段口径按脚本 {@code normalizeMusicInfo} 实际读取的名字给全，让脚本自己挑选：
     * 同一个 {@code id} 同时填 {@code songmid} / {@code songId} / {@code hash} /
     * {@code id}，是因为三个平台各读各的（腾讯读 songmid、网易读 id、酷狗读 hash），
     * 而我们的搜索层只保有一个统一 id。多填几个同义字段不会让脚本取错值——
     * 它按平台优先序挑第一个非空的。
     *
     * <p><b>空字段不写</b>：脚本用「字段是否存在」判平台能力，写入空串会骗过它。
     *
     * @param song     搜索结果的歌
     * @param platform 平台代号（见 {@link #platformOf}）
     * @return musicInfo 的 JSON 文本；{@code song} 为空时返回 {@code {}}
     */
    public static String musicInfoOf(Song song, String platform) {
        JsonWriter writer = JsonWriter.object();
        if (song != null) {
            String id = trim(song.id);
            putIfPresent(writer, "source", platform);
            putIfPresent(writer, "id", id);
            putIfPresent(writer, "songmid", id);
            putIfPresent(writer, "songId", id);
            putIfPresent(writer, "hash", id);
            putIfPresent(writer, "name", trim(song.title));
            putIfPresent(writer, "title", trim(song.title));
            putIfPresent(writer, "singer", trim(song.artist));
            putIfPresent(writer, "artist", trim(song.artist));
            putIfPresent(writer, "albumName", trim(song.album));
            putIfPresent(writer, "album", trim(song.album));
            putIfPresent(writer, "interval", formatInterval(song.durationSec));
        }
        return writer.end();
    }

    /**
     * 装配整个请求事件。
     *
     * @param platform  平台代号
     * @param quality   音质代号；为空时用 {@link #DEFAULT_QUALITY}
     * @param musicInfo {@link #musicInfoOf} 的产物
     * @return 事件的 JSON 文本
     */
    public static String requestEventOf(String platform, String quality, String musicInfo) {
        String type = isBlank(quality) ? DEFAULT_QUALITY : quality.trim();
        JsonWriter info = JsonWriter.object();
        info.put("type", type);
        info.putRaw("musicInfo", musicInfo);
        JsonWriter event = JsonWriter.object();
        event.put("action", "musicUrl");
        event.put("source", platform);
        event.putRaw("info", info.end());
        return event.end();
    }

    /**
     * 解析脚本 resolve 出来的播放地址。
     *
     * <p>脚本可能给三种东西，都要认：
     * <ul>
     *   <li>裸地址 {@code https://...}；</li>
     *   <li>带引号的 JSON 字符串 {@code "https://..."}；</li>
     *   <li>对象 {@code {"url":"https://..."}}（少数实现这么回）。</li>
     * </ul>
     * 只接受 http / https，长度 ≤ 2048：别的协议交给播放内核只会炸，
     * 而超长串基本是错误信息被当成了地址。
     *
     * @param raw 脚本回调给出的原始字符串（可能是 JSON）
     * @return 播放地址；不是可用地址时返回空串
     */
    public static String parseStreamUrl(String raw) {
        String text = trim(raw);
        if (text.isEmpty()) {
            return "";
        }
        String candidate = text;
        if (text.charAt(0) == '{') {
            candidate = urlFieldOf(text);
        } else if (text.charAt(0) == '"') {
            candidate = unquote(text);
        }
        return isHttpUrl(candidate) ? candidate.trim() : "";
    }

    /**
     * 从脚本回调的错误回话里取一句人话。
     *
     * <p>引擎一侧的失败被统一成 {@code {"error":"..."}}（见 {@link JsEngineHost} 的契约），
     * 这里把 {@code error} 取出来；取不到就给一句不含内部细节的兜底，
     * 绝不把 Java 异常栈塞进提示里。
     *
     * @param raw 原始回话
     * @return 可显示的错误原因
     */
    public static String errorTextOf(String raw) {
        String text = trim(raw);
        if (text.startsWith("{")) {
            String error = trim(fieldOf(text, "error"));
            if (!error.isEmpty()) {
                return error;
            }
        }
        return "音源脚本未给出播放地址";
    }

    /**
     * 判断一次回话是否算成功（拿到可播地址）。
     *
     * @param raw 脚本回调给出的原始字符串
     * @return {@code true} 表示拿到了可用地址
     */
    public static boolean isSuccess(String raw) {
        return !parseStreamUrl(raw).isEmpty();
    }

    /** {@code mm:ss} 形式的时长，与脚本 {@code interval} 字段的口径一致。 */
    static String formatInterval(int durationSec) {
        if (durationSec <= 0) {
            return "";
        }
        int minutes = durationSec / 60;
        int seconds = durationSec % 60;
        return minutes + ":" + (seconds < 10 ? "0" + seconds : String.valueOf(seconds));
    }

    /** 从对象里取第一个像地址的字段。 */
    private static String urlFieldOf(String text) {
        String[] keys = {"url", "data", "playUrl"};
        for (String key : keys) {
            String value = trim(fieldOf(text, key));
            if (isHttpUrl(value)) {
                return value;
            }
        }
        return "";
    }

    /**
     * 取单层 JSON 对象里某个字符串字段的值。
     *
     * <p>不用完整解析器：回话是我们自己的引擎产出的（{@code JsonWriter} 写出），
     * 结构只有一层、键名固定，定位 {@code "key":"} 再读到下一个未转义引号就够。
     * 找不到返回空串，绝不抛。
     */
    static String fieldOf(String json, String key) {
        String needle = "\"" + key + "\":\"";
        int start = json.indexOf(needle);
        if (start < 0) {
            return "";
        }
        int index = start + needle.length();
        StringBuilder value = new StringBuilder(64);
        while (index < json.length()) {
            char c = json.charAt(index);
            if (c == '\\' && index + 1 < json.length()) {
                char next = json.charAt(index + 1);
                value.append(unescape(next));
                index += 2;
                continue;
            }
            if (c == '"') {
                break;
            }
            value.append(c);
            index++;
        }
        return value.toString();
    }

    private static char unescape(char escaped) {
        switch (escaped) {
            case 'n':
                return '\n';
            case 'r':
                return '\r';
            case 't':
                return '\t';
            case 'b':
                return '\b';
            case 'f':
                return '\f';
            default:
                return escaped;
        }
    }

    /** 去掉一层 JSON 字符串引号并处理常见转义。 */
    private static String unquote(String text) {
        String body = text;
        if (body.startsWith("\"")) {
            body = body.substring(1);
        }
        if (body.endsWith("\"")) {
            body = body.substring(0, body.length() - 1);
        }
        return body.replace("\\/", "/").replace("\\\"", "\"");
    }

    static boolean isHttpUrl(String url) {
        if (url == null) {
            return false;
        }
        String value = url.trim();
        return value.length() <= 2048
                && (value.startsWith("http://") || value.startsWith("https://"));
    }

    private static void putIfPresent(JsonWriter writer, String key, String value) {
        if (value != null && !value.isEmpty()) {
            writer.put(key, value);
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
