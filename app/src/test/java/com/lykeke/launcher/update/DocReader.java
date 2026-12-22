package com.lykeke.launcher.update;

import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;

/**
 * 读工程根下的文本文件（README / docs/*.md / build.gradle / .gitignore）。
 *
 * <p>为什么抽出来：这类「拿文档或构建脚本做断言」的守卫测试有好几处
 * （{@link SigningSchemeGuardTest} 自己写着同款读取逻辑，本类服务
 * {@link OtaSignatureContinuityTest}）。读文件这件事只该有一份实现——
 * 每个守卫各抄一遍，改动时必然漏改其中一处。
 *
 * <p>路径解析：Gradle 跑单测时工作目录是 {@code app/}，但 IDE 里直接跑
 * 往往是工程根；两种都试，都不在就断言失败，绝不静默返回空串
 * （空串会让 {@code contains(...)} 全假，测试看起来是「过了断言」还是「读不到文件」
 * 就分不清了）。
 */
final class DocReader {

    private DocReader() {
    }

    /** 读一个相对工程根的文本文件，按 UTF-8 解。文件不存在时断言失败。 */
    static String read(String relativePath) {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "（当前目录 " + new File(".").getAbsolutePath() + "）",
                file.isFile());
        try {
            byte[] bytes = readAll(new FileInputStream(file));
            return new String(bytes, Charset.forName("UTF-8"));
        } catch (Exception e) {
            throw new AssertionError("读取 " + relativePath + " 失败", e);
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
