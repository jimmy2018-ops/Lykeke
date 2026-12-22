package com.lykeke.launcher.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * JSON 读取小工具。
 *
 * <p>各接口的响应结构差异很大，且经常缺字段/为 null，这里统一做
 * "取不到就返回空值" 的容错，避免每个调用点都写 try-catch。
 */
public final class Json {

    private Json() {
    }

    /** 解析为对象；非法或非对象时返回 null。 */
    public static JsonObject obj(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        try {
            JsonElement e = JsonParser.parseString(s);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 取子对象；不存在或类型不符时返回 null。 */
    public static JsonObject obj(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    /** 取字符串；不存在、null 或类型不符时返回空串。 */
    public static String str(JsonObject o, String key) {
        if (o == null) {
            return "";
        }
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return "";
        }
        return e.getAsString();
    }

    /** 取整数；不存在或无法转换时返回 0。 */
    public static int i(JsonObject o, String key) {
        if (o == null) {
            return 0;
        }
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return 0;
        }
        try {
            return e.getAsInt();
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /** 按路径取数组，途中任一层缺失都返回空数组。 */
    public static JsonArray arr(JsonObject o, String... path) {
        JsonObject cur = o;
        for (int i = 0; i < path.length - 1; i++) {
            cur = obj(cur, path[i]);
            if (cur == null) {
                return new JsonArray();
            }
        }
        JsonElement e = cur.get(path[path.length - 1]);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    /** 拼接数组中各对象的 name 字段，如多歌手名。 */
    public static String joinNames(JsonArray arr, String key) {
        StringBuilder sb = new StringBuilder();
        for (JsonElement item : arr) {
            if (!item.isJsonObject()) {
                continue;
            }
            String n = str(item.getAsJsonObject(), key);
            if (n.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append(n);
        }
        return sb.toString();
    }
}
