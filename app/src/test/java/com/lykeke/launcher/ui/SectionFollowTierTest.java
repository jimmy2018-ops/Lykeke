package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * 页<b>开着</b>切档时，<b>整页玻璃</b>跟上了档，<b>页内分段面板</b>没跟上：
 * 段间缝（只有整页玻璃）9.3 → 150.3（跟上了）；
 * 段底（{@code applySection} 的底）28.0 → 37.7（没跟上，而新开日档页同位置是 229.0）。
 * <b>不是反了，是停住不动</b>。
 *
 * <p><b>为什么用源码断言而不是截图</b>：这类缺陷的本质是「切档时没人通知那段重刷」，
 * 是<b>接线</b>问题而不是「画错了」。它完全可以靠结构断言钉死，
 * 而且比截图回归更早发现问题——截图要跑模拟器，这类漏项在 JVM 阶段就该红。
 *
 * <p>守四件事：
 * <ol>
 *   <li>切档回调那一条链上必须<b>连分段一起刷</b>（不许另开第二条监听）；</li>
 *   <li>重刷必须走<b>同一支</b> {@code applySection}（不许新写一份上色逻辑）；</li>
 *   <li>清单必须用<b>弱引用</b>（否则进程单例钉住已释放的视图）；</li>
 *   <li>「这一段属不属于这一页」按<b>子孙关系</b>认（装配顺序不固定，
 *       登记时记住页根会漏段）。</li>
 * </ol>
 */
public class SectionFollowTierTest {

    private static final String STYLE =
            "app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java";

    private static final String LEDGER =
            "app/src/main/java/com/lykeke/launcher/ui/SectionFollowTier.java";

    private static final String BINDER =
            "app/src/main/java/com/lykeke/launcher/ui/PageGlassBinder.java";

    /** 切档回调那一条链上必须连分段一起刷。 */
    @Test
    public void theThemeCallbackAlsoRepaintsTheSections() throws IOException {
        String binder = read(BINDER);
        assertTrue("切档回调里必须重刷页内分段（整页玻璃跟上了档、段面板没跟上就是这条漏的）",
                binder.contains("PagePanelStyle.refreshSections(page, night)"));
    }

    /** 不许另开第二条监听：同一个档位两处各刷一遍，中间那一帧会露出上一档的发丝边。 */
    @Test
    public void thereIsNoSecondThemeListenerForSections() throws IOException {
        String ledger = stripComments(read(LEDGER));
        assertFalse("分段清单不许自己注册主题回调（注册口只有 PageGlassBinder 那一处）",
                ledger.contains("IThemeApplier") || ledger.contains("ThemeApplier"));
        String style = stripComments(read(STYLE));
        assertFalse("PagePanelStyle 也不许自己注册主题回调",
                style.contains("IThemeApplier") || style.contains("ThemeApplier"));
    }

    /** 重刷必须走同一支 applySection：铺底 / 字色按档 / 段间距三件事逐字一致。 */
    @Test
    public void theRefreshReusesTheOneApplySectionPath() throws IOException {
        String ledger = read(LEDGER);
        assertTrue("重刷必须走 applySection（同一支，不新写一份上色逻辑）",
                ledger.contains("PagePanelStyle.applySection(section, night, entry.first)"));
    }

    /** 清单必须用弱引用：页面关掉后那一项要能自己消失。 */
    @Test
    public void theLedgerHoldsSectionsWeakly() throws IOException {
        String ledger = read(LEDGER);
        assertTrue("段容器必须弱引用（否则进程单例钉住已释放的视图）",
                ledger.contains("WeakReference<View>"));
        assertFalse("不许强引用段容器",
                ledger.contains("final View view;"));
    }

    /** 「这一段属不属于这一页」按子孙关系认：装配顺序不固定，登记时记住页根会漏段。 */
    @Test
    public void ownershipIsDecidedByDescendantRelation() throws IOException {
        String ledger = read(LEDGER);
        assertTrue("归属必须按 parent 链找页根（isUnder）",
                ledger.contains("isUnder(section, page)"));
        assertTrue("parent 链的走法必须是沿 getParent 往上找",
                ledger.contains("node.getParent() instanceof View"));
    }

    /** 第一段的判定必须沿用调用方给的那一支，不许自己按位置重算。 */
    @Test
    public void theFirstFlagComesFromTheCaller() throws IOException {
        String style = read(STYLE);
        assertTrue("applySection 必须把 first 原样交给清单（装配期 getTop 全是 0，自己算必错）",
                style.contains("SectionFollowTier.register(section, night, first)"));
    }

    /** 段间距那一支也必须沿用同一个 first——否则切一次档首页那段凭空多一截上边距。 */
    @Test
    public void theSectionGapUsesTheSameFirstFlag() throws IOException {
        String ledger = read(LEDGER);
        assertTrue("清单里必须记着 first（段间距由它决定）",
                ledger.contains("final boolean first;"));
    }

    /**
     *
     * <p>全工程唯一一处「段走 {@code applyPanel} 而不是 {@code applySection}」——
     * {@code ui/DayNightSettingsPage} 的「显示效果」段（它的底由背景模糊开关决定，
     * 改走 {@code applySection} 会把开关语义一起改掉）。
     *
     * <p>{@code applySection} 自己管「换底 + 按档字色 + 段间距」，所以天然跟档；
     * {@code applyPanel} <b>只换底</b>，那一段的字色由调用方补一次
     * {@code PageTextPalette.apply}——<b>切档时没人补</b>，
     * 段就停在装配那一刻的档上（实测两档 1.05~1.93:1）。
     */
    @Test
    public void thePanelSectionAlsoFollowsTheTier() throws IOException {
        String page = read("app/src/main/java/com/lykeke/launcher/ui/DayNightSettingsPage.java");
        assertTrue("显示效果段换底之后必须补一次按档字色",
                page.contains("PageTextPalette.apply(displaySection, night)"));
        assertTrue("显示效果段必须登记进跟档清单（否则切档时没人补那一次字色）",
                page.contains("PagePanelStyle.registerPanelSection(displaySection, night, blur, false)"));
        String ledger = read(LEDGER);
        assertTrue("清单必须记着「这一段走 applyPanel」这一支",
                ledger.contains("registerPanelSection"));
        assertTrue("重刷那一支必须补按档字色",
                ledger.contains("PageTextPalette.apply(section, night)"));
    }

    /**
     *
     * {@code LocalTextBackdrop.applyFrostedGlass}），但仍保留 {@code ThemeApplier} 订阅与
     * {@code bindGlass()} / {@code unbindGlass()} 对称契约，确保运行中切档两段同步重刷且关页不泄漏。
     */
    @Test
    public void everySectionPageIsSubscribedToTheThemeCallback() throws IOException {
        String recent = read("app/src/main/java/com/lykeke/launcher/ui/RecentTaskPage.java");
        assertTrue("最近任务页必须注册 ThemeApplier 回调以跟档重刷",
                recent.contains("applier.addListener(titleThemeListener)"));
        assertTrue("最近任务页必须调 bindGlass",
                recent.contains("bindGlass()"));
        assertTrue("最近任务页必须提供并执行 unbindGlass 退订",
                recent.contains("unbindGlass()") && recent.contains("applier.removeListener(titleThemeListener)"));
    }

    /**
     *
     * <p>只提供方法不调，等于没摘——用户改一次时段，进程里所有早就关掉的
     * 页面都被翻一遍配色。
     */
    @Test
    public void theSectionPageUnsubscribesWhenItIsClosed() throws IOException {
        String pages = read("app/src/main/java/com/lykeke/launcher/desktop/LauncherPages.java");
        assertTrue("关页时必须退订日夜档回调",
                pages.contains("recentPage.unbindGlass()"));
    }

    // ---------------- 工具 ----------------

    /** 去掉注释：断言看的是<b>代码</b>，类注释里提到某个类名不算「用了那个类」。 */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static String read(String relativePath) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到仓库根（settings.gradle 所在目录）");
        }
        return new String(Files.readAllBytes(new File(dir, relativePath).toPath()),
                Charset.forName("UTF-8"));
    }
}
