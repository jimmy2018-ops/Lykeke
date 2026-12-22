package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link KeyCodeFormatter} 纯 Java 单测（F13）。
 *
 * <p>本类零 android 依赖，键名解析走注入接缝，所以断言的是真实逻辑而不是框架桩的返回值。
 * 另有一条用例专门覆盖「反射拿不到 KeyEvent」的降级路径——真机上的厂商码就是这样。
 */
public class KeyCodeFormatterTest {

    /** 模拟真机：只认识标准键，其余一律返回 null。 */
    private static final KeyCodeFormatter.NameResolver DEVICE_LIKE =
            new KeyCodeFormatter.NameResolver() {
                @Override
                public String nameOf(int keyCode) {
                    return keyCode == 87 ? "KEYCODE_MEDIA_NEXT" : null;
                }
            };

    private final KeyCodeFormatter formatter = new KeyCodeFormatter(DEVICE_LIKE);

    @Test
    public void standardKeyCodeUsesResolverName() {
        assertEquals("KEYCODE_MEDIA_NEXT", formatter.displayName(87));
        assertNull("标准键不该被标成厂商码", formatter.vendorTag(87));
    }

    @Test
    public void vendorCodeFallsBackToNumericName() {
        assertEquals("KEYCODE_200087", formatter.displayName(200087));
        assertEquals(KeyCodeFormatter.VENDOR_TAG, formatter.vendorTag(200087));
        assertEquals("厂商自定义码", formatter.vendorTag(200087));
    }

    @Test
    public void vendorBoundaryIsInclusive() {
        assertEquals("KEYCODE_" + KeyCodeFormatter.VENDOR_CODE_BASE,
                formatter.displayName(KeyCodeFormatter.VENDOR_CODE_BASE));
        assertNotNull(formatter.vendorTag(KeyCodeFormatter.VENDOR_CODE_BASE));
        assertNull("下界减一仍是标准码区间", formatter.vendorTag(KeyCodeFormatter.VENDOR_CODE_BASE - 1));
    }

    @Test
    public void displayNameNeverReturnsNullOrEmpty() {
        int[] inputs = {0, -1, Integer.MIN_VALUE, Integer.MAX_VALUE, 999, 200231, 400001};
        for (int code : inputs) {
            String name = formatter.displayName(code);
            assertNotNull("码值 " + code + " 必须给个名字", name);
            assertFalse("码值 " + code + " 的名字不能是空串", name.isEmpty());
        }
    }

    @Test
    public void unknownStandardCodeFallsBackToNumeric() {
        assertEquals("KEYCODE_999", formatter.displayName(999));
        assertNull(formatter.vendorTag(999));
    }

    @Test
    public void builtInTableCoversCommonKeysWithoutFramework() {
        // 默认构造在 JVM 上反射不到 KeyEvent，必须降级到内置表而不是抛异常
        KeyCodeFormatter plain = new KeyCodeFormatter();
        assertEquals("KEYCODE_MEDIA_NEXT", plain.displayName(87));
        assertEquals("KEYCODE_VOLUME_MUTE", plain.displayName(164));
        assertEquals("KEYCODE_200087", plain.displayName(200087));
    }

    @Test
    public void elapsedLabelFormatsSeconds() {
        assertEquals("0.0s", formatter.elapsedLabel(0));
        assertEquals("12.4s", formatter.elapsedLabel(12400));
        assertEquals("负数按 0 处理", "0.0s", formatter.elapsedLabel(-500));
    }

    @Test
    public void idleHintFiresExactlyAtTenSeconds() {
        assertNull("9.999 秒还不提示", formatter.idleHint(9999));
        assertNull("刚打开页面不提示", formatter.idleHint(0));

        String atTenSeconds = formatter.idleHint(KeyCodeFormatter.IDLE_TIMEOUT_MS);
        assertNotNull("到 10 秒必须提示", atTenSeconds);
        assertTrue("文案要明说是系统接管，不能只说没反应", atTenSeconds.contains("系统接管"));
        assertEquals("超过阈值后文案不变，不做倒计时",
                atTenSeconds, formatter.idleHint(60000));
    }

    @Test
    public void emptyClipboardTextIsExplicit() {
        assertEquals(KeyCodeFormatter.CLIPBOARD_EMPTY, formatter.toClipboardText(null));
        assertEquals(KeyCodeFormatter.CLIPBOARD_EMPTY,
                formatter.toClipboardText(new ArrayList<String>()));
    }

    @Test
    public void clipboardTextKeepsOneLinePerRecord() {
        List<String> lines = new ArrayList<String>();
        lines.add(formatter.recordLine(87, 1200, 2));
        lines.add(formatter.recordLine(88, 900, 3));
        lines.add(formatter.recordLine(200087, 400, 0));

        String text = formatter.toClipboardText(lines);
        String[] split = text.split("\n");
        assertEquals("首行说明 + 3 条记录", 4, split.length);
        assertEquals(KeyCodeFormatter.CLIPBOARD_HEADER, split[0]);
        assertTrue("每行都要带码值", split[1].contains("87"));
        assertTrue("每行都要带键名", split[1].contains("KEYCODE_MEDIA_NEXT"));
        assertTrue("厂商码要有标注", split[3].contains("厂商自定义码"));
    }

    @Test
    public void clipboardTextCapsAtMaxRecords() {
        List<String> lines = new ArrayList<String>();
        for (int i = 0; i < KeyCodeFormatter.MAX_RECORDS + 5; i++) {
            lines.add("line-" + i);
        }
        String text = formatter.toClipboardText(lines);
        assertEquals(KeyCodeFormatter.MAX_RECORDS + 1, text.split("\n").length);
        assertTrue("保留的是最新的那批", text.contains("line-19"));
        assertFalse("最旧的被丢掉", text.contains("line-24"));
    }

    @Test
    public void recordLineCarriesCodeNameOffsetAndMapping() {
        String line = formatter.recordLine(87, 12400, 2);
        assertTrue(line.contains("87"));
        assertTrue(line.contains("KEYCODE_MEDIA_NEXT"));
        assertTrue(line.contains("12.4s"));
        assertTrue(line.contains("下一曲"));
    }

    @Test
    public void mappingLabelHandlesKnownAndUnknownActions() {
        assertEquals("无", formatter.mappingLabel(0));
        assertEquals("静音", formatter.mappingLabel(1));
        assertEquals("下一曲", formatter.mappingLabel(2));
        assertTrue("越界动作不猜含义", formatter.mappingLabel(99).contains("99"));
        assertTrue(formatter.mappingLabel(-1).contains("-1"));
    }

    @Test
    public void retiredActionSlotKeepsItsPlaceAndSaysUnknown() {
        // 8 号（原熄屏）退役：诊断页不许再说出「熄屏」这个词
        assertFalse("退役动作名里不许再出现「熄屏」",
                formatter.mappingLabel(8).contains("熄屏"));
        assertTrue("退役空位显示「未知」", formatter.mappingLabel(8).contains("8"));

        // 下标不许前移：9 号仍是「导航投屏」、7 号仍是「驾驶模式」
        assertEquals("导航投屏", formatter.mappingLabel(9));
        assertEquals("驾驶模式", formatter.mappingLabel(7));
    }

    @Test
    public void navigationKeysAreRecordedButNotSwallowed() {
        assertTrue("BACK 必须放行，否则弹层关不掉", formatter.isNavigationKey(4));
        assertTrue("方向键要能走焦点", formatter.isNavigationKey(19));
        assertTrue("确认键要能点按钮", formatter.isNavigationKey(23));
        assertTrue(formatter.isNavigationKey(66));

        assertFalse("媒体键是诊断对象，要消费", formatter.isNavigationKey(87));
        assertFalse("厂商码是诊断对象，要消费", formatter.isNavigationKey(200087));
    }

    @Test
    public void idleTimeoutAndRecordCapAreTheDocumentedValues() {
        assertEquals(10_000, KeyCodeFormatter.IDLE_TIMEOUT_MS);
        assertEquals(20, KeyCodeFormatter.MAX_RECORDS);
        assertEquals(200_000, KeyCodeFormatter.VENDOR_CODE_BASE);
    }
}
