package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>守的是什么</b>：实拍里 Dock 有两格是「一块浅色方板 + 一个几乎看不见的
 * 小方框」——读起来就是「<b>有底没图</b>」。派单要求：
 * 「空槽要么不画底，要么画出真实图标；不许出现『有底无图』的灰块」。
 *
 * <p><b>为什么判据是「实心」而不是「有轮廓」</b>：
 * 改前那一版是<b>空心的圆角细框 + 一条细底线</b>。
 * 它只提供了一圈 1px 左右的墨，缩小看就是「板上有个小框」而不是「板上有个图标」。
 * 因此本例要求占位图标<b>是实心的两块</b>（窗口体 + 底座），
 * 且<b>不再用描边那一支画笔</b>。
 *
 * <p>本例零 Android import（JVM 上没有 Canvas），
 * 里的实拍截图配套。
 */
public class AppIconPlateGlyphTest {

    private static final String PLATE =
            "app/src/main/java/com/lykeke/launcher/desktop/AppIconPlate.java";

    @Test
    public void thePlaceholderGlyphIsSolidNotAnOutline() throws IOException {
        String source = read(PLATE);
        assertTrue("占位图标必须是**实心**的（改前是空心细框，缩小看只剩「小框」）",
                source.contains("glyphFillPaint.setStyle(Paint.Style.FILL)"));
        assertTrue("占位图标必须画出实心的窗口体",
                source.contains("canvas.drawRoundRect(glyphRect, radius, radius, glyphFillPaint);"));
        assertTrue("占位图标必须画出实心的底座",
                source.contains("canvas.drawRoundRect(glyphRect, baseHeight / 2f, baseHeight / 2f, glyphFillPaint);"));
    }

    @Test
    public void thePlaceholderNoLongerUsesTheStrokePaint() throws IOException {
        String source = read(PLATE);
        int start = source.indexOf("private void drawGlyph(Canvas canvas)");
        assertTrue("找不到 drawGlyph", start > 0);
        String body = source.substring(start, start + 1400);
        assertFalse("占位图标不许再用描边那一支画笔（那正是「几乎看不见」的根因）",
                body.contains("glyphPaint.setStrokeWidth(")
                        && body.contains("canvas.drawPath(glyphPath, glyphPaint);"));
    }

    @Test
    public void theSolidGlyphStillHasItsOwnBackingPlate() throws IOException {
        String source = read(PLATE);
        assertTrue("浅色底板必须留着（第三方图标亮度不可控，板是唯一的边界保证）",
                source.contains("canvas.drawRoundRect(plateBox, radius, radius, platePaint);"));
    }

    @Test
    public void theGlyphIsBigEnoughToReadAtDockSize() throws IOException {
        String source = read(PLATE);
        assertTrue("占位图标必须够大（太小就只剩几根灰线）",
                source.contains("private static final float GLYPH_RATIO = 0.58f;"));
        assertTrue("底座条必须有厚度（太薄又变回「一条细线」）",
                source.contains("private static final float BASE_HEIGHT_RATIO = 0.12f;"));
    }

    @Test
    public void theFillPaintSharesTheSameInkTokenAsTheStroke() throws IOException {
        String source = read(PLATE);
        assertTrue("实心那一支必须与描边那一支同源（同一个令牌，不新增色值）",
                source.contains("glyphFillPaint.setColor(ContextCompat.getColor(context, R.color.app_icon_placeholder_glyph));"));
    }

    @Test
    public void alphaAndColorFilterAlsoReachTheFillPaint() throws IOException {
        String source = read(PLATE);
        assertTrue("setAlpha 必须管到实心那一支",
                source.contains("glyphFillPaint.setAlpha(alpha);"));
        assertTrue("setColorFilter 必须管到实心那一支",
                source.contains("glyphFillPaint.setColorFilter(colorFilter);"));
    }

    private static String read(String path) throws IOException {
        File direct = new File(path);
        File file = direct.isFile() ? direct : new File("..", path);
        assertTrue("找不到 " + path + "，当前目录 " + new File(".").getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
