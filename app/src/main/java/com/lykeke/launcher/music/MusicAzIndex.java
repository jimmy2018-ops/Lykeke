package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 曲库「歌手」页签右侧那条 A–Z 索引的<b>分组计算</b>（纯函数，零 {@code android.*}）。
 *
 * <p><b>补的是什么</b>：歌手一多，方向键要一首一首往下走几十行才能到「周杰伦」。
 * 用户原话是「歌手凭什么只能一个一个滚」。索引条把那几十次按键压成一两次。
 *
 * <p><b>中文怎么归类（本轮口径，明确是简化）</b>：
 * <b>非 ASCII 一律归 {@code #}</b>。全工程没有汉字→拼音表
 * （{@code grep 拼音|Pinyin} 只有注释，见 {@link MusicSearchIndex} 的同类说明），
 * 自建一张表是上千行数据、还要按多音字兜底，属独立一块活。
 * 本轮先把「英文歌手能按字母跳」这条主路径做通，中文歌手全部落在 {@code #}，
 * 下一轮补拼音表之后只需改本类的 {@link #bucketOf(String)} 一处，界面与焦点链一行都不用动。
 *
 * <p><b>为什么输出按桶排序而不是按输入顺序</b>：索引条是**固定顺序**的一条竖栏
 * （A→Z→#）。桶顺序跟输入顺序一致的话，桶在名字里出现的先后会决定栏里的次序，
 * 同一个曲库按专辑页 / 歌手页切换时栏还会换顺序——用户永远记不住它在哪。
 * 这里一律按 {@link #LETTERS} 的次序输出。
 *
 * <p><b>同一个桶散在多处时取「第一次出现」</b>：{@code LocalGrouping} 按中文 Collator
 * 排序，中英文混排时同一个桶可能不连续（例如 {@code B…} 之后又来一个 {@code B}）。
 * 跳转目标只认<b>最小下标</b>——「跳到该字母的第一组」就是派单写的那一句。
 *
 * <p><b>空名字 / null</b>：一律归 {@code #}，不抛异常。曲库里「未知歌手」是常态
 * （元数据缺失），把它当成崩溃源等于让一张缺标签的 MP3 打死整页。
 *
 * <p><b>分层</b>：本类只 import {@code java.util.*}，可在 JVM 单测里直接跑
 * （见 {@code music/MusicAzIndexTest}）。
 */
public final class MusicAzIndex {

    /** A–Z 的 26 个字母（顺序即索引栏的竖排顺序）。 */
    public static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    /** 「其他」桶的下标（等于 A–Z 的个数），对应索引栏最后一个 {@code #}。 */
    public static final int BUCKET_OTHER = LETTERS.length();

    /** 「其他」桶在索引栏上显示的字。 */
    public static final char OTHER_CHAR = '#';

    /** 桶的总数（27：A–Z + #）。 */
    public static final int BUCKET_COUNT = BUCKET_OTHER + 1;

    private MusicAzIndex() {
    }

    /**
     * 一个索引项：某个桶在组列表里的<b>第一组</b>。
     *
     * <p>{@code count} 只用于界面的「这一字母下有几组」提示与单测断言，
     * 跳转只看 {@code firstIndex}。
     */
    public static final class Section {
        /** 桶下标：0–25 为 A–Z，{@link #BUCKET_OTHER} 为 {@code #}。 */
        public final int bucket;
        /** 该桶在组列表里最小的一组下标。 */
        public final int firstIndex;
        /** 该桶下共有几组。 */
        public final int count;

        Section(int bucket, int firstIndex, int count) {
            this.bucket = bucket;
            this.firstIndex = firstIndex;
            this.count = count;
        }

        /** 这一项在索引栏上显示的字（{@code 'A'}…{@code 'Z'} / {@code '#'}）。 */
        public char letter() {
            return letterOf(bucket);
        }

        @Override
        public String toString() {
            return letter() + "@" + firstIndex + "x" + count;
        }
    }

    /**
     * 名字归到哪个桶。
     *
     * @param name 组名（歌手名 / 专辑名…）；{@code null} / 空串 / 非 ASCII 首字归
     *             {@link #BUCKET_OTHER}
     * @return 桶下标 0–25 或 {@link #BUCKET_OTHER}
     */
    public static int bucketOf(String name) {
        if (name == null) {
            return BUCKET_OTHER;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;               // 名字前面有空格不算「首字」
            }
            int index = LETTERS.indexOf(Character.toUpperCase(c));
            return index < 0 ? BUCKET_OTHER : index;
        }
        return BUCKET_OTHER;
    }

    /**
     * 桶下标 → 索引栏上的字。
     *
     * @param bucket 0–25 或 {@link #BUCKET_OTHER}；越界归 {@link #OTHER_CHAR}
     * @return 显示字符
     */
    public static char letterOf(int bucket) {
        if (bucket < 0 || bucket >= LETTERS.length()) {
            return OTHER_CHAR;
        }
        return LETTERS.charAt(bucket);
    }

    /**
     * 算出索引栏要画哪几项（按 A→Z→# 的固定次序）。
     *
     * @param names 组名表（顺序 = 列表里的行顺序；{@code LocalGrouping} 已排好序）
     * @return 每一项带着「该桶的第一组下标」；没有内容时返回空表（**整条栏隐藏**）
     */
    public static List<Section> sections(List<String> names) {
        List<Section> out = new ArrayList<Section>();
        if (names == null || names.isEmpty()) {
            return out;
        }
        int[] firstIndex = new int[BUCKET_COUNT];
        int[] counts = new int[BUCKET_COUNT];
        for (int i = 0; i < BUCKET_COUNT; i++) {
            firstIndex[i] = -1;
        }
        for (int i = 0; i < names.size(); i++) {
            int bucket = bucketOf(names.get(i));
            if (firstIndex[bucket] < 0) {
                firstIndex[bucket] = i;     // 「第一次出现」就是跳转目标
            }
            counts[bucket]++;
        }
        for (int bucket = 0; bucket < BUCKET_COUNT; bucket++) {
            if (firstIndex[bucket] >= 0) {
                out.add(new Section(bucket, firstIndex[bucket], counts[bucket]));
            }
        }
        return out;
    }

    /**
     * 组列表 → 组名表（界面手上是 {@code LocalGrouping.Group}，本类只认字符串）。
     *
     * @param groups 组表；{@code null} 返回空表
     * @return 组名表；永不为 {@code null}
     */
    public static List<String> namesOf(List<LocalGrouping.Group> groups) {
        List<String> out = new ArrayList<String>();
        if (groups == null) {
            return out;
        }
        for (int i = 0; i < groups.size(); i++) {
            LocalGrouping.Group group = groups.get(i);
            out.add(group == null ? null : group.name);
        }
        return out;
    }

    /**
     * 某个桶的第一组下标（跳转用）。
     *
     * @param sections {@link #sections(List)} 的结果
     * @param bucket   桶下标
     * @return 第一组下标；该桶没有内容时返回 {@code -1}
     */
    public static int firstIndexOf(List<Section> sections, int bucket) {
        if (sections == null) {
            return -1;
        }
        for (int i = 0; i < sections.size(); i++) {
            Section section = sections.get(i);
            if (section != null && section.bucket == bucket) {
                return section.firstIndex;
            }
        }
        return -1;
    }
}
