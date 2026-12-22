package com.lykeke.launcher.data;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 清理扫描根的选择（data 层平台适配）。
 *
 * <p><b>只选自己的地盘</b>：这三处全部归本应用所有——
 * {@code getCacheDir()}（应用内部缓存）、{@code getExternalFilesDir(null)}
 * （应用专属外部目录）、以及日志落盘目录。别人的数据目录没有权限、也不该碰；
 * 系统分区更不在候选里。
 *
 * <p><b>为什么单独一个类</b>：{@code java.io.File} 的解析要碰 Context，而
 * {@code storage/CleanScanner} 是纯 {@code java.io} 逻辑、要能在 JVM 单测里直跑。
 * 把「从 Context 取哪三个目录」这件事留在这里，扫描器就永远不认识 android 类。
 *
 * <p><b>去重与去空</b>：{@code getExternalFilesDir} 可能返回 null（卡没挂），
 * 三个候选中也可能有两个指向同一处；这里统一剔掉，免得同一批文件被扫两遍、
 * 清单里出现两份、用户勾一次删两次。
 */
public final class CleanRootPicker {

    private CleanRootPicker() {
    }

    /**
     * 当前可扫描的根。
     *
     * @param context 任意 Context；null 时返回空表
     * @return 去重后的目录清单，永不为 null
     */
    public static List<File> rootsOf(Context context) {
        List<File> roots = new ArrayList<File>();
        if (context == null) {
            return roots;
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        addIfUsable(roots, safeCacheDir(app));
        addIfUsable(roots, safeExternalDir(app));
        return roots;
    }

    private static File safeCacheDir(Context app) {
        try {
            return app.getCacheDir();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static File safeExternalDir(Context app) {
        try {
            return app.getExternalFilesDir(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 只收「真实存在且可读」的目录；同一个物理路径只收一次。 */
    private static void addIfUsable(List<File> roots, File dir) {
        if (dir == null || !dir.isDirectory() || !dir.canRead()) {
            return;
        }
        String path = dir.getAbsolutePath();
        for (File existing : roots) {
            if (existing.getAbsolutePath().equals(path)) {
                return;
            }
        }
        roots.add(dir);
    }
}
