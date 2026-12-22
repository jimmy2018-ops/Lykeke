package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * 真机 600 高的屏幕上占掉三四行、把动作列表挤没了，开车的人还看不懂类名。
 * 压短一次容易，下次「再加一句更具体的」就会悄悄涨回去——那时的界面上不会有任何东西报错。
 * 把「≤20 字」和「不许有代码痕迹」写成断言，涨回去的那一刻就红。
 *
 * <p><b>为什么读 XML 而不是拿 Context</b>：JVM 单测没有资源表（与
 * {@code TextContrastTest} 同一做法），而字数与用词是纯文本性质，读 XML 最直接。
 */
public class KeyMapReasonCopyTest {

    private static final String STRINGS_XML = "app/src/main/res/values/strings.xml";

    /** 用户一句话能读完的上限：再长就要占两行，车机屏就这么多。 */
    private static final int MAX_REASON_CHARS = 20;

    /** 用户可见的五个理由（含导航投屏的两档）。 */
    private static final String[] REASON_NAMES = {
            "key_map_reason_camera360",
            "key_map_reason_voice",
            "key_map_reason_drive_mode",
            "key_map_reason_navi_cast_none",
            "key_map_reason_navi_cast_read_only",
    };

    /**
     * 代码痕迹：类名 / 方法名 / 包名 / action 名 / 全大写常量。
     * 这些小写字母混驼峰或点号分隔的形态，只有读过代码的人才认得，不该出现在车机界面上。
     */
    private static final Pattern[] CODE_TRACES = {
            Pattern.compile("com\\."),
            Pattern.compile("android\\."),
            Pattern.compile("ACTION_"),
            Pattern.compile("Manager"),
            Pattern.compile("PackageManager"),
            Pattern.compile("[a-z][A-Z]"),              // setPresentation / onCreate 一类驼峰
            Pattern.compile("_[A-Z0-9]"),               // BROADCAST_SEND 一类常量
            Pattern.compile("\\("),                     // getNavigationManager() 一类调用
    };

    @Test
    public void everyReasonFitsInOneShortSentence() {
        Map<String, String> strings = strings();
        for (String name : REASON_NAMES) {
            String text = strings.get(name);
            assertNotNull("置灰理由 " + name + " 必须存在", text);
            assertTrue("置灰理由 " + name + " 现在 " + text.length() + " 字，超过 "
                            + MAX_REASON_CHARS + " 字上限：「" + text + "」",
                    text.length() <= MAX_REASON_CHARS);
        }
    }

    @Test
    public void everyReasonIsFreeOfCodeTraces() {
        Map<String, String> strings = strings();
        for (String name : REASON_NAMES) {
            String text = strings.get(name);
            assertNotNull(name, text);
            for (Pattern trace : CODE_TRACES) {
                assertFalse("置灰理由 " + name + " 里出现了代码痕迹（" + trace.pattern()
                        + "）：「" + text + "」", trace.matcher(text).find());
            }
        }
    }

    @Test
    public void everyReasonIsNonEmptyPlainText() {
        Map<String, String> strings = strings();
        for (String name : REASON_NAMES) {
            String text = strings.get(name);
            assertNotNull(name, text);
            assertFalse("置灰理由 " + name + " 不许为空", text.trim().isEmpty());
            assertFalse("置灰理由 " + name + " 不许带换行（车机屏只有一行）", text.contains("\n"));
            assertFalse("置灰理由 " + name + " 不许带格式化占位符",
                    text.contains("%1$s") || text.contains("%d"));
        }
    }

    @Test
    public void reasonNamesAreExactlyTheFiveTheCatalogUses() {
        // 目录里配了四句（导航投屏第二档由页面按探测档位选），加上 read_only 那句共五句。
        // 少一句 = 界面出现空原因；多一句 = 有人在别处另写了一套，迟早对不上。
        Map<String, String> strings = strings();
        List<String> present = new ArrayList<String>();
        for (String name : REASON_NAMES) {
            if (strings.containsKey(name)) {
                present.add(name);
            }
        }
        assertEquals("五个理由常量必须齐全", REASON_NAMES.length, present.size());
    }

    // ---------------- 读 XML ----------------

    /** 读 strings.xml 的 name → 文本；同名重复直接判失败（aapt 会静默取第一条）。 */
    private static Map<String, String> strings() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file());
            NodeList nodes = doc.getElementsByTagName("string");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element element = (Element) nodes.item(i);
                String name = element.getAttribute("name");
                String text = element.getTextContent();
                if (out.containsKey(name)) {
                    fail("strings.xml 里 " + name + " 定义了两次");
                }
                out.put(name, text);
            }
            return out;
        } catch (Exception e) {
            fail("解析 " + STRINGS_XML + " 失败：" + e);
            return out;
        }
    }

    private static File file() {
        List<File> candidates = new ArrayList<File>();
        candidates.add(new File(STRINGS_XML));
        candidates.add(new File("..", STRINGS_XML));
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return candidate;
            }
        }
        fail("找不到 " + STRINGS_XML + "（工作目录 " + new File(".").getAbsolutePath() + "）");
        return null;
    }
}
