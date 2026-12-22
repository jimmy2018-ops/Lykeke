package com.lykeke.launcher.lan;

import java.io.File;

/**
 * 上传文件名的清洗与落盘去重（domain 层，纯 Java：只碰 {@link File}，零 android import）。
 *
 * <p><b>为什么从 {@link LanTransferServer} 拆出来</b>：这两个方法原先长在那个已经承载
 * 破了「单文件 ≤500 行」的门槛。它们本来也不属于「服务器」——只关心「这个字符串能不能
 * 当成一个文件名」和「同一目录下重名了怎么办」，与 socket、路由毫无关系。
 *
 * <p><b>为什么上传能清洗而下载/删除不能</b>：上传时客户端给的名字只用来决定<b>新文件叫什么</b>，
 * 清洗后的名字与用户没什么关系；下载/删除时那个名字指向的是<b>已经在盘上的某个文件</b>，
 * 清洗过的名字指向的是另一个文件——删错了没有任何补救。所以破坏性动作一律走
 * {@link SharedFileGuard}（一条容错都不留、不合法就 null），而这里<b>只服务上传</b>。
 *
 * <p>两个方法都是包内可见的静态方法：`UploadPartWriter`（multipart 分块落盘）与
 * {@link LanTransferServer}（原始字节流落盘）共用同一份，不存在两条各自清洗的口径。
 */
final class LanFileName {

    /** 说明性名字：清洗后为空时的回落名。 */
    static final String FALLBACK_NAME = "upload.bin";

    /** 文件名长度上限：老车机上 ext4/FAT 混合使用，留足余量又不至于让清单撑破一行。 */
    private static final int MAX_NAME_CHARS = 120;

    /** 去重尝试上限：同名第 10000 个文件之后改用时间戳，避免死循环。 */
    private static final int MAX_DUPLICATES = 10000;

    private LanFileName() {
    }

    /**
     * 去掉目录部分与控制字符，防目录穿越、防畸形名字。
     *
     * <p>只用于<b>上传</b>：这里的目标是「让客户端的这个名字变成一个安全的新文件名」，
     * 所以允许清洗。破坏性动作（下载 / 删除）走 {@link SharedFileGuard}，那里一条容错都没有。
     *
     * @param raw 客户端给的名字，允许 null / 空 / 带路径 / 带控制字符
     * @return 可直接当文件名的串；清洗后为空时回落 {@link #FALLBACK_NAME}
     */
    static String sanitize(String raw) {
        if (raw == null) {
            return FALLBACK_NAME;
        }
        String name = raw.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replace("..", "_").replaceAll("[\\p{Cntrl}]", "");
        if (name.isEmpty() || ".".equals(name)) {
            return FALLBACK_NAME;
        }
        if (name.length() > MAX_NAME_CHARS) {
            name = name.substring(name.length() - MAX_NAME_CHARS);
        }
        return name;
    }

    /**
     * 同名文件自动加序号，绝不覆盖手机上已传过的文件。
     *
     * <p>车机收件目录是用户自己攒的东西，第二次把同一个名字传上来，正确做法是多一份
     * {@code name(1).ext}，而不是把上一份顶掉——用户没法知道哪一份被换了。
     *
     * @param dir  收件目录
     * @param name 已清洗过的文件名（调用方先过 {@link #sanitize}）
     * @return 当前不存在的目标文件
     */
    static File uniqueFile(File dir, String name) {
        File first = new File(dir, name);
        if (!first.exists()) {
            return first;
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < MAX_DUPLICATES; i++) {
            File candidate = new File(dir, base + "(" + i + ")" + ext);
            if (!candidate.exists()) {
                return candidate;
            }
        }
        return new File(dir, base + "-" + System.currentTimeMillis() + ext);
    }
}
