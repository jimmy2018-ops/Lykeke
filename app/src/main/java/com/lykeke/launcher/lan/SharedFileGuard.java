package com.lykeke.launcher.lan;

import java.io.File;
import java.io.IOException;

/**
 * 共享文件名守卫（domain 层，纯 Java，零 Android import）。
 *
 * <p>下载与删除是<b>破坏性动作</b>：一个客户端传来的名字只要有一丝可能指向收件目录之外，
 * 就必须整条请求作废，而不是「清洗一下继续用」——清洗过的名字与用户想删的文件已经不是一个，
 * 删错了没有任何补救。因此本类只回答两种结果：<b>一个确实落在 {@code dir} 内且已存在的文件</b>，
 * 或者 {@code null}（调用方据此回 404）。
 *
 * <p>拒绝清单（每条都有单测）：null / 空串 / 全空白 / {@code .} / {@code ..} / 含 {@code /} /
 * 含 {@code \} / 含 NUL 或其它控制字符 / 绝对路径 / 规范化后越出 {@code dir} / 目标不存在 /
 * 目标是目录 / {@code dir} 为 null 或不是目录。
 *
 * <p>为什么同时查「含分隔符」与「canonical 前缀」：前者挡住绝大多数穿越写法，
 * 后者挡住符号链接与 {@code ..} 被系统解析后仍落在目录外的情况。两道都过才算数。
 */
public final class SharedFileGuard {

    private SharedFileGuard() {
    }

    /**
     * 把一个客户端传来的文件名解析成「确实落在 {@code dir} 内、且已存在」的文件。
     *
     * <p>不合法或不存在一律返回 {@code null}，不做任何「清洗后照用」的容错——
     * 下载/删除是破坏性动作，宁可少服务一个文件，也不许多碰一个字节。
     *
     * @param dir     收件目录；null 或不是目录时返回 null
     * @param rawName 客户端传来的原始名字（已做过百分号解码）
     * @return 收件目录内的普通文件；任何一条校验不过都返回 null
     */
    public static File resolve(File dir, String rawName) {
        if (!isDirectory(dir)) {
            return null;
        }
        String name = usableName(rawName);       // 校验与取值必须是同一个名字，不许一个用原串一个用 trim
        if (name == null) {
            return null;
        }
        File direct = new File(dir, name);
        if (!isInside(dir, direct)) {
            return null;
        }
        File canonical = canonicalOf(direct);
        if (canonical == null || !isInside(canonicalOf(dir), canonical)) {
            return null;
        }
        // 正在上传的半成品不是「已收文件」：下载到半截、删掉还在写的临时文件都是坏结果
        if (canonical.getName().endsWith(LanTransferServer.PART_SUFFIX)) {
            return null;
        }
        return canonical.isFile() ? canonical : null;
    }

    /**
     * 名字的<b>唯一取值点</b>：校验与拼路径都用这里返回的同一个串。
     *
     * <p>先 trim 再判，且返回的就是 trim 后的名字——之前校验用 {@code trim()} 的结果、
     * 拼路径用原始串，一个名字被读成两个值，带前后空白的合法名会被拿去拼出一条带空白的路径。
     * 绝对路径在这里一并挡掉：客户端给的是收件目录里的一个名字，不是一条路径。
     *
     * @param rawName 客户端传来的原始名字
     * @return 可用的名字；任何一条校验不过返回 null
     */
    private static String usableName(String rawName) {
        if (rawName == null) {
            return null;
        }
        String name = rawName.trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return null;
        }
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch == '/' || ch == '\\' || Character.isISOControl(ch)) {
                return null;
            }
        }
        if (new File(name).isAbsolute()) {
            return null;        // 客户端给的是整条路径，不是收件目录里的一个名字
        }
        return name;
    }

    /** 收件目录本身可不可用：null、不存在、不是目录，一律视为不可服务。 */
    private static boolean isDirectory(File dir) {
        return dir != null && dir.isDirectory();
    }

    /** {@code file} 是否落在 {@code dir} 之内（含 {@code dir} 自身）。前缀必须按「目录边界」比对。 */
    private static boolean isInside(File dir, File file) {
        if (dir == null || file == null) {
            return false;
        }
        return isInside(dir.getPath(), file.getPath());
    }

    /** 同上，只比字符串（canonical 归一化之后再比一次，挡住符号链接）。 */
    private static boolean isInside(String base, String target) {
        if (base == null || base.isEmpty() || target == null) {
            return false;
        }
        if (target.equals(base)) {
            return true;
        }
        return target.startsWith(base.endsWith(File.separator) ? base : base + File.separator);
    }

    /** canonical 路径；文件系统解析失败（含符号链接打环）时返回 null，同样按不合法处理。 */
    private static File canonicalOf(File file) {
        if (file == null) {
            return null;
        }
        try {
            return file.getCanonicalFile();
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
