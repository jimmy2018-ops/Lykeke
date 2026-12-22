package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 队列分组的纯函数（业务层，<b>零 {@code android.*}</b>，可 JVM 单测）。
 *
 * <p><b>它只做一件事</b>：给一串「每一行属于哪一批」的标签，算出队列页要画的
 * {@link Section} 序列。组头画在哪、这一组几首、组内是队列的第几行到第几行——
 * 全部由这里算，界面照单执行。界面自己再数一遍就是第二份真相（哪天两边的
 * 「连续」判据不一样，组头就会错位一格）。
 *
 * <p><b>切段口径：「连续的同批」才算一组，同批不相邻就是两组</b>。
 * 队列是「入队顺序」的账本：用户先放了整库、又追加了一张专辑、又追加了整库，
 * 队列页就该是【整库】【专辑】【整库】三段，而不是把两段整库合并成一段
 * （合并会让组内不再连续，拖动排序的语义也就跟着坏了）。
 *
 * <p><b>空值口径一律不抛</b>：{@code null} / 空表 → 空分组；
 * 标签表比曲目表短、或某一行没有标签 → 那一行归 {@link QueueGroup#ungrouped()}。
 * 曲库首扫未完成或旧队列刚读回来时界面拿到的就是这种数据，抛异常等于让队列页打不开。
 *
 * <p><b>线程</b>：全部是静态纯函数，不改入参、不持状态、结果一律新列表。
 */
public final class QueueGrouping {

    /**
     * 队列页的一段：一个组头 + 它下面那几行。
     *
     * <p>{@link #start} 与 {@link #count} 指的是<b>队列里的行下标</b>
     * （{@code paths} 的下标，从 0 起），不是组内的序号。
     */
    public static final class Section {
        /** 这一段的批。永不为 {@code null}（未知一律 {@link QueueGroup#ungrouped()}）。 */
        public final QueueGroup group;
        /** 首行下标（含）。 */
        public final int start;
        /** 这一段几首（恒 &gt; 0；空段不会出现在结果里）。 */
        public final int count;

        Section(QueueGroup group, int start, int count) {
            this.group = group;
            this.start = start;
            this.count = count;
        }

        /** 末行下标（不含）。 */
        public int end() {
            return start + count;
        }

        /** 第 index 行（队列下标）是不是在这一段里。 */
        public boolean contains(int index) {
            return index >= start && index < end();
        }

        @Override
        public String toString() {
            return group.key() + "[" + start + "," + end() + ")";
        }
    }

    private QueueGrouping() {
    }

    /**
     * 按「连续同批」切段。
     *
     * @param groups 每一行属于哪一批，长度通常等于队列长度；允许 {@code null}、允许短于曲目数
     * @return 段序列（按入队顺序）；没有任何一行时返回空列表
     */
    public static List<Section> sections(List<QueueGroup> groups) {
        List<Section> out = new ArrayList<Section>();
        if (groups == null || groups.isEmpty()) {
            return out;
        }
        QueueGroup current = at(groups, 0);
        int start = 0;
        for (int i = 1; i < groups.size(); i++) {
            QueueGroup next = at(groups, i);
            if (next.sameAs(current)) {
                continue;
            }
            out.add(new Section(current, start, i - start));
            current = next;
            start = i;
        }
        out.add(new Section(current, start, groups.size() - start));
        return out;
    }

    /**
     * 从「每一行的组键」切段（落盘读回来的那一侧用；键认不出归未分组）。
     *
     * @param keys 每一行的组键；{@code null} / 空表 → 空分组
     * @return 段序列
     */
    public static List<Section> sectionsOfKeys(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptyList();
        }
        List<QueueGroup> groups = new ArrayList<QueueGroup>(keys.size());
        for (String key : keys) {
            groups.add(QueueGroup.parse(key));
        }
        return sections(groups);
    }

    /**
     * 第 index 行的批。
     *
     * <p>下标越界或那一行没有标签时返回 {@link QueueGroup#ungrouped()}：
     * 界面据此画「未分组」的组头，而不是崩或画一个空标题。
     *
     * @param groups 每一行属于哪一批
     * @param index  行下标
     * @return 那一行的批；永不为 {@code null}
     */
    public static QueueGroup groupAt(List<QueueGroup> groups, int index) {
        if (groups == null || index < 0 || index >= groups.size()) {
            return QueueGroup.ungrouped();
        }
        return at(groups, index);
    }

    /**
     * 第 index 行的批在段序列里的哪一段。
     *
     * <p>拖动排序要问这一句：「这一行能不能挪到那里」=「两行在不在同一段」。
     * 界面自己算就是把切段规则复制一份，两处迟早不一致。
     *
     * @param sections {@link #sections} 的结果
     * @param index    行下标
     * @return 那一段；不在任何段里（下标越界 / 空队列）返回 {@code null}
     */
    public static Section sectionOf(List<Section> sections, int index) {
        if (sections == null || index < 0) {
            return null;
        }
        for (Section section : sections) {
            if (section.contains(index)) {
                return section;
            }
        }
        return null;
    }

    /**
     * from 行能不能挪到 to 行（<b>只在同一段内允许</b>）。
     *
     * <p>跨段拖动会破坏分组语义：那一行会变成别的批的一首歌，
     * 组头写的「专辑 · 3 首」当场就是假的。所以这里直接禁止，
     * 界面的上移 / 下移到组边界时停住即可（这是已有的「到头了就停」行为，不是新交互）。
     *
     * @param sections 段序列
     * @param from     被移动的行
     * @param to       目标行
     * @return true 表示两行在同一段里，可以挪
     */
    public static boolean sameSection(List<Section> sections, int from, int to) {
        Section a = sectionOf(sections, from);
        Section b = sectionOf(sections, to);
        return a != null && a == b;
    }

    /**
     * 段序列一共几首（等于段内 count 之和；用来自检「没漏行也没多行」）。
     *
     * @param sections 段序列
     * @return 曲目总数；{@code sections} 为 {@code null} / 空返回 0
     */
    public static int trackCount(List<Section> sections) {
        if (sections == null || sections.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (Section section : sections) {
            total += section.count;
        }
        return total;
    }

    /** 取第 index 行；越界或空项返回未分组。 */
    private static QueueGroup at(List<QueueGroup> groups, int index) {
        QueueGroup group = groups.get(index);
        return group == null ? QueueGroup.ungrouped() : group;
    }
}
