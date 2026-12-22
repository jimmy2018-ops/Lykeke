package com.lykeke.launcher.music.tag;

/**
 * 一首 MP3 的 ID3v2 标签值对象（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p><b>不可变</b>：改标签只能造新的（{@link #withTitle} 一族），不存在「读到一半被人改掉」
 * 的中间态。读到空标签时字段是空串 / 空数组，<b>永远是空值不是 null</b>，
 * 调用方不必到处判空——这是「读不到标签不抛异常」那条要求的另一半。
 *
 * <p><b>为什么不带 duration / bitrate</b>：那两个数在音频帧里，要从字节流算（或者交给
 * {@code MediaMetadataRetriever}）。这个类只管 ID3 标签本身，混进来就成了半个解码器。
 */
public final class Id3Tag {

    /** 空标签：四个字段都空。读不到标签、文件不存在、格式不对时统一用它。 */
    public static final Id3Tag EMPTY = new Id3Tag("", "", "", null);

    private final String title;
    private final String artist;
    private final String album;
    private final byte[] cover;

    public Id3Tag(String title, String artist, String album, byte[] cover) {
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
        this.album = album == null ? "" : album;
        this.cover = cover == null || cover.length == 0 ? null : cover.clone();
    }

    /** 标题；没有时是空串。 */
    public String title() {
        return title;
    }

    /** 艺术家；没有时是空串。 */
    public String artist() {
        return artist;
    }

    /** 专辑；没有时是空串。 */
    public String album() {
        return album;
    }

    /** 封面图字节（PNG / JPEG）；没有时是 null。 */
    public byte[] cover() {
        return cover == null ? null : cover.clone();
    }

    /** 有没有封面。 */
    public boolean hasCover() {
        return cover != null;
    }

    /**
     * 封面图的 MIME 类型，靠魔数判。
     *
     * @return {@code image/png} / {@code image/jpeg}；没有封面或认不出返回空串
     */
    public String coverMime() {
        return Id3Frames.mimeOf(cover);
    }

    /** 四个字段全空？ */
    public boolean isEmpty() {
        return title.isEmpty() && artist.isEmpty() && album.isEmpty() && cover == null;
    }

    /** 换标题，其余照旧。 */
    public Id3Tag withTitle(String value) {
        return new Id3Tag(value, artist, album, cover);
    }

    /** 换艺术家，其余照旧。 */
    public Id3Tag withArtist(String value) {
        return new Id3Tag(title, value, album, cover);
    }

    /** 换专辑，其余照旧。 */
    public Id3Tag withAlbum(String value) {
        return new Id3Tag(title, artist, value, cover);
    }

    /** 换封面，其余照旧；传 null 表示去掉封面。 */
    public Id3Tag withCover(byte[] value) {
        return new Id3Tag(title, artist, album, value);
    }

    @Override
    public String toString() {
        return "Id3Tag{title=" + title + ", artist=" + artist + ", album=" + album
                + ", cover=" + (cover == null ? 0 : cover.length) + "B}";
    }
}
