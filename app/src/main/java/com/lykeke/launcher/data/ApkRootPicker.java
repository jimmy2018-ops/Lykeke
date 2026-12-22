package com.lykeke.launcher.data;

import android.content.Context;
import android.os.Environment;

import com.lykeke.launcher.lan.LanTransferService;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>四个根全部动态取，一个路径都不写死</b>：
 * <ol>
 *   <li>{@link Environment#getExternalStoragePublicDirectory(String)} 的 {@code DIRECTORY_DOWNLOADS}
 *       ——手机浏览器传包、系统下载都落这里；</li>
 *   <li>本应用的外部私有目录（{@code getExternalFilesDir(null)}）：局域网传输的落盘处在这里，
 *       见 {@link LanTransferService#resolveStorageDir(Context)}——<b>直接复用它的结果</b>，
 *       不在本类里另拼一遍 {@code Lykeke/lan}；</li>
 *   <li>{@code getExternalFilesDirs(null)} 返回的<b>第二个及以后</b>的卷（U 盘 / SD 卡）。
 *       每项是卷上的应用私有目录，剥掉 {@code /Android/data/<pkg>/files} 后缀才是卷根——
 *       用户拷进 U 盘的包在卷根，不在应用私有目录里；</li>
 *   <li>可移动卷根下的 {@code Download}（有人直接把包放 U 盘的 Download 里）。</li>
 * </ol>
 *
 * <p><b>为什么放 data 层</b>：这里全是 {@code Context} 与 {@code Environment} 的调用，
 * 属于平台适配；扫描、去重、排序在 {@code files/ApkScanner} 与 {@code files/ApkOrder}，
 * 那两个类零 Android 依赖，能在 JVM 单测里直跑。
 *
 * <p><b>不碰的东西</b>：不扫系统分区、不扫别的应用的数据目录、不递归。
 */
public final class ApkRootPicker {

    /** 应用私有目录在卷根下的固定片段，用来剥出卷根。 */
    private static final String ANDROID_DATA = "/Android/data/";

    /** 卷根下再找一层下载目录用的名字。 */
    private static final String DOWNLOAD_DIR = "Download";

    private ApkRootPicker() {
    }

    /**
     * 当前可读的根目录（去重、按上面的顺序）。
     *
     * <p>会做 {@code isDirectory()} / {@code canRead()} 探测，<b>建议在后台线程调</b>
     * （U 盘没插好时这一步可能等几十毫秒）。
     *
     * @param context 任意 Context；内部只用应用上下文
     * @return 根目录表，永不为 null；一个都拿不到时是空表
     */
    public static List<File> rootsOf(Context context) {
        List<File> roots = new ArrayList<File>();
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        if (app == null) {
            return roots;
        }
        addIfUsable(roots, publicDownloads());
        addIfUsable(roots, privateExternal(app));
        for (File volume : removableVolumes(app)) {
            addIfUsable(roots, new File(volume, DOWNLOAD_DIR));
        }
        return roots;
    }

    /** 第一根：公共下载目录。 */
    private static File publicDownloads() {
        try {
            return Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
        } catch (RuntimeException broken) {
            return null;
        }
    }

    /** 第二根：传输落盘处（复用既有解析口，不自己拼路径）。 */
    private static File privateExternal(Context app) {
        try {
            return LanTransferService.resolveStorageDir(app);
        } catch (RuntimeException broken) {
            return null;
        }
    }

    /**
     * 第三根：可移动卷的根（{@code getExternalFilesDirs} 的第二项及以后）。
     *
     * <p>返回的是「去掉应用私有后缀的卷根」：那是用户真正看得见、能往里拷包的位置。
     * 第一项（主存储）跳过——它的公共下载目录已经在第一根里了，再进去一次只是重复扫描。
     */
    private static List<File> removableVolumes(Context app) {
        List<File> volumes = new ArrayList<File>();
        File[] dirs;
        try {
            dirs = app.getExternalFilesDirs(null);
        } catch (RuntimeException broken) {
            return volumes;
        }
        if (dirs == null) {
            return volumes;
        }
        for (int i = 1; i < dirs.length; i++) {
            File dir = dirs[i];
            if (dir != null) {
                volumes.add(new File(volumeRootOf(dir.getAbsolutePath())));
            }
        }
        return volumes;
    }

    /**
     * 把 {@code /storage/XXXX/Android/data/<pkg>/files} 剥成 {@code /storage/XXXX}。
     *
     * <p>纯函数，供单测直调。没有 {@code /Android/data/} 片段时原样返回（去尾部斜杠）。
     *
     * <p><b>为什么是 public</b>：这条判定是「U 盘根到底是什么」的唯一口径，
     * 单测要能直接喂路径验它（本工程没有 Robolectric，{@code getExternalFilesDirs}
     * 在 JVM 上取不到真实卷）。与 {@code ui/PagePanelStyle} 那些纯静态工具同一处置：
     * 跨包读一个无状态纯函数，比在测试里抄一份判定更能守住单一真相。
     *
     * @param path 原始路径；null / 空白返回 {@code /}（调用方 {@link #addIfUsable} 会剔掉）
     */
    public static String volumeRootOf(String path) {
        String trimmed = path == null ? "" : path.trim().replace('\\', '/');
        if (trimmed.isEmpty()) {
            return "/";
        }
        int at = trimmed.indexOf(ANDROID_DATA);
        if (at > 0) {
            trimmed = trimmed.substring(0, at);
        }
        int end = trimmed.length();
        while (end > 1 && trimmed.charAt(end - 1) == '/') {
            end--;
        }
        return trimmed.substring(0, end);
    }

    /** 只收「真实存在且可读」的目录；同一物理路径只收一次，根目录永不收。 */
    private static void addIfUsable(List<File> roots, File dir) {
        if (dir == null) {
            return;
        }
        String path = dir.getAbsolutePath();
        if ("/".equals(path)) {
            return;
        }
        boolean readable;
        try {
            readable = dir.isDirectory() && dir.canRead();
        } catch (SecurityException blocked) {
            readable = false;
        }
        if (!readable) {
            return;
        }
        for (File existing : roots) {
            if (existing.getAbsolutePath().equals(path)) {
                return;
            }
        }
        roots.add(dir);
    }
}
