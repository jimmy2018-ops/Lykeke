package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>守的是什么</b>：实拍里胎压圆环里只有一条红色短线、圆心是空的，
 * 读起来像「坏了」而不是「等数据」。派单要求：无数据时给
 * <b>明确的空态表达（灰色虚线环 + 中间「--」）</b>。
 *
 * <p><b>为什么有一半是「读源码」而不是「跑渲染」</b>：
 * 本类不 import 任何 {@code android.*}（JVM 上没有 Canvas），
 * 因此它判的是三件可静态核实的事——
 * ① 无数据时走的是<b>虚线</b>轨道那一支；
 * ② 虚线那一支画的是<b>离线灰</b>，不是红；
 * ③ 圆心写的是占位符 {@code --}，且<b>不写单位</b>（没有读数就没有单位可言）。
 */
public class TireGaugeEmptyStateTest {

    private static final String GAUGE =
            "app/src/main/java/com/lykeke/launcher/desktop/TireGaugeView.java";

    // ------------------------------------------------------------ 1. 空态判定

    @Test
    public void offlineAndLoadingBothCountAsNoData() throws IOException {
        String source = read(GAUGE);
        assertTrue("无数据态必须同时涵盖「加载中」与「离线」",
                source.contains("boolean blank = isEmpty();")
                        && source.contains("loading || status == CardStateMapper.TIRE_OFFLINE"));
    }

    @Test
    public void offlineDrawsNoValueArc() throws IOException {
        String source = read(GAUGE);
        assertTrue("离线时绝不画弧：画出来就是编造一个读数",
                source.contains("if (status == CardStateMapper.TIRE_OFFLINE) {")
                        && source.contains("return;                         // 离线：没有读数就不画弧"));
    }

    // ------------------------------------------------------------ 2. 虚线 + 灰

    @Test
    public void theNoDataTrackIsDashedAndGrey() throws IOException {
        String source = read(GAUGE);
        assertTrue("无数据态必须画虚线环（DashPathEffect）",
                source.contains("new DashPathEffect("));
        assertTrue("虚线环的间距必须按圆的周长给（写死像素在窄屏档只剩一两个虚点）",
                source.contains("circumference / DASH_COUNT"));
        assertTrue("虚线环的线宽要比实线粗一档（虚线更碎，同宽看不见）",
                source.contains("EMPTY_TRACK_WIDTH_FACTOR"));
        assertTrue("虚线环必须用离线灰",
                source.contains("trackPaint.setColor(colorOffline);"));
    }

    @Test
    public void theEmptyStateDoesNotUseTheDangerRed() throws IOException {
        // 红是危险档的语义色。一个还没读到读数的轮子不是「危险」，
        // 画成红色就是在编造一个不存在的告警。
        String source = read(GAUGE);
        int emptyTrack = source.indexOf("private void drawEmptyTrack(Canvas canvas)");
        assertTrue("找不到无数据态那一支", emptyTrack > 0);
        String body = source.substring(emptyTrack, emptyTrack + 1200);
        assertTrue("无数据态那一支里不许出现危险红",
                !body.contains("colorDanger") && !body.contains("colorWarn"));
    }

    // ------------------------------------------------------------ 3. 圆心占位符

    @Test
    public void theCenterShowsThePlaceholderAndNoUnit() throws IOException {
        String source = read(GAUGE);
        assertTrue("无数据时圆心写占位符 --",
                source.contains("String value = blank ? CardStateMapper.PLACEHOLDER"));
        assertTrue("无数据时不写单位（没有读数就没有单位可言）",
                source.contains("canvas.drawText(value, cx, baseline, valuePaint);\n            return;"));
    }

    @Test
    public void thePlaceholderConstantIsTwoDashes() {
        assertEquals("占位符就是两个短横", "--", CardStateMapper.PLACEHOLDER);
    }

    // ------------------------------------------------------------ 4. 有数据时才画单位，且像「单位」

    @Test
    public void theUnitIsDrawnBesideTheValueOnTheSameBaseline() throws IOException {
        String source = read(GAUGE);
        assertTrue("单位必须与读数基线对齐（不再是下一行独占一条）",
                source.contains("private void drawValueAndUnit(Canvas canvas, float cx, float baseline, String value)"));
        assertTrue("单位字号必须是读数字号的一小档",
                source.contains("valueTextSize() * UNIT_SIZE_RATIO"));
        assertTrue("单位字号必须比 1 小（否则还是和正文同重）",
                source.contains("private static final float UNIT_SIZE_RATIO = 0.55f;"));
    }

    @Test
    public void theValueAndUnitGroupIsCentredTogether() throws IOException {
        String source = read(GAUGE);
        assertTrue("整组必须居中（读数居中、单位挂右边会让那只圆看着是歪的）",
                source.contains("float groupWidth = valueWidth + gap + labelWidth;")
                        && source.contains("float valueLeft = cx - groupWidth / 2f;"));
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
