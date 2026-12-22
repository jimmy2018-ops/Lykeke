package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 该直扫哪些存储根（业务领域层纯逻辑）。
 *
 * <p><b>要回答的问题</b>：{@link LocalMusicScanner} 的权威来源是 MediaStore。
 * 只有当媒体库<b>根本没索引某个卷</b>时，才值得自己走一遍文件系统——
 * 否则就是白花 IO，还会把同一首歌按不同路径名加第二遍。
 *
 * <p><b>判据</b>：拿已经查到的 MediaStore 行去反推「媒体库认得哪些卷」。
 * 某个根下面一首索引到的都没有，就说明这个卷媒体库没扫过（或索引被清了），
 * 这时直扫它；有任何一行落在它下面，就信任媒体库、不直扫。
 *
 * <p><b>为什么还要认卷名</b>：MediaStore 里记的是 {@code /storage/1A2B-3C4D/Music/a.mp3}，
 * 而挂载表 / 老 ROM 给的根常是 {@code /mnt/media_rw/1A2B-3C4D} 或 {@code /mnt/udisk}。
 * 只比路径前缀会把同一个卷判成「没索引过」，于是直扫一遍、再被路径去重挡掉——
 * 结果对、代价白花。所以再补一条「卷名相同」的认定：只要索引行里出现过
 * {@code /<卷名>/} 这一段，这个根就当已被索引。卷名短于 3 个字符时不用这条
 * （{@code /storage/emulated/0} 的卷名是 {@code 0}，拿它去撞路径会误判）。
 */
final class FallbackRoots {

    /** 卷名参与匹配的最短长度；再短就太容易撞上普通目录名。 */
    static final int MIN_NAME_LENGTH = 3;

    private FallbackRoots() {
    }

    /**
     * 从全部存储根里挑出需要直扫的那些。
     *
     * @param roots   候选存储根（见 {@code data/StorageRoots#discover}）
     * @param indexed 已从 MediaStore 查到的曲目（用来反推媒体库认得哪些卷）
     * @return 需要直扫的根；顺序与入参一致，永不为 null
     */
    static List<String> pick(List<String> roots, List<LocalSong> indexed) {
        List<String> out = new ArrayList<String>();
        if (roots == null) {
            return out;
        }
        for (String root : roots) {
            if (root != null && !isIndexed(root, indexed)) {
                out.add(root);
            }
        }
        return out;
    }

    /**
     * 这个根下面媒体库有没有索引到东西。
     *
     * @param root    存储根
     * @param indexed MediaStore 行；null 视为空
     * @return true 表示信任媒体库、不必直扫
     */
    static boolean isIndexed(String root, List<LocalSong> indexed) {
        if (indexed == null || indexed.isEmpty()) {
            return false;
        }
        String prefix = stripTrailingSlash(root) + "/";
        String name = nameOf(root);
        boolean byName = name.length() >= MIN_NAME_LENGTH;
        String nameSegment = "/" + name + "/";
        for (LocalSong song : indexed) {
            if (song == null || song.path == null) {
                continue;
            }
            if (song.path.startsWith(prefix)) {
                return true;
            }
            if (byName && song.path.contains(nameSegment)) {
                return true;
            }
        }
        return false;
    }

    /** 根的末段名字；{@code /mnt/media_rw/1A2B-3C4D} 给 {@code 1A2B-3C4D}。 */
    static String nameOf(String root) {
        if (root == null) {
            return "";
        }
        String trimmed = stripTrailingSlash(root.trim());
        int slash = trimmed.lastIndexOf('/');
        return slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
    }

    private static String stripTrailingSlash(String path) {
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') {
            end--;
        }
        return path.substring(0, end);
    }
}
