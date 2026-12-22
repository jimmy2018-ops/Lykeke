package com.lykeke.launcher.storage;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 清理规则表（storage 层，纯逻辑，零 android 依赖）。
 *
 * <p><b>它是什么</b>：一张「哪类东西、在哪、什么风险、怎么找」的静态表。
 * 扫描器拿它走路，界面拿它分档，单测拿它验分类——三处共用同一份，不各写一套。
 *
 * <p><b>为什么按目录锚定而不是按文件名通配</b>：车机上有大量同名文件
 * （{@code cache}、{@code thumbs}、{@code log.txt}），按名字匹配等于把判定权交给运气。
 * 每条规则都锚在一个<b>明确的目录</b>下：要么是扫描根下的固定子目录，要么明确声明
 * 「整棵树」。整棵树那两条只认体积与「是否为空」，没有一个字看文件名。
 *
 * <p><b>红线（本类的存在理由）</b>：规则表里永远不许出现音乐 / 照片 / 视频这类
 * 用户内容目录。{@link #isGuarded(File)} 就是这条红线的可执行形态——
 * 扫描器每走一步都问它，问出 true 立刻跳过：不递归、不统计、不列进候选。
 */
public final class CleanRule {

    /** 规则命中方式。 */
    public enum Scope {
        /** 子树里的每一个文件（缓存这类「整棵都是废物」的目录）。 */
        SUBTREE_FILES,
        /** 只要根目录下的直接子文件（日志这类平铺目录，不往子目录钻）。 */
        DIRECT_FILES,
        /** 整棵树里的空目录（没有体积，靠条数说话）。 */
        EMPTY_DIRS
    }

    /** 大文件阈值：低于这个体积不单列成「大文件」候选。 */
    public static final long DEFAULT_LARGE_BYTES = 8L * 1024L * 1024L;

    /** 受保护目录名（小写，整段匹配）：用户自己的东西，一个字节都不碰。 */
    private static final List<String> GUARDED = Collections.unmodifiableList(Arrays.asList(
            "music", "dcim", "pictures", "photos", "camera", "movies", "video", "videos"));

    private final CleanKind kind;
    private final CleanRisk risk;
    private final String anchor;
    private final Scope scope;
    private final long minBytes;

    private CleanRule(CleanKind kind, CleanRisk risk, String anchor, Scope scope,
                      long minBytes) {
        this.kind = kind;
        this.risk = risk;
        this.anchor = anchor;
        this.scope = scope;
        this.minBytes = minBytes;
    }

    public CleanKind kind() {
        return kind;
    }

    public CleanRisk risk() {
        return risk;
    }

    /**
     * 锚定目录（相对扫描根）。
     *
     * @return 相对路径；{@code null} 表示「整棵树」——这类规则不看目录，只看文件属性
     */
    public String anchor() {
        return anchor;
    }

    public Scope scope() {
        return scope;
    }

    /** 单条候选的最小字节数；0 表示不按体积筛。 */
    public long minBytes() {
        return minBytes;
    }

    /** 这条规则是不是「扫整棵树」。 */
    public boolean isWholeTree() {
        return anchor == null;
    }

    /**
     * 出厂规则表：五行，顺序即界面顺序。
     *
     * <p>五档风险这样定：缓存与缩略图删了系统会重建 → 安全；日志删了能用但丢掉排查线索
     * → 低风险；空目录本身无害，但一次冒出几十个需要人看一眼 → 低风险；
     * 大文件可能是用户自己放进来的东西 → 需人工确认，默认不勾。
     *
     * @return 不可修改的规则表
     */
    public static List<CleanRule> all() {
        List<CleanRule> rules = new ArrayList<CleanRule>();
        rules.add(new CleanRule(CleanKind.APP_CACHE, CleanRisk.SAFE,
                "cache", Scope.SUBTREE_FILES, 0L));
        rules.add(new CleanRule(CleanKind.THUMBNAIL, CleanRisk.SAFE,
                "thumbs", Scope.SUBTREE_FILES, 0L));
        rules.add(new CleanRule(CleanKind.LOG, CleanRisk.LOW,
                "log", Scope.DIRECT_FILES, 0L));
        rules.add(new CleanRule(CleanKind.EMPTY_DIR, CleanRisk.LOW,
                null, Scope.EMPTY_DIRS, 0L));
        rules.add(new CleanRule(CleanKind.LARGE_FILE, CleanRisk.REVIEW,
                null, Scope.DIRECT_FILES, DEFAULT_LARGE_BYTES));
        return Collections.unmodifiableList(rules);
    }

    /**
     * 取某一类的规则。
     *
     * @param kind 目标种类
     * @return 规则；{@code kind} 为 null 或未登记时返回 null
     */
    public static CleanRule of(CleanKind kind) {
        if (kind == null) {
            return null;
        }
        for (CleanRule rule : all()) {
            if (rule.kind == kind) {
                return rule;
            }
        }
        return null;
    }

    /**
     * 这条路径是不是<b>不许碰</b>的用户内容目录。
     *
     * <p>判据是「路径里有整段的音乐 / 照片 / 视频目录名」。用整段比较而不是
     * {@code contains}：{@code /x/music_cache} 这种名字里带 music 的清理目录不该被误判，
     * 而 {@code /x/Music/song.mp3} 必须被拦下。
     *
     * @param file 待判定路径；null 返回 true（宁可不碰）
     * @return true 表示受保护，扫描与删除都必须跳过
     */
    public static boolean isGuarded(File file) {
        if (file == null) {
            return true;
        }
        String path = file.getAbsolutePath().replace('\\', '/');
        for (String segment : path.split("/")) {
            if (GUARDED.contains(segment.toLowerCase(Locale.US))) {
                return true;
            }
        }
        return false;
    }
}
