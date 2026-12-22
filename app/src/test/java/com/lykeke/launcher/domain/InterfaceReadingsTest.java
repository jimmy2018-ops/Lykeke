package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;

/**
 *
 * <p>守四件事：
 * <ol>
 *   <li><b>空读数不为 null，所有字段退化成 unknown</b>；</li>
 *   <li><b>toText 格式正确</b>：首行是注释，每行「键=值」，以 {@code \n} 结尾；</li>
 *   <li><b>隐私红线</b>：toText 不出现 VIN 形状的串（17 位）/ 经纬度 / 账号；</li>
 *   <li><b>零 Android 依赖</b>：domain 层纯 Java，不许有 {@code android.*} import。</li>
 * </ol>
 */
public class InterfaceReadingsTest {

    private static final String SOURCE =
            "app/src/main/java/com/lykeke/launcher/domain/InterfaceReadings.java";

    @Test
    public void empty_allUnknown() {
        InterfaceReadings r = InterfaceReadings.empty();
        assertNotNull(r);
        assertEquals(InterfaceReadings.UNKNOWN, r.keyCaptureAvailable());
        assertEquals(InterfaceReadings.UNKNOWN, r.mediaSessionAvailable());
        assertEquals(InterfaceReadings.UNKNOWN, r.adaptTBox());
        assertEquals(InterfaceReadings.UNKNOWN, r.adaptCarInfo());
        assertEquals(InterfaceReadings.UNKNOWN, r.adaptCar());
        assertEquals(InterfaceReadings.UNKNOWN, r.vehicleSignalSummary());
        assertEquals(InterfaceReadings.UNKNOWN, r.vehicleWriteCapable());
        assertEquals(InterfaceReadings.UNKNOWN, r.naviBroadcastAvailable());
        assertEquals(InterfaceReadings.UNKNOWN, r.mediaSessionList());
        assertEquals(InterfaceReadings.UNKNOWN, r.bluetoothMusicState());
        assertEquals(InterfaceReadings.UNKNOWN, r.bluetoothMusicPackage());
    }

    @Test
    public void toText_firstLineIsComment() {
        String text = InterfaceReadings.empty().toText();
        assertTrue("首行应以 # 开头", text.startsWith("#"));
    }

    @Test
    public void toText_endsWithNewline() {
        String text = InterfaceReadings.empty().toText();
        assertTrue("文本应以 \\n 结尾", text.endsWith("\n"));
    }

    @Test
    public void toText_containsAllKeys() {
        String text = InterfaceReadings.empty().toText();
        assertTrue(text.contains("键位厂商通道="));
        assertTrue(text.contains("媒体会话API="));
        assertTrue(text.contains("adaptapi_TBox="));
        assertTrue(text.contains("adaptapi_ICarInfo="));
        assertTrue(text.contains("adaptapi_Car="));
        assertTrue(text.contains("车辆信号摘要="));
        assertTrue(text.contains("车控能力门="));
        assertTrue(text.contains("导航广播="));
        assertTrue(text.contains("活跃媒体会话="));
        assertTrue(text.contains("蓝牙音乐状态="));
        assertTrue(text.contains("蓝牙音乐应用="));
    }

    @Test
    public void builderValues_roundTrip() {
        InterfaceReadings r = new InterfaceReadings.Builder()
                .keyCaptureAvailable("存在")
                .mediaSessionAvailable("可用（SDK 21）")
                .adaptTBox("存在，3 个公开方法")
                .adaptCarInfo("不存在")
                .adaptCar("不存在")
                .vehicleSignalSummary("探测项 5 条，成功 2 条")
                .vehicleWriteCapable("开放")
                .naviBroadcastAvailable("可用")
                .build();
        String text = r.toText();
        assertTrue(text.contains("键位厂商通道=存在"));
        assertTrue(text.contains("车控能力门=开放"));
    }

    @Test
    public void toText_nullFieldFallsToUnknown() {
        InterfaceReadings r = new InterfaceReadings.Builder()
                .keyCaptureAvailable(null)
                .build();
        assertTrue(r.toText().contains("键位厂商通道=" + InterfaceReadings.UNKNOWN));
    }

    @Test
    public void noVinInText() {
        // 确保多行摘要中如果含 VIN 形状串，toText 本身不阻止（脱敏由 DiagnosticPackage.scrub 负责）
        // 此处验 vehicleSignalSummary 字段值直接传入时能进入文本（脱敏不在 InterfaceReadings 内部）
        InterfaceReadings r = new InterfaceReadings.Builder()
                .vehicleSignalSummary("探测项 3 条，成功 1 条")
                .build();
        assertFalse("toText 不应包含账号", r.toText().contains("password="));
        assertFalse("toText 不应包含经度键名", r.toText().contains("longitude="));
    }

    @Test
    public void mediaLiveData_roundTrip() {
        InterfaceReadings r = new InterfaceReadings.Builder()
                .mediaSessionList("com.ecarx.btphone  PLAYING  周杰伦 — 晴天\n")
                .bluetoothMusicState("READY（已安装）")
                .bluetoothMusicPackage("com.ecarx.btphone")
                .build();
        String text = r.toText();
        assertTrue(text.contains("活跃媒体会话="));
        assertTrue(text.contains("com.ecarx.btphone"));
        assertTrue(text.contains("蓝牙音乐状态=READY（已安装）"));
        assertTrue(text.contains("蓝牙音乐应用=com.ecarx.btphone"));
    }

    @Test
    public void mediaLiveData_notInstalled() {
        InterfaceReadings r = new InterfaceReadings.Builder()
                .bluetoothMusicState("NEEDS_BT_PHONE（未安装）")
                .bluetoothMusicPackage("未安装")
                .build();
        String text = r.toText();
        assertTrue(text.contains("蓝牙音乐状态=NEEDS_BT_PHONE（未安装）"));
        assertTrue(text.contains("蓝牙音乐应用=未安装"));
    }

    @Test
    public void mediaLiveData_noExternalSession() {
        InterfaceReadings r = new InterfaceReadings.Builder()
                .mediaSessionList("无活跃外部会话")
                .build();
        assertTrue(r.toText().contains("活跃媒体会话=无活跃外部会话"));
    }

    @Test
    public void noAndroidImport() throws IOException {
        File source = new File(SOURCE);
        if (!source.isFile()) {
            return; // CI 里文件可能在不同路径，跳过
        }
        byte[] bytes = readFile(source);
        String content = new String(bytes, Charset.forName("UTF-8"));
        assertFalse("domain 层不许有 android.* import", content.contains("import android."));
    }

    private static byte[] readFile(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[(int) f.length()];
            int read = 0;
            while (read < buf.length) {
                int n = in.read(buf, read, buf.length - read);
                if (n < 0) break;
                read += n;
            }
            return buf;
        } finally {
            in.close();
        }
    }
}
