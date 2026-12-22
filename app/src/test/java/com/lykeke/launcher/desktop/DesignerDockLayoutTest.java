package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * <hr>
 * 真因不是「没挂监听」——监听一直都在、按钮一直可点。真因是<b>布局参数类型错了</b>：
 * 这两个视图都是 {@code LinearLayout} 子类，构造 {@code new LayoutParams(...)} 解析到的是
 * {@code LinearLayout.LayoutParams}；挂进 {@code FrameLayout} 覆盖层时，转换过程把
 * {@code gravity} 与 {@code bottomMargin} 丢掉，本该贴底居中的按钮全跑到屏幕左上角。
 *
 * 那条「贴底居中 + 让开工具条」的落位本身就是错的：一块贴底、宽 {@code WRAP_CONTENT}、
 * 高被夹到 62% 屏高的纵向清单，在车机上看起来就是「半屏的另一个设置页」。
 * 参考形态是 <b>320dp 宽的小弹层 + 图标网格</b>，
 * 本工程改成同一形态（只学形态，不抄任何资源）。
 *
 * <p>所以本类守的东西换成三件事：<b>落位必须仍是 {@code FrameLayout.LayoutParams}（类型陷阱还在）、
 * 必须是居中而不是贴底、必须窄而不是铺满</b>。这类「看着有、实际点不到 / 看着像全屏设置页」
 * 的缺陷靠截图很容易漏判，因此钉成源码断言。
 */
public class DesignerDockLayoutTest {

    private static final String TOOLBAR =
            "app/src/main/java/com/lykeke/launcher/desktop/DesignerToolbar.java";
    private static final String PICKER =
            "app/src/main/java/com/lykeke/launcher/desktop/DesignerPickerPanel.java";

    /** 剥掉注释，只留可执行代码（注释里会写「不许 new LinearLayout.LayoutParams」，别误报）。 */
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

    private static String read(String path) throws IOException {
        // 测试工作目录可能是模块目录也可能被改过：沿父链找 settings.gradle 所在的仓库根
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return new String(Files.readAllBytes(new File(dir, path).toPath()),
                StandardCharsets.UTF_8);
    }

    /**
     * 工具条落位必须用 {@code FrameLayout.LayoutParams}，且贴底让开提示条。
     *
     * <p>工具条<b>没有</b>改成弹层：它是编辑态常驻的三个按钮，与选择弹层不是一回事，
     */
    @Test
    public void toolbarUsesFrameLayoutParams() throws IOException {
        String code = stripComments(read(TOOLBAR));
        assertTrue("工具条落位必须显式 new FrameLayout.LayoutParams",
                code.contains("new FrameLayout.LayoutParams("));
        assertTrue("必须显式写 gravity（贴底居中）", code.contains("Gravity.BOTTOM"));
        assertTrue("必须显式写 bottomMargin", code.contains("bottomMargin"));
    }

    /**
     * 选择弹层落位同样必须用 {@code FrameLayout.LayoutParams}，且必须<b>居中</b>。
     *
     * 高度吃到 62% 屏高的面板，看起来就是另一页设置。改成居中 + 固定宽之后，
     * 四周留出桌面，用户一眼能看出「这是个弹层」。
     */
    @Test
    public void pickerUsesFrameLayoutParamsAndIsCentered() throws IOException {
        String code = stripComments(read(PICKER));
        assertTrue("选择弹层落位必须显式 new FrameLayout.LayoutParams",
                code.contains("new FrameLayout.LayoutParams("));
        assertTrue("必须显式写 gravity（居中）", code.contains("Gravity.CENTER"));
        assertTrue("不许再贴底", !code.contains("Gravity.BOTTOM"));
    }

    /**
     * 宽度必须窄：派单要求 ~320dp，上限不许放开到「差不多整屏」。
     *
     * <p>实测机型逻辑宽 640dp（1280×768@320dpi），320dp 正好半屏；如果把
     * {@code PANEL_WIDTH_DP} 调到 480 以上，「不是全铺」这条就名存实亡了。
     */
    @Test
    public void pickerIsNarrowNotFullWidth() throws IOException {
        String code = stripComments(read(PICKER));
        int width = intConstant(code, "PANEL_WIDTH_DP");
        assertTrue("弹层宽度该在 280~360dp 之间（派单 ~320dp），实际 " + width,
                width >= 280 && width <= 360);
    }

    /**
     * 选择器必须是图标网格，不许退回「一行一行的文字清单」。
     *
     * <p>三件事一起钉：用 {@code GridLayout}、每行 3~4 列、每格图标不小于 48dp。
     * 少任何一条，用户又要「反复看是不是隐藏还是显示的」。
     */
    @Test
    public void pickerIsAnIconGrid() throws IOException {
        String code = stripComments(read(PICKER));
        assertTrue("必须是网格（GridLayout）", code.contains("new GridLayout("));
        int columns = intConstant(code, "COLUMNS_PER_ROW");
        assertTrue("每行 3~4 列，实际 " + columns, columns >= 3 && columns <= 4);
        int icon = intConstant(code, "ICON_SIZE_DP");
        assertTrue("图标不小于 48dp，实际 " + icon, icon >= 48);
        assertTrue("必须遍历全部磁贴（不许 Math.min 截断）",
                code.contains("for (int i = 0; i < tiles.size(); i++)"));
        assertTrue("不许再出现行数上限常量", !code.contains("MAX_ROWS"));
    }

    /**
     * 「已加 / 未加」必须靠<b>视觉</b>区分（✓ + 半透明），不再靠「已加 / 未加」两个汉字。
     *
     * <p>这正是用户那句话的要害：他要「用自己想要的小组件」，不想读文字判断。
     */
    @Test
    public void addedAndMissingAreDistinguishedVisually() throws IOException {
        String code = stripComments(read(PICKER));
        assertTrue("已加要打勾", code.contains("designer_picker_check"));
        assertTrue("未加要半透明", code.contains("NOT_ADDED_ALPHA"));
        assertTrue("判定必须只读配置层的 visible()", code.contains("tile.visible()"));
        assertTrue("不许再拼「名字 · 已加」这种文字标记",
                !code.contains("designer_picker_added"));
    }

    /** 标题必须写明「选择小组件（点一下加/取消）」，resource 里就要有这一句。 */
    @Test
    public void pickerTitleStatesTheInteraction() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue("缺 designer_picker_title",
                strings.contains("name=\"designer_picker_title\""));
        assertTrue("标题必须说清「点一下加/取消」", strings.contains("点一下加/取消"));
        String code = stripComments(read(PICKER));
        assertTrue("标题栏必须真的用这条文案", code.contains("R.string.designer_picker_title"));
    }

    /**
     * 高度仍要夹进屏内：格子多了靠滚，不压小图标、不撑破屏幕。
     *
     * <p>上限 80%（派单写明「最大不超过屏高 80%」），且滚动的必须是<b>网格那一块</b>，
     * 不是整个弹层——标题栏跟着内容一起滚走就再也看不见「怎么关」了。
     */
    @Test
    public void gridIsScrollableWithinEightyPercentOfTheScreen() throws IOException {
        String code = stripComments(read(PICKER));
        assertTrue("网格必须有滚动容器", code.contains("new ScrollView("));
        assertTrue("必须有夹高度的入口", code.contains("applyMaxHeight"));
        // 高度自适应：内容放得下就用内容高（WRAP_CONTENT），放不下才顶到上限再滚。
        // 只写死上限会让 8 块磁贴的弹层下面留一大片空黑，看着还是「铺满的设置页」。
        assertTrue("放得下时必须用内容高（高度自适应）",
                code.contains("ViewGroup.LayoutParams.WRAP_CONTENT : max"));
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("float\\s+MAX_SCREEN_FRACTION\\s*=\\s*([0-9.]+)f").matcher(code);
        assertTrue("源码里找不到 MAX_SCREEN_FRACTION", m.find());
        float fraction = Float.parseFloat(m.group(1));
        assertTrue("弹层最高不得超过屏高 80%", fraction <= 0.8f);
        assertTrue("也不该小到只露一格", fraction > 0.4f);
        int cell = intConstant(code, "CELL_HEIGHT_DP");
        assertTrue("格子高度要放得下 48dp 以上的图标 + 一行名称", cell >= 72);
    }

    /** 从源码里取一个 {@code int NAME = 数字;} 常量。 */
    private static int intConstant(String code, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("int\\s+" + name + "\\s*=\\s*(\\d+)").matcher(code);
        assertTrue("源码里找不到 " + name, m.find());
        return Integer.parseInt(m.group(1));
    }

    /** 工具条三个按钮都在（加 / 移除 / 调大小），且都挂了点击监听。 */
    @Test
    public void toolbarHasAllThreeButtonsWithClickListeners() throws IOException {
        String code = stripComments(read(TOOLBAR));
        assertTrue("缺少「添加」", code.contains("R.string.designer_toolbar_add"));
        assertTrue("缺少「移除」", code.contains("R.string.designer_toolbar_remove"));
        assertTrue("缺少「调大小」", code.contains("R.string.designer_toolbar_resize"));
        // 三个 setOnClickListener：触摸路径就是它们
        int clicks = code.split("setOnClickListener", -1).length - 1;
        assertEquals("三个按钮都要挂点击监听（触摸路径）", 3, clicks);
        assertTrue("按钮必须 clickable（否则触摸到不了监听）", code.contains("setClickable(true)"));
        assertTrue("按钮必须 focusable（方向键路径照旧）", code.contains("setFocusable(true)"));
    }
}
