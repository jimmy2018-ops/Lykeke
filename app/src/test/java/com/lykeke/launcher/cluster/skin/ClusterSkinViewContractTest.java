package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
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
 * View 层性能 / 生命周期 / API 19 / 配色与纯逻辑分层契约的源码结构断言。
 *
 * <p>为什么用源码断言：JVM 单测里 {@code Canvas.drawText}、{@code Paint.measureText}、
 * {@code View.onDraw} 都是桩实现（returnDefaultValues），跑不出真 Canvas 调用，
 * 但「{@code draw*} 方法体里有没有 {@code new}」「有没有偷调 {@code setLayerType}」
 * 「纯状态/几何类有没有 import android.*」是静态代码结构，必须靠机器守住。
 */
public class ClusterSkinViewContractTest {

    private static final String SKIN_DIR = "app/src/main/java/com/lykeke/launcher/cluster/skin/";
    private static final String[] MAIN_FILES = {
        "ClusterSkinState.java", "ClusterSkinGeometry.java", "ClusterSkinText.java",
        "ClusterSkinRenderer.java", "ClusterSkinView.java", "ClusterSkinBacking.java"
    };
    private static final String[] PURE_FILES = {
        "ClusterSkinState.java", "ClusterSkinGeometry.java", "ClusterSkinText.java", "ClusterSkinBacking.java"
    };

    @Test
    public void pureStateGeometryAndTextHaveZeroAndroidDependencies() throws IOException {
        for (String f : PURE_FILES) {
            String code = stripComments(readMain(f));
            assertFalse(f + " 不得 import android.*", code.contains("import android."));
            assertFalse(f + " 不得触碰 Android graphics", code.contains("android.graphics"));
            assertFalse(f + " 不得触碰 Resources / Context", code.contains("android.content"));
            assertFalse(f + " 不得读写 SharedPreferences / 文件", code.contains("SharedPreferences"));
        }
    }

    @Test
    public void viewAndRendererNeverUseHardwareLayerOrAnimatorViewOrColorRes() throws IOException {
        String combined = stripComments(readMain("ClusterSkinView.java"))
                + "\n" + stripComments(readMain("ClusterSkinRenderer.java"));
        assertFalse(combined.contains("setLayerType("));
        assertFalse(combined.contains("LAYER_TYPE_HARDWARE"));
        assertFalse(combined.contains("ViewPropertyAnimator"));
        assertFalse(combined.contains(".animate("));
        assertFalse(combined.contains("setBackgroundColor("));
        assertFalse(combined.contains("SurfaceView"));
        assertFalse(combined.contains("TextUtils"));
        assertFalse(combined.contains("R.color."));
        assertFalse(combined.contains("getColor("));
        assertFalse(combined.contains("SharedPreferences"));
    }

    @Test
    public void onDrawAndEveryDrawHelperAllocateNoObjectsAndConcatenateNoStrings() throws IOException {
        for (String file : new String[]{"ClusterSkinView.java", "ClusterSkinRenderer.java"}) {
            String code = stripComments(readMain(file));
            List<String> methods = methodBodies(code, Pattern.compile(
                    "(?:public\\s+|protected\\s+|private\\s+)?(?:static\\s+)?[\\w\\[\\]]+\\s+(onDraw|draw\\w*)\\s*\\([^)]*\\)\\s*\\{"));
            assertTrue(file + " 至少要有 onDraw 或 draw* 方法", !methods.isEmpty());
            for (int i = 0; i < methods.size(); i++) {
                String body = methods.get(i);
                assertFalse(file + " 的 draw 方法第 " + i + " 个里出现 new: " + snippet(body),
                        body.contains("new "));
                assertFalse(file + " 的 draw 方法里出现字符串拼接: " + snippet(body),
                        STRING_CONCAT.matcher(body).find());
            }
        }
    }

    @Test
    public void drawArcAndDrawRoundRectAlwaysUsePreallocatedRectFOverloads() throws IOException {
        String renderer = stripComments(readMain("ClusterSkinRenderer.java"));
        int arcCalls = countOccurrences(renderer, "drawArc(");
        int roundRectCalls = countOccurrences(renderer, "drawRoundRect(");
        assertTrue(arcCalls >= 2);
        assertTrue(roundRectCalls >= 3);
        assertEquals(arcCalls, countOccurrences(renderer, "drawArc(ringRect,"));
        assertEquals(roundRectCalls, countOccurrences(renderer, "drawRoundRect(workRect,"));
    }

    @Test
    public void publicApiAndLifecycleCancelMatchContract() throws IOException {
        String view = stripComments(readMain("ClusterSkinView.java"));
        assertTrue(view.contains("extends View"));
        assertTrue(view.contains("public ClusterSkinView(Context context)"));
        assertTrue(view.contains("public ClusterSkinView(Context context, AttributeSet attrs)"));
        assertTrue(view.contains("public ClusterSkinView(Context context, AttributeSet attrs, int defStyleAttr)"));
        assertTrue(view.contains("public void render(ClusterSkinState next)"));
        assertTrue(view.contains("public void setDayMode(boolean dayMode)"));
        assertTrue(view.contains("public ClusterSkinState getState()"));
        assertTrue(view.contains("renderer = new ClusterSkinRenderer(context.getResources())"));
    }

    @Test
    public void detachCancelsAnimationBeforeCancellingAnimatorAndReleasesBitmap() throws IOException {
        String view = stripComments(readMain("ClusterSkinView.java"));
        String detach = singleMethodBody(view, "protected void onDetachedFromWindow()");
        assertTrue(detach.contains("cancelRunningAnimation()"));
        assertTrue(detach.indexOf("cancelRunningAnimation()") < detach.indexOf("super.onDetachedFromWindow()"));
        assertTrue(detach.contains("renderer.release()"));

        String cancel = singleMethodBody(view, "private void cancelRunningAnimation()");
        int removeListeners = cancel.indexOf("removeAllListeners()");
        int cancelCall = cancel.indexOf("animator.cancel()");
        assertTrue(removeListeners >= 0 && cancelCall > removeListeners);

        String measure = singleMethodBody(view, "protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec)");
        assertFalse(measure.contains("requestLayout"));
    }

    @Test
    public void animationContractIs120msLinearValueAnimatorAndOneElementAtATime() throws IOException {
        String view = stripComments(readMain("ClusterSkinView.java"));
        assertTrue(view.contains("ValueAnimator"));
        assertTrue(view.contains("LinearInterpolator"));
        assertTrue(view.contains("ANIM_DURATION_MS = 120L"));
        assertFalse(view.contains("AccelerateDecelerateInterpolator"));

        String render = singleMethodBody(view, "public void render(ClusterSkinState next)");
        assertTrue(render.contains("s.isParked()"));
        assertTrue(render.contains("newMask != oldMask"));
        assertTrue(render.contains("invalidate()"));

        String applyChange = singleMethodBody(view, "private void applyCardChangeTransition("
                + "int oldMask, int newMask, float targetProgress)");
        assertFalse("卡片淡入与弧线过渡不能同时跑", applyChange.contains("startArcTransition("));
        assertTrue(applyChange.contains("startTransition(ANIM_FADE, 0f, 1f, appearing)"));
    }

    @Test
    public void tickCacheInvalidatesOnlyOnSizeScaleOrDayModeAndRecyclesOldBitmap() throws IOException {
        String renderer = stripComments(readMain("ClusterSkinRenderer.java"));
        String ensure = singleMethodBody(renderer, "private void ensureTickCache(int viewW, int viewH, float scale)");
        assertTrue(ensure.contains("viewW == tickViewW"));
        assertTrue(ensure.contains("viewH == tickViewH"));
        assertTrue(ensure.contains("Float.compare(scale, tickScale) == 0"));
        assertTrue(ensure.contains("dayMode == tickDayMode"));

        String rebuild = singleMethodBody(renderer,
                "private void rebuildTickCache(int viewW, int viewH, float scale)");
        assertTrue(rebuild.contains("old.recycle()"));
        assertTrue(rebuild.contains("Bitmap.createBitmap("));

        String centerRing = singleMethodBody(renderer,
                "private void drawCenterRing(Canvas canvas, ClusterSkinState state, float fraction, float scale)");
        assertFalse("车速变化绝不触发 Bitmap 重建", centerRing.contains("rebuildTickCache("));
        assertTrue(centerRing.contains("drawBitmap(tickBitmap"));
    }

    @Test
    public void glassUsesMainForLeftNavForRightAndPaletteRolesViaResources() throws IOException {
        String renderer = stripComments(readMain("ClusterSkinRenderer.java"));
        assertTrue(renderer.contains("GlassArea.fillColorWithAlpha(resources, GlassArea.MAIN, mode)"));
        assertTrue(renderer.contains("GlassArea.fillColorWithAlpha(resources, GlassArea.NAV, mode)"));
        assertTrue(renderer.contains("GlassArea.edgeColor(resources, GlassArea.MAIN, mode)"));
        assertTrue(renderer.contains("GlassArea.edgeColor(resources, GlassArea.NAV, mode)"));
        assertTrue(renderer.contains("SoftGlassScheme.color(resources, role, mode)"));
        assertTrue(renderer.contains("int mode = dayMode ? 0 : 1"));
    }

    @Test
    public void fontSizesComeFromDesignConstantsNotSmallBucketDimensAndStringsAreNonChinese() throws IOException {
        for (String f : MAIN_FILES) {
            String raw = readMain(f);
            String code = stripComments(raw);
            assertFalse(f + " 不得读 values/ 小桶 dimen 字号", code.contains("R.dimen."));
            Matcher m = STRING_LITERAL.matcher(raw);
            while (m.find()) {
                String literal = m.group(1);
                assertFalse(f + " 代码里不得出现中文字符串字面量: " + literal, containsHan(literal));
            }
        }
    }

    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern STRING_CONCAT = Pattern.compile("\"\\s*\\+|\\+\\s*\"");
    private static final Pattern METHOD_HEAD = Pattern.compile(
            "(?:public\\s+|protected\\s+|private\\s+)?(?:static\\s+)?[\\w\\[\\]<>,.?]+\\s+(\\w+)\\s*\\(([^)]*)\\)\\s*\\{");

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File("F:/chaijie/lynkco-tool/lynkco-android");
    }

    private static String readMain(String name) throws IOException {
        File file = new File(repoRoot(), SKIN_DIR + name);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** 去注释并保留字符串字面量（结构断言只看真代码，不数注释里的字面词）。 */
    private static String stripComments(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        while (i < src.length()) {
            char c = src.charAt(i);
            if (c == '"') {
                i = copyStringLiteral(src, i, out);
            } else if (c == '/' && i + 1 < src.length() && src.charAt(i + 1) == '/') {
                while (i < src.length() && src.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < src.length() && src.charAt(i + 1) == '*') {
                int end = src.indexOf("*/", i + 2);
                i = end < 0 ? src.length() : end + 2;
                out.append(' ');
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static int copyStringLiteral(String src, int start, StringBuilder out) {
        out.append('"');
        int i = start + 1;
        while (i < src.length()) {
            char c = src.charAt(i);
            out.append(c);
            i++;
            if (c == '\\' && i < src.length()) {
                out.append(src.charAt(i));
                i++;
            } else if (c == '"') {
                break;
            }
        }
        return i;
    }

    /** 抓出所有名字匹配指定 Pattern 的方法体（不含方法签名行）。 */
    private static List<String> methodBodies(String code, Pattern namePattern) {
        List<String> list = new ArrayList<>();
        Matcher m = METHOD_HEAD.matcher(code);
        while (m.find()) {
            String header = m.group(0);
            Matcher hm = namePattern.matcher(header);
            if (hm.matches()) {
                list.add(extractBraced(code, m.end() - 1));
            }
        }
        return list;
    }

    @Test
    public void arrowLogicalPixelBoundsMatchOriginalProportionsAndPosition() {
        float[] out = new float[4];
        float laneSize = ClusterSkinGeometry.LANE_ARROW_SIZE;
        ClusterSkinRenderer.arrowBounds(ClusterSkinRenderer.LANE_ARROW_UNIT, laneSize,
                120f, 240f, out);
        assertEquals(0.60f * laneSize, out[2] - out[0], 0.001f);
        assertEquals(0.90f * laneSize, out[3] - out[1], 0.001f);
        assertEquals(120f - 0.30f * laneSize, out[0], 0.001f);
        assertEquals(240f - 0.46f * laneSize, out[1], 0.001f);
        assertEquals(120f + 0.30f * laneSize, out[2], 0.001f);
        assertEquals(240f + 0.44f * laneSize, out[3], 0.001f);
        assertTrue("车道格箭头外框必须是真实逻辑像素尺寸而非亚像素单位框",
                (out[2] - out[0]) > 20f && (out[3] - out[1]) > 30f);
        assertArrowBounds(ClusterSkinRenderer.NAV_ARROW_UNIT,
                ClusterSkinGeometry.FALLBACK_ARROW_SIZE, 360f, 330f, out);
        assertArrowBounds(ClusterSkinRenderer.NAV_ARROW_UNIT,
                ClusterSkinGeometry.NAV_ARROW_SIZE, 1580f, 180f, out);
    }

    private static void assertArrowBounds(float[] unit, float size, float cx, float cy, float[] out) {
        ClusterSkinRenderer.arrowBounds(unit, size, cx, cy, out);
        float w = out[2] - out[0];
        float h = out[3] - out[1];
        assertEquals(0.72f * size, w, 0.001f);
        assertEquals(0.88f * size, h, 0.001f);
        assertTrue("兜底大箭头/导航卡箭头外框宽与高都须远大于 1px，实测 " + w + "x" + h,
                w > 20f && h > 20f);
        assertEquals(cx - 0.36f * size, out[0], 0.001f);
        assertEquals(cx + 0.36f * size, out[2], 0.001f);
        assertEquals(cy - 0.48f * size, out[1], 0.001f);
        assertEquals(cy + 0.40f * size, out[3], 0.001f);
    }

    @Test
    public void drawArrowBuildsPixelSizedPathWithoutMatrixScalingOrAllocation() throws IOException {
        String renderer = stripComments(readMain("ClusterSkinRenderer.java"));
        String drawArrow = singleMethodBody(renderer,
                "private void drawArrow(Canvas canvas, float[] unitXY");
        assertFalse("drawArrow 不得再用 canvas.scale(size,size) 放大亚像素 Path",
                drawArrow.contains(".scale("));
        assertFalse(drawArrow.contains("new "));
        assertTrue(drawArrow.contains("buildArrowPath(unitXY, size, cx, cy, workArrowPath)"));
        assertTrue(drawArrow.contains("canvas.drawPath(workArrowPath, fillPaint)"));

        String build = singleMethodBody(renderer,
                "static void buildArrowPath(float[] unitXY, float size, float cx, float cy, Path out)");
        assertTrue("复用预分配 workArrowPath，每次先 reset 清空旧顶点", build.contains("out.reset()"));
        assertTrue(build.contains("cx + unitXY[i] * size") && build.contains("cy + unitXY[i + 1] * size"));
        assertTrue(build.contains("out.moveTo(") && build.contains("out.lineTo(")
                && build.contains("out.close()"));
        assertFalse(build.contains("new "));

        assertTrue(renderer.contains("private final Path workArrowPath = new Path();"));
        assertFalse(renderer.contains("laneArrowPath") || renderer.contains("navArrowPath"));
        String left = singleMethodBody(renderer, "private void drawLeftCard(");
        assertTrue(left.contains("NAV_ARROW_UNIT") && left.contains("FALLBACK_ARROW_SIZE"));
        String grid = singleMethodBody(renderer, "private void drawLaneGrid(");
        assertTrue(grid.contains("LANE_ARROW_UNIT") && grid.contains("LANE_ARROW_SIZE"));
        String nav = singleMethodBody(renderer, "private void drawNavCard(");
        assertTrue(nav.contains("NAV_ARROW_UNIT") && nav.contains("NAV_ARROW_SIZE"));
    }

    private static String singleMethodBody(String code, String signaturePrefix) {
        int idx = code.indexOf(signaturePrefix);
        if (idx < 0) {
            throw new IllegalStateException("signature not found: " + signaturePrefix);
        }
        int open = code.indexOf('{', idx);
        return extractBraced(code, open);
    }

    private static String extractBraced(String code, int openBraceIndex) {
        int depth = 0;
        int i = openBraceIndex;
        while (i < code.length()) {
            char c = code.charAt(i);
            if (c == '"') {
                StringBuilder tmp = new StringBuilder();
                i = copyStringLiteral(code, i, tmp);
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(openBraceIndex + 1, i);
                }
            }
            i++;
        }
        throw new IllegalStateException("unbalanced braces at " + openBraceIndex);
    }

    private static boolean containsHan(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') {
                return true;
            }
        }
        return false;
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private static String snippet(String s) {
        String compact = s.replaceAll("\\s+", " ").trim();
        return compact.length() <= 80 ? compact : compact.substring(0, 80);
    }

    @Test
    public void pureMathMethodsHaveTestableSurfaceForHost() {
        assertEquals(52f, ClusterSkinGeometry.SPEED_TEXT_SP, 0f);
        assertEquals(270f, ClusterSkinGeometry.sweepForFraction(2f), 0f);
        assertTrue(ClusterSkinState.empty().getSpeedFraction() == 0f);
    }
}
