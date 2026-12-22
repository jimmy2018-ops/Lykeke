package com.lykeke.launcher.data;

import java.util.ArrayList;
import java.util.List;

/**
 * 挂载表解析（data 层纯逻辑，零 Android 依赖，供 JVM 单测直调）。
 *
 * <p><b>为什么要解析挂载表</b>：{@code StorageManager.getStorageVolumes()} 是
 * API 24 才有的；CS11 安卓车机是 API 19，是本项目不可上抬的硬件下限。
 * 那一档上想知道「插了几个 U 盘、挂在哪」，只剩两条路：应用外部私有目录反推
 * （见 {@link StorageRoots}）与直接读内核挂载表。后者能补上前者漏掉的只读 /
 * 非应用可见卷，所以两条路都要走。
 *
 * <p><b>支持两种格式</b>：
 * <ul>
 *   <li>{@code /proc/mounts}：{@code /dev/block/vold/179:65 /storage/udisk vfat rw,... 0 0}
 *       ——空白分隔，第三列是文件系统类型；</li>
 *   <li>{@code mount} 命令输出：{@code /dev/block/vold/179:65 on /storage/udisk type vfat (rw,...)}
 *       ——带 {@code on} 与 {@code type} 两个词，老 ROM 上很常见。</li>
 * </ul>
 * 两种都按「取出挂载点 + 文件系统类型」处理，其余列一概不看。
 */
final class MountTable {

    /**
     * 认作「可能是音乐所在卷」的文件系统类型。
     *
     * <p>{@code vfat} / {@code exfat} / {@code fuseblk} 覆盖绝大多数 U 盘；
     * {@code ntfs} / {@code iso9660} / {@code udf} 是移动硬盘与光盘镜像；
     * {@code sdcardfs} / {@code fuse} / {@code ext4} 是内置存储与部分定制 ROM 的挂法。
     * {@code tmpfs} / {@code proc} / {@code sysfs} 这类系统卷明确排除——
     * 遍历它们既没歌又费时。
     */
    static final String[] MUSIC_FS = {
            "vfat", "exfat", "fuseblk", "ntfs", "iso9660", "udf",
            "sdcardfs", "fuse", "ext4", "ext3", "ext2", "msdos"
    };

    private MountTable() {
    }

    /**
     * 解析挂载表文本，返回可搜歌的挂载点（去重、保序、已规范化）。
     *
     * @param text {@code /proc/mounts} 或 {@code mount} 的输出；null / 空返回空表
     * @return 挂载点绝对路径，永不为 null
     */
    static List<String> musicMounts(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String line : text.split("\n")) {
            String mount = parseLine(line);
            if (mount == null) {
                continue;
            }
            if (!out.contains(mount)) {
                out.add(mount);
            }
        }
        return out;
    }

    /**
     * 解析一行挂载记录，返回挂载点；不是可搜歌的文件系统返回 null。
     *
     * @param line 单行文本
     * @return 挂载点绝对路径，或 null
     */
    static String parseLine(String line) {
        if (line == null) {
            return null;
        }
        String[] parts = line.trim().split("\\s+");
        String mount = null;
        String fs = null;
        String onMarker = fieldAfter(parts, "on");
        String typeMarker = fieldAfter(parts, "type");
        if (onMarker != null && typeMarker != null) {
            // mount 命令格式：dev on /mnt/x type vfat (rw,...)
            mount = onMarker;
            fs = typeMarker;
        } else if (parts.length >= 3) {
            // /proc/mounts 格式：dev mountpoint fstype opts dump pass
            mount = parts[1];
            fs = parts[2];
        }
        if (mount == null || fs == null || mount.isEmpty() || !mount.startsWith("/")) {
            return null;
        }
        return isMusicFs(fs) ? stripTrailingSlash(mount) : null;
    }

    /** 文件系统类型是否在白名单里（大小写不敏感）。 */
    static boolean isMusicFs(String fs) {
        if (fs == null) {
            return false;
        }
        String lower = fs.toLowerCase(java.util.Locale.US);
        for (String known : MUSIC_FS) {
            if (known.equals(lower)) {
                return true;
            }
        }
        return false;
    }

    /** 取标记词后面那个字段；没有该标记返回 null。 */
    private static String fieldAfter(String[] parts, String marker) {
        for (int i = 0; i + 1 < parts.length; i++) {
            if (marker.equals(parts[i])) {
                return parts[i + 1];
            }
        }
        return null;
    }

    private static String stripTrailingSlash(String path) {
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') {
            end--;
        }
        return path.substring(0, end);
    }
}
