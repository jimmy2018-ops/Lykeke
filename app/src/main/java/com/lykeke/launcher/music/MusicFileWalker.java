package com.lykeke.launcher.music;

import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * U 盘目录遍历（业务领域层，可中断、不定长驻留）。
 *
 * <p><b>为什么自己走目录</b>：{@code MediaStore} 走不通时才需要它，
 * 而这时「能不能扫到」全看遍历够不够稳——车机 U 盘上常见的坑是软链接环、
 * 几十层深的嵌套目录、以及 {@code Android/data} 下面的应用私有树。
 * 本类用<b>显式栈</b>而不是递归：老车机线程栈只有 1 MB，深目录递归会把栈打穿。
 *
 * <p><b>可中断</b>：每访问一个目录就回调一次 {@link Visitor#onDirectory}，
 * 返回 false 则立刻停（拔盘 / 页面关闭时上层据此中止）。停在半个目录上也安全——
 * 已经发出的批不会撤回，只是不再往里走。
 *
 * <p><b>只收音频扩展名</b>：判定交给 {@link AudioFiles#isAudio}，
 * 其余文件连 {@link File#length()} 都懒得问。
 *
 * <p><b>不跟软链接</b>：{@link File#isDirectory()} 对软链接返回 true，
 * 一个指向父目录的链接就能把遍历变成死循环。这里以
 * {@code getCanonicalPath} 去重，环上的目录第二次遇到就被跳过。
 *
 * <p><b>线程</b>：全程做文件系统 IO，<b>必须在后台线程调用</b>。
 */
final class MusicFileWalker {

    /** 深度上限：正常 U 盘音乐目录不超过 8 层，20 层足够且能挡住病态嵌套。 */
    static final int MAX_DEPTH = 20;

    /** 单次扫描的目录数上限：坏盘上 {@code listFiles} 可能几秒一个，得有个止损。 */
    static final int MAX_DIRECTORIES = 4000;

    /** 遍历回调。 */
    interface Visitor {
        /**
         * 碰到一个目录（含起点）。
         *
         * @param directory 当前目录
         * @param depth     相对起点的深度，起点为 0
         * @return false 表示立刻中止整个遍历
         */
        boolean onDirectory(File directory, int depth);

        /**
         * 碰到一个音频文件。
         *
         * @param file  文件
         * @param depth 所在目录的深度
         */
        void onAudioFile(File file, int depth);
    }

    private MusicFileWalker() {
    }

    /**
     * 从 {@code root} 开始广度优先遍历。
     *
     * <p>用队列而不是栈：音乐通常就在根目录与头几层，
     * 广度优先能在「目录太多被止损」时尽量先收到浅层的歌。
     *
     * @param root    起点目录；不存在或不是目录时直接返回
     * @param visitor 回调，不能为 null
     * @return 实际访问的目录数（含起点）
     */
    static int walk(File root, Visitor visitor) {
        if (root == null || visitor == null || !root.isDirectory()) {
            return 0;
        }
        Deque<Node> queue = new ArrayDeque<Node>();
        Set<String> seen = new HashSet<String>();
        queue.add(new Node(root, 0));
        int visited = 0;
        while (!queue.isEmpty() && visited < MAX_DIRECTORIES) {
            Node node = queue.poll();
            if (!visitor.onDirectory(node.dir, node.depth)) {
                break;
            }
            visited++;
            if (node.depth >= MAX_DEPTH) {
                continue;
            }
            collect(node, queue, seen, visitor);
        }
        return visited;
    }

    /**
     * 列一个目录：音频文件当场回调，子目录入队。
     *
     * <p>{@code listFiles} 返回 null 表示这个目录读不了（权限 / 已卸载 / 路径失效），
     * 静默跳过——U 盘上一两个读不了的子目录不该让整次扫描失败。
     */
    private static void collect(Node node, Deque<Node> queue, Set<String> seen, Visitor visitor) {
        File[] children = node.dir.listFiles();
        if (children == null) {
            return;
        }
        java.util.Arrays.sort(children);
        for (File child : children) {
            if (isHidden(child)) {
                continue;
            }
            if (child.isDirectory()) {
                enqueue(child, node.depth + 1, queue, seen);
            } else if (AudioFiles.isAudio(child.getName())) {
                visitor.onAudioFile(child, node.depth);
            }
        }
    }

    /** 子目录入队；同一真实路径只入一次（挡住软链接环）。 */
    private static void enqueue(File dir, int depth, Deque<Node> queue, Set<String> seen) {
        String key = canonical(dir);
        if (key == null || !seen.add(key)) {
            return;
        }
        queue.add(new Node(dir, depth));
    }

    /** 规范路径；解析失败退回绝对路径，两者都拿不到返回 null。 */
    private static String canonical(File dir) {
        try {
            return dir.getCanonicalPath();
        } catch (java.io.IOException ignored) {
            return dir.getAbsolutePath();
        } catch (SecurityException ignored) {
            return null;
        }
    }

    /**
     * 跳过隐藏目录 / 隐藏文件。
     *
     * <p>U 盘上以点开头的是 U 盘厂家的卷标缓存与 {@code .Trash*}，
     * 里面的「歌」都是回收站残片，扫出来只会污染列表。
     */
    private static boolean isHidden(File file) {
        String name = file.getName();
        return name.startsWith(".") || file.isHidden();
    }

    /** 队列节点：目录 + 深度。 */
    private static final class Node {
        final File dir;
        final int depth;

        Node(File dir, int depth) {
            this.dir = dir;
            this.depth = depth;
        }
    }
}
