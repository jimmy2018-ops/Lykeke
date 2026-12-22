package com.lykeke.launcher.data;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 可搜歌的存储根发现（data 层平台适配）。
 *
 * <p><b>要解决的缺口</b>：{@code LocalMusicScanner} 走 {@code MediaStore}，媒体库没索引
 * U 盘时列表就是空的。兜底只能自己遍历文件系统，而第一步是「到底该从哪个目录开始走」。
 *
 * <p><b>两条腿，按系统版本分</b>：
 * <ul>
 *   <li><b>API 24+</b>：{@link StorageManager#getStorageVolumes()} 直接给出全部卷。
 *       卷的目录要 API 30 才有公开 getter（{@code getDirectory()}），30 以下用反射取；
 *       反射取不到就退到 {@link Context#getExternalFilesDirs(String)} —— 它从 API 19 起
 *       就按卷返回应用私有目录，剥掉后缀即卷根。两条来源取并集，少一条也不至于空手。</li>
 *   <li><b>API 19~23</b>：<b>拿不到 {@code StorageVolume} 列表</b>（那个类 API 24 才有，
 *       在 19 上引用它会 {@code NoSuchMethodError}）。退路两条：①
 *       {@link Environment#getExternalStorageDirectory()} 给主外部存储；②
 *       {@code getExternalFilesDirs} 按卷给私有目录，剥后缀得卷根；③ 再读
 *       {@code /proc/mounts} 用 {@link MountTable} 解析出 vfat/exfat 等可移动卷。
 *       第 ③ 条能补上前两条看不到的只读 / 未挂给应用的卷——老车机 ROM 的 U 盘
 *       常常就挂成 {@code /mnt/udisk} 这种应用可见目录以外的位置。</li>
 * </ul>
 *
 * <p><b>线程</b>：本类会读 {@code /proc/mounts} 并做 {@code File} 探测，
 * <b>必须在后台线程调用</b>（扫盘器已在自己的 IO 执行器里调它）。
 *
 * <p><b>权限</b>：只用 {@code READ_EXTERNAL_STORAGE}，不新增任何权限；
 * 每个根在返回前用 {@code canRead()} 探一次，读不到的直接不返回——
 * 让上层「扫了 0 首」与「根本没权限」不再混为一谈。
 */
public final class StorageRoots {

    /** API 24：StorageManager.getStorageVolumes() 落地的版本。 */
    private static final int API_STORAGE_VOLUMES = 24;

    /** 应用私有目录在卷根下的固定片段，剥后缀用。 */
    private static final String ANDROID_DATA = "/Android/data/";

    private StorageRoots() {
    }

    /**
     * 发现当前可读的存储根（去重、主存储排在前）。
     *
     * @param context 任意 Context；内部只用应用上下文
     * @param sdkInt  系统版本号，由调用方从能力门取（本类不读 {@code Build}）
     * @return 可读的绝对目录，永不为 null；一个都读不到时为空表
     */
    public static List<String> discover(Context context, int sdkInt) {
        List<String> raw = new ArrayList<String>();
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null) {
            return raw;
        }
        File primary = Environment.getExternalStorageDirectory();
        if (primary != null) {
            raw.add(primary.getAbsolutePath());
        }
        raw.addAll(appPrivateVolumes(app));
        if (sdkInt >= API_STORAGE_VOLUMES) {
            raw.addAll(Api24.volumeRoots(app));
        } else {
            raw.addAll(MountTable.musicMounts(readProcMounts()));
        }
        return readable(normalize(raw));
    }

    /**
     * 归一化候选目录：去空白、去末尾斜杠、去掉应用私有后缀、去重、剔除根目录。
     *
     * <p>纯函数，供单测直调。
     *
     * @param candidates 原始候选；null 元素与空串被跳过
     * @return 规范化后的目录表，保持入参顺序，永不为 null
     */
    static List<String> normalize(List<String> candidates) {
        List<String> out = new ArrayList<String>();
        if (candidates == null) {
            return out;
        }
        for (String candidate : candidates) {
            String root = volumeRootOf(candidate);
            if (root == null || !root.startsWith("/") || "/".equals(root)) {
                continue;
            }
            if (!out.contains(root)) {
                out.add(root);
            }
        }
        return out;
    }

    /**
     * 把一条 {@code /Android/data/<pkg>/files/...} 形态的路径剥成卷根。
     *
     * <p>{@code getExternalFilesDirs} 给的是 {@code /storage/1A2B-3C4D/Android/data/
     * com.lykeke.launcher/files}，而 {@code getExternalStorageDirectory} 给的是
     * {@code /storage/emulated/0}——两种形态都要能归到「卷根」这个共同口径上，
     * 否则同一个卷会被当成两个根走两遍。
     *
     * @param path 原始路径；null / 空白返回 null
     * @return 卷根；不含 {@code /Android/data/} 时返回去掉末尾斜杠的原路径
     */
    static String volumeRootOf(String path) {
        if (path == null) {
            return null;
        }
        String trimmed = path.trim().replace('\\', '/');
        if (trimmed.isEmpty()) {
            return null;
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

    /** 只留下 {@code canRead()} 为真的目录。 */
    private static List<String> readable(List<String> roots) {
        List<String> out = new ArrayList<String>();
        for (String root : roots) {
            File dir = new File(root);
            if (dir.isDirectory() && dir.canRead()) {
                out.add(root);
            }
        }
        return out;
    }

    /** 按卷列出应用私有目录（API 19 起可用），交给 {@link #volumeRootOf} 剥后缀。 */
    private static List<String> appPrivateVolumes(Context context) {
        List<String> out = new ArrayList<String>();
        try {
            File[] dirs = context.getExternalFilesDirs(null);
            if (dirs == null) {
                return out;
            }
            for (File dir : dirs) {
                if (dir != null) {
                    out.add(dir.getAbsolutePath());
                }
            }
        } catch (RuntimeException ignored) {
            // 个别 ROM 在存储服务异常时抛 IllegalStateException，按「没有额外卷」处理
        }
        return out;
    }

    /** 读 {@code /proc/mounts}；读不到返回空串（调用方按「没有额外卷」处理）。 */
    private static String readProcMounts() {
        FileInputStream in = null;
        try {
            in = new FileInputStream("/proc/mounts");
            byte[] buffer = new byte[16 * 1024];
            StringBuilder sb = new StringBuilder(2048);
            int read;
            while ((read = in.read(buffer)) > 0) {
                sb.append(new String(buffer, 0, read, "UTF-8"));
                if (sb.length() > 64 * 1024) {
                    break;
                }
            }
            return sb.toString();
        } catch (IOException ignored) {
            return "";
        } finally {
            closeQuietly(in);
        }
    }

    private static void closeQuietly(FileInputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 只读文件句柄，关失败不影响结果
        }
    }

    /**
     * API 24+ 才加载的 {@link StorageVolume} 分支。
     *
     * <p><b>为什么单独一个嵌套类</b>：{@code getStorageVolumes()} 在 API 19 上不存在，
     * 直接写在主流程里会让 19 的校验器在类加载时就去找这个方法。放进嵌套类后，
     * 只有 {@code sdkInt >= 24} 的分支才会触发它的加载，19 上永远走不到。
     */
    private static final class Api24 {

        private Api24() {
        }

        /** 全部卷的根目录；拿不到目录的卷跳过（不猜路径）。 */
        static List<String> volumeRoots(Context context) {
            List<String> out = new ArrayList<String>();
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                // getStorageVolumes() 是 API 24；调用方已做版本路由，此处为 lint 兜底
                return out;
            }
            StorageManager manager;
            try {
                manager = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
            } catch (RuntimeException ignored) {
                return out;
            }
            if (manager == null) {
                return out;
            }
            List<StorageVolume> volumes;
            try {
                volumes = manager.getStorageVolumes();
            } catch (RuntimeException ignored) {
                return out;
            }
            if (volumes == null) {
                return out;
            }
            for (StorageVolume volume : volumes) {
                String path = directoryOf(volume);
                if (path != null) {
                    out.add(path);
                }
            }
            return out;
        }

        /**
         * 取卷目录：API 30 起有公开的 {@code getDirectory()}，更低版本尝试同名反射。
         *
         * <p>都取不到返回 null——卷的路径不许猜。此时调用方还有
         * {@code getExternalFilesDirs} 那条腿兜着。
         */
        private static String directoryOf(StorageVolume volume) {
            if (volume == null) {
                return null;
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                return null;
            }
            try {
                Method method = StorageVolume.class.getMethod("getDirectory");
                Object value = method.invoke(volume);
                return value instanceof File ? ((File) value).getAbsolutePath() : null;
            } catch (ReflectiveOperationException ignored) {
                return null;
            } catch (RuntimeException ignored) {
                return null;
            }
        }
    }
}
