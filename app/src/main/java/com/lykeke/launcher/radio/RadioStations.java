package com.lykeke.launcher.radio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 站点列表回包的解码（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>它解的是什么</b>：码 14 / 15 / 16 的返回值是 {@code writeTypedList} 的条目序列，
 * 不是单个 int。线上的形状（AOSP {@code Parcel#writeTypedList} 的写法，取证文档 §9.3
 * 记的是每个条目内部的四字段顺序）是：
 * <pre>
 * int  N                 条目数；-1 表示整张表是 null
 * 重复 N 次：
 *   int  presence        1=有条目 0=这一格是 null
 *   若 presence == 1：
 *     int    frequency   频率，kHz
 *     int    band        0=FM 1=AM
 *     String name        台名，可空
 *     int    collection  1=收藏 0=否
 * </pre>
 *
 * <p><b>为什么要单独一个解码器而不是在 {@code data} 层直接读</b>：{@code Parcel} 是 native 对象，
 * JVM 单测里既构造不出来也调不动，把解码写在 {@code data} 层就等于「这段逻辑永远测不到」。
 * 所以解码只认 {@link Reader} 那两个方法，测试用一个按字节序列回放的假读器就能把
 * 「N 条怎么读、presence 为 0 怎么跳、名字是 null 怎么办」逐条钉死。
 *
 * <p><b>不猜</b>：条目数不合理（负数但不是 -1、超过 {@link #MAX_STATIONS}）、
 * 波段 id 不认识、频率不在合法格上，一律<b>当场放弃整张表</b>返回空列表。
 * 半真半假的列表比没有列表更糟——用户会按一个根本不存在的台去点。
 */
public final class RadioStations {

    /**
     * 一张表最多接多少条。
     *
     * <p>FM 满打满算 205 个 100 kHz 频点、AM 123 个 9 kHz 频点，加起来 328；
     * 给到 512 是留出别的固件把「扫描结果」做得更密的余量。
     * 超过它说明包读到别的东西上去了（错位），继续读只会把内存吃光。
     */
    public static final int MAX_STATIONS = 512;

    /** 列表本身是 null 时线缆写的标记值。 */
    public static final int NULL_LIST = -1;

    /**
     * 只读的 int / String 取数口（{@code Parcel} 的最小子集）。
     *
     * <p>生产实现见 {@code data/RadioBinderWire} 里的 Parcel 适配；单测实现按预置序列回放。
     */
    public interface Reader {
        /** 读一个 int；序列读完时抛 {@link Underflow}。 */
        int readInt() throws Underflow;

        /** 读一个字符串（可能是 null）；序列读完时抛 {@link Underflow}。 */
        String readString() throws Underflow;
    }

    /** 序列提前读完。解码器把它当成「这张表不可信」，不往外抛。 */
    public static final class Underflow extends Exception {
        private static final long serialVersionUID = 1L;

        /** @param message 缺了哪一段 */
        public Underflow(String message) {
            super(message);
        }
    }

    /**
     * 解一张站点表。
     *
     * @param reader 回包读器
     * @return 不可变列表；reader 为 null、表为 null、或内容不自洽时返回空列表（不返回 null）
     */
    public static List<RadioStation> decode(Reader reader) {
        if (reader == null) {
            return Collections.emptyList();
        }
        try {
            return readList(reader);
        } catch (Underflow e) {
            // 半截的回包不解：可能服务被回收，后面全是脏数据
            return Collections.emptyList();
        }
    }

    /** 真正读的地方；数量与形状不对一律当空表。 */
    private static List<RadioStation> readList(Reader reader) throws Underflow {
        int count = reader.readInt();
        if (count == NULL_LIST) {
            return Collections.emptyList();
        }
        if (count < 0 || count > MAX_STATIONS) {
            return Collections.emptyList();
        }
        List<RadioStation> stations = new ArrayList<RadioStation>(count);
        for (int i = 0; i < count; i++) {
            if (reader.readInt() == 0) {
                continue;        // presence=0：这一格是 null，跳过它继续读下一条
            }
            RadioStation station = readOne(reader);
            if (station == null) {
                return Collections.emptyList();    // 有不认识的条目 → 整张表不可信
            }
            stations.add(station);
        }
        return Collections.unmodifiableList(stations);
    }

    /** 读一条；波段不认识或频率不合法时返回 null（由调用方弃整表）。 */
    private static RadioStation readOne(Reader reader) throws Underflow {
        int frequency = reader.readInt();
        int band = reader.readInt();
        String name = reader.readString();
        boolean collection = reader.readInt() == 1;
        if (!RadioBand.isValidBand(band) || !RadioBand.isValidFrequency(band, frequency)) {
            return null;
        }
        return RadioStation.of(frequency, band, name, collection);
    }

    /** 工具类不实例化。 */
    private RadioStations() {
    }
}
