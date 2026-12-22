package com.lykeke.launcher.data;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import com.lykeke.launcher.domain.UsbStickSession;

import java.io.File;
import java.lang.reflect.Method;
import java.util.List;

/**
 * U 盘卷对象探测（data 层平台适配）：把「系统刚挂上了一个卷」变成一个
 * {@link UsbStickSession.Stick}。
 *
 * <p><b>为什么必须能跑在后台线程</b>：{@link StorageManager#getStorageVolumes()} 在部分固件上
 * 会阻塞几十毫秒到数百毫秒（要跨进程问 vold），而调用它的时机是存储广播回调（主线程）。
 * 所以本类的 {@link #resolve} 是<b>纯粹的同步 IO</b>，调用方负责把它丢到后台线程，
 * 完事再切回主线程（见 {@code data/UsbAttachWatcher}）。
 *
 * <p><b>卷标识为什么优先 UUID</b>：同一块盘换个 USB 口、整车重新上电之后，UUID 不变而
 * 挂载路径可能变（{@code /storage/1A2B-3C4D} ↔ {@code /mnt/udisk}）。「同一块盘下次别再问」
 * 只能靠 UUID 这个稳定量；拿不到 UUID 的固件退回卷根路径——那种情况下换个口就会再问一次，
 * 这是这套固件的限制，不是本类的取舍。
 *
 * <p><b>为什么不新增任何权限</b>：只用 {@link StorageVolume} 的公开/同名反射访问器与
 * {@link File#canRead()}，与既有 {@code data/StorageRoots} 同一口径。
 */
public final class UsbMountProbe {

    /** API 24：{@code StorageManager.getStorageVolumes()} 落地的版本。 */
    private static final int API_STORAGE_VOLUMES = 24;

    /** 取不到卷标签时给用户看的名字。 */
    private static final String FALLBACK_NAME = "U 盘";

    private UsbMountProbe() {
    }

    /**
     * 把一个刚刚挂上的卷解析成 {@link UsbStickSession.Stick}。
     *
     * <p><b>必须在后台线程调用</b>：会读 {@code StorageManager} 与做 {@code File} 探测。
     *
     * @param context  任意 Context
     * @param sdkInt   系统版本号（由调用方从能力门取，本类不读 {@code Build}）
     * @param dataUri  广播里带的数据（{@code file:///storage/XXXX-XXXX}）；null 时按「不知道根」处理
     * @return 这块盘；根目录取不到时 {@code readable = false}（调用方提示不支持）
     */
    public static UsbStickSession.Stick resolve(Context context, int sdkInt, Uri dataUri) {
        String root = rootOf(dataUri);
        if (root == null) {
            return new UsbStickSession.Stick("", "", FALLBACK_NAME, false);
        }
        String uuid = sdkInt >= API_STORAGE_VOLUMES ? uuidOf(context, root) : null;
        String name = sdkInt >= API_STORAGE_VOLUMES ? labelOf(context, root) : null;
        String key = uuid != null && !uuid.trim().isEmpty() ? uuid.trim() : root;
        return new UsbStickSession.Stick(key, root,
                name == null || name.trim().isEmpty() ? FALLBACK_NAME : name,
                readable(root));
    }

    /**
     * 从广播数据里取卷根。
     *
     * <p>{@code ACTION_MEDIA_MOUNTED} 的 data 一直是 {@code file://<卷根>}（这也是
     * {@code StorageEvents} 必须在过滤器里写 {@code file} scheme 的原因）。
     *
     * @param dataUri 广播数据
     * @return 绝对路径；取不到返回 null
     */
    static String rootOf(Uri dataUri) {
        return dataUri == null ? null : rootOfPath(dataUri.getPath());
    }

    /**
     * 从一条路径里取卷根（纯函数，供单测直调）。
     *
     * @param path 广播 data 的 path 部分，如 {@code /storage/1A2B-3C4D}
     * @return 去掉末尾斜杠的绝对路径；空、相对路径、根目录本身都返回 null
     */
    static String rootOfPath(String path) {
        if (path == null || path.trim().isEmpty()) {
            return null;
        }
        String trimmed = path.trim();
        int end = trimmed.length();
        while (end > 1 && trimmed.charAt(end - 1) == '/') {
            end--;
        }
        String root = trimmed.substring(0, end);
        return "/".equals(root) || !root.startsWith("/") ? null : root;
    }

    /** 目录能读才算「可用」；打不开的盘只提示不支持，不扫。 */
    static boolean readable(String root) {
        if (root == null) {
            return false;
        }
        try {
            File dir = new File(root);
            return dir.isDirectory() && dir.canRead();
        } catch (RuntimeException e) {
            // 个别固件上 File 探测会因为挂载点消失抛异常：按不可读处理
            return false;
        }
    }

    /**
     * 找到与这个根目录对应的卷。
     *
     * @param context 任意 Context
     * @param root    卷根绝对路径
     * @return 对应卷；取不到返回 null（调用方退回用路径当键）
     */
    private static StorageVolume volumeOf(Context context, String root) {
        List<StorageVolume> volumes = volumesOf(context);
        if (volumes == null) {
            return null;
        }
        for (StorageVolume volume : volumes) {
            String dir = directoryOf(volume);
            if (dir != null && root.equals(dir)) {
                return volume;
            }
        }
        return null;
    }

    /** 卷 UUID；取不到（低版本 / 固件没有这个访问器 / 卷没有 UUID）返回 null。 */
    private static String uuidOf(Context context, String root) {
        StorageVolume volume = volumeOf(context, root);
        return volume == null ? null : stringVia(volume, "getUuid");
    }

    /** 卷标签（用户在文件管理器里看到的那个名字）；取不到返回 null。 */
    private static String labelOf(Context context, String root) {
        StorageVolume volume = volumeOf(context, root);
        if (volume == null) {
            return null;
        }
        String label = stringVia(volume, "getDescription");
        if (label == null || label.trim().isEmpty()) {
            // API 30 起 getDescription(Context) 换了签名，老固件上另有 getUserLabel
            label = stringVia(volume, "getUserLabel");
        }
        return label;
    }

    /** 卷目录：API 30 起公开，低版本同名反射（与 {@code StorageRoots} 同一做法）。 */
    private static String directoryOf(StorageVolume volume) {
        if (volume == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT < API_STORAGE_VOLUMES) {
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

    /** 无参字符串访问器；拿不到一律 null（不猜、不抛）。 */
    private static String stringVia(StorageVolume volume, String methodName) {
        if (Build.VERSION.SDK_INT < API_STORAGE_VOLUMES) {
            return null;
        }
        try {
            Method method = StorageVolume.class.getMethod(methodName);
            Object value = method.invoke(volume);
            return value instanceof String ? (String) value : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** 全部卷；取不到返回 null（调用方按「不知道是哪块盘」处理）。 */
    private static List<StorageVolume> volumesOf(Context context) {
        if (context == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT < API_STORAGE_VOLUMES) {
            return null;
        }
        try {
            Object service = context.getSystemService(Context.STORAGE_SERVICE);
            if (!(service instanceof StorageManager)) {
                return null;
            }
            return ((StorageManager) service).getStorageVolumes();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
