package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 *
 * <p><b>为什么自绘而不给 drawable 资源</b>：界面规范.md §12「图标 | 各 {@code *View} 自绘 |
 * 几何路径，零位图资源」。而向量 drawable 在 API 19 上要先落成 PNG 才能显示
 * （本工程 minSdk 19），那就等于引入了位图资源。
 * 自绘还有一个好处：**颜色由代码按日夜档给**，不用两套 drawable 各画一遍。
 *
 * <p><b>画法口径</b>（§5「图标规格」）：
 * <ul>
 *   <li>线性描边为主，线宽 = 图标边长 × 0.10（本类 24 单位视口里是 2.4 单位）；</li>
 *   <li>端点 {@code ROUND}、拐角 {@code ROUND}，无断点，形状连续；</li>
 *   <li>同一层级的图标边长必须相同——本类所有字形都画在同一个 24×24 视口里，
 *       调用方给的边长一样，出来的图标就一样大。</li>
 * </ul>
 *
 * <p><b>零新增色值</b>：颜色由 {@link #setColor(int)} 给，取值一律来自
 * {@code ui/SoftGlassScheme} 的角色（强调 / 次文字），本类不写任何色值。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}，不碰 {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibraryGlyphView extends View {

    /** 字形：曲库（音符）。 */
    static final int GLYPH_LIBRARY = 0;
    /** 字形：收藏（心形）。 */
    static final int GLYPH_FAVORITE = 1;
    /** 字形：歌单（三行清单）。 */
    static final int GLYPH_PLAYLIST = 2;
    /** 字形：最近（时钟）。 */
    static final int GLYPH_RECENT = 3;
    /** 字形：播放（实心三角）。 */
    static final int GLYPH_PLAY = 4;
    /**
     *
     * <p>画法与其它字形同一口径：24 单位视口、线宽 = 边长 × 0.10、端点与拐角 ROUND。
     */
    static final int GLYPH_SERVER = 5;
    /**
     *
     * <p>画法与其它字形同一口径：一块「屏」+ 左下角三道向外扩的弧
     * （投屏的通用读法：把内容推给另一台设备）。
     */
    static final int GLYPH_CAST = 6;
    /**
     *
     * <p>画法与其它字形同一口径：三个圆点 + 两根连线（分享的通用读法）。
     */
    static final int GLYPH_SHARE = 7;

    /** 视口边长（与 §5 的 24dp 线性图标同档）。 */
    private static final float VIEWPORT = 24f;
    /** 线宽：边长 × 0.10（§5「线宽 = 图标边长 × 0.10」）。 */
    private static final float STROKE = VIEWPORT * 0.10f;

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    /** 当前字形。 */
    private int glyph = GLYPH_LIBRARY;
    /** 当前颜色（由调用方按日夜档给；0 = 还没给，不画）。 */
    private int color;

    MusicLibraryGlyphView(Context context) {
        super(context);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(STROKE);
        fill.setStyle(Paint.Style.FILL);
    }

    /** 换字形。 */
    void setGlyph(int kind) {
        glyph = kind;
        invalidate();
    }

    /** 换颜色（调用方给的是 ARGB，取自 SoftGlassScheme 的角色）。 */
    void setColor(int value) {
        color = value;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (color == 0 || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float size = Math.min(getWidth(), getHeight());
        float scale = size / VIEWPORT;
        int save = canvas.save();
        canvas.scale(scale, scale);
        stroke.setColor(color);
        fill.setColor(color);
        switch (glyph) {
            case GLYPH_FAVORITE:
                drawHeart(canvas);
                break;
            case GLYPH_PLAYLIST:
                drawList(canvas);
                break;
            case GLYPH_RECENT:
                drawClock(canvas);
                break;
            case GLYPH_PLAY:
                drawPlay(canvas);
                break;
            case GLYPH_SERVER:
                drawServer(canvas);
                break;
            case GLYPH_CAST:
                drawCast(canvas);
                break;
            case GLYPH_SHARE:
                drawShare(canvas);
                break;
            default:
                drawNote(canvas);
                break;
        }
        canvas.restoreToCount(save);
    }

    /** 曲库：音符（符头 + 符干 + 符尾）。 */
    private void drawNote(Canvas canvas) {
        rect.set(4.6f, 15.4f, 10.6f, 20.6f);
        canvas.drawOval(rect, fill);
        canvas.drawLine(11.4f, 19.4f, 11.4f, 4.6f, stroke);
        path.reset();
        path.moveTo(11.4f, 4.6f);
        path.cubicTo(17.5f, 6.2f, 19.4f, 9.0f, 17.6f, 11.8f);
        path.cubicTo(16.6f, 9.0f, 14.2f, 7.4f, 11.4f, 6.9f);
        path.close();
        canvas.drawPath(path, fill);
    }

    /** 收藏：心形（描边）。 */
    private void drawHeart(Canvas canvas) {
        path.reset();
        path.moveTo(12f, 20.4f);
        path.cubicTo(4.4f, 15.2f, 2.8f, 10.6f, 5.8f, 7.4f);
        path.cubicTo(8.2f, 4.9f, 11.0f, 6.0f, 12f, 8.2f);
        path.cubicTo(13.0f, 6.0f, 15.8f, 4.9f, 18.2f, 7.4f);
        path.cubicTo(21.2f, 10.6f, 19.6f, 15.2f, 12f, 20.4f);
        path.close();
        canvas.drawPath(path, stroke);
    }

    /** 歌单：三行清单（每行一根圆头横线，长度递减）。 */
    private void drawList(Canvas canvas) {
        canvas.drawLine(5f, 7f, 19f, 7f, stroke);
        canvas.drawLine(5f, 12f, 16f, 12f, stroke);
        canvas.drawLine(5f, 17f, 13f, 17f, stroke);
    }

    /** 最近：时钟（表圈 + 时针 + 分针）。 */
    private void drawClock(Canvas canvas) {
        rect.set(3.5f, 3.5f, 20.5f, 20.5f);
        canvas.drawOval(rect, stroke);
        canvas.drawLine(12f, 12f, 12f, 7.4f, stroke);
        canvas.drawLine(12f, 12f, 16.2f, 13.6f, stroke);
    }

    /** 播放：实心三角（尖朝右）。 */
    private void drawPlay(Canvas canvas) {
        path.reset();
        path.moveTo(7.6f, 5.0f);
        path.lineTo(19.0f, 12.0f);
        path.lineTo(7.6f, 19.0f);
        path.close();
        canvas.drawPath(path, fill);
    }

    /**
     * 服务器：机箱外框 + 两道横线（面板）+ 一颗指示点。
     *
     * <p><b>为什么画机箱而不是「云」</b>：这一档接的是**自己家里的 NAS / 音乐服务器**
     * （Subsonic / Navidrome / Emby），是一台实实在在的机器；
     * 画成云会让人以为是公网服务，那是另一件事。
     */
    private void drawServer(Canvas canvas) {
        rect.set(4.0f, 4.5f, 20.0f, 19.5f);
        canvas.drawRoundRect(rect, 1.6f, 1.6f, stroke);
        canvas.drawLine(4.6f, 9.6f, 19.4f, 9.6f, stroke);
        canvas.drawLine(4.6f, 14.4f, 19.4f, 14.4f, stroke);
        canvas.drawCircle(7.4f, 7.1f, 0.9f, fill);
        canvas.drawCircle(7.4f, 12.0f, 0.9f, fill);
    }

    /**
     * 投屏：右上角一块「屏」+ 左下角三道向外扩的弧。
     *
     * <p>读法是「把这块屏的内容推出去」——屏在右上、信号往左下走。
     */
    private void drawCast(Canvas canvas) {
        rect.set(11.0f, 4.0f, 20.0f, 13.0f);
        canvas.drawRoundRect(rect, 1.6f, 1.6f, stroke);
        canvas.drawCircle(5.0f, 19.0f, 1.1f, fill);
        canvas.drawArc(new RectF(6.4f, 14.6f, 12.4f, 20.6f), 225f, 90f, false, stroke);
        canvas.drawArc(new RectF(8.8f, 12.2f, 16.4f, 19.8f), 225f, 90f, false, stroke);
    }

    /**
     * 分享：三个圆点 + 两根连线。
     *
     * <p>一个点在上、两个点在下面，各用一根线连到上点——
     * 这是「分享」的通用读法，与本工程其它页无关。
     */
    private void drawShare(Canvas canvas) {
        canvas.drawCircle(17.5f, 5.5f, 2.0f, stroke);
        canvas.drawCircle(6.5f, 12.0f, 2.0f, stroke);
        canvas.drawCircle(17.5f, 18.5f, 2.0f, stroke);
        canvas.drawLine(8.2f, 10.7f, 15.9f, 6.7f, stroke);
        canvas.drawLine(8.2f, 13.3f, 15.9f, 17.3f, stroke);
    }
}
