package com.lykeke.launcher.files;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么勾选要按路径记，不按条目对象</b>：排序一变（用户按了一下「排序」）
 * 页面手里的条目就换了一批对象；按对象记勾选会「勾着的那一行忽然变空」。
 * 路径是文件在这台机器上的身份，重扫、重排之后仍然指同一个文件。
 *
 * <p><b>为什么单独一个类</b>：「勾了几个」「勾完还剩几个」「删完之后作废哪些勾」这三条
 * 是纯集合运算，能在 JVM 上逐格钉住。放在页面里就只能靠截图看。
 */
public final class CheckedPaths {

    private final List<String> paths = new ArrayList<String>();

    /** 当前勾上的路径表（副本，调用方改不动本簿）。 */
    public List<String> all() {
        return new ArrayList<String>(paths);
    }

    /** 勾了几个。 */
    public int size() {
        return paths.size();
    }

    /** 一个都没勾。 */
    public boolean isEmpty() {
        return paths.isEmpty();
    }

    /** 某条路径勾上了没有。 */
    public boolean contains(String path) {
        return path != null && paths.contains(path);
    }

    /**
     * 翻转一条的勾选态。
     *
     * @param path 绝对路径；null / 空白忽略
     * @return 翻转之后的状态（true 表示现在勾上了）
     */
    public boolean toggle(String path) {
        if (path == null || path.trim().isEmpty()) {
            return false;
        }
        if (paths.remove(path)) {
            return false;
        }
        paths.add(path);
        return true;
    }

    /** 全清（退出多选态、或删完一批）。 */
    public void clear() {
        paths.clear();
    }

    /**
     * 只留「还在清单里」的那些勾。
     *
     * <p>重扫之后有的文件被删了、有的被移走了，勾着一份已经不存在的清单时，
     * 「删除勾选的（3）」会去删三个不存在的文件——用户看到的是「点了删除什么也没发生」。
     *
     * @param alive 现在清单里还存在的路径；null 视为一个都没有
     * @return 被剔掉的条数（供界面判断要不要提示）
     */
    public int retainOnly(List<String> alive) {
        List<String> kept = new ArrayList<String>();
        int dropped = 0;
        for (String path : paths) {
            if (alive != null && alive.contains(path)) {
                kept.add(path);
            } else {
                dropped++;
            }
        }
        paths.clear();
        paths.addAll(kept);
        return dropped;
    }

    /**
     * 把勾选翻成删除批次（只收清单里确实还在、且是文件的那些）。
     *
     * @param entries 当前清单；null 返回空表
     * @return 待删文件表，永不为 null
     */
    public List<File> filesIn(List<ApkEntry> entries) {
        List<File> files = new ArrayList<File>();
        if (entries == null) {
            return files;
        }
        for (ApkEntry entry : entries) {
            if (entry != null && contains(entry.path())) {
                File file = entry.file();
                if (file != null) {
                    files.add(file);
                }
            }
        }
        return files;
    }
}
