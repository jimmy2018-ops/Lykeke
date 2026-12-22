package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>不许和桌面右上角那颗自绘返回箭头抢同一块地方</b>。
 *
 * <p><b>缺陷是什么</b>（早期迭代两次实拍同款）：
 * 抽屉自带一枚「× 返回桌面」按钮，位置在 {@code [1146,18][1264,58]}；
 * 桌面那颗自绘返回钮（{@code view_back_button}）固定贴右上角
 * （48dp 见方 + 12dp 边距），位置在 {@code [1220,12][1268,60]}。
 * 两者<b>相交 44×40px</b>——「返回」两个字被那颗白色圆箭头盖掉一半，
 * 用户在抽屉里点「返回」会点到别的东西。
 *
 * <p><b>修法</b>：抽屉顶行右侧留 {@code drawer_top_row_right_inset}（56dp），
 * 让开箭头那块地方（选②「移出占位」而不是①「藏掉箭头」——
 * 抽屉之外的浮层仍要靠那颗箭头，藏掉它等于砍掉全站的返回出口）。
 *
 * <p><b>为什么用源码断言而不是截图</b>：这类缺陷的本质是
 * 「两个控件的占位算错了」，算错了必然能从版面尺寸上算出来；
 * 而实拍那一格要跑模拟器，比源码断言慢得多、也晚得多。
 */
public class DrawerBackButtonTest {

    /** 抽屉布局。 */
    private static final String DRAWER_LAYOUT =
            "app/src/main/res/layout/view_app_drawer.xml";
    /** 三档 dimens。 */
    private static final String[] DIMENS = {
            "app/src/main/res/values/dimens.xml",
            "app/src/main/res/values-w700dp/dimens.xml",
            "app/src/main/res/values-w900dp/dimens.xml",
    };
    /** 桌面返回箭头的边长（dp）：{@code desktop/BackButton#SIZE_DP}。 */
    private static final int ARROW_SIZE_DP = 48;
    /** 桌面返回箭头距右边缘的留白（dp）：{@code desktop/NavTouchHost#BUTTON_MARGIN_DP}。 */
    private static final int ARROW_MARGIN_DP = 12;
    /** 抽屉面板自身的右内缩（dp）：{@code view_app_drawer.xml} 的根 padding。 */
    private static final int PANEL_PADDING_DP = 16;
    /** 两个控件之间要的最小间隙（dp）。 */
    private static final int MIN_GAP_DP = 8;

    /** 抽屉按钮与箭头之间必须留出的净距（dp）。 */
    private static final int REQUIRED_CLEARANCE_DP =
            ARROW_SIZE_DP + ARROW_MARGIN_DP + MIN_GAP_DP;

    /**
     * 抽屉顶行必须给箭头让出足够的位置。
     *
     * <p>算式：箭头占住「屏幕右边 {@code ARROW_MARGIN_DP} + 箭头宽 {@code ARROW_SIZE_DP}」，
     * 抽屉面板内容右沿在「屏幕右边 {@code PANEL_PADDING_DP}」；
     * 两者要不相交且中间留 {@code MIN_GAP_DP}，
     * 于是顶行的右内缩必须 ≥
     * {@code ARROW_SIZE_DP + ARROW_MARGIN_DP + MIN_GAP_DP - PANEL_PADDING_DP}。
     */
    @Test
    public void drawerTopRowLeavesRoomForTheGlobalBackArrow() throws IOException {
        String xml = read(DRAWER_LAYOUT);
        Matcher matcher = Pattern.compile(
                "android:paddingRight=\"@dimen/drawer_top_row_right_inset\"").matcher(xml);
        assertTrue("抽屉顶行必须给桌面那颗返回箭头让位（paddingRight="
                        + "drawer_top_row_right_inset）",
                matcher.find());

        int inset = insetDp();
        int required = REQUIRED_CLEARANCE_DP - PANEL_PADDING_DP;
        assertTrue("让位 " + inset + "dp 不够：需要 ≥ " + required
                        + "dp（箭头 " + ARROW_SIZE_DP + "dp + 边距 " + ARROW_MARGIN_DP
                        + "dp + 间隙 " + MIN_GAP_DP + "dp − 面板内缩 " + PANEL_PADDING_DP + "dp）",
                inset >= required);
    }

    /** 三档 dimens 必须都有这一条，且三档同值（这是位置，不随屏宽缩）。 */
    @Test
    public void theInsetExistsInEveryBucketWithTheSameValue() throws IOException {
        Integer first = null;
        for (String path : DIMENS) {
            String xml = read(path);
            Matcher matcher = Pattern.compile(
                    "<dimen name=\"drawer_top_row_right_inset\">(\\d+)dp</dimen>").matcher(xml);
            assertTrue(path + " 缺 drawer_top_row_right_inset", matcher.find());
            int value = Integer.parseInt(matcher.group(1));
            assertTrue(path + " 的 drawer_top_row_right_inset=" + value
                            + "dp 必须落在 4dp 栅格上",
                    value % 4 == 0);
            if (first == null) {
                first = value;
            } else {
                assertTrue("三档同值（这是位置，不随屏宽缩）：" + first + "dp vs " + value + "dp",
                        first.intValue() == value);
            }
        }
    }

    /** 抽屉那枚按钮仍然是「返回桌面」（不许为了避让把出口删掉）。 */
    @Test
    public void theDrawerKeepsItsOwnCloseButton() throws IOException {
        String xml = read(DRAWER_LAYOUT);
        assertTrue("抽屉必须仍有 btn_drawer_close（出口不许删）",
                xml.contains("android:id=\"@+id/btn_drawer_close\""));
        assertTrue("抽屉必须仍有「返回桌面」文案", xml.contains("返回桌面"));
    }

    /** 三档 dimens 里的这一条（dp 值）。 */
    private static int insetDp() throws IOException {
        Matcher matcher = Pattern.compile(
                "<dimen name=\"drawer_top_row_right_inset\">(\\d+)dp</dimen>")
                .matcher(read(DIMENS[0]));
        assertTrue("values/dimens.xml 缺 drawer_top_row_right_inset", matcher.find());
        return Integer.parseInt(matcher.group(1));
    }

    /** 读仓库里的一个文件（相对仓库根）。 */
    private static String read(String path) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return new String(Files.readAllBytes(new File(dir, path).toPath()),
                StandardCharsets.UTF_8);
    }
}
