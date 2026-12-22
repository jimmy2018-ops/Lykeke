package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.DiagnosticPackage;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;

/**
 *
 * <p><b>为什么用读源码</b>：{@link DiagnosticExporter} 全程要真的 {@code Context} /
 * {@code StatFs} / {@code ZipOutputStream}，JVM 单测里跑不起来；
 * 但「它到底写不写自检条目」「装配炸了会不会把整包带挂」这两件事是<b>源码结构</b>问题，
 * 用源码扫描就能钉死，不必为了它引 Robolectric。
 *
 * <p>守三件：
 * <ol>
 *   <li><b>确实写</b>：打包流程里有 {@link DiagnosticPackage#ENV_NAME} 这一条；</li>
 *   <li><b>失败不连坐</b>：自检正文的装配必须被兜住（返回空串 → 少带一条），
 *       而不是把异常抛到 {@code generate()} 里让整包失败；</li>
 *   <li><b>零外联</b>：新增的这个类与原有那个类都不许出现网络调用。</li>
 * </ol>
 */
public class DiagnosticExporterEnvTest {

    private static final String EXPORTER =
            "app/src/main/java/com/lykeke/launcher/data/DiagnosticExporter.java";
    private static final String SOURCE =
            "app/src/main/java/com/lykeke/launcher/data/SelfCheckSource.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";

    @Test
    public void exporterWritesTheEnvEntry() throws IOException {
        String source = read(EXPORTER);
        assertTrue("打包流程里必须写自检这一条",
                source.contains("DiagnosticPackage.ENV_NAME"));
        assertTrue("正文要来自 SelfCheckSource 装配出来的读数",
                source.contains("SelfCheckSource.read("));
        assertTrue("正文要走既有的脱敏那一份，不新开规则",
                source.contains("DiagnosticPackage.scrub("));
    }

    @Test
    public void envEntryIsSkippedInsteadOfFailingTheWholePackage() throws IOException {
        String source = read(EXPORTER);
        assertTrue("装配失败必须被吞掉并退化成空串（少带一条，其余照旧）",
                source.contains("return \"\";"));
        assertTrue("条目表要按「正文非空」决定带不带自检",
                source.contains("!plan.envText.isEmpty()"));
        assertFalse("不许在自检那一段里把异常重新抛出去",
                source.contains("throw new RuntimeException"));
    }

    @Test
    public void selfCheckSourceMakesNoNetworkCall() throws IOException {
        for (String file : new String[]{SOURCE, EXPORTER}) {
            String source = read(file);
            for (String needle : new String[]{"HttpURLConnection", "openConnection", "Socket",
                    "OkHttp", "URL(", "getSSID", "WifiManager", "getLastKnownLocation",
                    "getLatitude", "getLongitude", "InetAddress"}) {
                assertFalse(file + " 里不该出现 " + needle + "（零出站、零坐标、零 SSID）",
                        withoutComments(source).contains(needle));
            }
        }
    }

    @Test
    public void selfCheckSourceToleratesEveryFailureItemByItem() throws IOException {
        String source = read(SOURCE);
        assertTrue("每个取值都要有兜底", countOf(source, "catch (Throwable t)") >= 6);
        assertTrue("取不到的字段要留空让构造器写 unknown",
                source.contains("SelfCheckReadings.UNKNOWN"));
    }

    @Test
    public void statusLineSaysThePackageCarriesSelfCheck() throws IOException {
        String strings = read(STRINGS);
        assertTrue("状态行要有一句「含环境自检」",
                strings.contains("<string name=\"bug_report_status_env\">含环境自检</string>"));
        assertTrue("故障汇报页要在成功后补上这一句",
                read("app/src/main/java/com/lykeke/launcher/ui/BugReportPage.java")
                        .contains("R.string.bug_report_status_env"));
    }


    /**
     * 应用版本名 / 版本号必须从 {@link com.lykeke.launcher.domain.AboutInfo} 取。
     *
     * <p><b>为什么钉源码而不是只钉值</b>：值那条由 {@code DiagnosticPackageTest} 管；
     * 这里守的是「版本只有一个读取点」这条结构约束。诊断包若自己再读一遍
     * {@code PackageManager}，就出现了第二份判据——关于页与诊断包迟早报出两个版本，
     * 而维护者手里那份恰恰最不能错。
     */
    @Test
    public void appVersionComesFromTheSingleAboutInfoSource() throws IOException {
        String source = withoutComments(read(EXPORTER));
        assertTrue("应用版本必须走 AboutInfo 这个唯一取材口",
                source.contains("AboutInfo.getInstance("));
        assertTrue("版本名取 AboutInfo.versionName", source.contains("about.versionName()"));
        assertTrue("版本号取 AboutInfo.versionCode", source.contains("about.versionCode()"));
        assertFalse("不许在诊断包里再读一遍 PackageManager 的版本",
                source.contains("getPackageInfo("));
    }

    /** 构建指纹必须来自 {@code Build.FINGERPRINT}，不许自己拼一个像指纹的串。 */
    @Test
    public void buildFingerprintComesFromThePlatformField() throws IOException {
        assertTrue("环境自检要读 Build.FINGERPRINT",
                withoutComments(read(SOURCE)).contains("Build.FINGERPRINT"));
    }

    // ---------------- 工具 ----------------

    private static int countOf(String haystack, String needle) {
        int count = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0) {
            count++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return count;
    }

    private static String withoutComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        byte[] bytes = new byte[(int) direct.length()];
        FileInputStream in = new FileInputStream(direct);
        try {
            assertEquals("整份读进来", bytes.length, in.read(bytes));
        } finally {
            in.close();
        }
        return new String(bytes, Charset.forName("UTF-8"));
    }
}
