package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * U 盘「同一块盘下次别再问」的记忆（domain 层，只经 {@link ISettingsStore} 读写）。
 *
 * <p><b>记忆的键是什么</b>：卷标识（{@code volumeKey}）。生产实现给的是
 * {@code StorageVolume.getUuid()}（拿不到时退回卷根路径）——同一块盘换个 USB 口、
 * 重启之后 UUID 不变，路径可能变，所以两个都收：{@link #remember(String, UsbStickChoice)}
 * 由调用方决定交哪一个，本类只把它当一个不透明的稳定串。
 *
 * <p><b>落盘格式</b>：一行一条 {@code key=choiceId}，{@code \n} 分隔。
 * 选这个格式而不是 JSON 的理由与工程里其它轻量表一致：解析不会失败到「整表丢掉」，
 * 坏行只丢那一行；单条最长 {@link #MAX_KEY_LENGTH} 字，超出直接丢弃（卷标识不该那么长，
 * 出现超长串只可能是恶意或损坏数据，截断反而会造出一个「看起来认识」的键）。
 *
 * <p><b>为什么要限条数</b>：车主一辈子可能插过几十块盘，键值表不该无限长。
 * 超过 {@link #MAX_ENTRIES} 时丢最旧的（写入顺序即先后，见 {@link #remember}）。
 *
 * <p><b>不记忆「忽略」吗</b>：也记忆。「这块盘我每次都忽略」同样不该每次再问一遍，
 * 否则插一块不用的盘就要按一次「忽略」，比不问还烦。
 */
public final class UsbStickMemory {

    /** 落盘键：整张记忆表（一行一条）。 */
    public static final String KEY_MEMORY = "usb_stick_choices";

    /** 一行一条的分隔符。 */
    private static final char LINE_SEPARATOR = '\n';

    /** 键与值的分隔符。 */
    private static final char FIELD_SEPARATOR = '=';

    /** 最多记多少块盘；超出时丢最旧的。 */
    public static final int MAX_ENTRIES = 24;

    /** 卷标识长度上限；超长的条目落盘前丢弃（不截断，截断会造出假键）。 */
    static final int MAX_KEY_LENGTH = 96;

    private final ISettingsStore storage;

    /**
     * @param storage 配置存取口；null 时退化成「永远不记得」（每次都问，但不会崩）
     */
    public UsbStickMemory(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 查这块盘记着的用途。
     *
     * @param volumeKey 卷标识；null / 空白返回 null
     * @return 记着的档位；没记过返回 null（调用方据此决定「要不要问」）
     */
    public UsbStickChoice recall(String volumeKey) {
        if (volumeKey == null || volumeKey.trim().isEmpty()) {
            return null;
        }
        String wanted = volumeKey.trim();
        for (Entry entry : parse(load())) {
            if (entry.key.equals(wanted)) {
                return entry.choice;
            }
        }
        return null;
    }

    /**
     * 记下这块盘的用途（同键覆盖，新写入的排到最后，即「最新」）。
     *
     * @param volumeKey 卷标识
     * @param choice    用户的选择
     * @return true 表示写盘成功
     */
    public boolean remember(String volumeKey, UsbStickChoice choice) {
        if (storage == null || volumeKey == null || choice == null) {
            return false;
        }
        String key = volumeKey.trim();
        if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
            return false;
        }
        List<Entry> entries = parse(load());
        entries = without(entries, key);
        entries.add(new Entry(key, choice));
        while (entries.size() > MAX_ENTRIES) {
            entries.remove(0);
        }
        return storage.putString(KEY_MEMORY, encode(entries));
    }

    /** 忘掉一块盘（用户想要「每次都问」时用）；没记过也算成功。 */
    public boolean forget(String volumeKey) {
        if (storage == null || volumeKey == null) {
            return false;
        }
        String key = volumeKey.trim();
        List<Entry> entries = without(parse(load()), key);
        return storage.putString(KEY_MEMORY, encode(entries));
    }

    /** 当前记住的盘数（诊断与单测用）。 */
    public int size() {
        return parse(load()).size();
    }

    // ---------------- 编解码（纯函数，单测可直调） ----------------

    /**
     * 解析落盘串。
     *
     * <p>坏行一律跳过、不抛：存储里的一个字节坏了不该让「插 U 盘」这条路径整个不可用。
     *
     * @param raw 落盘串；null 返回空表
     * @return 条目表，永不为 null；同键出现多次时保留<b>最后一条</b>（后写的覆盖先写的）
     */
    static List<Entry> parse(String raw) {
        List<Entry> out = new ArrayList<Entry>();
        if (raw == null) {
            return out;
        }
        for (String line : raw.split(String.valueOf(LINE_SEPARATOR))) {
            Entry parsed = parseLine(line);
            if (parsed == null) {
                continue;
            }
            out = without(out, parsed.key);
            out.add(parsed);
        }
        return out;
    }

    /** 单行解析：{@code key=choiceId}；认不出的行返回 null。 */
    private static Entry parseLine(String line) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        int at = trimmed.indexOf(FIELD_SEPARATOR);
        if (at <= 0 || at == trimmed.length() - 1) {
            return null;
        }
        String key = trimmed.substring(0, at).trim();
        String value = trimmed.substring(at + 1).trim();
        if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
            return null;
        }
        UsbStickChoice choice = parseChoice(value);
        return choice == null ? null : new Entry(key, choice);
    }

    /**
     * 只认三个合法标识的精确匹配。
     *
     * <p>刻意<b>不</b>用 {@link UsbStickChoice#fromId(String)}：那个在认不出时退回默认档，
     * 用在解析落盘串上会把一条坏行变成一条「忽略」，于是这块盘再插上就永远不问了。
     * 坏行必须整行丢弃，让它回到「没记过 → 问一次」。
     */
    private static UsbStickChoice parseChoice(String value) {
        for (UsbStickChoice choice : UsbStickChoice.values()) {
            if (choice.id().equals(value)) {
                return choice;
            }
        }
        return null;
    }

    /** 编码成落盘串；空表写成空串（不写 null，免得下游要判两种「没有」）。 */
    static String encode(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(entries.size() * 32);
        for (Entry entry : entries) {
            if (sb.length() > 0) {
                sb.append(LINE_SEPARATOR);
            }
            sb.append(entry.key).append(FIELD_SEPARATOR).append(entry.choice.id());
        }
        return sb.toString();
    }

    /** 去掉同键条目，保持其余顺序。 */
    private static List<Entry> without(List<Entry> entries, String key) {
        List<Entry> out = new ArrayList<Entry>(entries.size());
        for (Entry entry : entries) {
            if (!entry.key.equals(key)) {
                out.add(entry);
            }
        }
        return out;
    }

    private String load() {
        return storage == null ? null : storage.getString(KEY_MEMORY, null);
    }

    /** 一条记忆：卷标识 + 用途。 */
    static final class Entry {

        final String key;
        final UsbStickChoice choice;

        Entry(String key, UsbStickChoice choice) {
            this.key = key;
            this.choice = choice;
        }
    }
}
