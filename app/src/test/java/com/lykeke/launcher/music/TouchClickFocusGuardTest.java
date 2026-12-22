package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <p><b>钉住哪一条缺陷</b>：{@code View.onTouchEvent} 处理 {@code ACTION_UP} 时先判
 * <pre>
 * if (isFocusable() &amp;&amp; isFocusableInTouchMode() &amp;&amp; !isFocused()) {
 *     focusTaken = requestFocus();
 * }
 * if (!focusTaken) { performClick(); }
 * </pre>
 * 也就是说：<b>一个同时又 clickable 又 focusableInTouchMode 的控件，
 * 只有在「它本来就带着焦点」时点得响</b>；
 * 焦点在别处时第一下只会把触摸态焦点抢过来、{@code performClick()} 被跳过。
 *
 * <p><b>实测症状</b>（早期迭代在真实桌面与模拟器上拍的）：
 * 曲库页左侧竖轨点「歌单」进不去、桌面「按这里添加」点不开、云盘目录进不去——
 * logcat 里 DOWN / UP 都到了、触摸回调也收到了，就是 {@code onClick} 不跑；
 * 而同一项按 ENTER 是通的（键盘路径不走这段判定）。
 *
 * <ol>
 *   <li><b>正则原来只认 {@code (true)} 字面</b>：{@code setFocusableInTouchMode(usable)}
 *       这种变量形式抓不到（{@code RadioActionBar} 曾经就是这种写法）。现在匹配
 *       <b>任何非 {@code false} 的实参</b>：字面 {@code true}、{@code if} 条件、
 *       局部变量、方法返回值都算。{@code setFocusableInTouchMode(false)} 是正确配置，
 *       <b>不算违规</b>，正则显式排除它。</li>
 *       现在扫 <b>{@code app/src/main/java} 全包</b>。</li>
 * </ol>
 *
 * <p><b>为什么判「同一个控件」而不是「同一个类」</b>：{@code RadioPanel} 是反例——
 * 面板<b>本体</b>（{@code this}）设了 touchFocus 当焦点锚点、并且
 * {@code FOCUS_BLOCK_DESCENDANTS} 挡住后代；它会点的是三行 {@code row}。
 * 两者是<b>不同对象</b>，按类判就是假红。
 * 所以本守卫按<b>接收者</b>分组：只有「同一个接收者」两条都中才判红。
 * 无接收者（{@code setClickable(true);}）算 {@code this}。
 *
 * <p><b>「可点」有两个来源，两个都算</b>：{@code setClickable(非 false)}，
 * 或挂了 {@code setOnClickListener}（{@code View#setOnClickListener} 内部就会
 * {@code DockAppSlotView} / {@code WeatherCardView} 这一类「只挂监听、不显式 setClickable」的。
 *
 * <p><b>为什么不中招的不算缺陷</b>：纯焦点锚点（只 {@code setFocusableInTouchMode(...)}、
 * 从不 clickable）拿不到点击路径，抢焦点正是它该干的事——
 * {@code MusicPageFocusGate} 的根容器、{@code RadioPanel} 本体、
 * {@code FactoryResetPage} 的两行只读清单都是这一类，不该被误伤。
 *
 * <p><b>白名单只有一种形态</b>：{@code onTouchEvent} 自己全程处理点击、从不走
 * {@code super.onTouchEvent} 的控件。白名单条目<b>少而准、每条写明理由</b>
 * （见 {@link #SELF_HANDLING}）——不许为过把真中招的塞进来。
 *
 * <p><b>豁免标记</b>：确需在代码里就地说明的地方，在那一行或<b>紧邻上方的注释块</b>里
 * 写 {@value #EXEMPT_MARK} 并说明理由。没有这个标记一律判红——
 * 「我记得它没事」不算豁免。
 *
 * <p><b>变异验证</b>：把任一处改回 {@code setFocusableInTouchMode(true)}（或换成变量形式
 * {@code setFocusableInTouchMode(someFlag)}）本类必须变红
 */
public class TouchClickFocusGuardTest {

    private static final String SCAN_ROOT = "app/src/main/java";

    /** 定点断言用的 music 包路径。 */
    private static final String MUSIC_PATH = "app/src/main/java/com/lykeke/launcher/music/";

    /** 「可点」来源一：显式 setClickable，**排除 false**（那是正确配置）。 */
    private static final Pattern CLICKABLE = Pattern.compile(
            "setClickable\\s*\\(\\s*(?!false\\s*\\))([^()]*)\\)");

    /** 「可点」来源二：挂了点击监听（View 内部会自行置 clickable）。 */
    private static final Pattern CLICK_LISTENER = Pattern.compile("setOnClickListener\\s*\\(");

    /**
     * 「触摸态可获焦」：**任何非 {@code false} 的实参**。
     *
     * 只认 {@code true} 字面，{@code setFocusableInTouchMode(usable)} 一律漏掉。
     * 现在：
     * <ul>
     *   <li>{@code (true)} → 命中；</li>
     *   <li>{@code (usable)} / {@code (seekable)} / {@code (hasTimeKey)} → 命中；</li>
     *   <li>{@code (Build.VERSION.SDK_INT >= 26)}（带括号的表达式）→ 命中；</li>
     *   <li>{@code (false)} → <b>不命中</b>（那是正确配置：明确关掉这一位）。</li>
     * </ul>
     * 实参里允许再嵌一层括号（{@code [^()]|\([^()]*\)}），不够就当「不知道」按命中算——
     * 宁可报出来让人看一眼，也不要漏掉真缺陷。
     *
     * <p><b>排除组里为什么要写 {@code \\s*false} 而不是 {@code false}</b>：
     * {@code \\(\\s*} 是贪婪的，写 {@code (?!false\\s*\\))} 时它会先吃掉全部空白、
     * 负向断言对上了「false )」，随后 {@code \\s*} 回溯成零个字符，断言又成立——
     * {@code ( false )} 就被误判成违规了（本类自己踩过，见 {@code ( false )} 那条断言）。
     * 把空白写进断言内部，回溯就没有可钻的空子。
     */
    private static final Pattern TOUCH_FOCUS = Pattern.compile(
            "setFocusableInTouchMode\\s*\\(\\s*(?!\\s*false\\s*\\))"
                    + "([^()]*(?:\\([^()]*\\)[^()]*)*)\\)");

    /** 豁免标记。 */
    static final String EXEMPT_MARK = "触摸豁免";

    /** 类 / 接口 / 枚举的声明。 */
    private static final Pattern CLASS_DECL = Pattern.compile(
            "\\b(?:class|interface|enum)\\s+(\\w+)");

    /** 重写了 onTouchEvent（自己处理触摸）。 */
    private static final Pattern ON_TOUCH = Pattern.compile("boolean\\s+onTouchEvent\\s*\\(");

    private static final int MIN_SCANNED_CLASSES = 800;

    /**
     * 白名单：本身既 clickable 又有 touchFocus，但 {@code onTouchEvent} 自己全程处理手势、
     * <b>从不走 {@code super.onTouchEvent}</b>，所以 framework 那段 focusTaken 分支根本执行不到。
     *
     * <p>条目的键是「相对 {@link #SCAN_ROOT} 的路径 + 接收者」，值是理由。
     * <b>只收这一类</b>；「我记得它没事」不算理由。
     */
    private static final Map<String, String> SELF_HANDLING = new LinkedHashMap<String, String>();

    static {
        // 自绘旋钮：onTouchEvent 按象限 / 位移算值，return true 结束，不转发给 super。
        SELF_HANDLING.put("com/lykeke/launcher/climate/HvacBarCell.java#this",
                "自绘空调格：onTouchEvent 只取 ACTION_UP 的 x 判左右半边调温，全程 return true，"
                        + "不调 super.onTouchEvent，framework 的 focusTaken 分支不会执行");
        SELF_HANDLING.put("com/lykeke/launcher/climate/FanLevelView.java#this",
                "自绘风量格：onTouchEvent 按位移分档并 requestFocus，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/climate/SeatLevelView.java#this",
                "自绘座椅档位：onTouchEvent 按位移分档并 requestFocus，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/climate/TempDialView.java#this",
                "自绘温度旋钮：onTouchEvent 拖拽算角度调温，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/CabinFlowView.java#this",
                "车厢气流自绘区：onTouchEvent 在 ACTION_DOWN 就 handleTap 并 return true，"
                        + "UP / CANCEL 也 return true，从不调 super");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/DesignerOverlayView.java#this",
                "桌面设计器整层：onTouchEvent 全程交给 DesignerTouchRoute，末尾 return true，"
                        + "只有「未进编辑态」那一支才调 super（那时点它本来也没有点击语义）");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/DockClimateCell.java#this",
                "Dock 空调格：onTouchEvent 取 ACTION_UP 开面板，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/DockClimateSlot.java#this",
                "Dock 空调槽：onTouchEvent 取 ACTION_UP 开面板，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/DockFanSlot.java#this",
                "Dock 风量槽（早期迭代）：onTouchEvent 取 ACTION_UP 循环风量档位，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/DockIconSlot.java#this",
                "Dock 图标槽：onTouchEvent 取 ACTION_UP 直接 dispatchActivate，return true，不走 super");
        SELF_HANDLING.put("com/lykeke/launcher/desktop/DockQuickButton.java#this",
                "Dock 快捷键：onTouchEvent 自己判按下态与激活，return true / false，不靠 performClick");
        SELF_HANDLING.put("com/lykeke/launcher/music/SeekProgressBar.java#this",
                "进度条：onTouchEvent DOWN/MOVE/UP 全程自己算拖动，return true；"
                        + "只有不可拖时才 return false 让事件上浮（那时也没有点击语义）");
        SELF_HANDLING.put("com/lykeke/launcher/ui/ToolboxTileView.java#this",
                "工具箱磁贴：onTouchEvent 自己识别单击 / 双击（TileDoubleTapCycle），不走 super");
    }

    // ---------------- 守卫 1：主判据 ----------------

    /**
     * 全工程没有任何一个控件同时是「可点条目」与「触摸态可获焦」，白名单除外。
     *
     * <p>这就是本轮那个缺陷的形式化表述。它能红，是因为它在
     * {@code MusicLibraryNavRail} 与 {@code DesktopShortcutRow} 上都真红过。
     */
    @Test
    public void noViewIsBothClickableAndFocusableInTouchMode() throws IOException {
        List<Unit> units = scanAll();
        assertTrue("被扫描的类太少（" + units.size() + "），守卫可能读空了目录："
                        + SCAN_ROOT,
                units.size() >= MIN_SCANNED_CLASSES);

        List<String> offenders = new ArrayList<String>();
        for (Unit unit : units) {
            for (Map.Entry<String, Integer> entry : unit.clickable.entrySet()) {
                String receiver = entry.getKey();
                Integer touchLine = unit.touchFocus.get(receiver);
                if (touchLine == null) {
                    continue;
                }
                if (unit.exempt.contains(touchLine)) {
                    continue;
                }
                if (SELF_HANDLING.containsKey(unit.key(receiver))) {
                    continue;
                }
                offenders.add(unit.where() + " 的 `" + receiver + "`："
                        + "可点（" + entry.getValue() + " 行），"
                        + "setFocusableInTouchMode 在第 " + touchLine + " 行"
                        + "（实参 " + unit.touchArg.get(receiver) + "）");
            }
        }
        assertEquals("可点条目不许再设 focusableInTouchMode——"
                        + "设了它，手指第一下只会抢走触摸态焦点、performClick() 被跳过，"
                        + "点下去没反应（而 ENTER 键是通的）。"
                        + "\n修法：去掉这一位；「touch mode 下拿不到焦点」改用"
                        + " View#requestFocusFromTouch()（它先退出 touch mode 再请求）。"
                        + "\n若确实是「自己在 onTouchEvent 里全程处理、从不走 super」的控件，"
                        + "请加进本类的 SELF_HANDLING 白名单并写明理由。"
                        + "\n命中清单：\n" + join(offenders),
                0, offenders.size());
    }

    /**
     * 守卫不能假绿：全工程必须仍存在「只设 touchFocus、从不 clickable」的合法焦点锚点。
     *
     * <p>如果这条也红了，说明有人为了把守卫刷绿，把合法的焦点锚点也一起删了——
     * 那是用「删掉受检对象」换绿灯，比缺陷本身更坏。
     */
    @Test
    public void legitimateFocusAnchorsStillExist() throws IOException {
        List<String> anchors = new ArrayList<String>();
        for (Unit unit : scanAll()) {
            if (unit.touchFocus.isEmpty() || !unit.clickable.isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Integer> entry : unit.touchFocus.entrySet()) {
                anchors.add(unit.where() + " 的 `" + entry.getKey() + "`（第 "
                        + entry.getValue() + " 行）");
            }
        }
        assertFalse("全工程里的合法焦点锚点（只有 touchFocus、没有 clickable）"
                + "一个都不剩了——守卫被删空对象刷绿了？", anchors.isEmpty());
    }

    /**
     * 正则自检：{@code setFocusableInTouchMode(false)} 不算违规，任何非 false 实参都算。
     *
     * <p>这条不扫工程，直接对正则下断言——它保证「放宽」没有放宽成「连 false 也报」，
     */
    @Test
    public void touchFocusPatternAcceptsEveryNonFalseArgument() {
        String[] mustMatch = {
                "setFocusableInTouchMode(true)",
                "setFocusableInTouchMode( true )",
                "setFocusableInTouchMode(usable)",
                "setFocusableInTouchMode(seekable)",
                "setFocusableInTouchMode(hasTimeKey)",
                "setFocusableInTouchMode(focusable)",
                "view.setFocusableInTouchMode(enabled && visible)",
        };
        for (String sample : mustMatch) {
            assertTrue("这条必须被判为「设了触摸态焦点」：" + sample,
                    TOUCH_FOCUS.matcher(sample).find());
        }
        String[] mustNotMatch = {
                "setFocusableInTouchMode(false)",
                "setFocusableInTouchMode( false )",
                "setFocusableInTouchMode(  false)",
        };
        for (String sample : mustNotMatch) {
            assertFalse("这条不是违规（false 是正确配置）：" + sample,
                    TOUCH_FOCUS.matcher(sample).find());
        }
        // 注释那条走的是 stripComments（正则本身不管注释）：去掉注释后必须什么都不剩。
        assertFalse("注释里的调用不该被当成代码——去注释之后应当为空",
                TOUCH_FOCUS.matcher(join(stripComments("// setFocusableInTouchMode(true)"))).find());
    }

    /**
     * 白名单里每一条都必须仍然「真的存在」——防止有人留着过期的白名单条目当后门。
     *
     * <p>做法：把每条键的「路径#接收者」拿到实扫结果里找，找不到就判红，要求删条目。
     */
    @Test
    public void whitelistEntriesStillExistInSource() throws IOException {
        List<Unit> units = scanAll();
        List<String> stale = new ArrayList<String>();
        for (String key : SELF_HANDLING.keySet()) {
            boolean found = false;
            for (Unit unit : units) {
                if (!key.startsWith(unit.fileName + "#")) {
                    continue;
                }
                if (unit.touchFocus.containsKey(unit.receiverOfKey(key))) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                stale.add(key);
            }
        }
        assertEquals("白名单里有已经对不上源码的条目——那等于留了个后门，请删掉：\n"
                + join(stale), 0, stale.size());
    }

    /**
     *
     * <p><b>为什么是这条、不是「不许可点」</b>：白名单里的条目本来就是**可点**的
     * （它们同时有 clickable + touchFocus），豁免它们的唯一理由就是
     * <b>「`onTouchEvent` 自己全程处理，framework 那段 `focusTaken` 吞不到点击」</b>。
     * 所以「不许可点」是反的——可点正是它们需要豁免的原因。
     *
     * <p>真正会让白名单变成后门的，是有人**删掉或改写它们的 `onTouchEvent`**：
     * 那一刻豁免理由消失，而主判据又因为白名单跳过它，于是变成一个永远不报警的真缺陷。
     * 这条守卫钉的就是这个。
     */
    @Test
    public void whitelistedClassesStillHandleTheirOwnTouch() throws IOException {
        List<String> offenders = new ArrayList<String>();
        for (String key : SELF_HANDLING.keySet()) {
            String file = key.substring(0, key.indexOf('#'));
            String code = join(stripComments(read(SCAN_ROOT + "/", file)));
            // 用正则而不是 contains("boolean onTouchEvent(")：
            // 方法签名跨行（`boolean onTouchEvent(\n MotionEvent`）是合法写法，
            // 用字面量匹配会被一个换行绕过去——第一次变异验证就撞到了这个。
            boolean overrides = Pattern.compile(
                    "boolean\\s+onTouchEvent\\s*\\(").matcher(code).find();
            if (!overrides) {
                offenders.add(key + "（类里已没有 onTouchEvent，白名单理由失效）");
            }
        }
        assertEquals("这些白名单条目的类已经不再自己处理 onTouchEvent——"
                + "豁免理由消失、主判据又因白名单跳过它，等于留了个永远不报警的缺陷：\n"
                + join(offenders), 0, offenders.size());
    }

    // ---------------- 守卫 2：本轮那个缺陷定点钉住 ----------------

    /**
     * {@code MusicLibraryNavRail} 的导航项必须「可点 + 可获焦 + 不设触摸态焦点」。
     *
     * 主判据已经覆盖它，但主判据一旦被人整体放宽，这一条还能单独报警。
     */
    @Test
    public void navRailItemsStayTouchClickable() throws IOException {
        String source = codeOnly(read(MUSIC_PATH, "MusicLibraryNavRail.java"));
        assertTrue("导航项必须 setClickable(true)：不设连点击回调都没机会跑",
                source.contains("setClickable(true)"));
        assertTrue("导航项必须 setFocusable(true)：方向键靠它进焦点遍历，"
                + "去掉方控就废了", source.contains("setFocusable(true)"));
        assertFalse("导航项不许 setFocusableInTouchMode——"
                        + "这是早期迭代实测缺陷（点「歌单」进不去）的根因",
                TOUCH_FOCUS.matcher(source).find());
    }

    /**
     * 不许回退成设 touchFocus。
     */
    @Test
    public void actionRailStaysTouchClickable() throws IOException {
        String source = codeOnly(read(MUSIC_PATH, "MusicPageActionRail.java"));
        assertTrue("音乐页竖轨必须仍可点", source.contains("setClickable(true)"));
        assertFalse("音乐页竖轨不许回退成 setFocusableInTouchMode",
                TOUCH_FOCUS.matcher(source).find());
    }

    /**
     * 逐处钉住，防止回退。
     */
    @Test
    public void outOfMusicPackageFixesStayFixed() throws IOException {
        String desktop = codeOnly(read(SCAN_ROOT + "/com/lykeke/launcher/desktop/",
                "DesktopShortcutRow.java"));
        assertFalse("桌面「按这里添加」那一格不许回退成设 touchFocus"
                        + "（早期迭代实测：设了手指点不开）",
                Pattern.compile("cell\\s*\\.\\s*setFocusableInTouchMode").matcher(desktop).find());

        String cloud = codeOnly(read(SCAN_ROOT + "/com/lykeke/launcher/cloud/",
                "CloudListView.java"));
        assertFalse("云盘目录行不许回退成设 touchFocus（早期迭代实测：设了目录进不去）",
                TOUCH_FOCUS.matcher(cloud).find());

        String gate = codeOnly(read(MUSIC_PATH, "MusicPageFocusGate.java"));
        // 只钉「播放键」这个接收者：根容器 root 上的 touchFocus 是合法的焦点锚点
        // （它不可点），不该被这条断言连带判红。
        assertFalse("音乐页落焦门不许给播放键补 touchFocus"
                        + "（那是可点条目，补了点不动；落焦走 requestFocusFromTouch）",
                TOUCH_FOCUS.matcher(gate).find()
                        && Pattern.compile("play\\s*\\.\\s*setFocusableInTouchMode").matcher(gate).find());
        assertTrue("音乐页落焦必须走 requestFocusFromTouch()",
                gate.contains("requestFocusFromTouch()"));
    }

    // ---------------- 扫描 ----------------

    /** 扫整个 {@link #SCAN_ROOT}，按类归组。 */
    private static List<Unit> scanAll() throws IOException {
        File root = new File(repoRoot(), SCAN_ROOT);
        assertTrue("找不到扫描根目录：" + root.getAbsolutePath(), root.isDirectory());
        List<Unit> out = new ArrayList<Unit>();
        collect(root, out);
        assertFalse("扫描根下一个 .java 都没读到：" + root.getAbsolutePath(), out.isEmpty());
        return out;
    }

    /** 递归收集 .java 文件并解析。 */
    private static void collect(File dir, List<Unit> out) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        Arrays.sort(files);
        for (File file : files) {
            if (file.isDirectory()) {
                collect(file, out);
            } else if (file.getName().endsWith(".java")) {
                String rel = relativeToScanRoot(file);
                out.addAll(parse(rel, readFile(file)));
            }
        }
    }

    /** 文件相对 {@link #SCAN_ROOT} 的路径（用 {@code /} 分隔）。 */
    private static String relativeToScanRoot(File file) {
        String full = file.getAbsolutePath().replace('\\', '/');
        int at = full.indexOf("/" + SCAN_ROOT + "/");
        if (at < 0) {
            return file.getName();
        }
        return full.substring(at + SCAN_ROOT.length() + 2);
    }

    /** 读一个源文件（相对工程根）。 */
    private static String read(String dir, String name) throws IOException {
        File file = new File(repoRoot(), dir + name);
        assertTrue("找不到被检查的源文件：" + file.getAbsolutePath(), file.isFile());
        return readFile(file);
    }

    private static String readFile(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /**
     * 把一个源文件拆成类单元，并把两条调用按「接收者」记到所属类上。
     *
     * <p><b>为什么要按类归属、又按接收者分组</b>：类归属回答「这段代码写在谁的类里」
     * （报错要能指到文件），接收者回答「说的是不是同一个控件」（判据的实质）。
     * 只有后者才能把 {@code this} 上的焦点锚点与 {@code row} 上的点击分开。
     */
    private static List<Unit> parse(String fileName, String raw) {
        List<String> lines = stripComments(raw);
        int[] depthAt = braceDepthPerLine(lines);
        List<int[]> spans = classSpans(lines, depthAt);
        List<String> names = classNames(lines, spans);
        List<Unit> units = new ArrayList<Unit>();
        for (int i = 0; i < spans.size(); i++) {
            units.add(new Unit(fileName, names.get(i), spans.get(i)));
        }
        for (int no = 0; no < lines.size(); no++) {
            String line = lines.get(no);
            Matcher clickable = CLICKABLE.matcher(line);
            Matcher listener = CLICK_LISTENER.matcher(line);
            Matcher touch = TOUCH_FOCUS.matcher(line);
            boolean isClickable = clickable.find();
            boolean isClick = isClickable || listener.find();
            boolean isTouch = touch.find();
            if (!isClick && !isTouch) {
                continue;
            }
            Unit owner = innermost(units, no);
            if (owner == null) {
                continue;
            }
            if (isClick) {
                String receiver = receiverOf(line,
                        isClickable ? clickable.start() : firstListenerStart(line, listener));
                owner.clickable.put(receiver, no + 1);
            }
            if (isTouch) {
                String receiver = receiverOf(line, touch.start());
                owner.touchFocus.put(receiver, no + 1);
                owner.touchArg.put(receiver, touch.group(1).trim());
                if (hasExemptMark(lines, no)) {
                    owner.exempt.add(no + 1);
                }
            }
        }
        return units;
    }

    /** 重新在行内定位 setOnClickListener 的起点（Matcher 已经 find 过一次，不能复用）。 */
    private static int firstListenerStart(String line, Matcher used) {
        Matcher again = CLICK_LISTENER.matcher(line);
        return again.find() ? again.start() : 0;
    }

    /**
     * 这一句的接收者：调用点前面那段表达式的末段；没有就是 {@code this}。
     *
     * <p>例：{@code item.setClickable(true);} → {@code item}；
     * {@code setClickable(true);} → {@code this}；
     * {@code holder.items[i].setClickable(true);} → {@code holder.items[i]}。
     */
    private static String receiverOf(String line, int callStart) {
        String prefix = line.substring(0, callStart).trim();
        if (prefix.isEmpty()) {
            return "this";
        }
        if (!prefix.endsWith(".")) {
            // 调用点前面不是「某对象.」，说明形如 `if (x) setClickable(true)` 之类的写法，
            // 仍然归于 this（保守：宁可报出来让人看一眼）。
            return "this";
        }
        String head = prefix.substring(0, prefix.length() - 1).trim();
        int cut = 0;
        for (int i = head.length() - 1; i >= 0; i--) {
            char ch = head.charAt(i);
            if (ch == ' ' || ch == ';' || ch == '{' || ch == '}' || ch == '=' || ch == '('
                    || ch == ',' || ch == '+') {
                cut = i + 1;
                break;
            }
        }
        String receiver = head.substring(cut).trim();
        return receiver.isEmpty() ? "this" : receiver;
    }

    /** 该行属于哪个类（最内层那个）。 */
    private static Unit innermost(List<Unit> units, int line) {
        Unit best = null;
        for (Unit unit : units) {
            if (line < unit.start || line > unit.end) {
                continue;
            }
            if (best == null || unit.start >= best.start) {
                best = unit;
            }
        }
        return best;
    }

    /**
     * 这一行有没有豁免标记：同一行注释里，或紧邻上方连续的注释行里。
     *
     * <p>只看**紧邻上方**、中间不许隔空行——豁免必须贴着那一行写，
     * 免得类头一段长注释顺手把整个类都豁免掉。
     */
    private static boolean hasExemptMark(List<String> lines, int no) {
        if (lines.get(no).contains(EXEMPT_MARK)) {
            return true;
        }
        for (int i = no - 1; i >= 0; i--) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) {
                return false;
            }
            if (line.contains(EXEMPT_MARK)) {
                return true;
            }
            if (!(line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")
                    || line.endsWith("*/"))) {
                return false;
            }
        }
        return false;
    }

    /** 每行开始时的花括号深度。 */
    private static int[] braceDepthPerLine(List<String> lines) {
        int[] depth = new int[lines.size() + 1];
        int current = 0;
        for (int i = 0; i < lines.size(); i++) {
            depth[i] = current;
            String line = lines.get(i);
            for (int c = 0; c < line.length(); c++) {
                char ch = line.charAt(c);
                if (ch == '{') {
                    current++;
                } else if (ch == '}') {
                    current--;
                }
            }
        }
        depth[lines.size()] = current;
        return depth;
    }

    /** 每个类声明体的行区间 [start, end]（0 起，含端点）。 */
    private static List<int[]> classSpans(List<String> lines, int[] depthAt) {
        List<int[]> spans = new ArrayList<int[]>();
        for (int i = 0; i < lines.size(); i++) {
            if (!CLASS_DECL.matcher(lines.get(i)).find()) {
                continue;
            }
            int openLine = -1;
            for (int j = i; j < lines.size(); j++) {
                if (lines.get(j).indexOf('{') >= 0) {
                    openLine = j;
                    break;
                }
            }
            if (openLine < 0) {
                continue;
            }
            int openDepth = depthAt[openLine];
            int end = lines.size() - 1;
            for (int j = openLine + 1; j < lines.size(); j++) {
                if (depthAt[j] <= openDepth) {
                    end = j - 1;
                    break;
                }
            }
            spans.add(new int[]{i, end});
        }
        return spans;
    }

    /** 与 {@link #classSpans} 一一对应的类名。 */
    private static List<String> classNames(List<String> lines, List<int[]> spans) {
        List<String> names = new ArrayList<String>();
        for (int[] span : spans) {
            Matcher matcher = CLASS_DECL.matcher(lines.get(span[0]));
            names.add(matcher.find() ? matcher.group(1) : "(匿名)");
        }
        return names;
    }

    // ---------------- 工具 ----------------

    /**
     * 去掉注释但**保留行号**（注释行留成空串）。
     *
     * <p>为什么必须去注释：本工程每一处修法都用注释解释理由，
     * 不去注释会把这些说明本身当成代码（假阳性）。
     */
    private static List<String> stripComments(String raw) {
        List<String> out = new ArrayList<String>();
        boolean inBlock = false;
        for (String rawLine : raw.split("\n", -1)) {
            String line = rawLine;
            if (inBlock) {
                int close = line.indexOf("*/");
                if (close < 0) {
                    out.add("");
                    continue;
                }
                line = line.substring(close + 2);
                inBlock = false;
            }
            int open = line.indexOf("/*");
            while (open >= 0) {
                int close = line.indexOf("*/", open + 2);
                if (close < 0) {
                    line = line.substring(0, open);
                    inBlock = true;
                    break;
                }
                line = line.substring(0, open) + line.substring(close + 2);
                open = line.indexOf("/*");
            }
            int slash = line.indexOf("//");
            if (slash >= 0) {
                line = line.substring(0, slash);
            }
            out.add(line);
        }
        return out;
    }

    /** 只留代码（给「定点钉住」那两条断言用）。 */
    private static String codeOnly(String raw) {
        return join(stripComments(raw));
    }

    private static String join(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    /** 工程根（从本类的位置往上找 {@code app} 目录）。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir"));
        for (int i = 0; i < 6 && dir != null; i++) {
            if (new File(dir, "app/src/main/java").isDirectory()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(System.getProperty("user.dir"));
    }

    /** 一个类的扫描结果。 */
    private static final class Unit {
        /** 源文件相对 {@link #SCAN_ROOT} 的路径（{@code /} 分隔）。 */
        final String fileName;
        /** 类名。 */
        final String name;
        /** 类声明体的行区间（0 起，含端点）。 */
        final int start;
        final int end;

        /** 接收者 → 「可点」它的那一行号（1 起）。 */
        final Map<String, Integer> clickable = new LinkedHashMap<String, Integer>();
        /** 接收者 → setFocusableInTouchMode 的行号（1 起）。 */
        final Map<String, Integer> touchFocus = new LinkedHashMap<String, Integer>();
        /** 接收者 → setFocusableInTouchMode 的实参原文（报错时打印）。 */
        final Map<String, String> touchArg = new LinkedHashMap<String, String>();
        /** 写了豁免标记的行号（1 起）。 */
        final List<Integer> exempt = new ArrayList<Integer>();

        Unit(String fileName, String name, int[] span) {
            this.fileName = fileName;
            this.name = name;
            this.start = span[0];
            this.end = span[1];
        }

        String where() {
            return fileName + " 的类 " + name;
        }

        /** 白名单键：路径#接收者。 */
        String key(String receiver) {
            return fileName + "#" + receiver;
        }

        /** 从白名单键里取回接收者。 */
        String receiverOfKey(String key) {
            int at = key.indexOf('#');
            return at < 0 ? key : key.substring(at + 1);
        }
    }
}
