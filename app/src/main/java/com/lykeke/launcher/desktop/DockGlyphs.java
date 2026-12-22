package com.lykeke.launcher.desktop;

import android.graphics.Path;
import android.graphics.RectF;

/**
 *
 * 只是不画文字标签。若让图标槽自己再写一遍七个形状，两处迟早画得不一样
 * （改了房子忘了音符），而界面上只能看出「这格图标长得怪」，看不出是哪一份源错了。
 * 现在形状只有这一份，{@link DockQuickButton} 与 {@link DockIconSlot} 都往这里要。
 *
 * <p><b>零图片资源</b>：七个图标全部是几何路径，不引入任何位图（C 类合规）。
 * 每种形状都是「往同一个 {@link Path} 里 add」，调用方在画之前 reset 一次即可，
 * 因此对象可复用、逐帧零分配。
 *
 * <p>分层：纯几何，不 import domain / data / net，不读资源、不落盘、不判系统版本。
 */
final class DockGlyphs {

    /** 图标种类：360 圆环箭头。 */
    static final int GLYPH_360 = 0;

    /** 图标种类：房子（回家）。 */
    static final int GLYPH_HOME = 1;

    /** 图标种类：音符（音乐）。 */
    static final int GLYPH_MEDIA = 2;

    /** 图标种类：九宫格（应用列表）。 */
    static final int GLYPH_APPS = 3;

    /** 图标种类：叠层方块（最近应用）。 */
    static final int GLYPH_RECENT = 4;

    /** 图标种类：喇叭（音量）。 */
    static final int GLYPH_VOLUME = 5;

    /** 图标种类：齿轮，同时作为未知 token 的兜底。 */
    static final int GLYPH_SETTINGS = 6;

    private DockGlyphs() {
    }

    /**
     * 动作 token → 图标种类。纯函数，可单测。
     *
     * <p>落盘串经 {@code split} / {@code trim} 解析出来的 token 不是驻留字符串，
     * 因此必须用 {@code equals} 比较；未知 token 一律回落齿轮。
     */
    static int glyphOf(String token) {
        if (INavBarController.ACTION_360.equals(token)) {
            return GLYPH_360;
        }
        if (INavBarController.ACTION_HOME.equals(token)) {
            return GLYPH_HOME;
        }
        if (INavBarController.ACTION_MEDIA.equals(token)) {
            return GLYPH_MEDIA;
        }
        if (INavBarController.ACTION_APPS.equals(token)) {
            return GLYPH_APPS;
        }
        if (INavBarController.ACTION_RECENT.equals(token)) {
            return GLYPH_RECENT;
        }
        if (INavBarController.ACTION_VOLUME.equals(token)) {
            return GLYPH_VOLUME;
        }
        return GLYPH_SETTINGS;
    }

    /** 实心面图标（房子 / 音符 / 九宫格 / 叠层方块）用填充，其余用描边。 */
    static boolean isStrokeGlyph(int glyph) {
        return glyph != GLYPH_HOME && glyph != GLYPH_MEDIA
                && glyph != GLYPH_APPS && glyph != GLYPH_RECENT;
    }

    /**
     * 按种类把形状灌进 {@code path}（调用方负责先 {@code reset()}）。
     *
     * @param path  目标路径
     * @param cx    图标中心 x
     * @param cy    图标中心 y
     * @param scale 图标边长（不是半径）
     * @param glyph 种类，取值 {@link #GLYPH_360} ~ {@link #GLYPH_SETTINGS}
     */
    static void build(Path path, float cx, float cy, float scale, int glyph) {
        float half = scale / 2f;
        switch (glyph) {
            case GLYPH_360:
                buildRingArrow(path, cx, cy, half);
                return;
            case GLYPH_HOME:
                buildHouse(path, cx, cy, half);
                return;
            case GLYPH_MEDIA:
                buildNote(path, cx, cy, half);
                return;
            case GLYPH_APPS:
                buildGrid(path, cx, cy, half);
                return;
            case GLYPH_RECENT:
                buildStack(path, cx, cy, half);
                return;
            case GLYPH_VOLUME:
                buildSpeaker(path, cx, cy, half);
                return;
            default:
                buildGear(path, cx, cy, half);
        }
    }

    /** 360：圆环 + 缺口箭头，表示环视一周。 */
    private static void buildRingArrow(Path path, float cx, float cy, float half) {
        RectF ring = new RectF(cx - half * 0.8f, cy - half * 0.8f, cx + half * 0.8f, cy + half * 0.8f);
        path.addArc(ring, 40f, 280f);
        path.moveTo(cx + half * 0.75f, cy - half * 0.55f);
        path.lineTo(cx + half * 0.95f, cy - half * 0.15f);
        path.lineTo(cx + half * 0.5f, cy - half * 0.05f);
        path.close();
    }

    /** 家：尖顶房子。 */
    private static void buildHouse(Path path, float cx, float cy, float half) {
        path.moveTo(cx, cy - half);
        path.lineTo(cx + half, cy);
        path.lineTo(cx + half * 0.72f, cy);
        path.lineTo(cx + half * 0.72f, cy + half);
        path.lineTo(cx - half * 0.72f, cy + half);
        path.lineTo(cx - half * 0.72f, cy);
        path.lineTo(cx - half, cy);
        path.close();
    }

    /** 音乐：八分音符（符头 + 符干 + 符尾）。 */
    private static void buildNote(Path path, float cx, float cy, float half) {
        RectF head = new RectF(cx - half * 0.9f, cy + half * 0.1f,
                cx - half * 0.05f, cy + half * 0.85f);
        path.addOval(head, Path.Direction.CW);
        path.addRect(cx - half * 0.18f, cy - half, cx + half * 0.05f, cy + half * 0.5f,
                Path.Direction.CW);
        path.moveTo(cx - half * 0.18f, cy - half);
        path.lineTo(cx + half * 0.85f, cy - half * 0.72f);
        path.lineTo(cx + half * 0.85f, cy - half * 0.34f);
        path.lineTo(cx - half * 0.18f, cy - half * 0.62f);
        path.close();
    }

    /** 应用列表：3×3 九宫格圆角方块。 */
    private static void buildGrid(Path path, float cx, float cy, float half) {
        float cell = half * 0.56f;
        float gap = half * 0.16f;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                float left = cx - half + col * (cell + gap);
                float top = cy - half + row * (cell + gap);
                path.addRoundRect(new RectF(left, top, left + cell, top + cell),
                        cell * 0.24f, cell * 0.24f, Path.Direction.CW);
            }
        }
    }

    /** 最近应用：两张叠层卡片。 */
    private static void buildStack(Path path, float cx, float cy, float half) {
        path.addRoundRect(new RectF(cx - half, cy - half, cx + half, cy + half * 0.3f),
                half * 0.24f, half * 0.24f, Path.Direction.CW);
        path.addRoundRect(new RectF(cx - half * 0.72f, cy - half * 0.1f,
                cx + half * 0.72f, cy + half), half * 0.24f, half * 0.24f, Path.Direction.CW);
    }

    /** 音量：喇叭。 */
    private static void buildSpeaker(Path path, float cx, float cy, float half) {
        path.moveTo(cx - half, cy - half * 0.4f);
        path.lineTo(cx - half * 0.4f, cy - half * 0.4f);
        path.lineTo(cx + half * 0.1f, cy - half);
        path.lineTo(cx + half * 0.1f, cy + half);
        path.lineTo(cx - half * 0.4f, cy + half * 0.4f);
        path.lineTo(cx - half, cy + half * 0.4f);
        path.close();
    }

    /** 设置（含未知 token 兜底）：齿轮 = 外圈 + 六个齿。 */
    private static void buildGear(Path path, float cx, float cy, float half) {
        path.addCircle(cx, cy, half * 0.62f, Path.Direction.CW);
        float tooth = half * 0.22f;
        for (int i = 0; i < 6; i++) {
            double angle = Math.PI * i / 3.0;
            float tx = cx + (float) Math.cos(angle) * half * 0.86f;
            float ty = cy + (float) Math.sin(angle) * half * 0.86f;
            path.addRect(tx - tooth, ty - tooth, tx + tooth, ty + tooth, Path.Direction.CW);
        }
    }

    /**
     *
     * <p><b>为什么提到这里</b>：风量槽 {@link DockFanSlot} 与底栏风量组合格画的是
     * <b>同一片扇叶</b>；两处各留一份私有形状，改一处忘一处就会出现「底栏的扇叶三片、
     * 槽位的四片」，而屏幕上只能看出「这格图标长得怪」。形状只有这一份源。
     *
     * <p>调用方负责先 {@code reset()}，并自行决定填充 / 描边样式。
     *
     * @param path 目标路径
     * @param cx   中心 x
     * @param cy   中心 y
     * @param half 半径（不是边长）
     */
    static void buildFanBlades(Path path, float cx, float cy, float half) {
        for (int i = 0; i < 3; i++) {
            double angle = Math.PI * 2 * i / 3.0;
            float dx = (float) Math.cos(angle) * half * 0.55f;
            float dy = (float) Math.sin(angle) * half * 0.55f;
            path.addOval(new RectF(cx + dx - half * 0.34f, cy + dy - half * 0.34f,
                    cx + dx + half * 0.34f, cy + dy + half * 0.34f), Path.Direction.CW);
        }
    }
}
