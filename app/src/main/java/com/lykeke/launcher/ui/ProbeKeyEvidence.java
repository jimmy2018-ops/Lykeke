package com.lykeke.launcher.ui;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.keys.ICustomKeyManager;
import com.lykeke.launcher.keys.KeyActionCatalog;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * 压成一句人话（≤20 字），但那些查证结论是早期迭代取证来的，不能丢。
 * 完整过程搬进「接口侦察」页的一段区块——本类只负责把探测结果翻成
 * 「查了什么 / 查到什么 / 结论」三行。
 *
 * <p><b>为什么不碰系统</b>：结论全部来自启动时算好并缓存的 {@link IPlatformProbe}，
 * 本类不查 {@code PackageManager}、不连 binder、不读存储，因此可在 JVM 单测里逐格钉住。
 * 这也是「打开侦察页不重新扫一遍系统」那条规矩的落点。
 *
 * <p><b>可用与否只问一处</b>：标题上那句「可用 / 已置灰」调
 * {@link KeyActionCatalog#isAvailable(int, IPlatformProbe)}——与按键映射页判的是同一段代码。
 * 若这里另写一份「探测通过就算可用」，两页迟早出现「映射页说置灰、侦察页说可用」。
 *
 * <p><b>与探测一一对应</b>：四个动作四条证据。「查了什么」写的就是
 * {@code data/KeyActionProbes} 那四个方法实际查的东西；那边改判据，这边必须同步，
 * 否则诊断页会开始撒谎。
 */
public final class ProbeKeyEvidence {

    /** 证据表里的一条：分组标题 + 三行细节，全部是最终展示文本。 */
    public static final class Entry {

        private final String title;
        private final List<String> lines;

        Entry(String title, List<String> lines) {
            this.title = title;
            this.lines = lines;
        }

        /** 标题行，形如「360 环视（已置灰）」。 */
        public String title() {
            return title;
        }

        /** 细节行，依次是「查了什么 / 查到什么 / 结论」，永不为 null。 */
        public List<String> lines() {
            return lines;
        }
    }

    /**
     * 字符串解析器。
     *
     * <p>页面实现成 {@code getContext().getString}，单测实现成「按资源 id 编个假串」，
     * 于是「哪一句被取到」也能在 JVM 上验证。
     */
    public interface TextResolver {
        /**
         * @param resId 字符串资源 id
         * @return 解析出的文本；取不到时返回空串（不返 null）
         */
        String resolve(int resId);
    }

    /** 文案取不到时（JVM 单测无 Context）兜底，界面绝不出现 null。 */
    private static final String EMPTY = "";

    /**
     * 把一份探测结果翻成证据表。
     *
     * @param probe 启动时算好的探测结果；null 按「全不可用」处理，与界面置灰口径一致
     * @param text  字符串解析器；null 时全部得到空串，不崩
     * @return 四个动作四条证据，顺序固定，永不为 null
     */
    public static List<Entry> of(IPlatformProbe probe, TextResolver text) {
        List<Entry> entries = new ArrayList<Entry>(4);
        entries.add(camera360(probe, text));
        entries.add(voice(probe, text));
        entries.add(driveMode(probe, text));
        entries.add(naviCast(probe, text));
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

    // ---------------- 四条证据 ----------------

    /** 360 环视：协议优先、包名兜底，与 {@code AvmEntryResolver.resolveFor} 同一判据。 */
    private static Entry camera360(IPlatformProbe probe, TextResolver text) {
        boolean ok = available(ICustomKeyManager.ACTION_TOGGLE_360, probe);
        List<String> lines = new ArrayList<String>(lineCountPerEntry());
        lines.add(string(text, R.string.probe_keys_camera360_checked));
        lines.add(format(text, R.string.probe_keys_camera360_found, yesNo(text, ok)));
        lines.add(string(text, ok
                ? R.string.probe_keys_camera360_openable : R.string.probe_keys_camera360_blocked));
        return new Entry(format(text, R.string.probe_page_keys_camera360, state(text, ok)), lines);
    }

    /** 语音助手：系统里谁接 {@code ACTION_VOICE_COMMAND}。 */
    private static Entry voice(IPlatformProbe probe, TextResolver text) {
        boolean ok = available(ICustomKeyManager.ACTION_VOICE, probe);
        List<String> lines = new ArrayList<String>(lineCountPerEntry());
        lines.add(string(text, R.string.probe_keys_voice_checked));
        lines.add(format(text, R.string.probe_keys_voice_found, yesNo(text, ok)));
        lines.add(string(text, ok
                ? R.string.probe_keys_voice_openable : R.string.probe_keys_voice_blocked));
        return new Entry(format(text, R.string.probe_page_keys_voice, state(text, ok)), lines);
    }

    /** 驾驶模式：唯一前置条件是应用私有配置可读写。 */
    private static Entry driveMode(IPlatformProbe probe, TextResolver text) {
        boolean ok = available(ICustomKeyManager.ACTION_DRIVE_MODE, probe);
        List<String> lines = new ArrayList<String>(lineCountPerEntry());
        lines.add(string(text, R.string.probe_keys_drive_mode_checked));
        lines.add(format(text, R.string.probe_keys_drive_mode_found, yesNo(text, ok)));
        lines.add(string(text, ok
                ? R.string.probe_keys_drive_mode_openable : R.string.probe_keys_drive_mode_blocked));
        return new Entry(format(text, R.string.probe_page_keys_drive_mode, state(text, ok)), lines);
    }

    /**
     * 导航投屏：三档各说一件事。
     *
     * <p>档位取自 {@link IPlatformProbe#naviCastOutlet()}，与执行侧同一判据。
     * 「查到什么」只说两件事——有没有能用的开关出口、这台机器属于哪一档；
     * 三个布尔铺开在 600 高的车机屏上没人读得完，档位一个词就说清了。
     */
    private static Entry naviCast(IPlatformProbe probe, TextResolver text) {
        int outlet = probe == null ? IPlatformProbe.NAVI_CAST_NONE : probe.naviCastOutlet();
        boolean ok = available(ICustomKeyManager.ACTION_NAVI_CAST, probe);
        List<String> lines = new ArrayList<String>(lineCountPerEntry());
        lines.add(string(text, R.string.probe_keys_navi_checked));
        lines.add(format(text, R.string.probe_keys_navi_found, yesNo(text, ok),
                outletName(text, outlet)));
        lines.add(string(text, naviConclusionRes(outlet)));
        return new Entry(format(text, R.string.probe_page_keys_navi_cast, state(text, ok)), lines);
    }

    /**
     * 动作此刻能不能执行——<b>只调按键映射页那一个判据</b>，本类不另判一遍。
     *
     * <p>越界与退役号那边已经返回 false，这里不需要再兜一次。
     */
    private static boolean available(int actionId, IPlatformProbe probe) {
        return KeyActionCatalog.isAvailable(actionId, probe);
    }

    /** 投屏结论句：三档各一句，档位与执行侧判据同源。 */
    private static int naviConclusionRes(int outlet) {
        if (outlet == IPlatformProbe.NAVI_CAST_SWITCHABLE) {
            return R.string.probe_keys_navi_switchable;
        }
        return outlet == IPlatformProbe.NAVI_CAST_READ_ONLY
                ? R.string.probe_keys_navi_read_only : R.string.probe_keys_navi_none;
    }

    // ---------------- 取文案的小工具 ----------------

    /**
     * 取一句文案（同包共用，{@link ProbeVendorEvidence} 调的也是这一处）。
     *
     * <p>兜底规则只写一份：解析器缺失或返回 null 时给空串，界面绝不出现 null。
     * 两个证据类若各写一遍，迟早一边给了空串、另一边漏判 null 抛在 {@code setText} 上。
     */
    static String string(TextResolver text, int resId) {
        if (text == null) {
            return EMPTY;
        }
        String value = text.resolve(resId);
        return value == null ? EMPTY : value;
    }

    /** 按模板填充占位符；占位符与实参对不上时退回模式串本身，不抛（规则同 {@link #string}）。 */
    static String format(TextResolver text, int resId, Object... args) {
        String pattern = string(text, resId);
        if (pattern.isEmpty()) {
            return EMPTY;
        }
        try {
            return String.format(pattern, args);
        } catch (RuntimeException ignored) {
            // 占位符与实参对不上时退回模式串本身：界面上出现 %1$s 也比一片空白可查
            return pattern;
        }
    }

    private static String yesNo(TextResolver text, boolean value) {
        return string(text, value ? R.string.probe_keys_yes : R.string.probe_keys_no);
    }

    /** 状态词：可用 / 已置灰。两页说的是同一个结论，因为它问的是同一段判据。 */
    private static String state(TextResolver text, boolean availableNow) {
        return string(text, availableNow
                ? R.string.probe_keys_state_ok : R.string.probe_keys_state_greyed);
    }

    /** 出口等级的人话名：三档各一个词，界面里不出现英文常量名。 */
    private static String outletName(TextResolver text, int outlet) {
        if (outlet == IPlatformProbe.NAVI_CAST_SWITCHABLE) {
            return string(text, R.string.probe_keys_outlet_switchable);
        }
        return string(text, outlet == IPlatformProbe.NAVI_CAST_READ_ONLY
                ? R.string.probe_keys_outlet_read_only : R.string.probe_keys_outlet_none);
    }

    private ProbeKeyEvidence() {
    }
}
