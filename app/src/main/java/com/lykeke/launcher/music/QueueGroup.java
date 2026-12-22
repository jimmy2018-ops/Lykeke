package com.lykeke.launcher.music;

/**
 * 播放队列里「这一批歌从哪来」的值对象（业务层，<b>零 {@code android.*}</b>）。
 *
 * <p><b>为什么要有组</b>：{@link PlayQueue} 原来是一串平铺路径。混着播的时候
 * （先整库、再从一张专辑「加入队列」、再追加一个文件夹），队列页看到的是一串歌名，
 * <b>看不出边界在哪</b>——用户不知道「从这里开始已经不是刚才那张专辑了」。
 * 组就是那道边界。
 *
 * <p><b>组键 = 「这批歌是怎么进来的」，不是风格 / 不是专辑名本身</b>。
 * 所以「周杰伦的专辑 A」与「周杰伦的专辑 B」是两个组，
 * 而「两次都从整库进来」也是两个组（{@link QueueGrouping} 按入队顺序切段、不合并）。
 *
 * <p><b>只有四种批真的能起播</b>（本轮核过全部入口）：
 * <ul>
 *   <li>{@link #library()}——点曲库某一行 / 「全部播放」→ {@code MusicPageController#playAt}，
 *       队列按<b>整份本地曲库</b>重建；收藏页 / 歌单页 / 最近播放页点歌也走这一条，
 *       所以它们产出的也是「本地曲库」而不是各自的批（队列里真的是整库，不能骗用户）；</li>
 *   <li>{@link #album} / {@link #artist} / {@link #folder}——专辑 / 艺人 / 文件夹详情页的
 *       「播放」与点曲目行，队列换成<b>这一组</b>；「加入队列」把这一组追加到末尾。</li>
 * </ul>
 *
 * <p><b>云盘目录 / 收音机 / 播放列表 / 最近播放不造组</b>：云盘与收音机根本不进队列
 * （{@code MusicPageController#playQueuePath} 直接拒绝这两档），播放列表与最近播放点歌
 * 走的是 {@code playAt} 的整库重建。给不存在的批造一个组，队列页就会出现
 * 「看得出边界、但边界是假的」——比没有边界更坏。
 *
 * <p><b>落盘只存一个键</b>：{@link #key()} 是「前缀:名字」的可读串
 * （{@code library} / {@code album:叶惠美}），{@link #parse} 认不出的键一律
 * 落到 {@link #UNGROUPED}——脏数据不许让队列页崩，也不许让用户丢掉队列。
 */
public final class QueueGroup {

    /** 整份本地曲库（点曲库某一行 / 全部播放 / 收藏页 / 歌单页 / 最近播放点歌）。 */
    public static final int KIND_LIBRARY = 0;
    /** 某一张专辑（专辑详情页的「播放」与点曲目行）。 */
    public static final int KIND_ALBUM = 1;
    /** 某一个歌手（艺人详情页）。 */
    public static final int KIND_ARTIST = 2;
    /** 某一个文件夹（文件夹详情页）。 */
    public static final int KIND_FOLDER = 3;
    /** 兜底：组键认不出（脏数据 / 将来新增的种类由老版本读到）。 */
    public static final int KIND_UNGROUPED = 4;

    /** 整库那一组（不带名字：整库只有一份）。 */
    public static final QueueGroup LIBRARY = new QueueGroup(KIND_LIBRARY, "");
    /** 兜底组：不知道这批歌从哪来。 */
    public static final QueueGroup UNGROUPED = new QueueGroup(KIND_UNGROUPED, "");

    /** 整库组的落盘前缀。 */
    private static final String KEY_LIBRARY = "library";
    /** 未分组组的落盘前缀。 */
    private static final String KEY_UNGROUPED = "ungrouped";
    private static final String KEY_ALBUM = "album";
    private static final String KEY_ARTIST = "artist";
    private static final String KEY_FOLDER = "folder";

    /** 种类（{@link #KIND_LIBRARY} 等）。 */
    private final int kind;
    /** 专辑 / 歌手 / 文件夹的名字；整库与未分组为空串。 */
    private final String name;

    private QueueGroup(int kind, String name) {
        this.kind = kind;
        this.name = name == null ? "" : name.trim();
    }

    /** 整份本地曲库那一组。 */
    public static QueueGroup library() {
        return LIBRARY;
    }

    /** 兜底组（组键认不出时归到这里）。 */
    public static QueueGroup ungrouped() {
        return UNGROUPED;
    }

    /**
     * 某一张专辑那一组。
     *
     * @param album 专辑名；空名归成「未知专辑」，避免出现一个没有标题的组头
     */
    public static QueueGroup album(String album) {
        return named(KIND_ALBUM, album);
    }

    /**
     * 某一个歌手那一组。
     *
     * @param artist 歌手名；空名归成「未知歌手」
     */
    public static QueueGroup artist(String artist) {
        return named(KIND_ARTIST, artist);
    }

    /**
     * 某一个文件夹那一组。
     *
     * @param folder 文件夹名；空名归成「未知文件夹」
     */
    public static QueueGroup folder(String folder) {
        return named(KIND_FOLDER, folder);
    }

    /** 造一个带名字的组；空名换成占位名（组头不能空着）。 */
    private static QueueGroup named(int kind, String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            trimmed = placeholder(kind);
        }
        return new QueueGroup(kind, trimmed);
    }

    /** 某一类的占位名（与 {@link LocalGrouping} 的三个占位名同口径）。 */
    private static String placeholder(int kind) {
        switch (kind) {
            case KIND_ALBUM:
                return LocalGrouping.UNKNOWN_ALBUM;
            case KIND_ARTIST:
                return LocalGrouping.UNKNOWN_ARTIST;
            case KIND_FOLDER:
                return LocalGrouping.UNKNOWN_FOLDER;
            default:
                return "";
        }
    }

    /** 种类。 */
    public int kind() {
        return kind;
    }

    /** 组的名字（专辑 / 歌手 / 文件夹名）；整库与未分组为空串。 */
    public String name() {
        return name;
    }

    /** 是不是兜底组（整库 / 未分组都算「没有细分的批」）。 */
    public boolean isFallback() {
        return kind == KIND_LIBRARY || kind == KIND_UNGROUPED;
    }

    /**
     * 落盘用的键。
     *
     * <p>形如 {@code library} / {@code album:叶惠美}。名字里带冒号不碍事：
     * {@link #parse} 只按<b>第一个</b>冒号切，后面整段都是名字。
     *
     * @return 永不为 {@code null}
     */
    public String key() {
        switch (kind) {
            case KIND_ALBUM:
                return KEY_ALBUM + ":" + name;
            case KIND_ARTIST:
                return KEY_ARTIST + ":" + name;
            case KIND_FOLDER:
                return KEY_FOLDER + ":" + name;
            case KIND_LIBRARY:
                return KEY_LIBRARY;
            default:
                return KEY_UNGROUPED;
        }
    }

    /**
     * 读回落盘键。
     *
     * <p><b>认不出的一律归 {@link #UNGROUPED}，不抛异常</b>：盘上的组名可能是
     * 将来某个版本写的、也可能被断电截断；认不出只是「这一批不知道从哪来」，
     * 不该让它把整条队列判成坏数据（那就等于清空用户的队列）。
     *
     * @param key 落盘键；{@code null} / 空串 / 未知前缀都归未分组
     * @return 对应的组，永不为 {@code null}
     */
    public static QueueGroup parse(String key) {
        if (key == null) {
            return UNGROUPED;
        }
        String text = key.trim();
        if (text.isEmpty()) {
            return UNGROUPED;
        }
        int colon = text.indexOf(':');
        String prefix = colon < 0 ? text : text.substring(0, colon);
        String payload = colon < 0 ? "" : text.substring(colon + 1);
        if (KEY_LIBRARY.equalsIgnoreCase(prefix)) {
            return LIBRARY;
        }
        if (KEY_UNGROUPED.equalsIgnoreCase(prefix)) {
            return UNGROUPED;
        }
        int kind = kindOfPrefix(prefix);
        if (kind == KIND_UNGROUPED) {
            return UNGROUPED;                  // 未知前缀：不猜，归兜底
        }
        String trimmed = payload.trim();
        if (trimmed.isEmpty()) {
            return UNGROUPED;                  // 有前缀没名字：同样是脏数据
        }
        return new QueueGroup(kind, trimmed);
    }

    /** 前缀 → 种类；不认识返回 {@link #KIND_UNGROUPED}。 */
    private static int kindOfPrefix(String prefix) {
        if (KEY_ALBUM.equalsIgnoreCase(prefix)) {
            return KIND_ALBUM;
        }
        if (KEY_ARTIST.equalsIgnoreCase(prefix)) {
            return KIND_ARTIST;
        }
        if (KEY_FOLDER.equalsIgnoreCase(prefix)) {
            return KIND_FOLDER;
        }
        return KIND_UNGROUPED;
    }

    /** 两个组是不是同一批（种类与名字都相同）。 */
    public boolean sameAs(QueueGroup other) {
        return other != null && other.kind == kind && other.name.equals(name);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof QueueGroup && sameAs((QueueGroup) other);
    }

    @Override
    public int hashCode() {
        return kind * 31 + name.hashCode();
    }

    @Override
    public String toString() {
        return key();
    }
}
