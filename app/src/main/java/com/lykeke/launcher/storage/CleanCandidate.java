package com.lykeke.launcher.storage;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一条清理候选（storage 层，纯数据，零 android 依赖）。
 *
 * <p><b>为什么候选要能<u>不</u>带 File</b>：删除结果要落盘、要给断电后的下一次启动看，
 * 那时路径可能已经不存在了。候选只记路径字符串与体积，不持有 {@link File}，
 * 免得「对象还活着、文件已经没了」这种半写状态被误当成可删。
 *
 * <p><b>可变的部分只有 {@code checked}</b>：用户在清单里勾了哪些，就删哪些；
 * 勾选状态不落盘——断电重进按 {@link CleanRule} 的默认档重扫，不会出现
 * 「上次勾了一半的大文件，这次静默被删」。
 */
public final class CleanCandidate {

    /** 候选的种类。 */
    private final CleanKind kind;
    /** 候选路径（绝对路径，正斜杠形式，便于日志与比对）。 */
    private final String path;
    /** 体积（字节）；空目录这类是 0。 */
    private final long bytes;
    /** 是不是目录。 */
    private final boolean directory;
    /** 用户是否勾选（初值由风险档决定）。 */
    private boolean checked;

    /**
     * @param kind      种类
     * @param path      绝对路径
     * @param bytes     体积（字节）
     * @param directory 是否目录
     * @param checked   初始勾选态
     */
    public CleanCandidate(CleanKind kind, String path, long bytes, boolean directory,
                          boolean checked) {
        this.kind = kind;
        this.path = path;
        this.bytes = bytes;
        this.directory = directory;
        this.checked = checked;
    }

    public CleanKind kind() {
        return kind;
    }

    public String path() {
        return path;
    }

    public long bytes() {
        return bytes;
    }

    public boolean isDirectory() {
        return directory;
    }

    public boolean isChecked() {
        return checked;
    }

    /** 勾选 / 取消；界面唯一写入口。 */
    public void setChecked(boolean value) {
        this.checked = value;
    }

    /** 候选对应的文件对象（供删除器用；不缓存，避免文件被换掉后仍按旧状态操作）。 */
    public File toFile() {
        return new File(path);
    }

    @Override
    public String toString() {
        return kind + "(" + bytes + "B) " + path + (checked ? " [已勾]" : " [未勾]");
    }

    // ---------------- 静态工具 ----------------

    /**
     * 按规则给一批文件建候选（不再问风险档，由调用方补齐）。
     *
     * @param kind  种类
     * @param files 命中文件
     * @param risk  风险档（决定默认勾选）
     * @return 候选清单，永不为 null
     */
    static List<CleanCandidate> ofFiles(CleanKind kind, List<File> files, CleanRisk risk) {
        List<CleanCandidate> out = new ArrayList<CleanCandidate>();
        if (files == null) {
            return out;
        }
        for (File file : files) {
            if (file == null) {
                continue;
            }
            out.add(new CleanCandidate(kind, normalizedPath(file), file.isDirectory()
                    ? 0L : file.length(), file.isDirectory(), risk.defaultChecked()));
        }
        return out;
    }

    /**
     * 统一的路径写法：绝对路径 + 正斜杠。
     *
     * <p>落盘结果要靠字符串比对「上次删到了哪」，两种斜杠混在一起比对必然出错。
     *
     * @param file 目标文件；null 返回空串
     * @return 归一化路径
     */
    static String normalizedPath(File file) {
        return file == null ? "" : file.getAbsolutePath().replace('\\', '/');
    }

    /**
     * 按体积从大到小排（同体积按路径字典序，保证结果可重复）。
     *
     * <p>大文件排前面：车主要的通常是「先看最占地方的」。
     *
     * @param candidates 待排清单（原地排）
     */
    static void sortBySizeDesc(List<CleanCandidate> candidates) {
        if (candidates == null) {
            return;
        }
        Collections.sort(candidates, new java.util.Comparator<CleanCandidate>() {
            @Override
            public int compare(CleanCandidate left, CleanCandidate right) {
                if (left == null || right == null) {
                    return left == null ? (right == null ? 0 : 1) : -1;
                }
                if (left.bytes != right.bytes) {
                    return left.bytes > right.bytes ? -1 : 1;
                }
                return left.path.compareTo(right.path);
            }
        });
    }
}
