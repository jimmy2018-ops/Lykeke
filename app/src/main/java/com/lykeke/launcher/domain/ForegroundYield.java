package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 「此刻要不要因为前台应用而让位」的判定（业务领域层，纯 Java，可 JVM 单测）。
 *
 * <p><b>它回答的问题是</b>：拿着 {@link IForegroundProbe} 的四种结果与用户的隐藏名单，
 * <b>此刻该不该把 Dock / 返回球收起来</b>。三条功能（#39 Dock 按包名隐藏、#30 返回球、
 * 授权引导）全部走这一个判定，不各写一套。
 *
 * <p><b>唯一一条核心规则：不可知一律保持显示</b>。派单写的是「探测不可知时 Dock 保持显示
 * （宁可多显示，不可误隐藏）」。这条不是客气话：把「不知道」当成「命中隐藏」，
 * 结果是用户进导航时 Dock 没隐藏（看得见，只是多余），而把「不知道」当成「不命中」，
 * 结果可能是在设置页里正好相反。所以只有 {@link ForegroundApp#KNOWN} 且包名在名单里
 * 才隐藏，其余三态一律不隐藏。
 *
 * <p><b>为什么不碰 android</b>：本类一行 {@code android.*} 都不 import，
 * 于是「四种结果 × 命中/不命中/空名单/名单脏值」能在 JVM 上一次跑完，不用模拟器。
 * 真正的系统调用在 {@code data/AndroidForegroundProbe} 一处。
 */
public final class ForegroundYield {

    /** 名单里一条记录的分隔符（与 {@code RecentAppHistory} 的 {@code 包名=毫秒} 不共用格式）。 */
    private static final String SEPARATOR = "\n";

    /**
     * 名单上限：超过这个数就不再加。
     *
     * <p><b>为什么要有上限</b>：这是「逐条比对包名」的判定，每拍跑一次。
     * 名单无上限的话，用户在很长的应用列表里勾满上百个，每拍就是上百次字符串比较——
     * 老车机上这不值当。16 个已经远超「导航 / 视频 / 几个常用全屏应用」的实际需要。
     */
    public static final int MAX_HIDDEN = 16;

    private ForegroundYield() {
    }

    /**
     * 此刻该不该因为前台应用而把界面收起来。
     *
     * @param probe  探测器结果；null 按「不可知」处理
     * @param hidden 用户选的隐藏名单（包名）；null / 空表表示没配过，永不隐藏
     * @return true 表示前台那个应用在隐藏名单里，界面该让位
     */
    public static boolean shouldYield(ForegroundApp probe, Set<String> hidden) {
        if (probe == null || hidden == null || hidden.isEmpty()) {
            return false;
        }
        if (!probe.isKnown()) {
            // 三态全部保持显示：宁可多显示，不可误隐藏（派单硬要求）
            return false;
        }
        return hidden.contains(probe.packageName());
    }

    /**
     * 把落盘串解析成包名集合。
     *
     * <p><b>坏行一律跳过</b>：落盘值可能来自旧版本、也可能被手改过。
     * 一行解析不出来只丢那一行，不能让整张名单读成空表——那会让用户配过的隐藏全部失效，
     * 且用户完全看不出来发生了什么。
     *
     * @param raw 落盘串；null / 空串返回空集合
     * @return 不可修改集合，永不为 null
     */
    public static Set<String> parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<String>();
        String[] lines = raw.split(SEPARATOR);
        for (String line : lines) {
            String pkg = line == null ? "" : line.trim();
            if (pkg.isEmpty() || pkg.indexOf('=') >= 0) {
                // 空行跳过；含 '=' 的行是别的表（如 RecentAppHistory）串进来的脏数据，丢掉
                continue;
            }
            result.add(pkg);
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * 把包名集合序列化成落盘串。
     *
     * <p>顺序按字典序固定下来：同一份名单每次写出的字节完全相同，
     * 用户点两次「保存」不会因为 HashSet 顺序不同而各写一遍闪存（老车机的闪存写入寿命有限）。
     *
     * @param packages 包名集合；null / 空集返回空串
     * @return 换行分隔的串，永不为 null
     */
    public static String serialize(Set<String> packages) {
        if (packages == null || packages.isEmpty()) {
            return "";
        }
        List<String> sorted = new ArrayList<String>(packages);
        Collections.sort(sorted);
        StringBuilder out = new StringBuilder();
        for (String pkg : sorted) {
            if (pkg == null || pkg.trim().isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(SEPARATOR);
            }
            out.append(pkg.trim());
        }
        return out.toString();
    }

    /**
     * 勾选 / 取消一个包名。
     *
     * @param current 当前名单；null 视为空
     * @param pkg     目标包名；null / 空白忽略
     * @return 新名单（不可修改）；已到上限时原样返回（不静默丢弃，由调用方提示）
     */
    public static Set<String> toggle(Set<String> current, String pkg) {
        Set<String> next = new HashSet<String>();
        if (current != null) {
            next.addAll(current);
        }
        if (pkg == null || pkg.trim().isEmpty()) {
            return Collections.unmodifiableSet(next);
        }
        String trimmed = pkg.trim();
        if (next.contains(trimmed)) {
            next.remove(trimmed);           // 再点一次＝取消，取消不受上限约束
            return Collections.unmodifiableSet(next);
        }
        if (next.size() < MAX_HIDDEN) {
            next.add(trimmed);
        }
        return Collections.unmodifiableSet(next);
    }
}
