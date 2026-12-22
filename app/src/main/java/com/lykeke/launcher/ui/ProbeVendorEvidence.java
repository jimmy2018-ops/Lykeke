package com.lykeke.launcher.ui;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.IPlatformProbe;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * 换成了一张候选表，按「类在 / 有 {@code public static get(Context)} / 返回非 null」逐条试，
 * 命中即停。这套探测在没命中时<b>行为与改前完全一致</b>（车控置灰），因此用户从界面上
 * 分不出「试过四条都不通」和「压根没试」——本条证据就是把这个差别写出来给人看。
 *
 * <p><b>为什么不碰系统</b>：结论全部来自启动时算好并缓存的 {@link IPlatformProbe}，
 * 本类不 {@code Class.forName}、不 {@code invoke}、不读存储，因此可在 JVM 单测里逐格钉住。
 * 反射只在 {@code data} 层，这条分层红线不动。
 *
 * <p><b>与探测同源</b>：「命中第几个」「命中哪个类名」两个值由 {@code data/VendorApiResolver}
 * 在同一次探测里一起算出，经 {@code data/PlatformProbeImpl} 的 final 字段原样传到这里。
 * 三处显示的序号与实际取用的实例因此必然一致。
 *
 * <p><b>序号对人是从 1 数起的</b>：契约里的 {@code vehicleSdkCandidateIndex()} 是 0-based
 * （与数组下标一致），界面上写「第 N 个候选」时按 N = 下标 + 1——没有人会说「命中第 0 个候选」。
 * 换算只在本类一处做，别处不再各算一遍。
 *
 * <p><b>文案取法与 {@link ProbeKeyEvidence} 共用</b>：{@code string} / {@code format} 的兜底规则
 * （取不到给空串、占位符对不上退回模式串）只写一份，两个证据类调同一处。
 *
 * <p><b>唯一一处刻意的重复</b>：「查了什么」那句把候选表四条类名列了出来，而表本身在
 * {@code data/VendorApiCandidates}。这是派单 §6.2 的要求——诊断页要让人看见到底试了哪四条，
 * 不能只说「试了候选表」。代价是加候选时得同步改 {@code strings.xml} 里那句文案；
 * 之所以接受，是因为它只影响展示的完整度，不影响任何判定（判定只认 {@code data} 那张表）。
 */
public final class ProbeVendorEvidence {

    /** 证据表里的一条：标题 + 三行细节，全部是最终展示文本。 */
    public static final class Entry {

        private final String title;
        private final List<String> lines;

        Entry(String title, List<String> lines) {
            this.title = title;
            this.lines = lines;
        }

        /** 标题行，形如「车控接口自动发现（命中第 2 个候选）」。 */
        public String title() {
            return title;
        }

        /** 细节行，依次是「查了什么 / 查到什么 / 结论」，永不为 null。 */
        public List<String> lines() {
            return lines;
        }
    }

    /**
     * 把一份探测结果翻成证据表。
     *
     * @param probe 启动时算好的探测结果；null 按「四候选全不通」处理，与车控置灰口径一致
     * @param text  字符串解析器；null 时全部得到空串，不崩
     * @return 恒定一条证据（车控入口只有一张候选表），永不为 null
     */
    public static List<Entry> of(IPlatformProbe probe, ProbeKeyEvidence.TextResolver text) {
        int index = probe == null ? IPlatformProbe.VEHICLE_SDK_NONE : probe.vehicleSdkCandidateIndex();
        String className = probe == null ? null : probe.vehicleSdkCandidateClassName();
        List<Entry> entries = new ArrayList<Entry>(1);
        entries.add(isHit(index, className) ? hitEntry(text, index, className) : noneEntry(text));
        return entries;
    }

    /**
     * 一条证据里出现的行数（标题除外）。
     *
     * @return 恒为 3：查了什么 / 查到什么 / 结论
     */
    public static int lineCountPerEntry() {
        return 3;
    }

    /**
     * 这次探测到底命中没有。
     *
     * <p>要求序号与类名<b>一起有值</b>：两值同源于一次探测，半截结果只会出现在实现写错时。
     * 那时宁可显示「4 条都不通」——写一行「命中第 2 个候选、类名空」比不显示更误导人。
     */
    private static boolean isHit(int index, String className) {
        return index != IPlatformProbe.VEHICLE_SDK_NONE
                && className != null && !className.isEmpty();
    }

    /** 命中了：说清第几个、哪个类，结论落到「六个信号源能读车控」。 */
    private static Entry hitEntry(ProbeKeyEvidence.TextResolver text, int index, String className) {
        List<String> lines = new ArrayList<String>(lineCountPerEntry());
        lines.add(ProbeKeyEvidence.string(text, R.string.probe_vendor_checked));
        lines.add(ProbeKeyEvidence.format(text, R.string.probe_vendor_found_hit,
                ordinal(index), className));
        lines.add(ProbeKeyEvidence.string(text, R.string.probe_vendor_conclusion_hit));
        return new Entry(
                ProbeKeyEvidence.format(text, R.string.probe_vendor_title_hit, ordinal(index)), lines);
    }

    /** 全不通：说清四条都试过了，结论落到「占位符、不崩」。 */
    private static Entry noneEntry(ProbeKeyEvidence.TextResolver text) {
        List<String> lines = new ArrayList<String>(lineCountPerEntry());
        lines.add(ProbeKeyEvidence.string(text, R.string.probe_vendor_checked));
        lines.add(ProbeKeyEvidence.string(text, R.string.probe_vendor_found_none));
        lines.add(ProbeKeyEvidence.string(text, R.string.probe_vendor_conclusion_none));
        return new Entry(ProbeKeyEvidence.string(text, R.string.probe_vendor_title_none), lines);
    }

    /** 0-based 下标 → 给人看的「第几个」（从 1 数起）。换算只在本类一处做。 */
    private static Integer ordinal(int index) {
        return Integer.valueOf(index + 1);
    }

    private ProbeVendorEvidence() {
    }
}
