package com.lykeke.launcher.update;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>守的是什么</b>：所有平台特权（静默安装 / 媒体直读 / 改系统开关 / 读系统日志 /
 * 真读任务栈 / 代设默认桌面）判的都是
 * {@code checkCallingOrSelfPermission(...) == GRANTED}，而这些权限是
 * {@code signature|privileged} 级。<b>debug key 与系统平台证书不同源，系统一律 DENIED。</b>
 *
 * 用户看到的就是「什么都侦测不到」。根因不是判定逻辑，是这个包<b>没有那个身份</b>。
 *
 * <p>本测试把这条钉住：只要有人把 {@code debug} 分支里的平台签名删掉，
 * 这里当场红——不必等用户再报一次「检测不到」。
 */
public class DebugPlatformSigningTest {

    private static final String GRADLE = "app/build.gradle";

    @Test
    public void debugBuildUsesPlatformSigningWhenMaterialIsPresent() throws IOException {
        String gradle = read(GRADLE);
        int debugBlock = indexOfDebugBlock(gradle);
        assertTrue("找不到 buildTypes.debug 块", debugBlock > 0);

        String debugSource = stripComments(
                gradle.substring(debugBlock, endOfDebugBlock(gradle, debugBlock)));
        assertTrue("debug 分支必须在平台材料齐全时挂 platform 签名，否则平台特权永远拿不到",
                debugSource.contains("platformSigningReady")
                        && debugSource.contains("signingConfigs.findByName('platform')"));
    }

    @Test
    public void debugVerificationGateFollowsTheActualSigningConfig() throws IOException {
        String gradle = read(GRADLE);
        int task = gradle.indexOf("verifyDebugApkSignature");
        assertTrue("找不到 verifyDebugApkSignature 任务", task > 0);

        String body = stripComments(
                gradle.substring(task, Math.min(gradle.length(), task + 1400)));
        assertTrue("验签闸门必须按「实际挂的签名配置」取期望指纹——"
                        + "写死 signingConfigs.debug 会把平台签的包误判成「钥匙不对」",
                body.contains("platformSigningReady"));
    }

    /** 平台材料存在时，debug 不该再回落成「只证明能装」的 debug key。 */
    @Test
    public void debugIsNotSilentlyLeftOnTheDebugKey() throws IOException {
        String gradle = stripComments(read(GRADLE));
        assertFalse("不允许出现「debug 恒用 debug key」这种写法",
                gradle.contains("signingConfig signingConfigs.debug"));
    }

    /**
     * 把 {@code //} 行注释与 <code>/* … *&#47;</code> 块注释整段删掉。
     *
     * 于是把这两行<b>注释掉</b>就能骗过它——注释行里照样含那两个字符串，
     * 而 Gradle 已经不认它们了。而「注释掉」恰恰是最常见的手滑方式。
     * 剥掉注释之后再匹配，才算真的在看<b>活代码</b>。
     */
    static String stripComments(String source) {
        if (source == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            char c = source.charAt(i);
            // 块注释 /* … */
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? source.length() : end + 2;
                continue;
            }
            // 行注释 // …（到行尾）
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i + 2);
                i = end < 0 ? source.length() : end;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    // ---------------- 定位辅助 ----------------

    /** buildTypes 里 debug { 的起始下标。 */
    private static int indexOfDebugBlock(String gradle) {
        int buildTypes = gradle.indexOf("buildTypes {");
        if (buildTypes < 0) {
            return -1;
        }
        int debug = gradle.indexOf("debug {", buildTypes);
        return debug < 0 ? -1 : debug;
    }

    /** 从 debug { 起按大括号配平找到块尾。 */
    private static int endOfDebugBlock(String gradle, int start) {
        int depth = 0;
        for (int i = gradle.indexOf('{', start); i < gradle.length(); i++) {
            char c = gradle.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
        }
        return gradle.length();
    }

    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 仓库根：单测工作目录是模块目录（{@code lynkco-android}），兜一层父目录。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", "."));
        if (new File(dir, GRADLE).isFile()) {
            return dir;
        }
        File parent = dir.getParentFile();
        return parent != null ? parent : dir;
    }
}
