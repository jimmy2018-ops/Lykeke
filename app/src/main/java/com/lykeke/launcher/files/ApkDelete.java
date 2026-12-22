package com.lykeke.launcher.files;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么删除要单独一个类</b>：这是本页唯一会<b>不可逆地毁掉用户数据</b>
 * 的动作。它必须满足三条能在 JVM 上逐条断言的性质：
 * <ol>
 *   <li><b>只删外面传进来的那几个文件</b>：不做通配、不按名字重新扫一遍
 *       （重新扫会删掉「确认之后才落进目录的新文件」，那是没人同意过的删除）；</li>
 *   <li><b>只删文件、不删目录</b>：目录一旦删掉就是 {@code delete()} 递归，
 *       用户勾的明明是一个 {@code .apk}；</li>
 *   <li><b>逐条记结果</b>：熄火即断电的车机上，删到一半断电是常态。
 *       每删一个就返回一条结果，界面能如实说「删了 2 个、3 个没删掉」，而不是
 *       整批失败或整批成功。</li>
 * </ol>
 *
 * <p>本类不弹确认框、不认识 {@code View}——二次确认由
 * {@code ui/DeleteConfirm} 那一层负责，本类只执行已经确认过的批次。
 */
public final class ApkDelete {

    /** 删成功。 */
    public static final int DELETED = 0;

    /** 文件本来就不在了（上次已删 / 被别人删了）——不算失败，界面不必报警。 */
    public static final int GONE = 1;

    /** 真没删掉：只读挂载、ROM 限制、路径是个目录。 */
    public static final int FAILED = 2;

    /** 一条删除结果。 */
    public static final class Result {

        private final String path;
        private final String name;
        private final int outcome;

        Result(String path, String name, int outcome) {
            this.path = path == null ? "" : path;
            this.name = name == null ? "" : name;
            this.outcome = outcome;
        }

        public String path() {
            return path;
        }

        public String name() {
            return name;
        }

        public int outcome() {
            return outcome;
        }
    }

    private ApkDelete() {
    }

    /**
     * 逐条删除。
     *
     * <p>遇到第一条失败<b>不中断</b>：用户勾了 5 个，第 2 个因只读挂载删不掉，
     * 剩下 3 个没有任何理由跟着失败。
     *
     * @param batch 已确认的删除批次；null / 空表返回空表（点不出删除）
     * @return 与入参等长的结果表（跳过 null 元素），永不为 null
     */
    public static List<Result> delete(List<File> batch) {
        List<Result> results = new ArrayList<Result>();
        if (batch == null) {
            return results;
        }
        for (File file : batch) {
            if (file != null) {
                results.add(deleteOne(file));
            }
        }
        return results;
    }

    /** 删一个：先判目录与存在性，再 {@code delete()}。 */
    private static Result deleteOne(File file) {
        String path = file.getAbsolutePath();
        String name = file.getName();
        if (file.isDirectory()) {
            // 目录一律不删：用户勾的是一个安装包，不是「整个文件夹」
            return new Result(path, name, FAILED);
        }
        if (!file.exists()) {
            return new Result(path, name, GONE);
        }
        boolean deleted;
        try {
            deleted = file.delete();
        } catch (SecurityException blocked) {
            deleted = false;
        }
        if (deleted) {
            return new Result(path, name, DELETED);
        }
        // delete() 失败后文件可能已经不在了（另一路已经删掉），再判一次给的结论才算数
        return new Result(path, name, file.exists() ? FAILED : GONE);
    }

    /** 数出成功条数。 */
    public static int count(List<Result> results, int outcome) {
        int total = 0;
        if (results == null) {
            return total;
        }
        for (Result result : results) {
            if (result != null && result.outcome() == outcome) {
                total++;
            }
        }
        return total;
    }

    /** 被这一批释放掉的字节数需要文件对象，删完就没了——所以这里只在删除前统计。 */
    public static long bytesOf(List<File> batch) {
        long total = 0L;
        if (batch == null) {
            return total;
        }
        for (File file : batch) {
            if (file != null && file.isFile()) {
                total += Math.max(0L, file.length());
            }
        }
        return total;
    }
}
