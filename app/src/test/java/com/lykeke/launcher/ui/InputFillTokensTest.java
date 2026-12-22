package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

import com.lykeke.launcher.R;

/**
 *
 * <p>三组断言：<b>当档取哪一支</b>（日间 {@code input_day} / 夜间 {@code input}）、
 * <b>认底不再比 ConstantState</b>（那一条对 AppCompat 按钮恒为 false，
 * 于是每一枚按钮都认不出）、<b>换底要保住 padding</b>（{@code setBackground}
 * 会把视图自己的 padding 归零，界面规范.md §12B.2 第 3 条那个坑）。
 *
 * <p>JVM 上没有 {@code Drawable} / {@code Bitmap} 实体（无 Robolectric），
 * 所以「画出来的实际填充色」那一步只能真机验；这里钉住的是
 * <b>纯函数与静态源码</b>——它们是判据的骨架，错了下面那一步也救不回来。
 */
public class InputFillTokensTest {

    @Test
    public void fillFollowsTheTier() {
        assertEquals(R.drawable.input_day, InputFillTokens.fillFor(false));
        assertEquals(R.drawable.input, InputFillTokens.fillFor(true));
    }

    /**
     * 字色必须与底成对：日档浅底配深字、夜档深底配浅字。
     *
     * = <b>1.19:1</b>」——底与字只换了一半。判据落在
     * <b>「这一对在数值上必须互为反相」</b>：日档那一支必须是
     * {@code text_primary_light}（深），夜间那一支必须是 {@code fg}（浅）。
     * 谁把这两支对调，当场就红。
     */
    @Test
    public void inkIsPairedWithTheFill() {
        assertEquals(R.color.text_primary_light, InputFillTokens.inkFor(false));
        assertEquals(R.color.fg, InputFillTokens.inkFor(true));
    }

    /**
     * 底与字必须<b>同一笔</b>刷完，中间不许出现「深底 + 深字」那一瞬。
     *
     * <p><b>为什么钉死</b>：上一版把「换底」与「按角色刷字」分成两笔
     * （{@code PageTextPalette#tint} 一笔、{@code applyFill} 另一笔），
     * 两笔之间那一瞬就是半截状态——深底配深字实测 1.19:1。
     * 现在两半合到 {@link InputFillTokens#paintChrome} 一个方法里，
     * 调色板那一支必须走它，不许自己再分两笔刷。
     */
    @Test
    public void thePalettePaintsFillAndInkAsOnePair() throws IOException {
        String palette = read("app/src/main/java/com/lykeke/launcher/ui/PageTextPalette.java");
        assertTrue("调色板必须走成对刷那一支",
                palette.contains("InputFillTokens.paintChrome(view, night)"));
        assertFalse("调色板不许再走「只换底」那一支（底与字分开刷会露出 1.19:1 的半截状态）",
                palette.contains("InputFillTokens.applyFill(view, night)"));
    }

    /**
     * 「只换底」那一支必须从令牌类里消失。
     *
     * <p><b>为什么钉死</b>：留着它就多一条「只换底不换字」的路，
     * 下一个调用点很可能顺手用了它，于是又露出 1.19:1。
     * 成对刷只有 {@link InputFillTokens#paintChrome} 这一条路。
     */
    @Test
    public void theFillOnlyEntryPointIsGone() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/InputFillTokens.java");
        assertFalse("不许留「只换底不换字」那一支（会露出 1.19:1 的半截状态）",
                source.contains("applyFill"));
    }

    /**
     * 认底的判据必须落在「画出来的实际填充色」上，<b>不许</b>再比
     * {@code ConstantState}。
     *
     * <p>为什么钉死：本轮实拍里同一个判据对两种控件给出两种结果——
     * {@code Widget.AppCompat.Button}（底从样式 inflate，走 TypedArray）
     * 与 {@code Spinner}（底来自 {@code setBackgroundResource}）：
     * 前者比出来 {@code eqCs=false}，后者 {@code eqCs=true}。
     * 判据一旦退回去，按钮就会永远停在夜档那一支深底上，
     * 而字已按日档刷成深字——实拍 1.19:1。
     */
    @Test
    public void fillIsRecognisedByRenderedColourNotConstantState() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/InputFillTokens.java");
        assertTrue("认底必须比画出来的实际填充色",
                source.contains("renderedColor"));
        assertFalse("不许再比 ConstantState 认底（对 AppCompat 按钮恒为 false）",
                source.contains("ConstantState left")
                        || source.contains("left.equals(right)"));
    }

    /**
     * 换底必须保住视图自己的 padding。
     *
     * <p>{@link android.view.View#setBackground(Drawable)} 会把该视图自己的 padding
     * 重置成 drawable 的 padding，而 {@code @drawable/input} 的 padding 是 0——
     * 于是 {@code android:paddingLeft="14dp"} 那一类内边距会在换底那一刻归零
     * （界面规范.md §12B.2 第 3 条，早期迭代踩过两次）。
     */
    @Test
    public void swappingTheFillKeepsPadding() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/InputFillTokens.java");
        assertTrue("换底前必须存下 padding",
                source.contains("view.getPaddingLeft()"));
        assertTrue("换底后必须把 padding 写回去",
                source.contains("view.setPadding(left, top, right, bottom)"));
    }

    /**
     * selector 一律不许当成输入块底。
     *
     * <p>{@code fg_file_row} 的常态底就是 {@code @color/muted}——与 {@code input}
     * <b>同一个色值</b>；{@code song_row} 的按下态也是它。只比颜色的话，
     * 文件管理页那一行会被刷成浅底，焦点描边与按下态一并丢掉。
     */
    @Test
    public void selectorsAreNeverTreatedAsInputFills() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/InputFillTokens.java");
        assertTrue("selector 必须显式排除",
                source.contains("StateListDrawable"));
    }

    /**
     * 调色板那一支必须走新的认底判据，不能自己再比一遍 ConstantState。
     *
     * <p>判据散在多处就会各自漂开——那正是本轮这个缺陷的成因：
     * 「跟档的那一步没认出这是哪一块底」。
     */
    @Test
    public void paletteUsesTheSharedMatcher() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/PageTextPalette.java");
        assertTrue("调色板必须走 InputFillTokens 的认底判据",
                source.contains("InputFillTokens.paintChrome(view, night)"));
        assertFalse("调色板不许自己再比一遍 ConstantState",
                source.contains("getConstantState()"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(file(path).toPath()), Charset.forName("UTF-8"));
    }

    /** 相对仓库根的路径；Gradle 的测试工作目录是模块目录，两种都试一次。 */
    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), fromModule.isFile());
        return fromModule;
    }
}
