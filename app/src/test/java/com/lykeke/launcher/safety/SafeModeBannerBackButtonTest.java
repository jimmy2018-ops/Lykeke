package com.lykeke.launcher.safety;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <p><b>缺陷是什么</b>（早期迭代实拍）：安全模式下打开音乐页等叠加层时，
 * 安全模式横幅仍在顶部，其右侧 {@code btn_safe_mode_continue}（{@code [1196,0][1280,44]}）
 * 与桌面全局返回钮 {@code view_back_button}（{@code [1220,12][1268,60]}）交叠
 * {@code 48×32 = 1536 px²}。
 *
 * <p><b>为什么把让位写在按钮外边距而不是根容器 paddingRight</b>：
 * {@code BannerGlass#apply} 的 {@code setBackground} 会重置根视图自身 padding，
 * 而按钮自己的 {@code layout_marginEnd} / {@code layout_marginRight} 不受影响。
 */
public class SafeModeBannerBackButtonTest {

    private static final String BANNER_LAYOUT =
            "app/src/main/res/layout/view_safe_mode_banner.xml";
    private static final String[] DIMENS = {
            "app/src/main/res/values/dimens.xml",
            "app/src/main/res/values-w700dp/dimens.xml",
            "app/src/main/res/values-w900dp/dimens.xml",
    };
    private static final int ARROW_SIZE_DP = 48;
    private static final int ARROW_MARGIN_DP = 12;
    private static final int MIN_GAP_DP = 8;
    private static final int REQUIRED_CLEARANCE_DP =
            ARROW_SIZE_DP + ARROW_MARGIN_DP + MIN_GAP_DP;

    @Test
    public void safeModeContinueButtonLeavesRoomForGlobalBackArrow() throws IOException {
        String xml = read(BANNER_LAYOUT);
        assertTrue("继续启动按钮必须引用 safe_mode_banner_right_inset（marginRight）",
                xml.contains("android:layout_marginRight=\"@dimen/safe_mode_banner_right_inset\""));
        assertTrue("继续启动按钮必须引用 safe_mode_banner_right_inset（marginEnd）",
                xml.contains("android:layout_marginEnd=\"@dimen/safe_mode_banner_right_inset\""));

        int inset = insetDp();
        assertTrue("让位 " + inset + "dp 不够：需要 >= " + REQUIRED_CLEARANCE_DP
                        + "dp（返回钮 " + ARROW_SIZE_DP + "dp + 边距 " + ARROW_MARGIN_DP
                        + "dp + 最小间隙 " + MIN_GAP_DP + "dp）",
                inset >= REQUIRED_CLEARANCE_DP);
    }

    @Test
    public void theInsetExistsInEveryBucketWithTheSameValue() throws IOException {
        Integer first = null;
        for (String path : DIMENS) {
            String xml = read(path);
            Matcher matcher = Pattern.compile(
                    "<dimen name=\"safe_mode_banner_right_inset\">(\\d+)dp</dimen>").matcher(xml);
            assertTrue(path + " 缺 safe_mode_banner_right_inset", matcher.find());
            int value = Integer.parseInt(matcher.group(1));
            assertTrue(path + " 的 safe_mode_banner_right_inset=" + value + "dp 必须落在 4dp 栅格上",
                    value % 4 == 0);
            if (first == null) {
                first = value;
            } else {
                assertTrue("三档同值：" + first + "dp vs " + value + "dp",
                        first.intValue() == value);
            }
        }
    }

    private static int insetDp() throws IOException {
        Matcher matcher = Pattern.compile(
                "<dimen name=\"safe_mode_banner_right_inset\">(\\d+)dp</dimen>")
                .matcher(read(DIMENS[0]));
        assertTrue("values/dimens.xml 缺 safe_mode_banner_right_inset", matcher.find());
        return Integer.parseInt(matcher.group(1));
    }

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
