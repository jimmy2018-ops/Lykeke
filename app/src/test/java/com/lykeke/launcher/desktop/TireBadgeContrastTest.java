package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * 四种状态压在日间胶囊上分别只有 1.01 / 1.09 / 1.93 / 2.10:1——<b>四种全不合格</b>。
 * 根因不是色值错，是用法错：把给图形元素（轮框描边、色点）用的高饱和功能色
 * 直接 {@code setTextColor} 了。功能色亮度天生贴近浅底，永远压不出 4.5:1。
 *
 * <p>修复口径（项目经理裁决）：功能色降级为徽章<b>底色</b>，
 * 文字改用既有主文字令牌 {@code text_primary_light}（日间）/ {@code fg_night}（夜间）。
 * 本类把这条口径钉死，防止有人日后「顺手」把 {@code tireStatusColorRes} 塞回 setTextColor。
 *
 * <p><b>为什么不测像素</b>：JVM 上没有 View 实体（无 Robolectric），也没有真实玻璃底。
 * 真实像素与对比度由真机实测截图 + 交付文档的实测表负责；这里钉的是<b>接线</b>，
 * 接线错了后面测什么都没意义。
 */
public class TireBadgeContrastTest {

    /** 四档状态，顺序与 {@link CardStateMapper} 的档位常量一致。 */
    private static final int[] STATUSES = {
            CardStateMapper.TIRE_NORMAL,
            CardStateMapper.TIRE_WARN,
            CardStateMapper.TIRE_DANGER,
            CardStateMapper.TIRE_OFFLINE,
    };

    /** 四档状态名，报错时读得懂。 */
    private static final String[] STATUS_NAMES = {"NORMAL", "WARN", "DANGER", "OFFLINE"};

    // ------------------------------------------------------------ 徽章底色与功能色成对

    @Test
    public void everyStatusHasItsOwnBadgeBackground() {
        int[] seen = new int[STATUSES.length];
        for (int i = 0; i < STATUSES.length; i++) {
            seen[i] = CardStateMapper.tireStatusBadgeRes(STATUSES[i]);
        }
        for (int i = 0; i < seen.length; i++) {
            for (int j = i + 1; j < seen.length; j++) {
                assertFalse("第 " + STATUS_NAMES[i] + " 与 " + STATUS_NAMES[j]
                        + " 共用了同一枚徽章底令牌，四态就分不出来了", seen[i] == seen[j]);
            }
        }
    }

    @Test
    public void badgeBackgroundIsNotTheForegroundColour() {
        for (int status : STATUSES) {
            int badge = CardStateMapper.tireStatusBadgeRes(status);
            int foreground = CardStateMapper.tireStatusColorRes(status);
            assertFalse("功能色本体不许当徽章底（那是描边色）；徽章底必须是它的淡底令牌",
                    badge == foreground);
        }
    }

    @Test
    public void everyStatusMapsToItsOwnFunctionalColour() {
        int[] seen = new int[STATUSES.length];
        for (int i = 0; i < STATUSES.length; i++) {
            seen[i] = CardStateMapper.tireStatusColorRes(STATUSES[i]);
        }
        for (int i = 0; i < seen.length; i++) {
            for (int j = i + 1; j < seen.length; j++) {
                assertFalse("功能色重值会让轮框描边认不出档位 0x"
                        + Integer.toHexString(seen[i]), seen[i] == seen[j]);
            }
        }
    }

    @Test
    public void outOfRangeStatusFallsBackToOfflineTokens() {
        assertEquals(R.color.tire_status_offline, CardStateMapper.tireStatusColorRes(-7));
        assertEquals(R.color.badge_bg_tire_offline, CardStateMapper.tireStatusBadgeRes(-7));
        assertEquals(R.color.tire_status_offline, CardStateMapper.tireStatusColorRes(99));
        assertEquals(R.color.badge_bg_tire_offline, CardStateMapper.tireStatusBadgeRes(99));
    }

    // ------------------------------------------------------------ 接线：不许退回旧写法

    @Test
    public void badgeTextUsesThePrimaryTextTokensNotTheFunctionalColour() throws IOException {
        String view = read("app/src/main/java/com/lykeke/launcher/desktop/TireCardView.java");
        assertTrue("徽章字色必须走既有主文字令牌（日间 text_primary_light / 夜间 fg_night）",
                view.contains("day ? R.color.text_primary_light : R.color.fg_night"));
        assertTrue("徽章底必须按状态取 badge_bg_tire_*",
                view.contains("CardStateMapper.tireStatusBadgeRes(status)"));
        assertFalse("**不许**再把功能色当文字前景色——这正是早期迭代那个 3.23:1 的根因",
                view.contains("setTextColor(CardStateMapper.tireStatusColorRes"));
        assertFalse("旧 API 已删除，不许回潮",
                view.contains("tireStatusColor(summary)"));
    }

    @Test
    public void tireTopViewStillUsesTheFunctionalColourForStrokes() throws IOException {
        String top = read("app/src/main/java/com/lykeke/launcher/desktop/TireTopView.java");
        assertTrue("轮框描边与离线数字仍用功能色本体（那里不压胶囊，没有可读性问题）",
                top.contains("getResources().getColor(CardStateMapper.tireStatusColorRes(status))"));
    }

    // ------------------------------------------------------------ 工具

    private static String read(String path) throws IOException {
        File direct = new File(path);
        File file = direct.isFile() ? direct : new File("..", path);
        assertTrue("找不到 " + path + "，当前目录 " + new File(".").getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
