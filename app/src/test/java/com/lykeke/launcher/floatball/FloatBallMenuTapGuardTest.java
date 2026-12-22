package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * <hr>
 * <p><b>守的是哪一次 BUG</b>：API 19 / 1280×768 实测——点「音乐」<b>第一次只有焦点落过去</b>，
 * 界面毫无反应；点第二次才真的启动音乐。车主看到的就是「菜单点一下没反应，得点两下」。
 *
 * <p><b>根因在平台的 {@code View.onTouchEvent(ACTION_UP)}</b>：
 * <pre>
 *   if (isFocusable() &amp;&amp; isFocusableInTouchMode() &amp;&amp; !isFocused()) {
 *       focusTaken = requestFocus();
 *   }
 *   ...
 *   if (!focusTaken) { performClick(); }
 * </pre>
 * 于是点一个<b>还没获焦</b>的行时，抬起沿只被用来夺焦点、{@code performClick} 被整个跳过。
 * 焦点本来就落在第一项上（展开时 {@code requestFocus} 给了「回桌面」），
 * 所以「点第一项」能用、「点任何别的行」第一次都不执行——症状看着像「菜单一半是死的」。
 *
 * <p><b>修法</b>：在按下沿先把焦点拿到手（{@code requestFocus()}），抬起沿的
 * {@code focusTaken} 就是 false，一次点击即执行。本类钉住三件事，少一条都会复发：
 * <ol>
 *   <li>有一处「按下即夺焦点」的监听；</li>
 *   <li>它挂在每一行上（不是只挂在容器上）；</li>
 *   <li>它<b>不消费事件</b>（返回 false）——返回 true 会把按下态、点击、长按一起废掉。</li>
 * </ol>
 */
public class FloatBallMenuTapGuardTest {

    private static final String MENU_KEY =
            "app/src/main/java/com/lykeke/launcher/floatball/FloatBallMenuKey.java";

    /**
     * 每一行都必须挂上「按下即夺焦点」的监听。
     *
     * <p>{@code attach()} 是给菜单子树逐层挂监听的唯一入口；焦点修复必须挂在同一处，
     * 否则新加的行会漏掉——那正是「有的行点一次能用、有的要点两次」的来源。
     */
    @Test
    public void everyFocusableMenuRowTakesFocusOnTouchDown() throws IOException {
        String source = stripComments(read(MENU_KEY));
        int attach = source.indexOf("private static void attach(View view");
        assertTrue("找不到挂监听的唯一入口 attach()", attach > 0);
        int next = source.indexOf("private static final View.OnTouchListener", attach);
        String body = source.substring(attach, next > attach ? next : source.length());
        assertTrue("可获焦的行必须挂上「按下即夺焦点」的监听",
                body.contains("setOnTouchListener(FOCUS_ON_DOWN)"));
        assertTrue("这个监听必须真的存在", source.contains("FOCUS_ON_DOWN ="));
    }

    /**
     * 监听器必须「只看 ACTION_DOWN、只请求焦点、返回 false」。
     *
     * <p>返回 true 就等于消费掉按下——平台的按下态、点击回调、长按计时全部不再执行，
     * 症状会从「点一下不执行」变成「点哪都没反应」，比原来的 BUG 更糟。
     */
    @Test
    public void theFocusListenerNeverConsumesTheTouch() throws IOException {
        String source = stripComments(read(MENU_KEY));
        int start = source.indexOf("FOCUS_ON_DOWN =");
        assertTrue("找不到按下即夺焦点的监听", start > 0);
        int end = source.indexOf("};", start);
        String body = source.substring(start, end > start ? end : source.length());
        assertTrue("只认按下沿", body.contains("ACTION_DOWN"));
        assertTrue("按下时请求焦点", body.contains("requestFocus()"));
        assertFalse("不许消费这次触摸（返回 true 会废掉点击与长按）", body.contains("return true"));
        assertTrue("必须返回 false 让 View.onTouchEvent 照常跑", body.contains("return false"));
    }

    /**
     * 轮换菜单时这个监听不许被别人 {@code setOnTouchListener(null)} 掉。
     *
     * <p>菜单展开 / 收起会反复走 {@code attach()} 与 {@code FloatBallTouchArea.detach()}，
     * 后者摘的是<b>根视图</b>的 TouchDelegate 与根视图的监听；若哪天有人顺手把行上的
     * 监听也清掉，本 BUG 会静默复发。这里钉住「只有一处会碰行上的 OnTouchListener」。
     */
    @Test
    public void nothingElseClearsTheRowTouchListener() throws IOException {
        String service = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallService.java"));
        assertFalse("服务不许清菜单行上的 OnTouchListener（会和「按下即夺焦点」打架）",
                service.contains("setOnTouchListener(null)"));
    }

    // ---------------- 读文件 ----------------

    private static String stripComments(String source) {
        String noBlock = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return noBlock.replaceAll("(?m)//[^\\n]*", "");
    }

    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("工作目录不对，找不到 " + relative, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
