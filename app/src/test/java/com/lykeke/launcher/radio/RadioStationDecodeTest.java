package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>怎么测才不是假测试</b>：真正的 {@code Parcel} 是 native 对象，JVM 上构造不出来。
 * 所以本测试用两样东西：
 * <ol>
 *   <li><b>字节序列</b>——按 AOSP {@code Parcel} 的写入口径（int 大端 4 字节、
 *       String 用「长度 + UTF-16 字符」、null String 写 -1）拼一段回包，
 *       再用一个按字节回放的 {@link ByteReader} 读它。这样测的是「线上真实的字节形状」，
 *       而不是「我们自己编的假格式」。</li>
 *   <li><b>假读器</b>——{@link ScriptReader} 直接按脚本吐 int / String，
 *       用来把「数量不对怎么处理」这类边界一条条钉死，不必每次都拼字节。</li>
 * </ol>
 *
 * <p><b>守五条不变量</b>（每条错了都是真车上的故障）：
 * <ol>
 *   <li><b>字段顺序</b>：frequency → band → name → collection（取证文档 §9.3）；</li>
 *   <li><b>条目数与 presence</b>：{@code writeTypedList} 的口径，null 条目要跳过；</li>
 *   <li><b>null 表</b>：长度写 -1 时给空表，不是 null；</li>
 *   <li><b>脏数据整表丢弃</b>：不认识的波段 / 非法频率一律弃整表，不拼半真半假；</li>
 *   <li><b>不越界读</b>：条目数离谱（超过上限）时立刻返回，不按它去分配内存。</li>
 * </ol>
 */
public class RadioStationDecodeTest {

    // ---------------- 1. 用真实字节序列解 ----------------

    /**
     * 一条完整的表：两个台，字段顺序按取证文档 §9.3。
     *
     * <p>这段字节是手写的「回包」，不是从我们自己代码里导出来的——
     * 若解码器把 frequency 与 band 读反了，两个台的波段会变成 87500 / 98000，断言立刻红。
     */
    @Test
    public void decodesATwoStationListFromRawBytes() throws IOException {
        byte[] reply = listOf(
                stationBytes(87500, RadioBand.FM_ID, "交通广播", 0),
                stationBytes(531, RadioBand.AM_ID, null, 1));

        List<RadioStation> stations = RadioStations.decode(new ByteReader(reply));

        assertEquals("两条都要读出来", 2, stations.size());

        RadioStation fm = stations.get(0);
        assertEquals("frequency 是第一个 int", 87500, fm.frequency);
        assertEquals("band 是第二个 int", RadioBand.FM_ID, fm.bandId);
        assertEquals("name 是第一个 String", "交通广播", fm.name);
        assertFalse("collection 是第二个 int，0 表示没收藏", fm.collection);
        assertEquals("FM", fm.bandName());
        assertEquals("87.5", fm.frequencyText());

        RadioStation am = stations.get(1);
        assertEquals(531, am.frequency);
        assertEquals(RadioBand.AM_ID, am.bandId);
        assertEquals("null 台名必须落成空串，不是 null", "", am.name);
        assertTrue("collection 为 1 表示已收藏", am.collection);
        assertEquals("531 kHz", RadioFrequency.displayOf(am.bandId, am.frequency));
    }

    /** 空表：只有条目数 0，一个字节都不多读。 */
    @Test
    public void decodesAnEmptyList() throws IOException {
        List<RadioStation> stations = RadioStations.decode(new ByteReader(listOf()));
        assertNotNull("空表也是列表，不许返回 null", stations);
        assertTrue(stations.isEmpty());
    }

    /** 表本身是 null（长度写 -1）→ 空表。 */
    @Test
    public void nullListDecodesToEmptyList() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeInt(RadioStations.NULL_LIST);
        out.flush();
        assertTrue(RadioStations.decode(new ByteReader(buffer.toByteArray())).isEmpty());
    }

    /**
     * 中间夹一个 null 条目（presence = 0）：跳过它，后面的照读。
     *
     * <p>这是 {@code writeTypedList} 的真实形状——列表允许有空位。
     * 把 presence 当成条目本体去读，整张表会从那里开始错位。
     */
    @Test
    public void skipsNullEntriesAndKeepsReading() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeInt(3);
        writePresence(out, false);                               // 第 1 格是 null
        writePresence(out, true);
        writeStation(out, 98000, RadioBand.FM_ID, "音乐台", 1);
        writePresence(out, true);
        writeStation(out, 999, RadioBand.AM_ID, null, 0);
        out.flush();

        List<RadioStation> stations = RadioStations.decode(new ByteReader(buffer.toByteArray()));
        assertEquals("null 那格不出条目，剩下两条都要在", 2, stations.size());
        assertEquals(98000, stations.get(0).frequency);
        assertEquals(999, stations.get(1).frequency);
    }

    // ---------------- 2. 用脚本读器钉边界 ----------------

    /** 不认识的波段 id → 整张表丢弃（按波段算出的格就不可信了）。 */
    @Test
    public void unknownBandDiscardsTheWholeList() {
        ScriptReader reader = new ScriptReader()
                .ints(2)
                .ints(1, 87500, RadioBand.FM_ID, 0)          // 合法的一条
                .ints(1, 98000, 7, 0);                        // 波段 7 不认识
        assertTrue("有一条坏数据就整张表不可信", RadioStations.decode(reader).isEmpty());
    }

    /** 频率不在该波段的格上 → 同样整表丢弃。 */
    @Test
    public void illegalFrequencyDiscardsTheWholeList() {
        ScriptReader reader = new ScriptReader()
                .ints(1)
                .ints(1, 87550, RadioBand.FM_ID, 0);          // 87550 不在 100 的格上
        assertTrue(RadioStations.decode(reader).isEmpty());
    }

    /** 条目数超过上限：立刻放弃，不按它去分配（防内存被吃光）。 */
    @Test
    public void absurdCountIsRejectedBeforeAllocating() {
        ScriptReader reader = new ScriptReader().ints(RadioStations.MAX_STATIONS + 1);
        assertTrue(RadioStations.decode(reader).isEmpty());
        assertEquals("只读了那一个 int 就该停手", 1, reader.reads());
    }

    /** 负数但不是 -1 的条目数也是脏数据。 */
    @Test
    public void negativeCountOtherThanMinusOneIsRejected() {
        assertTrue(RadioStations.decode(new ScriptReader().ints(-7)).isEmpty());
        assertTrue(RadioStations.decode(new ScriptReader().ints(Integer.MIN_VALUE)).isEmpty());
    }

    /** 回包提前读完 → 空表，不抛（服务被回收时真会这样）。 */
    @Test
    public void truncatedReplyYieldsEmptyListInsteadOfThrowing() {
        ScriptReader reader = new ScriptReader()
                .ints(2)
                .ints(1, 87500, RadioBand.FM_ID);             // name 与 collection 缺失
        assertTrue(RadioStations.decode(reader).isEmpty());
    }

    /** 读器为 null 也给空表，不抛。 */
    @Test
    public void nullReaderYieldsEmptyList() {
        assertTrue(RadioStations.decode(null).isEmpty());
    }

    /** 上限本身是合法的：正好 512 条要能读出来。 */
    @Test
    public void countAtTheLimitIsAccepted() {
        ScriptReader reader = new ScriptReader().ints(RadioStations.MAX_STATIONS);
        for (int i = 0; i < RadioStations.MAX_STATIONS; i++) {
            reader.ints(0);                                   // 全部是 null 条目，只验计数
        }
        assertTrue(RadioStations.decode(reader).isEmpty());
        assertEquals("该读的都要读到", 1 + RadioStations.MAX_STATIONS, reader.reads());
    }

    // ---------------- 3. 解出来的表不可变 ----------------

    /** 返回的表是只读视图：界面改不动它，也就不会改到别人手里那份。 */
    @Test
    public void decodedListIsUnmodifiable() throws IOException {
        byte[] reply = listOf(stationBytes(87500, RadioBand.FM_ID, "台", 0));
        List<RadioStation> stations = RadioStations.decode(new ByteReader(reply));
        try {
            stations.add(RadioStation.of(98000, RadioBand.FM_ID, "x", false));
            throw new AssertionError("解出来的表必须是只读的");
        } catch (UnsupportedOperationException expected) {
            // 正是期望的行为
        }
    }

    // ---------------- 4. 站点自身 ----------------

    /** 台名的三种情形：有名字 / 空串 / null（null 落成空串）。 */
    @Test
    public void stationNameIsNeverNull() {
        assertEquals("", RadioStation.of(87500, RadioBand.FM_ID, null, false).name);
        assertEquals("", RadioStation.of(87500, RadioBand.FM_ID, "", false).name);
        assertEquals("台", RadioStation.of(87500, RadioBand.FM_ID, "台", false).name);
    }

    /** 一行的写法：有名字时「名字 · 波段 频率」，没名字时只有「波段 频率」。 */
    @Test
    public void stationLabelFallsBackToBandAndFrequency() {
        assertEquals("交通广播 · FM 87.5",
                RadioStation.of(87500, RadioBand.FM_ID, "交通广播", false).label());
        assertEquals("FM 87.5", RadioStation.of(87500, RadioBand.FM_ID, "", false).label());
        assertEquals("AM 531", RadioStation.of(531, RadioBand.AM_ID, null, false).label());
    }

    /** 未知波段的台也要能显示（不崩、不编名字）。 */
    @Test
    public void unknownBandStationStillRenders() {
        RadioStation station = RadioStation.of(12345, 7, "怪台", true);
        assertNotNull(station.label());
        assertFalse(station.label().trim().isEmpty());
        assertTrue(station.label().contains("12345"));
        assertNotNull(station.toString());
    }

    // ---------------- 5. 字节构造工具 ----------------

    /** 拼一张表：条目数 + 每格 {@code presence=1} + 条目本体。 */
    private static byte[] listOf(byte[]... stations) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeInt(stations.length);
        for (byte[] station : stations) {
            writePresence(out, true);
            out.write(station);
        }
        out.flush();
        return buffer.toByteArray();
    }

    /** 一条站点的字节（frequency / band / name / collection）。 */
    private static byte[] stationBytes(int frequency, int band, String name, int collection)
            throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        writeStation(out, frequency, band, name, collection);
        out.flush();
        return buffer.toByteArray();
    }

    /** 按 {@code IFrequency.writeToParcel} 的顺序写一条。 */
    private static void writeStation(DataOutputStream out, int frequency, int band, String name,
                                     int collection) throws IOException {
        out.writeInt(frequency);
        out.writeInt(band);
        if (name == null) {
            out.writeInt(-1);                    // Parcel 里 null String 就是长度 -1
        } else {
            out.writeInt(name.length());
            out.writeChars(name);                // UTF-16，与 Parcel#writeString 一致
        }
        out.writeInt(collection);
    }

    /** 写一个 presence 标记。 */
    private static void writePresence(DataOutputStream out, boolean present) throws IOException {
        out.writeInt(present ? 1 : 0);
    }

    // ---------------- 6. 两个读器实现 ----------------

    /**
     * 按字节回放的读器：解 int（大端 4 字节）与 String（长度 + UTF-16）。
     *
     * <p>它模拟的就是 {@code Parcel} 在 JVM 上的行为——不能真的 {@code new Parcel()}，
     * 但字节口径必须与它一致，否则测的就不是线上格式。
     */
    private static final class ByteReader implements RadioStations.Reader {
        private final byte[] data;
        private int pos;

        ByteReader(byte[] data) {
            this.data = data;
        }

        @Override
        public int readInt() throws RadioStations.Underflow {
            if (pos + 4 > data.length) {
                throw new RadioStations.Underflow("int 越界");
            }
            int value = ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            pos += 4;
            return value;
        }

        @Override
        public String readString() throws RadioStations.Underflow {
            int length = readInt();
            if (length < 0) {
                return null;                     // Parcel 用 -1 表示 null
            }
            if (pos + length * 2 > data.length) {
                throw new RadioStations.Underflow("字符串越界");
            }
            char[] chars = new char[length];
            for (int i = 0; i < length; i++) {
                chars[i] = (char) (((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF));
                pos += 2;
            }
            return new String(chars);
        }
    }

    /**
     * 按脚本吐值的读器：{@code ints(...)} 依次塞进去，String 也走同一个队列（记成 null）。
     *
     * <p>为什么不给 String 单独开一个方法：边界用例关心的是「int 的数量对不对」，
     * 台名在这些用例里是 filler，写成 null 更省事也不会掩盖问题——真名由字节那组测。
     */
    private static final class ScriptReader implements RadioStations.Reader {
        private final List<Integer> values = new ArrayList<Integer>();
        private int cursor;

        /** 塞一串 int。 */
        ScriptReader ints(int... items) {
            for (int item : items) {
                values.add(Integer.valueOf(item));
            }
            return this;
        }

        /** 已经读掉几个值。 */
        int reads() {
            return cursor;
        }

        @Override
        public int readInt() throws RadioStations.Underflow {
            if (cursor >= values.size()) {
                throw new RadioStations.Underflow("脚本读完");
            }
            return values.get(cursor++).intValue();
        }

        @Override
        public String readString() throws RadioStations.Underflow {
            if (cursor >= values.size()) {
                throw new RadioStations.Underflow("脚本读完");
            }
            cursor++;
            return null;
        }
    }
}
