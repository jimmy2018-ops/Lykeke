package com.lykeke.launcher.storage;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 清理扫描器（storage 层，纯逻辑 + {@code java.io}，不碰 android 类）。
 *
 * <p><b>两步走的第一步</b>：只<b>列清单</b>，一个字节都不删。删是
 * {@link CleanExecutor} 的事，且必须等用户勾完再单独调。这两件事在类级别就分开，
 * 不给「一键静默清空」留任何入口。
 *
 * <p><b>熄火即断电的代价</b>：扫盘可能几百毫秒到几秒，中途熄火就白扫。所以：
 * <ol>
 *   <li>扫的过程中每进一个目录就问一次 {@link CleanCancel}，被取消就<b>立刻返回空表</b>
 *       ——半份清单比没有清单更危险（用户会以为「就这么多」而放心删）；</li>
 *   <li>全程只读，不建目录、不写任何文件，因此中断不会留下半写状态；</li>
 *   <li>不抛异常：读不到的目录跳过，坏软链跳过，越界路径跳过。</li>
 * </ol>
 *
 * <p><b>不看别处</b>：只走扫描根下的子树，且每一步都过 {@link CleanRule#isGuarded}。
 * 音乐 / 照片 / 视频目录一个字节都不统计、不列出。
 */
public final class CleanScanner {

    /** 子项判定结果：非空（或受保护 / 不是目录）。 */
    private static final int STATE_NOT_EMPTY = 0;
    /** 子项判定结果：本身是空目录，已记进清单。 */
    private static final int STATE_EMPTY = 1;
    /** 子项判定结果：用户中断，整批作废。 */
    private static final int STATE_ABORTED = 2;

    /** 扫描根。 */
    private final File root;

    /**
     * @param root 扫描根（通常是沙箱化的应用目录）；null 时扫描结果恒为空
     */
    public CleanScanner(File root) {
        this.root = root;
    }

    /**
     * 扫一遍，按规则表列出全部候选。
     *
     * @param cancel 中断标志；null 视为永不中断
     * @return 候选清单（按种类顺序，同种类内按体积从大到小）；被中断时为空表，永不为 null
     */
    public List<CleanCandidate> scan(CleanCancel cancel) {
        CleanCancel flag = cancel == null ? CleanCancel.NEVER : cancel;
        List<CleanCandidate> out = new ArrayList<CleanCandidate>();
        if (root == null || !root.isDirectory() || CleanRule.isGuarded(root)) {
            return out;
        }
        Set<String> claimed = new HashSet<String>();
        for (CleanRule rule : CleanRule.all()) {
            if (flag.isCancelled()) {
                return new ArrayList<CleanCandidate>();
            }
            List<CleanCandidate> hits = scanRule(rule, flag);
            if (hits == null) {
                return new ArrayList<CleanCandidate>();
            }
            for (CleanCandidate candidate : hits) {
                // 跨类去重：同一条路径只归第一条命中它的规则（缓存里的大文件算缓存，不算大文件），
                // 否则同一份文件会出现在清单两处，用户勾一次删两次、第二次必然失败
                if (claimed.add(candidate.path())) {
                    out.add(candidate);
                }
            }
        }
        return out;
    }

    /**
     * 扫多个根（应用内部目录 + 外部专属目录各一处）。
     *
     * @param roots  扫描根清单；null 或空返回空表
     * @param cancel 中断标志
     * @return 合并后的候选清单；被中断时为空表
     */
    public static List<CleanCandidate> scanRoots(List<File> roots, CleanCancel cancel) {
        List<CleanCandidate> out = new ArrayList<CleanCandidate>();
        if (roots == null || roots.isEmpty()) {
            return out;
        }
        Set<String> claimed = new HashSet<String>();
        for (File root : roots) {
            List<CleanCandidate> one = new CleanScanner(root).scan(cancel);
            if (cancel != null && cancel.isCancelled()) {
                return new ArrayList<CleanCandidate>();
            }
            for (CleanCandidate candidate : one) {
                if (claimed.add(candidate.path())) {
                    out.add(candidate);
                }
            }
        }
        return out;
    }

    /**
     * 跑一条规则。
     *
     * @return 命中清单；被中断时返回 null（调用方据此作废整批结果）
     */
    private List<CleanCandidate> scanRule(CleanRule rule, CleanCancel flag) {
        if (rule.isWholeTree()) {
            return scanWholeTree(rule, flag);
        }
        File dir = new File(root, rule.anchor());
        if (!dir.isDirectory() || CleanRule.isGuarded(dir)) {
            return new ArrayList<CleanCandidate>();
        }
        if (rule.scope() == CleanRule.Scope.EMPTY_DIRS) {
            List<File> empties = new ArrayList<File>();
            return collectEmptyDirs(dir, flag, empties)
                    ? CleanCandidate.ofFiles(rule.kind(), empties, rule.risk()) : null;
        }
        List<File> files = new ArrayList<File>();
        boolean complete = rule.scope() == CleanRule.Scope.DIRECT_FILES
                ? collectDirectFiles(dir, flag, rule, files)
                : collectSubtreeFiles(dir, flag, rule, files);
        if (!complete) {
            return null;
        }
        List<CleanCandidate> hits = CleanCandidate.ofFiles(rule.kind(), files, rule.risk());
        CleanCandidate.sortBySizeDesc(hits);
        return hits;
    }

    /** 整棵树的规则（空目录 / 大文件）：从根往下走。 */
    private List<CleanCandidate> scanWholeTree(CleanRule rule, CleanCancel flag) {
        List<File> hits = new ArrayList<File>();
        boolean complete;
        if (rule.scope() == CleanRule.Scope.EMPTY_DIRS) {
            complete = collectEmptyDirs(root, flag, hits);
        } else {
            complete = collectSubtreeFiles(root, flag, rule, hits);
        }
        if (!complete) {
            return null;
        }
        List<CleanCandidate> out = CleanCandidate.ofFiles(rule.kind(), hits, rule.risk());
        CleanCandidate.sortBySizeDesc(out);
        return out;
    }

    /** 收集一棵子树里的全部常规文件。返回 false 表示被中断。 */
    private boolean collectSubtreeFiles(File dir, CleanCancel flag, CleanRule rule,
                                        List<File> out) {
        if (flag.isCancelled()) {
            return false;
        }
        if (CleanRule.isGuarded(dir)) {
            return true;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return true;
        }
        for (File child : children) {
            if (flag.isCancelled()) {
                return false;
            }
            if (child == null || CleanRule.isGuarded(child)) {
                continue;
            }
            if (child.isDirectory()) {
                if (!collectSubtreeFiles(child, flag, rule, out)) {
                    return false;
                }
            } else if (child.isFile() && child.length() >= rule.minBytes()) {
                out.add(child);
            }
        }
        return true;
    }

    /** 只收集根目录下的直接子文件（不往子目录钻）。返回 false 表示被中断。 */
    private boolean collectDirectFiles(File dir, CleanCancel flag, CleanRule rule,
                                       List<File> out) {
        if (flag.isCancelled()) {
            return false;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return true;
        }
        for (File child : children) {
            if (flag.isCancelled()) {
                return false;
            }
            if (child == null || CleanRule.isGuarded(child)) {
                continue;
            }
            if (child.isFile() && child.length() >= rule.minBytes()) {
                out.add(child);
            }
        }
        return true;
    }

    /**
     * 收集空目录。
     *
     * <p>「空」的判据是<b>递归后仍然没有任何文件</b>——一个只装着空目录的目录也是空的。
     * 被保护目录不参与判定：{@code Music/} 里有没有歌与本规则无关，它本身永远不算空目录。
     */
    private boolean collectEmptyDirs(File dir, CleanCancel flag, List<File> out) {
        if (flag.isCancelled()) {
            return false;
        }
        if (CleanRule.isGuarded(dir)) {
            return true;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return true;
        }
        boolean empty = true;
        for (File child : children) {
            if (flag.isCancelled()) {
                return false;
            }
            int state = childState(child, flag, out);
            if (state == STATE_ABORTED) {
                return false;
            }
            if (state == STATE_NOT_EMPTY) {
                empty = false;
            }
        }
        if (empty) {
            out.add(dir);
        }
        return true;
    }

    /**
     * 判定一个子项：中断 / 本身是空目录（已记进清单）/ 不是空目录。
     *
     * <p>抽出来只为一件事：{@link #collectEmptyDirs} 再堆两层判定就撞圈复杂度门槛。
     * 顺手也让「受保护子项一律算非空」这条规则只有一个落点。
     */
    private int childState(File child, CleanCancel flag, List<File> out) {
        if (child == null || CleanRule.isGuarded(child) || !child.isDirectory()) {
            return STATE_NOT_EMPTY;
        }
        if (!collectEmptyDirs(child, flag, out)) {
            return STATE_ABORTED;
        }
        // 子目录自己进了空目录清单，父目录也就成了「只装着空目录」，一并算空
        return containsSamePath(out, child) ? STATE_EMPTY : STATE_NOT_EMPTY;
    }

    /** 清单里是否已经收了这条路径。 */
    private static boolean containsSamePath(List<File> files, File target) {
        if (files == null || target == null) {
            return false;
        }
        String path = CleanCandidate.normalizedPath(target);
        for (File file : files) {
            if (path.equals(CleanCandidate.normalizedPath(file))) {
                return true;
            }
        }
        return false;
    }

}
