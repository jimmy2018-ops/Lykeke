package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * 源码探针（测试专用小工具）：按相对路径读主源码，给「结构契约」类断言用。
 *
 * <p><b>为什么要有它</b>：{@code cluster/skin/} 下有几条纪律是<b>形状</b>上的，行为测不出来——
 * 「不许 {@code setLayerType}」「窗口必须带 NOT_TOUCHABLE」「hide 必须真的停掉跟随」。
 * 这类约束一旦被人顺手改掉，行为测试全绿而真机上出问题（副屏焦点被抢、撤窗后还在推帧）。
 * 用一个读源码的小工具把它们钉住，改坏了立刻红。
 *
 * <p>只读、不写、不依赖 Gradle 产物目录结构之外的东西：从 {@code user.dir} 往上找
 * {@code settings.gradle} 定位仓库根，再由固定的 {@code app/src/main/java/com/lykeke/launcher/}
 * 前缀拼出文件。
 */
final class SourceProbe {

    private static final String SOURCE_ROOT = "app/src/main/java/com/lykeke/launcher/";

    private SourceProbe() {
    }

    /**
     * 读一份主源码。
     *
     * @param relativePath 相对源码包根的路径，如 {@code "cluster/skin/ClusterSkinView.java"}
     * @return 文件全文（UTF-8）
     */
    static String read(String relativePath) {
        File file = new File(repoRoot(), SOURCE_ROOT + relativePath);
        assertTrue("找不到源码 " + file, file.isFile());
        try {
            return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
        } catch (IOException e) {
            throw new AssertionError("读源码失败 " + file, e);
        }
    }

    /** 仓库根：往上找第一个带 {@code settings.gradle} 的目录。 */
    static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
