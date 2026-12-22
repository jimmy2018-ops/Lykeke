package com.lykeke.launcher.domain;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 *
 * <p><b>落盘格式是契约</b>：{@code 包名=别名}，多条以 {@code \n} 分隔，不转义。包名或别名里含
 * {@code =} 或换行的条目在写入与恢复两条入口一律丢弃，脏数据进不了表；反序列化遇坏行跳过，
 * 一条脏数据不许毁掉整张表。
 *
 * <p><b>为什么没有 Context 参数</b>：{@code domain/} 不许 import {@code android.content.*}，本类
 * 只认数据层的 {@link StorageRepository}（{@code commit()} 同步写闪存，熄火断电不丢）。传 null
 * 退化成纯内存表：进程内改得动看得见，重启即失效，但一个方法都不会崩。
 */
public final class AppAliasStore {

    /** 落盘键：一张表，包名 → 别名。 */
    public static final String KEY_ALIASES = "app_aliases";

    /** 别名最大长度（字符数），超出截断。 */
    public static final int MAX_ALIAS_LENGTH = 24;

    /** 落盘串的两个保留字符：键值分隔符与条目分隔符，含它们的条目没法表示，一律不收。 */
    private static final char SEPARATOR = '=';
    private static final char LINE_BREAK = '\n';

    private final StorageRepository storage;
    /** {@link LinkedHashMap}：落盘串条目顺序稳定，单测与人工排查都对得上。 */
    private final Map<String, String> aliases = new LinkedHashMap<String, String>();

    /** @param storage 存储源；允许为 null（纯内存模式），此时不落盘也不崩 */
    public AppAliasStore(StorageRepository storage) {
        this.storage = storage;
        reload(storage == null ? null : storage.getString(KEY_ALIASES, null));
    }

    /** 取别名；没有别名返回 null，不返回空串。 */
    public String aliasOf(String packageName) {
        String key = cleanKey(packageName);
        return key == null ? null : aliases.get(key);
    }

    /** 起别名并立即落盘：null / 空白 / 含保留字符的入参返回 false 且不落盘；超长截断。 */
    public boolean setAlias(String packageName, String alias) {
        String key = cleanKey(packageName);
        String value = cleanAlias(alias);
        if (key == null || value == null) {
            return false;
        }
        aliases.put(key, value);
        return persist();
    }

    /** 恢复原名（删该包的别名）并立即落盘；没有该别名也返回 true（幂等）。 */
    public boolean clearAlias(String packageName) {
        String key = cleanKey(packageName);
        if (key == null || aliases.remove(key) == null) {
            return true;
        }
        return persist();
    }

    /** 界面该显示的名字：有别名用别名，否则原样返回 fallbackLabel。 */
    public String displayName(String packageName, String fallbackLabel) {
        String alias = aliasOf(packageName);
        return alias != null ? alias : fallbackLabel;
    }

    /** 序列化成落盘串；表空返回空串。 */
    public String serialize() {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> entry : aliases.entrySet()) {
            if (text.length() > 0) {
                text.append(LINE_BREAK);
            }
            text.append(entry.getKey()).append(SEPARATOR).append(entry.getValue());
        }
        return text.toString();
    }

    /** 用落盘串重建整张表；null / 空串 → 空表，坏行跳过不抛。 */
    public void reload(String raw) {
        aliases.clear();
        if (raw == null || raw.isEmpty()) {
            return;
        }
        for (String line : raw.split(String.valueOf(LINE_BREAK))) {
            putLine(line);
        }
    }

    // ---------------- 内部 ----------------

    /** 单行解析：键或值不合法就整行跳过。 */
    private void putLine(String line) {
        String text = line == null ? "" : line.trim();
        int split = text.indexOf(SEPARATOR);
        if (split <= 0 || split == text.length() - 1) {
            return;
        }
        String key = cleanKey(text.substring(0, split));
        String value = cleanAlias(text.substring(split + 1));
        if (key != null && value != null) {
            aliases.put(key, value);
        }
    }

    /** 包名规范化：null / 空白 / 含保留字符都不是合法的表键。 */
    private static String cleanKey(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        return value.isEmpty() || value.indexOf(SEPARATOR) >= 0
                || value.indexOf(LINE_BREAK) >= 0 ? null : value;
    }

    /** 别名规范化：与包名同一套「去空白 + 拒保留字符」，再多一步截断。 */
    private static String cleanAlias(String alias) {
        return truncate(cleanKey(alias));
    }

    /** 截到 {@link #MAX_ALIAS_LENGTH} 个字符；不把代理对（emoji）劈成半个。 */
    private static String truncate(String value) {
        if (value == null || value.length() <= MAX_ALIAS_LENGTH) {
            return value;
        }
        int end = Character.isHighSurrogate(value.charAt(MAX_ALIAS_LENGTH - 1))
                ? MAX_ALIAS_LENGTH - 1 : MAX_ALIAS_LENGTH;
        return value.substring(0, end);
    }

    /** 整表即时写闪存；没有存储源时只留在内存里并返回 true。 */
    private boolean persist() {
        if (storage == null) {
            return true;
        }
        if (aliases.isEmpty()) {
            return storage.remove(KEY_ALIASES);
        }
        return storage.putString(KEY_ALIASES, serialize());
    }
}
