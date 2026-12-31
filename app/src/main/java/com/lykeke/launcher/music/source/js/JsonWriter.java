package com.lykeke.launcher.music.source.js;

/**
 * 极小的 JSON 写出器：只写对象/字符串/数字，够本工程装配请求用。
 *
 * <p><b>为什么不直接 {@code new JSONObject()}</b>：{@code org.json} 在 Android 运行时里
 * 是系统自带的实现，但在 JVM 单测里（依赖 android.jar 的桩）它的方法全是空实现——
 * 于是「协议层」的断言会全部变成 {@code null} 比较失败，而生产代码却是好的。
 * 那等于把一个可测的层变成不可测的层。
 *
 * <p>用自己写的写出器之后，{@link JsSourceProtocol} 的产物是一个 {@code String}，
 * 纯 JVM 就能逐字断言，不需要引入任何第三方 JSON 库（也就不破坏离线构建）。
 *
 * <p><b>只做写出</b>：读回话的地方（{@link JsSourceProtocol#parseStreamUrl}）用最朴素的
 * 字符串定位，因为脚本的回话形态只有三种（裸地址、带引号、单层对象），
 * 为此引一个解析器不划算。
 *
 * <p><b>转义口径</b>：按 RFC 8259 转义 {@code " \\ \b \f \n \r \t} 与所有 {@code < 0x20} 的控制字符，
 * 其余字符原样保留（UTF-8 由调用方负责编码）。
 */
final class JsonWriter {

    private final StringBuilder out = new StringBuilder(128);
    /** 每层对象是否已经写过键，用来决定要不要补逗号。 */
    private final StringBuilder stack = new StringBuilder(8);

    private JsonWriter() {
    }

    /** 开始一个对象。 */
    static JsonWriter object() {
        JsonWriter writer = new JsonWriter();
        writer.out.append('{');
        writer.stack.append('{');
        return writer;
    }

    /** 写入一个字符串字段；值为 {@code null} 时写空串（脚本读空串与读缺失都能判失败）。 */
    JsonWriter put(String key, String value) {
        separator();
        writeString(key);
        out.append(':');
        writeString(value == null ? "" : value);
        return this;
    }

    /** 写入一个数字字段。 */
    JsonWriter put(String key, long value) {
        separator();
        writeString(key);
        out.append(':').append(value);
        return this;
    }

    /** 写入一个已序列化的子对象（由另一个 {@link JsonWriter} 产出）。 */
    JsonWriter putRaw(String key, String rawJson) {
        separator();
        writeString(key);
        out.append(':').append(rawJson == null || rawJson.isEmpty() ? "{}" : rawJson);
        return this;
    }

    /** 结束对象，返回 JSON 文本。 */
    String end() {
        if (stack.length() > 0 && stack.charAt(stack.length() - 1) == '{') {
            stack.setLength(stack.length() - 1);
        }
        out.append('}');
        return out.toString();
    }

    /** 补上一个键之前的逗号（第一个键不补）。 */
    private void separator() {
        if (out.charAt(out.length() - 1) == '{') {
            return;
        }
        out.append(',');
    }

    private void writeString(String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                    break;
            }
        }
        out.append('"');
    }
}
