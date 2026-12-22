package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IAboutInfo;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>派单要求：<b>5 次打开；4 次什么都不发生；不落盘；不弹提示；{@code AboutPage} 不认识
 * 侦察页</b>。前两条在 {@link SecretTapGateTest} 里逐次断言过了，这里守的是「接线没接反」——
 * 关于页拿到的是宿主注入的 {@link Runnable}，按够次数它就调一次，不多不少。
 *
 * <p>另外单独立一条<b>源码级</b>断言：{@code AboutPage.java} 里不许出现 {@code ProbePage} /
 * {@code GetpropSource} / {@code probe.}。这是派单写死的分层要求，靠人看 diff 守不住，
 * 靠这条断言就能在有人「图省事直接在关于页 new 一个侦察页」时当场变红。
 *
 * <p>JVM 上没有布局（无 Robolectric），所以这里不测「版本行是否可聚焦」——那条由真机截图
 * 与 {@code bg_item_selector} 的既有范式保证。
 */
public class AboutSecretEntryTest {

    /** 记数用的一次性动作。 */
    private static final class Counter implements Runnable {

        private int runs;

        @Override
        public void run() {
            runs++;
        }
    }

    private static final int SECRET_TAPS = AboutPage.SECRET_TAPS;

    @Test
    public void backdoorFiresAfterFiveTapsAndNotBefore() {
        Counter counter = new Counter();
        AboutPage page = new AboutPage(null, stub(), null, counter);

        for (int i = 0; i < SECRET_TAPS - 1; i++) {
            page.secretGate().tap();
        }
        assertEquals("连点 4 次绝不许开", 0, counter.runs);
        assertEquals("差一次的时候计数要如实攒着", SECRET_TAPS - 1, page.secretTapCount());

        page.secretGate().tap();
        assertEquals("第 5 次必须开", 1, counter.runs);
        assertEquals("开完归零，第 6~9 次不会连开", 0, page.secretTapCount());
    }

    @Test
    public void pageWithoutInjectedActionNeverFires() {
        AboutPage page = new AboutPage(null, stub(), null);
        for (int i = 0; i < SECRET_TAPS * 2; i++) {
            page.secretGate().tap();
        }
        assertEquals("没注入动作就什么都不记账", 0, page.secretTapCount());
        assertFalse("没注入动作的门不该被当成已装", page.secretGate().isArmed());
    }

    /** 不落盘：新建一个页面实例，计数必须从 0 开始（不读任何存储）。 */
    @Test
    public void tappingIsNotPersistedAcrossPageInstances() {
        Counter counter = new Counter();
        AboutPage first = new AboutPage(null, stub(), null, counter);
        for (int i = 0; i < SECRET_TAPS - 2; i++) {
            first.secretGate().tap();
        }
        assertEquals(SECRET_TAPS - 2, first.secretTapCount());

        AboutPage second = new AboutPage(null, stub(), null, counter);
        assertEquals("重新进页面必须从 0 开始数", 0, second.secretTapCount());
        assertEquals("新页面也不该继承上一轮的开火次数", 0, counter.runs);
    }

    // ---------------- 分层：关于页不认识侦察页 ----------------

    @Test
    public void aboutPageDoesNotKnowTheProbePage() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/AboutPage.java");
        for (String forbidden : new String[]{
                "ProbePage", "ProbePageSections", "ProbeKeyEvidence",
                "GetpropSource", "com.lykeke.launcher.probe", "com.lykeke.launcher.data"}) {
            assertFalse("关于页不许认识 " + forbidden + "（入口用回调注入，分层不破）",
                    source.contains(forbidden));
        }
        assertTrue("隐藏入口必须是注入的回调", source.contains("Runnable onSecretUnlock"));
    }

    /** 隐藏入口不许有任何用户可见反馈：后门被发现就等于失效。 */
    @Test
    public void backdoorStaysSilent() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/AboutPage.java");
        for (String forbidden : new String[]{
                "Toast", "Log.", "makeText"}) {
            assertEquals("隐藏入口不许出现 " + forbidden + "（后门不许留痕 / 不许弹提示）", 0,
                    countOf(source, forbidden));
        }
    }

    /**
     *
     * <p>{@code FocusChain.link} 只把「返回」的 DOWN 接到许可清单<b>链头</b>；版本行不在那条链里，
     * 于是从返回按钮按 DOWN <b>直接跳过它</b>，实测落到「OkHttp 3.12.13」。
     * 版本行是隐藏入口，方向键走不到它，后门就只有触摸能用——所以
     * {@link AboutSecretEntry#linkIntoFocusChain} 必须存在且被调用。
     */
    @Test
    public void versionRowIsSewnIntoTheFocusChain() throws Exception {
        String page = read("app/src/main/java/com/lykeke/launcher/ui/AboutPage.java");
        assertTrue("关于页必须调 linkIntoFocusChain，否则方向键走不到版本行",
                page.contains("AboutSecretEntry.linkIntoFocusChain("));

        String entry = read("app/src/main/java/com/lykeke/launcher/ui/AboutSecretEntry.java");
        assertTrue("版本行的 DOWN 要接链头", entry.contains("version.setNextFocusDownId(first.getId())"));
        assertTrue("链头的 UP 要接回版本行", entry.contains("first.setNextFocusUpId(version.getId())"));
        assertTrue("上游末站的 DOWN 要接版本行", entry.contains("prev.setNextFocusDownId(version.getId())"));
        assertTrue("版本行的 UP 要接回上游末站", entry.contains("version.setNextFocusUpId(prev.getId())"));
        assertTrue("上游末站必须先查前置的联系与赞赏卡", entry.contains("btn_about_donate_qq"));
    }

    /** JVM 无布局路径下这些方法仍然不抛——入口接线不该把单测整片拖崩。 */
    @Test
    public void pageBuildsWithoutContextOrDataAndStaysInert() {
        AboutPage page = new AboutPage(null, (IAboutInfo) null, null, new Counter());
        assertFalse(page.isShowingFullText());
        page.showList();
        page.openFullText(null);
    }

    // ---------------- 工具 ----------------

    /** 只给清单与版本的桩，避免单测依赖 PackageManager。 */
    private static IAboutInfo stub() {
        return new IAboutInfo() {
            @Override
            public String versionName() {
                return "0.1.0";
            }

            @Override
            public int versionCode() {
                return 1;
            }

            @Override
            public List<LicenseEntry> licenses() {
                return new ArrayList<LicenseEntry>(Arrays.asList(
                        new LicenseEntry("CarHelper", "MIT", "", "")));
            }
        };
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int from = text.indexOf(needle);
        while (from >= 0) {
            count++;
            from = text.indexOf(needle, from + needle.length());
        }
        return count;
    }

    private static String read(String path) throws Exception {
        File file = new File(path);
        if (!file.isFile()) {
            file = new File("..", path);
        }
        assertTrue("找不到 " + path, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
