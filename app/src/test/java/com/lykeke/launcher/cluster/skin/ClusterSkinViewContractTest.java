package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 三带新能源渲染层源码契约：纯 Java 边界、绘制热路径零分配/零拼接、
 * 色板统一入口、车辆画笔复用与旋转方向、View/Renderer 保留契约。
 *
 * <p>全部在纯 JVM 执行（只读源码 + 纯函数断言，不实例化任何 Android 类）。
 */
public class ClusterSkinViewContractTest {

    private static final String SKIN_DIR = "cluster/skin/";
    private static final String VIEW = SKIN_DIR + "ClusterSkinView.java";
    private static final String RENDERER = SKIN_DIR + "ClusterSkinRenderer.java";
    private static final String[] ZONE_FILES = {
            SKIN_DIR + "ClusterSkinTimeSpeedZone.java",
            SKIN_DIR + "ClusterSkinNavZone.java",
            SKIN_DIR + "ClusterSkinCenterZone.java",
            SKIN_DIR + "ClusterSkinTpmsZone.java",
            SKIN_DIR + "ClusterSkinEnergyZone.java",
    };
    private static final String PAINTER = "desktop/LynkCarPainter.java";
    private static final String TIRE_VIEW = "desktop/LynkTireCarView.java";
    private static final String PALETTE = SKIN_DIR + "ClusterSkinPalette.java";

    private static final String[] PURE_FILES = {
            SKIN_DIR + "ClusterSkinGeometry.java",
            SKIN_DIR + "ClusterSkinText.java",
            SKIN_DIR + "ClusterSkinBacking.java",
            SKIN_DIR + "ClusterSkinFormat.java",
            SKIN_DIR + "ClusterSkinState.java",
    };

    @Test
    public void pureJavaFilesHaveNoAndroidImportsAndNoHanStringLiterals() {
        for (int i = 0; i < PURE_FILES.length; i++) {
            String raw = SourceProbe.read(PURE_FILES[i]);
            assertFalse(PURE_FILES[i] + " 不许 import android", raw.contains("import android"));
            assertFalse(PURE_FILES[i] + " 不许出现 android.", raw.contains("android."));
            assertFalse(PURE_FILES[i] + " 不许用 android.graphics", raw.contains("android.graphics"));
            assertFalse(PURE_FILES[i] + " 不许用 android.content", raw.contains("android.content"));
            assertFalse(PURE_FILES[i] + " 不许用 SharedPreferences", raw.contains("SharedPreferences"));
        }
        List<String> hanFiles = new ArrayList<>();
        hanFiles.add(PALETTE);
        hanFiles.add(VIEW);
        hanFiles.add(RENDERER);
        for (int i = 0; i < ZONE_FILES.length; i++) {
            hanFiles.add(ZONE_FILES[i]);
        }
        for (int i = 0; i < hanFiles.size(); i++) {
            String path = hanFiles.get(i);
            assertFalse(path + " 字符串字面量不得含汉字",
                    hasHanStringLiteral(SourceProbe.read(path)));
        }
    }

    @Test
    public void colorResourcesResolvedOnlyInPaletteAndCarPainterConstructors() {
        List<String> all = new ArrayList<>();
        all.add(VIEW);
        all.add(RENDERER);
        all.add(PALETTE);
        all.add(PAINTER);
        all.add(TIRE_VIEW);
        for (int i = 0; i < ZONE_FILES.length; i++) {
            all.add(ZONE_FILES[i]);
        }
        for (int i = 0; i < all.size(); i++) {
            String path = all.get(i);
            String code = Strip.comments(SourceProbe.read(path));
            if (path.equals(PALETTE)) {
                String ctor = methodBody(code, "public ClusterSkinPalette(");
                assertTrue(ctor.contains("R.color.") && ctor.contains("getColor("));
                code = code.replace(ctor, "");
            } else if (path.equals(PAINTER)) {
                String ctor = methodBody(code, "public LynkCarPainter(");
                assertTrue(ctor.contains("R.color.") && ctor.contains("getColor("));
                code = code.replace(ctor, "");
            }
            assertFalse(path + " 不许在构造器外取 R.color", code.contains("R.color."));
            assertFalse(path + " 不许在构造器外调 getColor(", code.contains("getColor("));
        }
    }

    @Test
    public void drawMethodsNeverAllocateOrConcatStringsOrBlur() {
        List<String> files = new ArrayList<>();
        files.add(VIEW);
        files.add(RENDERER);
        for (int i = 0; i < ZONE_FILES.length; i++) {
            files.add(ZONE_FILES[i]);
        }
        files.add(PAINTER);
        files.add(TIRE_VIEW);

        String[] banned = {"BlurMaskFilter", "saveLayerAlpha", "decodeResource(", "createBitmap(",
                "LinearGradient(", "setLetterSpacing(", "recycle(", "String.format"};
        int totalBodies = 0;
        for (int i = 0; i < files.size(); i++) {
            String path = files.get(i);
            List<String> bodies = drawBodies(Strip.comments(SourceProbe.read(path)));
            totalBodies += bodies.size();
            for (int k = 0; k < bodies.size(); k++) {
                String body = bodies.get(k);
                assertFalse(path + " draw* 内禁止 new 分配: " + body, hasNewToken(body));
                assertFalse(path + " draw* 内禁止字符串拼接", hasStringConcat(body));
                for (int t = 0; t < banned.length; t++) {
                    assertFalse(path + " draw* 禁止调用 " + banned[t], body.contains(banned[t]));
                }
            }
        }
        assertTrue("应扫描到 onDraw/draw* 方法体（>=15），实际 " + totalBodies, totalBodies >= 15);
    }

    @Test
    public void viewRendererAndZonesHaveNoForbiddenOrLegacyTokens() {
        String[] banned = {"setLayerType", "LAYER_TYPE_HARDWARE", "ViewPropertyAnimator",
                ".animate(", "setBackgroundColor(", "SurfaceView", "TextUtils", "SharedPreferences",
                "Build.VERSION", "GlassArea", "SoftGlassScheme", "drawArc(", "getLyricText",
                "laneCellRect", "leftCardRect", "navCardRect", "lyricCardRect", "TICK_BITMAP",
                "LyricCard"};
        List<String> files = new ArrayList<>();
        files.add(VIEW);
        files.add(RENDERER);
        for (int i = 0; i < ZONE_FILES.length; i++) {
            files.add(ZONE_FILES[i]);
        }
        for (int i = 0; i < files.size(); i++) {
            String code = Strip.comments(SourceProbe.read(files.get(i)));
            String lower = code.toLowerCase(Locale.US);
            for (int t = 0; t < banned.length; t++) {
                assertFalse(files.get(i) + " 禁用项: " + banned[t], code.contains(banned[t]));
            }
            assertFalse(files.get(i) + " 不得涉及歌词渲染/让位", lower.contains("lyric"));
            assertFalse(files.get(i) + " 不得画玻璃底板", lower.contains("glass"));
        }
    }

    @Test
    public void carPainterSharedWithWallpaperCardAndRotatedOnlyInTpms() {
        String tireView = Strip.comments(SourceProbe.read(TIRE_VIEW));
        String tireFlat = collapseSpaces(tireView);
        assertTrue(tireView.contains("LynkCarPainter") && tireView.contains("painter.draw("));
        assertFalse(tireView.contains("drawCarBody(") || tireView.contains("drawWheelTires("));
        assertTrue(tireFlat.contains("public LynkTireCarView(Context"));
        assertTrue(tireFlat.contains("AttributeSet"));
        assertTrue(tireFlat.contains("public void setNight(boolean"));
        assertTrue(tireFlat.contains("public void setWheelStatuses(int"));
        assertTrue(tireView.contains("Context context, AttributeSet attrs"));

        String tpms = Strip.comments(SourceProbe.read(ZONE_FILES[3]));
        int tr = tpms.indexOf("canvas.translate(1690f, 330f)");
        int rot = tpms.indexOf("canvas.rotate(90f, 0f, 0f)");
        int draw = tpms.indexOf("carPainter.draw(");
        assertTrue("右胎压须先平移 (1690,330) 再顺时针 rotate(90) 调同一画笔", tr >= 0 && rot > tr && draw > rot);

        String centerLayers = methodBody(Strip.comments(SourceProbe.read(ZONE_FILES[2])), "void drawLayers(");
        assertTrue(centerLayers.contains("drawBitmap("));
        assertFalse("中央底台车图不旋转（比例 1:1 原样绘制）", centerLayers.contains("rotate("));

        String rendererRaw = SourceProbe.read(RENDERER);
        String rendererCode = Strip.comments(rendererRaw);
        assertTrue(collapseSpaces(rendererCode).contains("public ClusterSkinRenderer(Resources"));
        assertTrue(rendererRaw.contains("R.drawable.cluster_skin_car"));
        assertEquals(rendererRaw.indexOf("decodeResource("), rendererRaw.lastIndexOf("decodeResource("));
        assertFalse(methodBody(rendererCode, "void release(").contains("recycle("));
    }

    @Test
    public void viewRetainsPublicSignaturesAndLifecycleAnimationContracts() {
        String code = Strip.comments(SourceProbe.read(VIEW));
        String flat = collapseSpaces(code);
        assertTrue(flat.contains("public static boolean isDisplaySupported(int"));
        assertTrue(flat.contains("public ClusterSkinState getState()"));
        assertTrue(flat.contains("public boolean isDayMode()"));
        assertTrue(flat.contains("public float getDisplayedSpeedFraction()"));
        assertTrue(flat.contains("public void setDayMode(boolean"));
        assertTrue(flat.contains("public void render(ClusterSkinState"));
        assertTrue(code.contains("ANIM_DURATION_MS = 120L") && code.contains("LinearInterpolator"));

        String dayBody = methodBody(code, "void setDayMode(");
        assertTrue(dayBody.contains("renderer.setDayMode(dayMode)"));
        assertTrue(dayBody.contains("state.toBuilder().dayMode(dayMode).build()"));
        assertTrue(dayBody.contains("renderer.render("));

        String renderBody = methodBody(code, "void render(");
        assertTrue(renderBody.contains("renderer.render(s)"));
        assertTrue(renderBody.contains("s.isParked()") && renderBody.contains("newMask != oldMask"));

        String detach = methodBody(code, "void onDetachedFromWindow(");
        assertOrder(detach, "cancelRunningAnimation()", "settleToTargets()", "renderer.release()",
                "super.onDetachedFromWindow()");
        assertTrue(methodBody(code, "void onSizeChanged(").contains("renderer.release()"));
        assertTrue(methodBody(code, "void onMeasure(").contains("resolveDimension("));
        assertFalse(methodBody(code, "void onMeasure(").contains("requestLayout"));
        assertTrue(methodBody(code, "int resolveDimension(").contains("ClusterSkinGeometry.stableMeasureSize("));

        String cancel = methodBody(code, "void cancelRunningAnimation(");
        assertOrder(cancel, "removeAllListeners()", "animator.cancel()");
    }

    @Test
    public void rendererDrawFrameUsesLogicalStageTransformSignature() {
        String code = Strip.comments(SourceProbe.read(RENDERER));
        assertTrue(collapseSpaces(code).contains("void drawFrame(Canvas canvas, ClusterSkinState state, "
                + "float displayedProgress, int cardFadeInMask, float cardFadeAlpha)"));
        String body = methodBody(code, "void drawFrame(");
        assertTrue(body.contains("ClusterSkinGeometry.scaleFor(w, h)"));
        assertTrue(body.contains("ClusterSkinGeometry.offsetXFor(w, h)"));
        assertTrue(body.contains("ClusterSkinGeometry.offsetYFor(w, h)"));
        assertTrue(body.contains("drawDayBackings("));
        assertFalse(methodBody(code, "void drawDayBackings(").contains("scaleFor("));
        assertTrue(body.indexOf("drawDayBackings(") < body.indexOf("timeSpeedZone.draw(")
                || body.indexOf("drawDayBackings(") < body.indexOf(".draw("));
    }

    private static void assertOrder(String text, String... tokens) {
        int last = -1;
        for (int i = 0; i < tokens.length; i++) {
            int at = text.indexOf(tokens[i]);
            if (at < 0 || at < last) {
                fail("顺序不符（缺少或顺序颠倒）: " + tokens[i] + " in " + text);
            }
            last = at;
        }
    }

    private static List<String> drawBodies(String code) {
        List<String> out = new ArrayList<>();
        int pos = 0;
        while (true) {
            int idx = code.indexOf('(', pos);
            if (idx < 0) {
                break;
            }
            pos = idx + 1;
            int open = drawDeclarationBrace(code, idx);
            if (open >= 0) {
                out.add(bracedBlock(code, open));
            }
        }
        return out;
    }

    private static int drawDeclarationBrace(String code, int openParen) {
        int j = openParen - 1;
        while (j >= 0 && (code.charAt(j) == ' ' || code.charAt(j) == 9)) {
            j--;
        }
        int end = j + 1;
        while (j >= 0 && Character.isJavaIdentifierPart(code.charAt(j))) {
            j--;
        }
        String name = code.substring(j + 1, end);
        if (!name.startsWith("draw") && !"onDraw".equals(name)) {
            return -1;
        }
        if (j >= 0 && code.charAt(j) == '.') {
            return -1;
        }
        String pre = code.substring(lineStartOf(code, j), j + 1);
        if (pre.contains(".") || pre.contains("new ") || pre.contains("return")) {
            return -1;
        }
        int closeParen = code.indexOf(')', openParen);
        if (closeParen < 0) {
            return -1;
        }
        int openBrace = code.indexOf('{', closeParen);
        int semi = code.indexOf(';', closeParen);
        if (openBrace < 0 || (semi >= 0 && semi < openBrace)) {
            return -1;
        }
        return openBrace;
    }

    private static int lineStartOf(String code, int from) {
        int ls = Math.max(0, Math.min(from, code.length()));
        while (ls > 0 && code.charAt(ls - 1) != 10) {
            ls--;
        }
        return ls;
    }

    private static String methodBody(String code, String declaration) {
        int sig = code.indexOf(declaration);
        assertTrue("找不到方法声明: " + declaration, sig >= 0);
        int open = code.indexOf('{', sig);
        assertTrue("方法声明缺花括号: " + declaration, open >= 0);
        return bracedBlock(code, open);
    }

    private static String bracedBlock(String code, int open) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open, i + 1);
                }
            }
        }
        fail("大括号未闭合");
        return "";
    }

    private static String collapseSpaces(String s) {
        StringBuilder sb = new StringBuilder();
        boolean space = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == 9 || c == 10 || c == 13) {
                if (!space) {
                    sb.append(' ');
                    space = true;
                }
            } else {
                sb.append(c);
                space = false;
            }
        }
        return sb.toString().trim();
    }

    private static boolean hasNewToken(String body) {
        String norm = collapseSpaces(body
                .replace('(', ' ').replace(')', ' ').replace(';', ' ')
                .replace(',', ' ').replace('=', ' ').replace('{', ' ').replace('}', ' '));
        return (" " + norm + " ").contains(" new ");
    }

    private static boolean hasStringConcat(String body) {
        int p = body.indexOf('"');
        while (p >= 0) {
            int q = body.indexOf('"', p + 1);
            if (q < 0) {
                return false;
            }
            String before = body.substring(0, p).trim();
            String after = body.substring(q + 1).trim();
            if (before.endsWith("+") || after.startsWith("+")) {
                return true;
            }
            p = body.indexOf('"', q + 1);
        }
        return false;
    }

    private static boolean hasHanStringLiteral(String src) {
        boolean inString = false;
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (inString && (int) c == 92) {
                i++;
                continue;
            }
            if (c == '"') {
                inString = !inString;
                continue;
            }
            if (inString && c >= 0x4E00 && c <= 0x9FFF) {
                return true;
            }
        }
        return false;
    }
}
