package com.lykeke.launcher.files;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>只扫一层</b>：老车机存储小、卡也慢，逐层递归会把整个 U 盘走一遍，
 * 用户看到的是转圈而不是清单。用户真正要装的包就在 {@code Download} 或传输目录的
 * 根下——递归那一层的收益远小于代价，所以本类<b>不递归</b>。
 *
 * <p><b>为什么把根目录当参数而不是自己去找</b>：找根要 {@code Context} /
 * {@code Environment}，那让本类无法在 JVM 单测里跑。根由
 * {@code data/ApkRootPicker} 在运行时<B>动态</B>取（绝无写死路径），本类只认
 * {@code List<File>}。
 *
 * <p><b>不碰的东西</b>：只收 {@code .apk} 一个扩展名（大小写不敏感），
 * 不列目录、不列压缩包、不读文件内容。{@code .apk} 之外的条目在这里就被筛掉，
 * 后面的版本解析与界面都不会看见它们。
 *
 * <p><b>失败的条目一样要出现</b>：{@code getPackageArchiveInfo} 解析不出来的包
 * （改了扩展名的 ZIP、下了一半的残缺包）照样进清单，只是版本显示为「读不到」。
 * 把它们静默丢掉会让用户对着一个「明明在目录里却看不到」的文件发懵。
 */
public final class ApkScanner {

    /** 唯一认的扩展名（小写比较）。 */
    public static final String EXTENSION = ".apk";

    private final ArchiveProbe probe;

    /**
     * @param probe 版本元数据读取口；null 时全部按「版本读不到」处理
     *                （界面仍能列文件、仍能点安装，只是不显示版本行）
     */
    public ApkScanner(ArchiveProbe probe) {
        this.probe = probe;
    }

    /**
     * 扫一批根目录，返回<b>去重后</b>的条目表（未排序，排序交给 {@link ApkOrder}）。
     *
     * <p><b>去重按绝对路径</b>：{@code Download} 与传输目录在老车机上可能指向同一处
     * （ROM 把 {@code getExternalFilesDir} 挂到同一个卷），不去重会在清单里出现两行，
     * 用户删一次、另一行还在。
     *
     * @param roots 待扫目录；null 元素、不存在的、不可读的一律跳过
     * @return 条目表，永不为 null；一个都没扫到时是空表
     */
    public List<ApkEntry> scan(List<File> roots) {
        List<ApkEntry> out = new ArrayList<ApkEntry>();
        if (roots == null) {
            return out;
        }
        List<String> seen = new ArrayList<String>();
        for (File root : roots) {
            collectInto(out, seen, root);
        }
        return out;
    }

    /** 扫一个目录（不递归）；同一物理路径只收一次。 */
    private void collectInto(List<ApkEntry> out, List<String> seen, File dir) {
        if (dir == null || !dir.isDirectory() || !dir.canRead()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            ApkEntry entry = entryOf(child);
            if (entry == null) {
                continue;
            }
            if (!seen.contains(entry.path())) {
                seen.add(entry.path());
                out.add(entry);
            }
        }
    }

    /**
     * 把一个文件变成条目；不是「可读的 .apk 文件」时返回 null。
     *
     * <p>单列成包可见方法，是为了让单测能逐格验「哪些条目进清单」。
     */
    ApkEntry entryOf(File file) {
        if (file == null || !file.isFile() || !isApkName(file.getName())) {
            return null;
        }
        ArchiveProbe.Version version = probe == null
                ? ArchiveProbe.Version.UNKNOWN : probe.probe(file);
        if (version == null) {
            version = ArchiveProbe.Version.UNKNOWN;
        }
        return new ApkEntry(file.getAbsolutePath(), file.getName(), file.length(),
                file.lastModified(), version.packageName(), version.versionName(),
                version.versionCode());
    }

    /** 扩展名判定：大小写不敏感，且必须真的以 {@code .apk} 结尾（{@code a.apk.zip} 不算）。 */
    static boolean isApkName(String name) {
        if (name == null) {
            return false;
        }
        return name.length() > EXTENSION.length()
                && name.toLowerCase(java.util.Locale.US).endsWith(EXTENSION);
    }
}
