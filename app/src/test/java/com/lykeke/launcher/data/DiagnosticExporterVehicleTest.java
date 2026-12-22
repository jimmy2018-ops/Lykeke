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
 * <p>与 {@code DiagnosticExporterEnvTest} 同一套路：{@code DiagnosticExporter} 要真的
 * {@code Context}，JVM 单测里跑不起来；「它到底写不写接口探测条目」「装配炸了会不会把
 * 整包带挂」「接口探测装配方零外联零坐标」都是<b>源码结构</b>问题，源码扫描就能钉死。
 *
 * <p>守四件：
 * <ol>
 *   <li><b>确实写</b>：打包流程里有 {@link DiagnosticPackage#VEHICLE_NAME} 这一条；</li>
 *   <li><b>失败不连坐</b>：接口探测正文的装配必须被兜住（空串 → 少带一条），
 *       而不是把异常抛到 {@code generate()} 里让整包失败；</li>
 *   <li><b>车辆信号摘要要过脱敏</b>：装配方必须调 {@code DiagnosticPackage.scrub}
 *       之后才拼进读数（Probe 结果可能含 VIN 形状的系统属性值）；</li>
 *   <li><b>零外联、零坐标</b>：装配方不许出现网络调用、SSID / 经纬度读取。</li>
 * </ol>
 */
public class DiagnosticExporterVehicleTest {

    private static final String EXPORTER =
            "app/src/main/java/com/lykeke/launcher/data/DiagnosticExporter.java";
    private static final String SNAPSHOT =
            "app/src/main/java/com/lykeke/launcher/data/InterfaceSnapshotSource.java";

    @Test
    public void exporterWritesTheVehicleEntry() throws IOException {
        String source = read(EXPORTER);
        assertTrue("打包流程里必须写接口探测这一条",
                source.contains("DiagnosticPackage.VEHICLE_NAME"));
        assertTrue("正文要来自 InterfaceSnapshotSource 装配出来的读数",
                source.contains("InterfaceSnapshotSource.assemble("));
        assertTrue("正文要走既有的脱敏那一份，不新开规则",
                source.contains("DiagnosticPackage.scrub("));
    }

    @Test
    public void vehicleEntryIsSkippedInsteadOfFailingTheWholePackage() throws IOException {
        String source = read(EXPORTER);
        assertTrue("条目表要按「正文非空」决定带不带接口探测",
                source.contains("!plan.vehicleText.isEmpty()"));
        assertFalse("不许在接口探测那一段里把异常重新抛出去",
                source.contains("throw new RuntimeException"));
    }

    @Test
    public void snapshotScrubsTheSignalSummary() throws IOException {
        String source = withoutComments(read(SNAPSHOT));
        assertTrue("车辆信号摘要拼进读数前必须过 DiagnosticPackage.scrub（Probe 结果可能含 VIN）",
                source.contains("DiagnosticPackage.scrub("));
        assertTrue("装配方必须逐项 try-catch（单项失败不连坐）",
                countOf(source, "catch (Throwable") >= 9);
    }

    @Test
    public void snapshotFillsMediaLiveData() throws IOException {
        String source = withoutComments(read(SNAPSHOT));
        assertTrue("早期迭代：装配方必须实际抓取活跃 MediaSession（fillMediaLiveData）",
                source.contains("fillMediaLiveData"));
        assertTrue("会话列表读取要走既有的 MediaSessionManager.getActiveSessions",
                source.contains("getActiveSessions"));
        assertTrue("蓝牙音乐应用包名要用既有常量 BluetoothMusic.BT_PHONE_PACKAGE",
                source.contains("BluetoothMusic.BT_PHONE_PACKAGE"));
        assertTrue("曲目拼进读数前必须过 DiagnosticPackage.scrub（歌名可能带敏感串）",
                source.contains("DiagnosticPackage.scrub(title)"));
        assertTrue("会话列表要跳过本应用自己的会话（防回灌）",
                source.contains("selfPkg.equals(pkg)"));
    }

    @Test
    public void snapshotSkipsSelfPackage() throws IOException {
        String source = withoutComments(read(SNAPSHOT));
        assertTrue("formatSessionList 必须接收 selfPackage 参数",
                source.contains("formatSessionList(controllers, app.getPackageName())"));
    }

    @Test
    public void snapshotMakesNoNetworkCall() throws IOException {
        String source = withoutComments(read(SNAPSHOT));
        for (String needle : new String[]{"HttpURLConnection", "openConnection", "Socket",
                "OkHttp", "URL(", "getSSID", "WifiManager", "getLastKnownLocation",
                "getLatitude", "getLongitude", "InetAddress"}) {
            assertFalse("接口探测装配方里不该出现 " + needle + "（零出站、零坐标、零 SSID）",
                    source.contains(needle));
        }
    }

    @Test
    public void snapshotReadsOnlyTheseProbes() throws IOException {
        String source = withoutComments(read(SNAPSHOT));
        assertTrue("键位通道探测要用既有的类名常量，不自造第二份",
                source.contains("EcarxKeyCaptureSource.CLS_INPUT"));
        assertTrue("adaptapi 探测要走既有 CarCapabilityProbe.probeAll",
                source.contains("CarCapabilityProbe.probeAll()"));
        assertTrue("媒体会话判定要走既有 MediaSessionPicker.available",
                source.contains("MediaSessionPicker.available("));
        assertTrue("车辆信号摘要要走既有 Probe.run",
                source.contains("Probe.run("));
        assertTrue("能力门查询要走既有 EffectiveGate",
                source.contains("EffectiveGate.get()"));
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
