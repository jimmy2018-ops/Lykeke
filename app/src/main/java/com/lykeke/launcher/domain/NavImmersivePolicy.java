package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * {@code policy_control} 策略串的拼装规则（业务领域层，纯 Java，零 android import）。
 *
 * <hr>
 *
 * 探测器把「我自己」当成前台报上来时，判定整个反过来了。
 *
 * <p>系统本来就有一个不猜的机制：{@code Settings.Global} 里的 {@code policy_control}。
 * 它让<b>系统自己</b>判定真实前台，按 {@code immersive.<区域>=<名单>} 的形式决定某块系统区域
 * 何时隐藏。写成 {@code immersive.navigation=*} 就是「系统导航栏一律隐藏」。
 * 我们因此从「猜前台」退到「只负责把一句话写给系统」。
 *
 * <p><b>许可边界</b>：这条机制是 AOSP 的公开行为，本轮按平台文档的<b>机制描述</b>自行实现，
 * 未复制任何来源代码。
 *
 * <hr>
 * <p><b>串的语法</b>
 *
 * <pre>
 * policy_control = entry ( ':' entry )*
 * entry          = key '=' value
 * value          = '*' | 包名 ( ',' 包名 )*
 * </pre>
 *
 * <p><b>结尾那个 {@code ':'} 不是笔误</b>：AOSP 按 {@code ':'} 切块，最后一块没有分隔符时，
 * 不同实现可能整块跳过。{@link #replaceInto} 写出的每一块都自带结尾分隔符——
 * 多出来的是空块（被忽略），语义不变，但两台解析器都会认我们的键。
 *
 * 本轮就按那个口子接上：{@link #buildStatusEntry(java.util.Set)} 与
 * {@link #buildNavigationEntry(java.util.Set)} 共用同一个 {@link #buildEntry(String, java.util.Set)}，
 * 于是两条条目的清洗规则（去空、去非法、排序、夹上限）不可能出现两份实现。
 *
 * <p><b>两条条目各自独立记账</b>：同一个 {@code policy_control} 串里它们互不覆盖
 * （{@link #replaceInto} 只动指定键那一条），落盘账本也分属两个命名空间
 * （见 {@code domain/KeyPrefixedStore}）——否则后写的那一半会把前一半的账盖掉。
 */
public final class NavImmersivePolicy {

    public static final String KEY_NAVIGATION = "immersive.navigation";

    public static final String KEY_STATUS = "immersive.status";

    /** 包名位置的通配：写了它，系统在<b>所有</b>应用里都隐藏该区域。 */
    public static final String WILDCARD = "*";

    /**
     * 「系统导航栏一律隐藏」的那一条，也就是名单为空时的写法。
     *
     * <p>写成常量而不是每次现拼：写入与回读比对必须用<b>同一个</b>字符串，
     * 两处各拼一次迟早出现「写的是 A、比的是 B」这种永远对不上的假失败。
     */
    public static final String NAVIGATION_MASK = KEY_NAVIGATION + "=" + WILDCARD;

    /**
     * 「系统状态栏一律隐藏」的那一条，与 {@link #NAVIGATION_MASK} 同形。
     *
     * <p>同样收成常量：写入与回读比对必须是<b>同一个</b>字符串。
     */
    public static final String STATUS_MASK = KEY_STATUS + "=" + WILDCARD;

    private static final String SEP_ENTRY = ":";

    private static final String SEP_LIST = ",";

    private static final String SEP_ASSIGN = "=";

    private NavImmersivePolicy() {
    }

    /**
     * 按导航栏键拼一条<b>完整条目</b>（名单为空时是「所有应用」）。
     *
     * @param packages 只在这些应用里隐藏；null / 空集表示不限定应用
     * @return 形如 {@code immersive.navigation=*} 或 {@code immersive.navigation=a,b} 的条目；
     *         名单非空但一条合法包名都没有时返回空串
     */
    public static String buildNavigationEntry(Set<String> packages) {
        return buildEntry(KEY_NAVIGATION, packages);
    }

    /**
     * 按状态栏键拼一条<b>完整条目</b>（名单为空时是「所有应用」）。
     *
     * <p>与 {@link #buildNavigationEntry} 走同一个 {@link #buildEntry}——
     * 清洗与夹上限因此不可能出现两份实现。
     *
     * @param packages 只在这些应用里隐藏；null / 空集表示不限定应用
     * @return 形如 {@code immersive.status=*} 的条目；名单非空但一条合法包名都没有时返回空串
     */
    public static String buildStatusEntry(Set<String> packages) {
        return buildEntry(KEY_STATUS, packages);
    }

    /**
     * 按指定区域键拼一条完整条目。
     *
     * @param key      区域键，取本类两个 {@code KEY_*} 之一
     * @param packages 包名集合；null / 空集表示不限定应用
     * @return 条目；键非法或名单里一条合法包名都没有时返回空串
     */
    public static String buildEntry(String key, Set<String> packages) {
        if (key == null || key.trim().isEmpty()) {
            return "";
        }
        String value = valueOf(packages);
        return value.isEmpty() ? "" : key.trim() + SEP_ASSIGN + value;
    }

    /**
     * 只拼「值的部分」（{@code *} 或 {@code a,b}），不带键。
     *
     * <p>写入路径用这一份：真正写进系统设置的是 {@code key=value} 这一条，
     * 而落盘记账只该记值——恢复时拿值去 {@link #replaceInto} 就能把我们那一条换回原样。
     *
     * @param packages 包名集合；null / 空集表示不限定应用
     * @return 值；名单非空但一条合法包名都没有时返回空串
     */
    public static String valueOf(Set<String> packages) {
        List<String> cleaned = clean(packages);
        if (cleaned.isEmpty()) {
            boolean supplied = packages != null && !packages.isEmpty();
            return supplied ? "" : WILDCARD;
        }
        StringBuilder list = new StringBuilder();
        for (String pkg : cleaned) {
            if (list.length() > 0) {
                list.append(SEP_LIST);
            }
            list.append(pkg);
        }
        return list.toString();
    }

    /**
     * 清洗名单：去掉空白项、非法项、重复项，按字典序固定顺序并夹到
     * {@link ForegroundYield#MAX_HIDDEN} 条。
     *
     * <p><b>为什么要排序</b>：同一份名单每次拼出的串必须逐字相同，否则「写了又比对不上」，
     * 白白多写一次系统设置（老车机的闪存写入寿命有限）。
     *
     * <p><b>为什么要夹上限</b>：这是每写一次系统设置就带上的串，长串在部分固件上会被截断，
     * 截断位置恰好落在包名中间时会拼出一个不存在的包名——那比少几条更糟。
     *
     * @param packages 原始名单；null 返回空表
     * @return 清洗后的包名表，永不为 null
     */
    public static List<String> clean(Set<String> packages) {
        List<String> out = new ArrayList<String>();
        if (packages == null) {
            return out;
        }
        for (String raw : packages) {
            String pkg = raw == null ? "" : raw.trim();
            if (pkg.isEmpty() || !isPackageName(pkg) || out.contains(pkg)) {
                continue;
            }
            out.add(pkg);
        }
        Collections.sort(out);
        if (out.size() > ForegroundYield.MAX_HIDDEN) {
            return new ArrayList<String>(out.subList(0, ForegroundYield.MAX_HIDDEN));
        }
        return out;
    }

    /**
     * 是不是一个合法的包名（只认 ASCII 字母、数字、下划线、点，且至少两段）。
     *
     * <p>判得这么死是为了<b>不把脏数据写进系统设置</b>：{@code policy_control} 是全局键，
     * 写进去以后系统按块解析，一块解析坏了可能连累同一串里别的块。而 {@code '*'} 也不是包名——
     * 用户名单里出现它就等于「全部隐藏」，这个语义只允许由「名单为空」表达。
     *
     * @param pkg 候选包名；null 返回 false
     * @return true 表示可以拼进策略串
     */
    public static boolean isPackageName(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        int dots = 0;
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            if (c == '.') {
                dots++;
                if (i == 0 || i == pkg.length() - 1) {
                    return false;           // 首尾是点：com. / .com 都不是包名
                }
                continue;
            }
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return dots > 0;
    }

    /**
     * 从一个完整 {@code policy_control} 串里取出某个区域键的值。
     *
     * <p>写入确认要用它：系统可能在同一个串里还写了别的块（{@code immersive.status=…}），
     * 直接比对整串会把「我们这一条其实生效了」误判成失败。
     *
     * @param policy 完整串；null / 空串返回 null
     * @param key    区域键
     * @return 该键的值（如 {@code *} 或 {@code com.a,com.b}）；没有这个键时返回 null
     */
    public static String valueOf(String policy, String key) {
        if (policy == null || key == null || key.trim().isEmpty()) {
            return null;
        }
        String wanted = key.trim() + SEP_ASSIGN;
        for (String part : policy.split(SEP_ENTRY)) {
            if (part == null) {
                continue;
            }
            String trimmed = part.trim();
            if (trimmed.startsWith(wanted)) {
                return trimmed.substring(wanted.length());
            }
        }
        return null;
    }

    /**
     * 读回的值里有没有我们这条键（用来确认写入真的生效）。
     *
     * <p>只判「有没有这条键」，不判值是否等于我们写的那个：用户或别的应用可能在同一个串里
     * 追加了别的块，那不影响我们这一条已经生效。
     *
     * @param value 读回的 {@code policy_control}；null 视为没有
     * @param key   区域键
     * @return true 表示读回串里存在以该键开头的条目
     */
    public static boolean maskContains(String value, String key) {
        return valueOf(value, key) != null;
    }

    /**
     * 在一条既有 {@code policy_control} 串上<b>只替换我们那一条</b>，别块原样保留。
     *
     * <p><b>为什么不能整串覆盖</b>：这个键是全局的，别的东西（另一个沉浸式应用、
     * 车机固件自己的策略）可能在里面写了 {@code immersive.status=…} 之类的块。
     * 整串覆盖会把它们一起抹掉，恢复时再写回我们快照的旧串，又会把别人后来写的抹掉。
     * 所以写入与恢复都走这里：只动 {@code key} 这一条，其余按原顺序留下。
     *
     * @param policy 当前串；null / 空串视为没有内容
     * @param key    要替换的区域键
     * @param value  目标值；<b>null 表示删掉这一条</b>
     * @return 新的串；替换后一条不剩时返回 null（＝应当删除这个键，而不是写空串）
     */
    public static String replaceInto(String policy, String key, String value) {
        if (key == null || key.trim().isEmpty()) {
            return policy;
        }
        String wanted = key.trim() + SEP_ASSIGN;
        List<String> entries = new ArrayList<String>();
        if (policy != null) {
            for (String part : policy.split(SEP_ENTRY)) {
                String trimmed = part == null ? "" : part.trim();
                if (trimmed.isEmpty() || trimmed.startsWith(wanted)) {
                    continue;           // 空块丢弃；我们那一条等一下重新加回去
                }
                entries.add(trimmed);
            }
        }
        if (value != null) {
            entries.add(wanted + value);
        }
        if (entries.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (String entry : entries) {
            out.append(entry).append(SEP_ENTRY);
        }
        return out.toString();
    }
}
