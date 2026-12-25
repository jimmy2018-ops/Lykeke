package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 布局里用到的自定义控件必须有 {@code (Context, AttributeSet)} 构造函数
 *
 * <p><b>守的是一个真崩溃</b>：{@code music/MusicWaveView} 只有 {@code (Context)} 构造函数，
 * 而 {@code page_music_full.xml} 第 165 行把它当成自定义控件写进了布局。
 * {@code LayoutInflater} 只认 {@code (Context, AttributeSet)} 这一个签名，于是
 * 每次打开音乐页都抛 {@code InflateException: NoSuchMethodException: <init> [class
 * android.content.Context, interface android.util.AttributeSet]}，整个桌面进程被带走。
 * 用户看到的现象是「点 Dock 栏音乐没反应」——壳层与业务层都「看起来没问题」，
 * 真正的死因在反射那一刻。
 *
 * <p><b>为什么用源码扫描而不是 Robolectric</b>：本工程只有 JUnit 4，没有 Robolectric，
 * {@code LayoutInflater} 在 JVM 上起不来。而这条规则的判据是纯文本事实
 * （「布局里出现了 <包名.类名>」→「那个类有没有那个构造函数」），
 * 静态扫一遍就能把整类问题一次性盖住，且以后新加控件立刻受检。
 *
 * <p><b>为什么不是硬编码白名单</b>：白名单会随控件增删而腐化。这里每次都现场收集
 * 「所有 {@code res/layout*&#47;*.xml} 里的自定义控件 → 对应 {@code .java} → 找构造函数」，
 * 因此新增控件自动纳入检查，删掉控件自动退出检查，没有需要人维护的清单。
 *
 * <p><b>不能测什么（如实交代）</b>：构造函数的参数类型是否真的是
 * {@code android.content.Context} / {@code android.util.AttributeSet}（这里只认类型名里含
 * {@code AttributeSet}），以及运行期是否真的走 XML 路径。前者靠 `android:` 命名约定，
 */
public class XmlInflatableViewTest {

    /**
     * 模块根目录：单测的工作目录可能是 module 目录（{@code app/}）也可能是仓库根。
     *
     * <p>与 {@code DefaultHomeGrantTest#repoRoot()} 同一口径——本工程既有源码扫描测试
     * 都是这么兜的，不新造第二套约定。
     */
    private static File projectRoot() {
        File here = new File("src/main");
        return here.isDirectory() ? new File(".") : new File("app");
    }

    /** 布局文件根目录（与 Gradle 的 sourceSets 一致）。 */
    private static File layoutRoot() {
        return new File(projectRoot(), "src/main/res");
    }

    /** Java 源码根目录。 */
    private static File javaRoot() {
        return new File(projectRoot(), "src/main/java");
    }

    /** 布局里的自定义控件：<a.b.c.MyView ...> 或 <a.b.c.MyView/>。 */
    private static final Pattern CUSTOM_VIEW =
            Pattern.compile("<([a-z][\\w]*\\.[\\w.]+\\.[A-Z][\\w.]*)[\\s/>]");

    @Test
    public void everyCustomViewInLayoutsCanBeInflated() throws IOException {
        List<String> problems = new ArrayList<String>();
        for (String qualified : customViews()) {
            if (qualified.startsWith("androidx.") || qualified.startsWith("android.")) {
                if (!hasRuntimeAttributeSetConstructor(qualified)) {
                    problems.add(qualified + " —— 找不到 (Context, AttributeSet) 构造函数，inflate 会抛 InflateException");
                }
                continue;
            }
            String simple = simpleNameOf(qualified);
            File source = findSource(simple);
            if (source == null) {
                problems.add(qualified + " —— 布局引用了它，但 app/src/main/java 下找不到 " + simple
                        + ".java");
                continue;
            }
            String text = read(source);
            if (!hasAttributeSetConstructor(text, simple)) {
                problems.add(qualified + " —— " + source.getName()
                        + " 里没有 (Context, AttributeSet) 构造函数，inflate 会抛 InflateException");
            }
        }
        assertTrue("布局里的自定义控件必须能被 LayoutInflater 构造：\n  "
                + join(problems), problems.isEmpty());
    }

    /** 本轮那个真崩溃本身：MusicWaveView 必须两种构造都齐。 */
    @Test
    public void musicWaveViewHasBothConstructors() throws IOException {
        File source = findSource("MusicWaveView");
        assertTrue("music/MusicWaveView.java 必须存在（音乐页布局依赖它）", source != null);
        String text = read(source);
        assertTrue("(Context) 构造函数不能丢——代码里 new 它的地方用的是这个签名",
                text.contains("public MusicWaveView(Context context)"));
        assertTrue("(Context, AttributeSet) 构造函数必须有——XML 膨胀只认这一个",
                hasAttributeSetConstructor(text, "MusicWaveView"));
    }

    /**
     *
     * <p>用户实报的是「点 Dock 栏音乐按钮没反应」。真因有两层：
     * ①媒体宽格当时 {@code setClickable(false)}，点击穿透到桌面 → 弹出的是快捷菜单；
     * ②即便点到了，音乐页也会在 inflate 时崩（见类注释）。
     * 这里把「接线在」这条用源码事实钉住——判断一条链接没接比判断它接得对不对更值钱，
     * 因为漏接时界面完全正常，只有点下去才发现。
     */
    @Test
    public void dockMediaCellIsWiredToTheMusicPage() throws IOException {
        String dockBar = read(findRequired("DockBarView"));
        assertTrue("DockBarView 必须把媒体的激活出口转发给媒体格",
                dockBar.contains("mediaInfo.setActivateListener(listener)"));

        String mediaInfo = read(findRequired("DockMediaInfo"));
        // 先去掉注释再断言：类头注释里正当解释了「以前是 setClickable(false)，
        // 那是点击穿透的根因」，那句话是文档，不是违规。与 DefaultHomeGrantTest
        // 的 withoutComments 同一口径。
        String mediaCode = withoutComments(mediaInfo);
        assertFalse("媒体格不能再是不可点击的纯展示段（那就是点击穿透的根因）",
                mediaCode.contains("setClickable(false)"));
        assertTrue("媒体格必须可聚焦：无触摸屏车机只能靠方向键走到它",
                mediaCode.contains("setFocusable(true)"));
        assertTrue("确认键必须与点击等价", mediaCode.contains("KEYCODE_DPAD_CENTER"));

        String activity = read(findRequired("LauncherActivity"));
        // 所以「桌面把 openMusicPage 交给 Dock」这条现在落在这句上，而「交给媒体格」在 DockHost 里。
        assertTrue("桌面必须把媒体格的激活接到 openMusicPage()",
                activity.contains("this::openMusicPage"));
        String host = read(findRequired("DockHost"));
        assertTrue("DockHost 必须把 openMusicPage 转发给媒体格激活出口",
                host.contains("bindMediaActivate(openMusicPage::run)"));
    }

    /** 「这里没有配置」的出口不能被写成静默 return——点了要有反应，这是用户的原话。 */
    @Test
    public void musicPageHasAnExitWhenTheLibraryIsEmpty() throws IOException {
        String layout = read(new File(layoutRoot(), "layout/page_music_full.xml"));
        assertTrue("空曲库必须给一句人话 + 一个出路，而不是留一块空版",
                layout.contains("@+id/ll_music_page_empty"));
        assertTrue("那句提示里说的「重新扫描曲库」按钮必须真的存在",
                layout.contains("@+id/btn_music_page_rescan"));
    }

    // ---------------- 内部 ----------------

    /** 所有 {@code res/layout*&#47;*.xml} 里出现过的自定义控件全限定名（去重）。 */
    private static List<String> customViews() throws IOException {
        List<String> names = new ArrayList<String>();
        File[] dirs = layoutRoot().listFiles();
        if (dirs == null) {
            return names;
        }
        for (File dir : dirs) {
            if (!dir.isDirectory() || !dir.getName().startsWith("layout")) {
                continue;
            }
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            for (File file : files) {
                if (!file.getName().endsWith(".xml")) {
                    continue;
                }
                Matcher matcher = CUSTOM_VIEW.matcher(read(file));
                while (matcher.find()) {
                    String name = matcher.group(1);
                    if (!names.contains(name)) {
                        names.add(name);
                    }
                }
            }
        }
        return names;
    }

    /** 类名（去包名）：{@code a.b.MyView} → {@code MyView}。 */
    private static String simpleNameOf(String qualified) {
        int dot = qualified.lastIndexOf('.');
        return dot < 0 ? qualified : qualified.substring(dot + 1);
    }

    /** 按类名在 {@code app/src/main/java} 下找源文件；找不到返回 null。 */
    private static File findSource(String simpleName) throws IOException {
        return walk(javaRoot(), simpleName + ".java");
    }

    /** 按类名找源文件，找不到直接让用例失败（比返回 null 更好读）。 */
    private static File findRequired(String simpleName) throws IOException {
        File file = findSource(simpleName);
        assertTrue("找不到源码文件 " + simpleName + ".java", file != null);
        return file;
    }

    private static File walk(File dir, String fileName) {
        File[] children = dir.listFiles();
        if (children == null) {
            return null;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                File hit = walk(child, fileName);
                if (hit != null) {
                    return hit;
                }
            } else if (child.getName().equals(fileName)) {
                return child;
            }
        }
        return null;
    }

    private static boolean hasRuntimeAttributeSetConstructor(String qualified) {
        try {
            Class<?> clazz = Class.forName(qualified);
            clazz.getConstructor(android.content.Context.class, android.util.AttributeSet.class);
            return true;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** 有没有 {@code (…AttributeSet…)} 的构造函数声明（两参即可，不比较参数名）。 */
    private static boolean hasAttributeSetConstructor(String text, String simpleName) {
        Pattern ctor = Pattern.compile(
                "public\\s+" + Pattern.quote(simpleName) + "\\s*\\(([^)]*)\\)");
        Matcher matcher = ctor.matcher(text);
        while (matcher.find()) {
            String params = matcher.group(1);
            if (params.contains("AttributeSet") && params.contains(",")) {
                return true;
            }
        }
        return false;
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * 去掉注释后的源码（行注释 + 块注释两种）。
     *
     * <p><b>为什么两种都要去</b>：本类要断言的几个方法名在类头 javadoc 里被正常引用
     * （「以前这里是 {@code setClickable(false)}，那是根因」），只去 {@code //}
     * 会把这句正当文档当成违规代码——{@code DockMediaInfoTest} 那条断言就是这么误报的。
     */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean inBlock = false;
        for (String line : source.split("\n", -1)) {
            String trimmed = line.trim();
            if (inBlock) {
                int end = trimmed.indexOf("*/");
                if (end < 0) {
                    continue;
                }
                inBlock = false;
                continue;
            }
            if (trimmed.startsWith("/*")) {
                inBlock = trimmed.indexOf("*/") < 0;
                continue;
            }
            if (trimmed.startsWith("*")) {
                continue;               // javadoc 续行
            }
            int cut = line.indexOf("//");
            out.append(cut < 0 ? line : line.substring(0, cut)).append('\n');
        }
        return out.toString();
    }

    private static String join(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            builder.append("\n  - ").append(line);
        }
        return builder.toString();
    }
}
