package com.lykeke.launcher.update;

import android.util.Log;

import com.lykeke.launcher.net.Http;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 安装包下载器（domain 层）。
 *
 * <p>落盘位置：{@code <cacheDir>/update/lykeke-update.apk}。放缓存目录有两个理由——
 * 系统在空间紧张时能回收、用户看不到残留；且不需要任何存储权限。
 *
 * <p>断电安全（车机熄火即断电）：先下到同目录的 {@code .part} 临时文件，
 * 校验确实是 APK（ZIP 魔数 {@code PK}）后再改名成正式文件。中途断电或下到一半的
 * 响应体只会留下一个被下次下载覆盖的临时文件，绝不会把半截安装包交给系统安装器。
 *
 * <p>不做自动下载：只有用户点了「下载安装包」才会走到这里（车机流量宝贵）。
 * 网络请求走 {@link Http}，API 19 的 TLS 1.2 由 {@link com.lykeke.launcher.net.Tls12} 统一处理。
 */
public class ApkDownloader implements UpdateManager.Downloader {

    private static final String TAG = "LykekeUpdate";

    /** 缓存目录下的子目录名。 */
    public static final String DIR_NAME = "update";

    /** 未完成文件后缀。 */
    static final String PART_SUFFIX = ".part";

    /** 安装包固定文件名。同一时刻只保留一份，避免缓存目录堆积旧版本。 */
    static final String APK_NAME = "lykeke-update.apk";

    /** ZIP / APK 的魔数首字节。 */
    private static final int ZIP_MAGIC_0 = 'P';

    /** ZIP / APK 的魔数次字节。 */
    private static final int ZIP_MAGIC_1 = 'K';

    private final File dir;

    /**
     * @param cacheDir 应用缓存目录（{@code context.getCacheDir()}）；为 null 时下载一律失败
     */
    public ApkDownloader(File cacheDir) {
        this.dir = cacheDir == null ? null : new File(cacheDir, DIR_NAME);
    }

    @Override
    public File download(UpdateInfo info) {
        File target = apkFile();
        if (info == null || target == null || !info.hasDownload()) {
            return null;
        }
        if (!ensureDir()) {
            return null;
        }
        File part = new File(target.getAbsolutePath() + PART_SUFFIX);
        deleteQuietly(part);
        try {
            long written = Http.download(info.downloadUrl, part);
            if (written <= 0L || !looksLikeApk(part)) {
                deleteQuietly(part);
                return null;
            }
            deleteQuietly(target);
            if (!part.renameTo(target)) {
                deleteQuietly(part);
                return null;
            }
            return target;
        } catch (IOException e) {
            // 只记异常类型，不记下载地址
            Log.w(TAG, "下载安装包失败: " + e.getClass().getSimpleName());
            deleteQuietly(part);
            return null;
        }
    }

    /** 安装包落盘路径；缓存目录不可用时返回 null。 */
    public File apkFile() {
        return dir == null ? null : new File(dir, APK_NAME);
    }

    private boolean ensureDir() {
        if (dir == null) {
            return false;
        }
        return dir.isDirectory() || dir.mkdirs() || dir.isDirectory();
    }

    /** 头两个字节是不是 {@code PK}：挡住把错误页 / 登录页当安装包存下来的情况。 */
    private static boolean looksLikeApk(File file) {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            return in.read() == ZIP_MAGIC_0 && in.read() == ZIP_MAGIC_1;
        } catch (IOException e) {
            return false;
        } finally {
            closeQuietly(in);
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 关闭失败不影响校验结果
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w(TAG, "临时安装包删除失败");
        }
    }
}
