package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.skin.ClusterSkinSettings;

import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * 仪表位置页三带式皮肤开关与预览入口的 JVM 单测（不用 Robolectric）。
 *
 * <p>覆盖：状态 / 文案映射、切换协议顺序、写失败不 show/hide、焦点保持源码契约、
 * XML 布局可获焦与字号字色与 4dp 栅格、页面焦点链接线、新字符串零闲置零缺失。
 */
public class ClusterSkinSwitchPageTest {

    /** 按顺序记录皮肤开关端口收到的调用。 */
    private static final class RecordingSkinPort implements ClusterPositionPage.SkinSwitchPort {

        private boolean stored;
        private boolean writeSucceeds = true;
        private final List<String> calls = new ArrayList<String>();

        RecordingSkinPort(boolean initialEnabled) {
            this.stored = initialEnabled;
        }

        @Override
        public boolean isEnabled() {
            return stored;
        }

        @Override
        public boolean setEnabled(boolean enabled) {
            calls.add("set:" + enabled);
            if (!writeSucceeds) {
                return false;
            }
            stored = enabled;
            return true;
        }

        @Override
        public void showOverlay() {
            calls.add("show");
        }

        @Override
        public void hideOverlay() {
            calls.add("hide");
        }
    }

    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/ClusterPositionPage.java";
    private static final String DIALOG =
            "app/src/main/java/com/lykeke/launcher/ui/ClusterSkinPreviewDialog.java";
    private static final String LAYOUT =
            "app/src/main/res/layout/page_cluster_position.xml";
    private static final String STRINGS =
            "app/src/main/res/values/strings.xml";
    private static final String STYLES =
            "app/src/main/res/values/styles.xml";

    private static final String[] NEW_STRINGS = {
            "cluster_skin_section_title",
            "cluster_skin_status_on",
            "cluster_skin_status_off",
            "cluster_skin_action_on",
            "cluster_skin_action_off",
            "cluster_skin_preview",
            "cluster_skin_preview_hint",
            "cluster_skin_day",
            "cluster_skin_night",
            "cluster_skin_preview_close",
    };

    @Test
    public void defaultOffAndTextStateMapping() {
        assertFalse("皮肤出厂默认必须关", ClusterSkinSettings.DEFAULT_ENABLED);
        assertEquals(R.string.cluster_skin_status_off, ClusterPositionPage.skinStatusRes(false));
        assertEquals(R.string.cluster_skin_status_on, ClusterPositionPage.skinStatusRes(true));
        assertEquals(R.string.cluster_skin_action_on, ClusterPositionPage.skinActionRes(false));
        assertEquals(R.string.cluster_skin_action_off, ClusterPositionPage.skinActionRes(true));

        Map<String, String> s = stringTable();
        assertEquals("三带式仪表皮肤", s.get("cluster_skin_section_title"));
        assertEquals("已开启 · 需副屏显示", s.get("cluster_skin_status_on"));
        assertEquals("已关闭", s.get("cluster_skin_status_off"));
        assertEquals("开启", s.get("cluster_skin_action_on"));
        assertEquals("关闭", s.get("cluster_skin_action_off"));
        assertEquals("预览样式", s.get("cluster_skin_preview"));
        assertEquals("白天", s.get("cluster_skin_day"));
        assertEquals("夜间", s.get("cluster_skin_night"));
        assertEquals("关闭", s.get("cluster_skin_preview_close"));
        assertEquals("主屏演示，不动副屏", s.get("cluster_skin_preview_hint"));
    }

    @Test
    public void statusCopyIsShortSingleLineAndHonestAboutSubDisplay() {
        Map<String, String> s = stringTable();
        for (String name : NEW_STRINGS) {
            String value = s.get(name);
            assertNotNull("缺字符串 " + name, value);
            assertFalse(name + " 不许换行", value.contains("\n") || value.contains("\r"));
            assertFalse(name + " 不许带格式化占位符", value.contains("%"));
            assertTrue(name + " 不许太长", value.length() <= 16);
        }
        String on = s.get("cluster_skin_status_on");
        assertTrue("状态必须如实提示需副屏显示", on.contains("副屏"));
        assertFalse("不许承诺一定能看到", on.contains("保证") || on.contains("一定显示")
                || on.contains("已显示"));
    }

    @Test
    public void toggleWritesThenShowsOrHidesInOrder() {
        RecordingSkinPort port = new RecordingSkinPort(false);
        assertTrue(ClusterPositionPage.applySkinToggle(port, true));
        assertEquals(Arrays.asList("set:true", "show"), port.calls);
        assertTrue("写成功后存储与返回状态一致", port.stored);

        assertFalse(ClusterPositionPage.applySkinToggle(port, false));
        assertEquals(Arrays.asList("set:true", "show", "set:false", "hide"), port.calls);
        assertFalse(port.stored);
        assertFalse(ClusterPositionPage.applySkinToggle(null, true));
    }

    @Test
    public void writeFailureSkipsOverlayAndKeepsStoredTruth() {
        RecordingSkinPort onPort = new RecordingSkinPort(false);
        onPort.writeSucceeds = false;
        assertFalse("打开写失败不能报开", ClusterPositionPage.applySkinToggle(onPort, true));
        assertEquals("打开写失败绝不调 show", Arrays.asList("set:true"), onPort.calls);
        assertFalse(onPort.stored);

        RecordingSkinPort offPort = new RecordingSkinPort(true);
        offPort.writeSucceeds = false;
        assertTrue("关闭写失败不能报关", ClusterPositionPage.applySkinToggle(offPort, false));
        assertEquals("关闭写失败绝不调 hide", Arrays.asList("set:false"), offPort.calls);
        assertTrue(offPort.stored);

        String body = methodBody(stripJavaComments(read(PAGE)),
                "static boolean applySkinToggle(");
        int setIdx = body.indexOf("port.setEnabled(targetEnabled)");
        int showIdx = body.indexOf("port.showOverlay()");
        int hideIdx = body.indexOf("port.hideOverlay()");
        assertTrue(setIdx >= 0 && showIdx > setIdx && hideIdx > setIdx);
        int failIdx = body.indexOf("if (!written)");
        assertTrue("写失败分支必须先于 show / hide 返回", failIdx > setIdx
                && failIdx < showIdx && failIdx < hideIdx);
    }

    @Test
    public void defaultPortUsesOfficialSettingsAndOverlayApis() {
        String code = stripJavaComments(read(PAGE));
        String body = methodBody(code, "private SkinSwitchPort defaultSkinPort(");
        assertTrue(body.contains("ClusterSkinSettings.isEnabled(getContext())"));
        assertTrue(body.contains("ClusterSkinSettings.setEnabled(getContext(), enabled)"));
        assertTrue(body.contains("ClusterSkinOverlay.show(getContext())"));
        assertTrue(body.contains("ClusterSkinOverlay.hide()"));
        assertFalse("页面不许自己拼存储键名", code.contains("\"cluster_skin"));
        assertFalse(code.contains("\"overlay_window_"));
    }

    @Test
    public void refreshKeepsFocusOnSameSwitchControl() {
        String code = stripJavaComments(read(PAGE));
        String render = methodBody(code, "void renderSkinSwitch(");
        assertTrue(render.contains("skinStatusText.setText(skinStatusRes(enabled))"));
        assertTrue(render.contains("skinSwitchButton.setText(skinActionRes(enabled))"));
        assertFalse("只改 setText 才不动焦点：不许 requestFocus", render.contains("requestFocus"));
        assertFalse(render.contains("clearFocus"));
        assertFalse(render.contains("removeView"));
        assertFalse(render.contains("addView"));

        String toggle = methodBody(code, "void toggleSkinSwitch(");
        assertTrue(toggle.contains("applySkinToggle(port, !skinEnabled)"));
        assertTrue(toggle.contains("renderSkinSwitch(shown)"));
        assertFalse("切换路径统一走 applySkinToggle，不许另起一套 show/hide",
                toggle.contains("ClusterSkinOverlay"));

        String bind = methodBody(code, "void bindSkin(");
        assertTrue("初始状态必须从落盘读", bind.contains("renderSkinSwitch(skinPort.isEnabled())"));
        assertTrue(bind.contains("skinSwitchButton.setOnClickListener("));
        assertTrue(bind.contains("skinPreviewButton.setOnClickListener("));

        int bindIdx = code.indexOf("bindSkin();");
        int linkIdx = code.indexOf("FocusChain.link(this, findViewById(R.id.btn_cluster_position_close), resetButton)");
        assertTrue("FocusChain.link 既有的收尾链必须保留，且 bindSkin 在其之前", bindIdx > 0
                && linkIdx > bindIdx);
    }

    @Test
    public void layoutControlsFocusableTypedAndOnGrid() throws Exception {
        Document doc = parseLayout(stripXmlComments(read(LAYOUT)));
        Element switchBtn = byId(doc, "btn_cluster_skin_switch");
        assertEquals("Button", switchBtn.getTagName());
        assertEquals("48dp", switchBtn.getAttribute("android:layout_height"));
        assertEquals("16sp", switchBtn.getAttribute("android:textSize"));
        assertFocusableInXml(switchBtn);
        assertButtonSmallStyleDoesNotBlockFocus();

        Element previewBtn = byId(doc, "btn_cluster_skin_preview");
        assertEquals("Button", previewBtn.getTagName());
        assertEquals("48dp", previewBtn.getAttribute("android:layout_height"));
        assertEquals("16sp", previewBtn.getAttribute("android:textSize"));
        assertEquals("@string/cluster_skin_preview", previewBtn.getAttribute("android:text"));
        assertFocusableInXml(previewBtn);

        Element status = byId(doc, "tv_cluster_skin_status");
        assertEquals("12sp", status.getAttribute("android:textSize"));
        assertEquals("@color/muted_fg", status.getAttribute("android:textColor"));
        assertEquals("true", status.getAttribute("android:singleLine"));
        assertEquals("end", status.getAttribute("android:ellipsize"));
        assertEquals("@string/cluster_skin_status_off", status.getAttribute("android:text"));

        Element title = findByText(doc, "@string/cluster_skin_section_title");
        assertNotNull(title);
        assertEquals("16sp", title.getAttribute("android:textSize"));
        assertEquals("@color/fg", title.getAttribute("android:textColor"));
        assertGridSpacingInside(byId(doc, "cluster_skin_section"));
        assertTrue("皮肤区段容器自己不铺底",
                byId(doc, "cluster_skin_section").getAttribute("android:background").isEmpty());
        assertTrue("布局根仍不写死底",
                doc.getDocumentElement().getAttribute("android:background").isEmpty());
    }

    @Test
    public void previewHintUsesMutedTwelveSp() throws Exception {
        Document doc = parseLayout(stripXmlComments(read(LAYOUT)));
        Element hint = findByText(doc, "@string/cluster_skin_preview_hint");
        assertNotNull("「预览样式」旁可有一句极短主屏提示，但不许写长篇", hint);
        assertEquals("12sp", hint.getAttribute("android:textSize"));
        assertEquals("@color/muted_fg", hint.getAttribute("android:textColor"));
        assertEquals("true", hint.getAttribute("android:singleLine"));
        assertEquals(9, stringTable().get("cluster_skin_preview_hint").length());
    }

    @Test
    public void xmlOrderPutsSkinControlsBetweenCloseAndReset() throws Exception {
        Document doc = parseLayout(stripXmlComments(read(LAYOUT)));
        List<String> ids = new ArrayList<String>();
        collectIds(doc.getDocumentElement(), ids);
        int close = ids.indexOf("btn_cluster_position_close");
        int skinSwitch = ids.indexOf("btn_cluster_skin_switch");
        int preview = ids.indexOf("btn_cluster_skin_preview");
        int reset = ids.indexOf("btn_cluster_position_reset");
        assertTrue("既有 close/reset 未丢，且皮肤两钮夹在中间：close < switch < preview < reset",
                close >= 0 && close < skinSwitch && skinSwitch < preview && preview < reset);
    }

    @Test
    public void previewEntryAndLifecycleCleanupWiredInPage() {
        String code = stripJavaComments(read(PAGE));
        String open = methodBody(code, "void openSkinPreview(");
        assertTrue(open.contains("new ClusterSkinPreviewDialog(host,"));
        assertTrue(open.contains("skinPreviewDialog.show()"));
        assertTrue("宿主销毁或弹层已开着时不叠第二层",
                open.contains("host.isFinishing()") && open.contains("isShowing()"));
        assertTrue("预览关闭回调把焦点还给预览钮",
                open.contains("focusPreviewButtonAgain()"));

        String refocus = methodBody(code, "void focusPreviewButtonAgain(");
        assertTrue(refocus.contains("getWindowToken() == null"));
        assertTrue(refocus.contains("requestFocusFromTouch()"));
        assertTrue(refocus.contains("requestFocus()"));

        String detach = methodBody(code, "void onDetachedFromWindow(");
        assertTrue("页面被宿主撤下时必须关掉预览弹层，不能留悬空窗口",
                detach.contains("preview.dismiss()"));

        String chrome = methodBody(code, "void applyChromeTheme(");
        assertTrue(chrome.contains("R.id.btn_cluster_skin_preview"));
        assertTrue(chrome.contains("renderSkinSwitch(skinEnabled)"));
    }

    @Test
    public void everyNewStringIsDefinedAndReferenced() {
        Map<String, String> table = stringTable();
        String layout = stripXmlComments(read(LAYOUT));
        String javaAll = read(PAGE) + "\n" + read(DIALOG);
        for (String name : NEW_STRINGS) {
            assertNotNull("strings.xml 缺 " + name, table.get(name));
            boolean used = layout.contains("@string/" + name)
                    || javaAll.contains("R.string." + name);
            assertTrue("字符串 " + name + " 没被引用，属于闲置资源", used);
        }
    }

    // ---------------- 测试夹具 ----------------

    private static void assertFocusableInXml(Element el) {
        assertFalse("不许 focusable=false", "false".equals(el.getAttribute("android:focusable")));
        assertFalse("不许 focusableInTouchMode=true（首下触控只抢焦点）",
                "true".equals(el.getAttribute("android:focusableInTouchMode")));
        assertFalse("默认不能 gone", "gone".equals(el.getAttribute("android:visibility")));
        assertFalse("默认不能 invisible", "invisible".equals(el.getAttribute("android:visibility")));
    }

    private static void assertButtonSmallStyleDoesNotBlockFocus() throws Exception {
        Document styles = parseLayout(read(STYLES));
        NodeList nodes = styles.getElementsByTagName("style");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element style = (Element) nodes.item(i);
            if ("Button.Small".equals(style.getAttribute("name"))) {
                NodeList items = style.getElementsByTagName("item");
                for (int j = 0; j < items.getLength(); j++) {
                    String name = ((Element) items.item(j)).getAttribute("name");
                    assertFalse("Button.Small 不得改 focusable 属性", name.contains("focusable"));
                }
                return;
            }
        }
        fail("styles.xml 找不到 Button.Small");
    }

    private static void assertGridSpacingInside(Element root) {
        List<Element> all = new ArrayList<Element>();
        collectElements(root, all);
        for (Element el : all) {
            for (int i = 0; i < el.getAttributes().getLength(); i++) {
                Node attr = el.getAttributes().item(i);
                String name = attr.getNodeName();
                String value = attr.getNodeValue();
                if ((name.contains("Margin") || name.contains("padding") || name.contains("Padding"))
                        && value != null && value.endsWith("dp")) {
                    int dpValue = Integer.parseInt(value.substring(0, value.length() - 2));
                    assertEquals("间距 " + name + "=" + value + " 必须落在 4dp 栅格", 0, dpValue % 4);
                }
            }
        }
    }

    private static void collectElements(Element root, List<Element> out) {
        out.add(root);
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                collectElements((Element) children.item(i), out);
            }
        }
    }

    private static void collectIds(Element root, List<String> out) {
        String id = root.getAttribute("android:id");
        if (id != null && id.contains("/")) {
            out.add(id.substring(id.lastIndexOf('/') + 1));
        }
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                collectIds((Element) children.item(i), out);
            }
        }
    }

    private static Element byId(Document doc, String idSuffix) {
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (el.getAttribute("android:id").endsWith("/" + idSuffix)) {
                return el;
            }
        }
        fail("布局里找不到 id " + idSuffix);
        return null;
    }

    private static Element findByText(Document doc, String textRef) {
        NodeList all = doc.getElementsByTagName("TextView");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (textRef.equals(el.getAttribute("android:text"))) {
                return el;
            }
        }
        return null;
    }

    private static Document parseLayout(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        return factory.newDocumentBuilder().parse(
                new org.xml.sax.InputSource(new StringReader(xml)));
    }

    private static Map<String, String> stringTable() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        try {
            NodeList nodes = parseLayout(read(STRINGS)).getElementsByTagName("string");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element el = (Element) nodes.item(i);
                String name = el.getAttribute("name");
                assertFalse("strings.xml 重复定义 " + name, out.containsKey(name));
                out.put(name, el.getTextContent());
            }
        } catch (Exception e) {
            fail("解析 strings.xml 失败：" + e);
        }
        return out;
    }

    static String methodBody(String code, String declaration) {
        int start = code.indexOf(declaration);
        if (start < 0) {
            fail("找不到方法声明 " + declaration);
        }
        int open = code.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return code.substring(open, i + 1);
            }
        }
        fail("方法大括号不配对 " + declaration);
        return "";
    }

    private static String stripJavaComments(String code) {
        return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    private static String stripXmlComments(String xml) {
        return xml.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String read(String relativePath) {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到文件 " + relativePath, file.isFile());
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            fail("读取失败 " + relativePath + "：" + e);
            return "";
        }
    }
}
