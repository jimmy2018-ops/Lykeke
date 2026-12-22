package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>纯 JVM，只读源码文本——它守的是「判据写好了但没人画」这一类漏接：
 * <ol>
 *   <li>布局里必须有那一行与那枚按钮，且默认隐藏（写了默认文案就会在拿不到状态时露假话）；</li>
 *   <li>那一行必须真的被 {@code PageEntries} 在工具箱页接上；</li>
 *   <li>宿主 {@code onResume} 必须重画一次——授权在系统设置里改，本进程收不到回调；</li>
 *   <li>文案资源必须真的存在，且不许出现「一定能开」这类承诺。</li>
 * </ol>
 */
public class OverlayPermissionRowWiringTest {

    private static final String LAYOUT = "app/src/main/res/layout/activity_main.xml";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String ROW =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayPermissionRow.java";
    private static final String TILE_BINDER =
            "app/src/main/java/com/lykeke/launcher/floatball/FloatBallTileBinder.java";
    private static final String ENTRIES =
            "app/src/main/java/com/lykeke/launcher/PageEntries.java";
    private static final String MAIN =
            "app/src/main/java/com/lykeke/launcher/MainActivity.java";

    private static String read(String relativePath) throws IOException {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    @Test
    public void layoutHasTheRowButNoSecondGrantButton() throws IOException {
        String layout = read(LAYOUT);
        assertTrue("状态行必须在布局里",
                layout.contains("android:id=\"@+id/tvOverlayPermissionState\""));
        assertTrue("同一格里不许再挂第二枚「去授权」：未授权时下方那枚本来就是它",
                !layout.contains("android:id=\"@+id/btnOverlayPermission\""));
        String buttonTag = openTagOf(layout, "btnFloatBall");
        assertTrue("唯一的动作按钮必须复用既有控件样式", 
                buttonTag.contains("style=\"@style/Button.Small\""));
    }

    /**
     * 状态行不许写死默认文案：写了就会在「拿不到状态」时先露一句假话出来。
     * 判据是它必须与上一行同一档样式（复用，不新造控件）。
     */
    @Test
    public void stateRowCarriesNoDefaultTextAndReusesTheExistingStyle() throws IOException {
        String layout = read(LAYOUT);
        String openTag = openTagOf(layout, "tvOverlayPermissionState");
        assertTrue("这一行不许自带文案（默认文案会在拿不到状态时露假话）",
                !openTag.contains("android:text="));
        assertTrue("必须复用弱文字色，不自己定配色",
                openTag.contains("android:textColor=\"@color/muted_fg\""));
        assertTrue("必须复用既有字号令牌，不写死 sp",
                openTag.contains("android:textSize=\"@dimen/text_card_body\""));
    }

    /**
     * 取「带这个 id 的那个标签」的完整开标签文本。
     *
     * <p>从 id 所在位置<b>往前</b>找最近的 {@code <} 定标签头，再往后找那个标签自己的
     * {@code >}——不能简单找第一个 {@code /}，因为 id 值里的 {@code @+id/} 就带一个斜杠。
     */
    private static String openTagOf(String layout, String id) {
        int idAt = layout.indexOf("android:id=\"@+id/" + id + "\"");
        assertTrue("布局里没有 " + id, idAt > 0);
        int tagStart = layout.lastIndexOf('<', idAt);
        int tagEnd = layout.indexOf('>', idAt);
        assertTrue("标签没闭合: " + id, tagStart >= 0 && tagEnd > tagStart);
        return layout.substring(tagStart, tagEnd + 1);
    }

    /** 工具箱页必须真的把那一行接上，否则判据写好了却没人画。 */
    @Test
    public void toolboxPageAttachesTheRow() throws IOException {
        String entries = read(ENTRIES);
        assertTrue("PageEntries 必须挂上这一行",
                entries.contains("OverlayPermissionRow.attach("));
        assertTrue("import 也要在", entries.contains(
                "import com.lykeke.launcher.floatball.OverlayPermissionRow;"));
        assertTrue("悬浮球那一格原来的接线不许被顶掉",
                entries.contains("FloatBallTileBinder.attach("));
    }

    /** 授权是在系统设置里改的，本进程收不到回调——回到页面必须重画一次。 */
    @Test
    public void hostRedrawsOnResumeAndOnDayNightSwitch() throws IOException {
        String main = read(MAIN);
        int onResume = main.indexOf("protected void onResume()");
        assertTrue(onResume > 0);
        assertTrue("onResume 里必须重判一次（不缓存授权结论）",
                main.substring(onResume).contains("OverlayPermissionRow.attach(this)"));
        int dayNight = main.indexOf("ToolboxWiring.applyDayNight");
        assertTrue(dayNight > 0);
        assertTrue("切档回调里也要重上一次色，否则夜间浅字会留在浅底上",
                main.substring(dayNight).contains("OverlayPermissionRow.attach(this)"));
    }

    /**
     * 文字色必须跟档：{@code muted_fg} / {@code warn} 是深底浅字那一套，
     */
    @Test
    public void textColourFollowsDayNight() throws IOException {
        String row = read(ROW);
        assertTrue("必须按当档取令牌", row.contains("PageNightMode.isNight()"));
        assertTrue("日间弱文字要用浅底那一支", row.contains("R.color.text_muted_light"));
        assertTrue("日间告警色要用浅底那一支", row.contains("R.color.warn_day"));
        assertTrue("不许把夜间令牌写死（那正是实测读不出来的那一版）",
                !row.contains("? R.color.warn : R.color.muted_fg"));
    }

    /** 那一行只认 domain 的三档判据，不自己在 UI 侧判版本。 */
    @Test
    public void rowDelegatesJudgementToDomain() throws IOException {
        String row = read(ROW);
        assertTrue(row.contains("OverlayPermission.stateOf("));
        assertTrue(row.contains("OverlayPermissionState.stateLabelRes("));
        assertTrue("UI 侧不许自己判版本（裁决见 项目约定.md 第 152 条）",
                !row.contains("Build.VERSION.SDK_INT"));
        assertTrue("UI 侧不许自己写 ACTION_MANAGE_OVERLAY_PERMISSION",
                !row.contains("ACTION_MANAGE_OVERLAY_PERMISSION"));
        assertTrue("那一行不自己开按钮（动作只有一处，见 FloatBallTileBinder）",
                !row.contains("Button"));
    }

    /**
     * 「去授权」的动作必须走三级降级，不是只认真专页。
     *
     * 而不是弹一句「你自己去设置里翻」。两个类都得走这一条。
     */
    @Test
    public void grantActionUsesTheThreeLevelFallback() throws IOException {
        String binder = read(TILE_BINDER);
        assertTrue("那一格的去授权要走三级降级",
                binder.contains("OverlayPermission.openGrantTarget("));
        assertTrue(binder.contains("OverlayPermission.grantTargetOf("));
    }

    /** 三档文案都必须真的定义了，且不许出现「一定可以」这类承诺。 */
    @Test
    public void everyStateTextExistsAndPromisesNothing() throws IOException {
        String strings = read(STRINGS);
        String[] names = {
                "overlay_state_granted", "overlay_state_denied",
                "overlay_state_denied_manual", "overlay_state_unknown"
        };
        for (String name : names) {
            assertTrue("缺文案资源 " + name, strings.contains("name=\"" + name + "\""));
        }
        String unknown = stringOf(strings, "overlay_state_unknown");
        assertTrue("拿不到状态那句必须照实写「无法判定」",
                unknown.contains("无法判定"));
        String denied = stringOf(strings, "overlay_state_denied");
        assertTrue("未授权那句要给一条路", denied.contains("去授权") || denied.contains("手动"));
        for (String name : names) {
            String value = stringOf(strings, name);
            assertTrue(name + " 不许承诺「一定能开」: " + value,
                    !value.contains("即可正常使用") && !value.contains("一定能")
                            && !value.contains("保证"));
        }
        assertNotEquals("「已授权」与「未授权」不能是同一句",
                stringOf(strings, "overlay_state_granted"), denied);
    }

    private static String stringOf(String strings, String name) {
        String open = "<string name=\"" + name + "\">";
        int start = strings.indexOf(open);
        assertTrue("缺文案资源 " + name, start >= 0);
        int end = strings.indexOf("</string>", start);
        return strings.substring(start + open.length(), end);
    }
}
