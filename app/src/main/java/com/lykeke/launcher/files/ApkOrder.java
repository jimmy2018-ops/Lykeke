package com.lykeke.launcher.files;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：排序规则是「哪一行排第一」，用户按方向键第一个落在它上面。
 * 这条规则必须能被 JVM 单测逐格钉住，而 {@code View} 相关的代码在本工程里跑不起来
 * （没有 Robolectric）。把它从页面里剥出来，排序就不依赖任何 Android 类。
 *
 * <p><b>三种排序的取舍</b>：车机存储里的安装包通常只有几个到几十个，
 * 用户最常做的是「刚传进来的那个」——所以默认按<b>修改时间倒序</b>，
 * 最新传进 {@code Download} 的排第一。另两档是给「我记得文件名」与
 * 「找最大的那个腾地方」两种场景留的。
 *
 * <p><b>只扫一层</b>：本类不认识目录，只认识条目；递归与否由
 * {@link ApkScanner} 决定，两者互不越界。
 */
public final class ApkOrder {

    /** 修改时间倒序（默认档：最近传进来的排第一）。 */
    public static final int BY_TIME = 0;

    /** 文件名升序（忽略大小写，中文按 Unicode 码位——车机上够用，不引 Collator）。 */
    public static final int BY_NAME = 1;

    /** 体积从大到小。 */
    public static final int BY_SIZE = 2;

    /** 全部合法档位，供界面遍历建菜单与单测核对。 */
    private static final int[] MODES = {BY_TIME, BY_NAME, BY_SIZE};

    private ApkOrder() {
    }

    /** 全部合法档位（返回副本，调用方改不动本类）。 */
    public static int[] modes() {
        return MODES.clone();
    }

    /** 档位是否已登记。 */
    public static boolean isValid(int mode) {
        for (int candidate : MODES) {
            if (candidate == mode) {
                return true;
            }
        }
        return false;
    }

    /**
     * 按档位排一份新表，<b>不改入参</b>。
     *
     * <p>返回新表而不是原地 {@code sort}：界面手里那份是「当前清单」，
     * 排坏了要能回退；原地排序会让「刷新失败」时屏幕上的顺序凭空变一次。
     *
     * @param entries 待排条目；null 或空表返回空表
     * @param mode    档位；未登记的档位按 {@link #BY_TIME} 处理（不抛异常、界面不崩）
     * @return 排好的新表，永不为 null
     */
    public static List<ApkEntry> sorted(List<ApkEntry> entries, int mode) {
        List<ApkEntry> out = new ArrayList<ApkEntry>();
        if (entries != null) {
            for (ApkEntry entry : entries) {
                if (entry != null) {
                    out.add(entry);
                }
            }
        }
        Collections.sort(out, comparatorOf(mode));
        return out;
    }

    /**
     * 按文件名筛一份新表（大小写不敏感的子串匹配）。
     *
     * <p>空关键字返回原表副本——「没输入」不是「筛掉全部」。
     *
     * @param entries 待筛条目；null 返回空表
     * @param keyword 关键字；null / 空白视为不过滤
     * @return 筛好的新表，永不为 null
     */
    public static List<ApkEntry> filtered(List<ApkEntry> entries, String keyword) {
        List<ApkEntry> out = new ArrayList<ApkEntry>();
        if (entries == null) {
            return out;
        }
        String needle = keyword == null ? "" : keyword.trim().toLowerCase(java.util.Locale.US);
        for (ApkEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            if (needle.isEmpty()
                    || entry.name().toLowerCase(java.util.Locale.US).contains(needle)) {
                out.add(entry);
            }
        }
        return out;
    }

    /** 档位对应的比较器；未登记档位按时间倒序。 */
    private static Comparator<ApkEntry> comparatorOf(int mode) {
        if (mode == BY_NAME) {
            return new ByName();
        }
        if (mode == BY_SIZE) {
            return new BySize();
        }
        return new ByTime();
    }

    /**
     * 时间倒序：新的在前；时间相同时按文件名升序——
     * <b>必须有第二键</b>，否则同一秒拷进去的几个包顺序由底层排序算法决定，
     * 用户每次打开看到的顺序可能不一样。
     */
    private static final class ByTime implements Comparator<ApkEntry> {

        @Override
        public int compare(ApkEntry left, ApkEntry right) {
            long a = left.modifiedAtMs();
            long b = right.modifiedAtMs();
            if (a != b) {
                return a > b ? -1 : 1;
            }
            return ByName.compareNames(left, right);
        }
    }

    /** 体积从大到小；同体积按文件名升序（同样的理由：不能只比一个键）。 */
    private static final class BySize implements Comparator<ApkEntry> {

        @Override
        public int compare(ApkEntry left, ApkEntry right) {
            long a = left.bytes();
            long b = right.bytes();
            if (a != b) {
                return a > b ? -1 : 1;
            }
            return ByName.compareNames(left, right);
        }
    }

    /** 文件名升序（大小写不敏感）；同名时按路径兜底，保证是全序。 */
    private static final class ByName implements Comparator<ApkEntry> {

        @Override
        public int compare(ApkEntry left, ApkEntry right) {
            return compareNames(left, right);
        }

        static int compareNames(ApkEntry left, ApkEntry right) {
            int byName = left.name().compareToIgnoreCase(right.name());
            if (byName != 0) {
                return byName;
            }
            return left.path().compareTo(right.path());
        }
    }
}
