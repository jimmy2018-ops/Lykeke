package com.lykeke.launcher.domain;

import com.lykeke.launcher.data.VendorTargetRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>派单红线写在这里，别在实现里偷偷放宽</b>：
 * <ul>
 *   <li><b>必须用户明确点才执行</b>——本类的 {@link #canKill} 要求调用方明确传一个
 *       {@code userConfirmed = true}，并且被杀的包必须在{@link Plan#candidates} 里一条一条列出来过；</li>
 *   <li><b>不许自动杀</b>——本类没有任何「按内存压力自动挑」的入口，
 *       生产代码里也不存在「没经过 {@link #canKill} 就调 kill」的路径
 *       （由 {@code BackgroundKillPlanTest} 扫 {@code data/BackgroundKiller} 的方法集钉住）；</li>
 *   <li><b>不许开机杀</b>——`LauncherApp` / `KeepAliveService` / 任何
 *       {@code BOOT_COMPLETED} 接收器都不许引用 {@link Plan} 或杀进程那条通道，
 *       由 {@code OfflineCapabilityWiringTest} 扫启动路径钉住。</li>
 * </ul>
 *
 * <p><b>为什么要先把清单摆出来</b>：车机上「杀后台」的代价比手机上大——
 * 正在投屏的导航、正在放歌的播放器、连着蓝牙电话的通话界面，被杀掉就是
 * 「用户那一通操作没了」。所以流程必须是
 * <b>列出会杀谁 → 用户勾 → 再按一次确认</b>，而不是点一下全清。
 *
 * <p><b>零 Android import</b>：本类只算清单与判定，可在 JVM 单测里直接验
 * 「一个候选都没勾时 {@link #canKill} 恒为 false」。
 */
public final class BackgroundKillPlan {

    /**
     * 永远不杀的包前缀（保护名单）。
     *
     * <p>这些是「杀掉会让车主当场开不了车 / 听不到声音 / 看不到地图」的那类进程。
     * <b>宁可少清 200 MB，也不能杀掉正在导航的那一个。</b>
     * 前缀匹配是因为车机固件里的包名普遍带厂商前缀，而后缀部分各家不同。
     *
     * 这是<b>别的 App 的包名前缀</b>（领克原厂地图 / 车控那一系），不是本软件的自称：
     * 改掉它，清理后台时就会把原厂地图当成可杀进程。保留理由见
     */
    private static final String[] PROTECTED_PREFIXES = {
            // 车辆总线与仪表：杀掉可能让仪表黑屏（OEM 各家用不同包名，这里覆盖已知的几家）
            "com.ecarx.", "com.geely.", "com.lynkco.",
            VendorTargetRegistry.PREFIX_VENDOR_A, VendorTargetRegistry.PREFIX_VENDOR_B,
            // 电话 / 蓝牙 / 语音：正在通话时被杀等于挂断用户
            "com.android.bluetooth", "com.android.phone", "com.android.server.telecom",
            "com.android.incallui", "com.android.dialer",
            // 系统界面与输入：杀掉会让整台车没有状态栏 / 没有输入法
            "com.android.systemui", "com.android.settings", "com.android.inputmethod",
            // 车机导航（导航被杀 = 正在走的路线没了）
            "ecarx.naviservice", "com.autonavi.", "com.baidu.navi", "com.tencent.map",
            // 本应用自己：杀掉自己等于把桌面干掉
            "com.lykeke.launcher",
    };

    /**
     * 一个可杀候选。
     *
     * <p>只带四样东西：包名、显示名、占用内存、<b>默认勾不勾</b>。
     * 「默认勾不勾」单独一格而不是按体积算，是为了让「哪几类默认不动」成为
     * 一个可读、可测的事实（见 {@link #defaultChecked(String)}）。
     */
    public static final class Candidate {

        private final String packageName;
        private final String label;
        private final long memoryBytes;
        private boolean checked;

        /**
         * @param packageName 包名（不可为空）
         * @param label       显示名（可为空串，界面回落到包名）
         * @param memoryBytes 当前占用（字节，&lt;0 表示不知道）
         */
        public Candidate(String packageName, String label, long memoryBytes) {
            this.packageName = packageName == null ? "" : packageName;
            this.label = label == null ? "" : label;
            this.memoryBytes = memoryBytes;
            this.checked = defaultChecked(this.packageName);
        }

        /** 包名。 */
        public String packageName() {
            return packageName;
        }

        /** 显示名；空串表示拿不到应用名，界面用包名顶上。 */
        public String label() {
            return label;
        }

        /** 占用内存（字节）；{@code < 0} 表示不知道。 */
        public long memoryBytes() {
            return memoryBytes;
        }

        /** 这一行当前勾没勾。 */
        public boolean isChecked() {
            return checked;
        }

        /**
         * 改勾选态。
         *
         * @param value 目标态
         * @return 改完之后的态（便于链式断言）
         */
        public boolean setChecked(boolean value) {
            this.checked = value;
            return this.checked;
        }

        /** 界面上那一行的字：{@code 名字（包名）· 体积}。 */
        public String describe() {
            String name = label.isEmpty() ? packageName : label;
            String size = memoryBytes < 0L ? "" : " · " + humanSize(memoryBytes);
            return name + "（" + packageName + "）" + size;
        }
    }

    /** 一次「杀后台」的完整清单。建好之后候选列表只读，勾选态可变。 */
    public static final class Plan {

        private final List<Candidate> candidates;

        private Plan(List<Candidate> candidates) {
            this.candidates = candidates;
        }

        /** 全部候选（顺序即界面顺序，通常是内存占用从大到小）。 */
        public List<Candidate> candidates() {
            return Collections.unmodifiableList(candidates);
        }

        /** 候选条数。 */
        public int size() {
            return candidates.size();
        }

        /** 清单是不是空的（空清单不该弹确认框）。 */
        public boolean isEmpty() {
            return candidates.isEmpty();
        }

        /** 当前勾上的那些（顺序与 {@link #candidates()} 一致）。 */
        public List<Candidate> checked() {
            List<Candidate> picked = new ArrayList<Candidate>();
            for (Candidate candidate : candidates) {
                if (candidate.isChecked()) {
                    picked.add(candidate);
                }
            }
            return picked;
        }

        /** 当前勾上的包名清单。 */
        public List<String> checkedPackages() {
            List<String> names = new ArrayList<String>();
            for (Candidate candidate : checked()) {
                names.add(candidate.packageName());
            }
            return names;
        }

        /** 勾上的那些合计占用多少字节（不知道体积的按 0 计）。 */
        public long checkedBytes() {
            long total = 0L;
            for (Candidate candidate : checked()) {
                if (candidate.memoryBytes() > 0L) {
                    total += candidate.memoryBytes();
                }
            }
            return total;
        }

        /** 全选 / 全不选（只动可杀的，保护名单本来就不在清单里）。 */
        public void setAllChecked(boolean value) {
            for (Candidate candidate : candidates) {
                candidate.setChecked(value);
            }
        }
    }

    private BackgroundKillPlan() {
    }

    /**
     * 把一个原始包名清单折成可杀清单。
     *
     * <p><b>三层过滤，缺一不可</b>：
     * <ol>
     *   <li>空包名 / 本应用自己 → 剔除；</li>
     *   <li>命中 {@link #PROTECTED_PREFIXES} → 剔除（这一步就是「不杀导航」的落点）；</li>
     *   <li>重复包名 → 只留一条（同包多进程在车机上很常见）。</li>
     * </ol>
     *
     * @param raw 原始候选；null 或空 → 返回空清单（{@link Plan#isEmpty()} 为 true）
     * @return 可杀清单，永不为 null
     */
    public static Plan of(List<Candidate> raw) {
        List<Candidate> kept = new ArrayList<Candidate>();
        if (raw != null) {
            for (Candidate candidate : raw) {
                if (candidate == null || candidate.packageName().isEmpty()) {
                    continue;
                }
                if (isProtected(candidate.packageName())) {
                    continue;
                }
                if (containsPackage(kept, candidate.packageName())) {
                    continue;
                }
                kept.add(candidate);
            }
        }
        return new Plan(kept);
    }

    /**
     * 这个包是不是在保护名单里（永远不杀）。
     *
     * @param packageName 包名；null 当保护处理（不知道是谁就不动）
     * @return true 表示不许杀
     */
    public static boolean isProtected(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return true;
        }
        String name = packageName.trim();
        for (String prefix : PROTECTED_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 这一条默认勾不勾。
     *
     * <p><b>默认全不勾</b>：派单要求「杀前列出会杀谁」，那就必须让用户真的看一遍。
     * 默认勾上几项会变成「一路按确认」，清单形同虚设。
     *
     * <p>之所以还留这个方法而不是在构造器里直接写 {@code false}：默认值是这一页
     * 唯一一条「可以改但必须有人审」的策略，留成一个具名入口，
     * 将来若某类进程（比如纯后台同步器）值得默认勾上，改这里一处即可，
     * 而 {@code BackgroundKillPlanTest} 会强制它把理由一起写下来。
     *
     * @param packageName 包名；保护名单里的恒为 false
     * @return 当前实现恒为 false（理由见上）
     */
    static boolean defaultChecked(String packageName) {
        return !isProtected(packageName) && false;
    }

    /**
     * 这一次到底能不能杀。
     *
     * <p><b>三道全过才放行</b>：
     * <ol>
     *   <li>本机放行 {@code KILL_BACKGROUND_PROCESSES}（能力门结论）；</li>
     *   <li>用户明确确认过（{@code userConfirmed == true}）；</li>
     *   <li>清单里至少勾了一条。</li>
     * </ol>
     * 任一不成立返回 false —— 调用方不许在 false 时仍然去杀。
     *
     * @param hasPermission  能力门 {@code FEATURE_KILL_BACKGROUND} 的结论
     * @param userConfirmed  用户有没有按过确认（点了「确定要杀」那一下）
     * @param plan           当前清单；null 视为空
     * @return true 表示可以执行
     */
    public static boolean canKill(boolean hasPermission, boolean userConfirmed, Plan plan) {
        if (!hasPermission || !userConfirmed || plan == null) {
            return false;
        }
        return !plan.checked().isEmpty();
    }

    /**
     * 确认框上那句话要列出哪些包。
     *
     * <p>抽成一段可测的拼装：这一段是「不许无提示直接杀」的<b>唯一证据</b>，
     * 拼错了（比如列了一部分、或者只说个数量）就等于没提示。
     *
     * @param plan 清单；null 或空返回空串
     * @return 每行一个包名；空清单返回空串
     */
    public static String confirmationText(Plan plan) {
        if (plan == null) {
            return "";
        }
        List<Candidate> picked = plan.checked();
        if (picked.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < picked.size(); i++) {
            if (i > 0) {
                text.append('\n');
            }
            text.append(picked.get(i).describe());
        }
        return text.toString();
    }

    /**
     * 字节数转人话。
     *
     * （本类 / {@code ui/StorageCleanPage} / {@code ui/BugReportPage}），
     * 文件管理页要显示 KB / MB，抄第四份就是四处口径。输出逐字不变。
     */
    public static String humanSize(long bytes) {
        return ByteSize.of(bytes);
    }

    private static boolean containsPackage(List<Candidate> list, String packageName) {
        for (Candidate candidate : list) {
            if (candidate.packageName().equals(packageName)) {
                return true;
            }
        }
        return false;
    }
}
