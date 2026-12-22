package com.lykeke.launcher.music;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 本地曲库的分组 / 排序 / 搜索（纯业务、纯 Java、<b>零 Android import</b>）。
 *
 * <p><b>为什么单独一个类</b>：曲库页要按「歌曲 / 专辑 / 艺人 / 文件夹」四种分类看同一份
 * {@link LocalSong} 列表。分组与排序是纯数据变换，跟控件、焦点、日夜令牌没有半点关系；
 * 塞进 View 里就变成「UI 自己写业务」，既不可 JVM 单测，也会出现播放页与曲库页各排一套、
 * 顺序对不上的老毛病（曲目顺序由 {@link LocalLibrary} 的扫描器定，界面不许重排）。
 *
 * <p><b>线程</b>：全部方法是静态纯函数，不改入参、不持状态、结果一律新列表；
 * 调用方在哪个线程调都行，没有共享可变状态。
 *
 * <p><b>空值口径</b>：入参 {@code null} 或空表返回空列表，不抛异常——曲库首扫未完成时
 * 界面拿到的就是空表，这里抛异常等于让首屏崩在「还没歌」这件正常事上。
 * 列表里的 {@code null} 元素直接跳过。
 *
 * <p><b>不去重</b>：同一首歌在两张盘各有一份是真实情况（{@link LocalMusicScanner} 只在
 * 「媒体库与直扫指向同一个文件」时归一化），跨盘的复制件是两条独立记录，由界面展示。
 */
public final class LocalGrouping {

    /** 按曲名排序。 */
    public static final int SORT_TITLE = 0;
    /** 按歌手排序。 */
    public static final int SORT_ARTIST = 1;
    /** 按专辑排序。 */
    public static final int SORT_ALBUM = 2;

    /** 组名缺省占位：歌手缺失。 */
    static final String UNKNOWN_ARTIST = "未知歌手";
    /** 组名缺省占位：专辑缺失。 */
    static final String UNKNOWN_ALBUM = "未知专辑";
    /** 组名缺省占位：路径取不出父目录名。 */
    static final String UNKNOWN_FOLDER = "未知文件夹";

    /** 一首歌 + 预先归一化的排序键（比较时不再反复 trim / toLowerCase）。 */
    private static final class Entry {
        final LocalSong song;
        /** 原样（仅去首尾空白），用于组的显示名。 */
        final String title;
        final String artist;
        final String album;
        /** 小写归一化键，用于比较与归并。 */
        final String titleKey;
        final String artistKey;
        final String albumKey;

        Entry(LocalSong song) {
            this.song = song;
            this.title = trim(song.title);
            this.artist = trim(song.artist);
            this.album = trim(song.album);
            this.titleKey = this.title.toLowerCase(Locale.ROOT);
            this.artistKey = this.artist.toLowerCase(Locale.ROOT);
            this.albumKey = this.album.toLowerCase(Locale.ROOT);
        }
    }

    /**
     * 一个分组。{@link #songs} 是只读视图（组内已按 {@link #SORT_TITLE} 排好），
     * 「谁排的序」永远只有本类一个答案。
     */
    public static final class Group {
        /** 显示名；空值占位「未知歌手」/「未知专辑」/「未知文件夹」。 */
        public final String name;
        /** 组内曲目（组内已按 {@link #SORT_TITLE} 排序）。 */
        public final List<LocalSong> songs;

        Group(String name, List<LocalSong> songs) {
            this.name = name;
            this.songs = Collections.unmodifiableList(songs);
        }

        /** 组内曲目数。 */
        public int size() {
            return songs.size();
        }

        @Override
        public String toString() {
            return name + " (" + songs.size() + ")";
        }
    }

    private LocalGrouping() {
    }

    // ---------------- 分组 ----------------

    /** 按歌手分组；组按组名排序，组内按曲名排序。 */
    public static List<Group> byArtist(List<LocalSong> songs) {
        return group(songs, Key.ARTIST);
    }

    /** 按专辑分组；组按组名排序，组内按曲名排序。 */
    public static List<Group> byAlbum(List<LocalSong> songs) {
        return group(songs, Key.ALBUM);
    }

    /**
     * 按文件夹分组：取 {@link LocalSong#path} 的<b>父目录名</b>。
     *
     * <p>只取最后一段目录名而不是全路径：车机上半屏宽度放不下
     * {@code /storage/1A2B-3C4D/Music/周杰伦}，而最后一段基本就是用户认得的那层。
     * 代价是两张盘上的同名文件夹会并成一组——曲库页是「按文件夹看歌」，
     * 不是「按物理卷看歌」，并组符合直觉。
     */
    public static List<Group> byFolder(List<LocalSong> songs) {
        return group(songs, Key.FOLDER);
    }

    private enum Key { ARTIST, ALBUM, FOLDER }

    /**
     * 归并 + 排序。
     *
     * <p><b>归并口径</b>：桶 id 是 {@code trim().toLowerCase(Locale.ROOT)}，即<b>只忽略大小写</b>。
     * 这里刻意不用 {@link Collator} 做桶的相等判定——中文 Collator 在主档强度下把拼音相同的
     * 不同汉字判等（「阿杜」与「阿度」会并成一组），那是排序规则，不是「同一组」的证据。
     *
     * <p><b>排序口径</b>：组名用 {@link Locale#CHINA} 的 {@link Collator} 排，见 {@link #newNameCollator()}。
     *
     * <p><b>显示名</b>：同组里「Adele / adele / ADELE」并存时按「忽略大小写相同则取原始串较小者」
     * 挑一个，与扫盘批次顺序无关，两次扫描不会跳字。
     */
    private static List<Group> group(List<LocalSong> songs, Key key) {
        List<Group> out = new ArrayList<Group>();
        List<Entry> entries = toEntries(songs);
        if (entries.isEmpty()) {
            return out;
        }
        Map<String, List<Entry>> buckets = new LinkedHashMap<String, List<Entry>>();
        Map<String, String> display = new LinkedHashMap<String, String>();
        for (Entry e : entries) {
            String raw = rawKey(e, key);
            String name = raw.isEmpty() ? placeholder(key) : raw;
            String id = name.toLowerCase(Locale.ROOT);
            List<Entry> bucket = buckets.get(id);
            if (bucket == null) {
                bucket = new ArrayList<Entry>();
                buckets.put(id, bucket);
                display.put(id, name);
            } else if (preferredName(name, display.get(id)) < 0) {
                display.put(id, name);
            }
            bucket.add(e);
        }
        Comparator<Entry> inner = entryOrder(SORT_TITLE);
        List<String> ids = new ArrayList<String>(buckets.keySet());
        Collections.sort(ids, idOrder(display));
        for (String id : ids) {
            List<Entry> bucket = buckets.get(id);
            Collections.sort(bucket, inner);
            List<LocalSong> list = new ArrayList<LocalSong>(bucket.size());
            for (Entry e : bucket) {
                list.add(e.song);
            }
            out.add(new Group(display.get(id), list));
        }
        return out;
    }

    /** 显示名挑选用：忽略大小写相同时取原始串较小者（如 "ADELE" < "Adele" < "adele"）。 */
    private static int preferredName(String candidate, String current) {
        int r = candidate.compareToIgnoreCase(current);
        return r != 0 ? r : candidate.compareTo(current);
    }

    private static String rawKey(Entry e, Key key) {
        switch (key) {
            case ARTIST:
                return e.artist;
            case ALBUM:
                return e.album;
            default:
                return folderKey(e.song.path);
        }
    }

    private static String placeholder(Key key) {
        switch (key) {
            case ARTIST:
                return UNKNOWN_ARTIST;
            case ALBUM:
                return UNKNOWN_ALBUM;
            default:
                return UNKNOWN_FOLDER;
        }
    }

    /**
     * 路径的父目录名；取不出时返回空串（由调用方换成占位名）。
     *
     * <p>不直接用 {@code new File(path).getParentFile()}：本方法要在 JVM（可能是 Windows
     * 测试机）上单测，而 {@link java.io.File} 在 Windows 上只认 {@code \}，
     * 「{@code /storage/x/a.mp3}」会取不到父目录。这里按两种分隔符自己切，
     * 与 {@link AudioFiles#dedupeKey} 的归一化口径保持一致。
     */
    static String folderKey(String path) {
        if (path == null) {
            return "";
        }
        String p = path.trim();
        int end = p.length();
        boolean trailingSep = false;
        while (end > 0 && isSep(p.charAt(end - 1))) {
            end--;
            trailingSep = true;
        }
        if (end == 0) {
            // 空串 / 只有根分隔符
            return "";
        }
        int nameStart = lastSep(p, end) + 1;
        if (trailingSep) {
            // 路径本来就写成目录（末尾带分隔符）：最后一段就是文件夹名
            return p.substring(nameStart, end).trim();
        }
        // 常规文件路径：最后一段是文件名，它前面那段才是文件夹名
        int dirEnd = nameStart - 1;
        if (dirEnd <= 0) {
            return "";
        }
        int dirStart = lastSep(p, dirEnd) + 1;
        if (dirStart >= dirEnd) {
            return "";
        }
        return p.substring(dirStart, dirEnd).trim();
    }

    /** 在 {@code [0, endExclusive)} 范围内找最后一个分隔符；找不到返回 -1。 */
    private static int lastSep(String p, int endExclusive) {
        for (int i = endExclusive - 1; i >= 0; i--) {
            if (isSep(p.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isSep(char c) {
        return c == '/' || c == '\\';
    }

    // ---------------- 排序 ----------------

    /**
     * 按给定顺序排序，返回新列表。
     *
     * <p>主键之后还比曲名、歌手、专辑、路径，凑成<b>全序</b>：{@code Collections.sort} 虽然是
     * 稳定排序，但入参顺序本身不确定（分批回调、U 盘插拔重扫后 MediaStore 行序不保证），
     * 只按单键排会让同一份曲库两次调用出现不同顺序，界面滚动位置跟着漂。
     *
     * @param order {@link #SORT_TITLE} / {@link #SORT_ARTIST} / {@link #SORT_ALBUM}；
     *              其它值按 {@link #SORT_TITLE} 处理
     */
    public static List<LocalSong> sorted(List<LocalSong> songs, int order) {
        List<LocalSong> out = new ArrayList<LocalSong>();
        List<Entry> entries = toEntries(songs);
        if (entries.isEmpty()) {
            return out;
        }
        Collections.sort(entries, entryOrder(order));
        for (Entry e : entries) {
            out.add(e.song);
        }
        return out;
    }

    /** 全序比较：主键 → 曲名 → 歌手 → 专辑 → 路径。 */
    private static Comparator<Entry> entryOrder(final int order) {
        return new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int r = compareText(primaryKey(a, order), primaryKey(b, order));
                if (r != 0) {
                    return r;
                }
                r = compareText(a.titleKey, b.titleKey);
                if (r != 0) {
                    return r;
                }
                r = compareText(a.artistKey, b.artistKey);
                if (r != 0) {
                    return r;
                }
                r = compareText(a.albumKey, b.albumKey);
                if (r != 0) {
                    return r;
                }
                return compareText(norm(a.song.path), norm(b.song.path));
            }
        };
    }

    private static String primaryKey(Entry e, int order) {
        switch (order) {
            case SORT_ARTIST:
                return e.artistKey;
            case SORT_ALBUM:
                return e.albumKey;
            default:
                return e.titleKey;
        }
    }

    // ---------------- 搜索 ----------------

    /**
     * 关键字过滤（曲名 / 歌手 / 专辑，不区分大小写，子串命中）。
     *
     * <p>{@code query} 为 {@code null} / 空串 / 全空白时返回<b>同序新列表</b>：
     * 曲库页即使本轮没有搜索框也走同一条路径，空关键字必须等于「不过滤」。
     * 之所以不直接返回入参，是因为调用方可能对返回值继续 {@code sort}，
     * 那会把 {@link LocalLibrary#songs()} 的只读快照排乱。
     */
    public static List<LocalSong> search(List<LocalSong> songs, String query) {
        List<LocalSong> all = copySongs(songs);
        String q = norm(query);
        if (q.isEmpty()) {
            return all;
        }
        List<LocalSong> out = new ArrayList<LocalSong>();
        for (LocalSong song : all) {
            if (contains(song.title, q) || contains(song.artist, q) || contains(song.album, q)) {
                out.add(song);
            }
        }
        return out;
    }

    private static boolean contains(String field, String q) {
        String n = norm(field);
        return !n.isEmpty() && n.contains(q);
    }

    // ---------------- 公共小工具 ----------------

    /** 跳过 null 元素并预计算排序键；null / 空入参返回空列表。 */
    private static List<Entry> toEntries(List<LocalSong> songs) {
        List<Entry> out = new ArrayList<Entry>();
        if (songs == null || songs.isEmpty()) {
            return out;
        }
        for (LocalSong song : songs) {
            if (song != null) {
                out.add(new Entry(song));
            }
        }
        return out;
    }

    /** 浅拷贝，顺序不动，跳过 null 元素。 */
    private static List<LocalSong> copySongs(List<LocalSong> songs) {
        List<LocalSong> out = new ArrayList<LocalSong>();
        if (songs == null || songs.isEmpty()) {
            return out;
        }
        for (LocalSong song : songs) {
            if (song != null) {
                out.add(song);
            }
        }
        return out;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** 去首尾空白 + 小写（{@link Locale#ROOT}，避开土耳其语 i 一类区域差异）；null 当空串。 */
    private static String norm(String s) {
        return trim(s).toLowerCase(Locale.ROOT);
    }

    /** 文本比较：空串排最后（与 {@link LocalMusicScanner#TITLE_COMPARATOR} 口径一致），其余忽略大小写。 */
    private static int compareText(String x, String y) {
        if (x.isEmpty() || y.isEmpty()) {
            if (x.isEmpty() && y.isEmpty()) {
                return 0;
            }
            return x.isEmpty() ? 1 : -1;
        }
        return x.compareToIgnoreCase(y);
    }

    /**
     * 组 id 的排序器：先按显示名，同名再按 id 本身，保证结果可复现。
     *
     * <p>每次调用新建一个 {@link Collator}：它不是线程安全的，而分组在一次点击 / 一批回调里
     * 只跑一次，建对象的代价远小于「同一次刷新里两半用不同规则」的风险。
     */
    private static Comparator<String> idOrder(final Map<String, String> display) {
        final Collator collator = newNameCollator();
        return new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                String x = display.get(a);
                String y = display.get(b);
                int r = collator.compare(x == null ? "" : x, y == null ? "" : y);
                return r != 0 ? r : a.compareTo(b);
            }
        };
    }

    /**
     * 组名排序用的 Collator：<b>中文用 {@link Collator}，不用 {@code String.CASE_INSENSITIVE_ORDER}</b>。
     *
     * <p>理由：{@code CASE_INSENSITIVE_ORDER} 是逐 UTF-16 码元的 {@code compareToIgnoreCase}，
     * 汉字按码点排，读起来是乱序；{@link Locale#CHINA} 的 Collator 按拼音排，
     * 艺人 / 专辑动辄几十组时用户才找得到。强度保持默认 {@code TERTIARY}
     * （只用于排序、不用于归并，见 {@link #group}）。
     */
    private static Collator newNameCollator() {
        Collator c = Collator.getInstance(Locale.CHINA);
        c.setDecomposition(Collator.CANONICAL_DECOMPOSITION);
        return c;
    }
}
