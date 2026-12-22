package com.lykeke.launcher.radio;

/**
 * 收音机站点列表里的一条（业务领域层纯数据，零 {@code android.*}）。
 *
 * <p><b>它对应服务端的 {@code List<IFrequency>}</b>（码 14 / 15 / 16 的返回值）。
 * 本类<b>不是</b>平台侧那个 Parcelable 的等价实现：平台类带 {@code writeToParcel} /
 * {@code CREATOR}、字段名与 setter，而红线明确「不许新建同名厂商类」。
 * 本类是只读的值对象——四个字段一次读进来就不可变，这正是界面需要的全部。
 *
 * <p><b>字段含义来自取证文档 §9.3</b>（写入顺序与读取顺序一致）：
 * <pre>
 * int    frequency   频率，kHz
 * int    band        0=FM 1=AM
 * String name        台名，可空
 * int    collection  1=收藏 0=否
 * </pre>
 *
 * <p><b>为什么不复用 {@link RadioSnapshot}</b>：快照是「此刻正在听什么」（含状态码），
 * 站点是「列表里有哪些台」（含台名与收藏标记）。两者的来源码、生命周期与界面位置都不同，
 * 合并会逼着快照带一个只有列表才有的 {@code name} 字段。
 */
public final class RadioStation {

    /** 频率（kHz）。 */
    public final int frequency;

    /** 波段 id（{@link RadioBand#FM_ID} / {@link RadioBand#AM_ID}）。 */
    public final int bandId;

    /** 台名；服务端返回 null 或空串时是空串，不是 null（界面不必到处判空）。 */
    public final String name;

    /** 是否已收藏。 */
    public final boolean collection;

    private RadioStation(int frequency, int bandId, String name, boolean collection) {
        this.frequency = frequency;
        this.bandId = bandId;
        this.name = name == null ? "" : name;
        this.collection = collection;
    }

    /**
     * 造一条站点。
     *
     * @param frequency  频率（kHz）
     * @param bandId     波段 id
     * @param name       台名，null 按空串
     * @param collection 是否已收藏
     */
    public static RadioStation of(int frequency, int bandId, String name, boolean collection) {
        return new RadioStation(frequency, bandId, name, collection);
    }

    /** 波段名字（"FM" / "AM" / "未知波段"）。 */
    public String bandName() {
        return RadioBand.nameOf(bandId);
    }

    /**
     * 频率的人话显示，与 {@link RadioSnapshot#frequencyText()} 同一口径。
     *
     * <p>界面上一行写「FM 87.5」还是「FM 87.50」，必须与顶部那个大读数一致，
     * 否则同一个频点在一页里出现两种写法。因此换算只有 {@link RadioFrequency} 一处实现。
     *
     * @return 例如 {@code "87.5"} / {@code "531"}
     */
    public String frequencyText() {
        return RadioFrequency.textOf(bandId, frequency);
    }

    /**
     * 一行字：台名 + 波段 + 频率（台名为空时只剩后两项）。
     *
     * @return 例如 {@code "交通广播 · FM 87.5"}
     */
    public String label() {
        String tail = bandName() + " " + frequencyText();
        return name.isEmpty() ? tail : name + " · " + tail;
    }

    @Override
    public String toString() {
        return "RadioStation{" + label() + (collection ? " 收藏" : "") + "}";
    }
}
