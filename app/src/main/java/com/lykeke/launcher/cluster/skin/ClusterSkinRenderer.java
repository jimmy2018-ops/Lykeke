package com.lykeke.launcher.cluster.skin;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;

import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * 三带式皮肤的具体 Canvas 绘制器（包内协作者，所有 Paint / Path / RectF / 画布缓存预先建好）。
 *
 * <p>纪律：
 * <ul>
 *   <li>所有以 {@code draw} 开头的方法体里没有任何 {@code new} 分配，也不拼字符串；</li>
 *   <li>刻度（含长刻度数字）只画进一张缓存 Bitmap；只有视图尺寸、缩放或日夜档变了才重建，
 *       重建成功后回收旧 Bitmap（最高约 4 MB，远低于 §6.3 的 8 MB 上限）；车速变化绝不重建；</li>
 *   <li>不用 {@code LAYER_TYPE_HARDWARE}、不铺整屏背景色；夜间直接透明叠在副屏原画面上，
 *       日间仅在卡片与中环圆盘足迹内铺半透明深色玻璃薄托底（§6.2）；</li>
 *   <li>左卡走 {@link GlassArea#MAIN} 玻璃，右侧两张卡走 {@link GlassArea#NAV} 玻璃，
 *       色值全经 {@code getResources()} 从 {@link GlassArea} 与 {@link SoftGlassScheme} 取，不引新色。</li>
 * </ul>
 */
final class ClusterSkinRenderer {

    private static final String UNIT_LABEL = "km/h";
    private static final String[] TICK_LABELS = {
        "0", "", "40", "", "80", "", "120", "", "160", "", "200"
    };
    private static final int ACCENT_20_ALPHA_MASK = 0x33000000;
    private static final int COLOR_RGB_MASK = 0x00FFFFFF;
    private static final float MORE_DOT_STEP = 9f;

    /** 车道直行箭头单位顶点（成对 x/y、首尾闭合）：形状比例不变，绘制前乘 size 落到逻辑像素。 */
    static final float[] LANE_ARROW_UNIT = {
        -0.11f, 0.44f, 0.11f, 0.44f, 0.11f, -0.08f, 0.30f, -0.08f,
        0f, -0.46f, -0.30f, -0.08f, -0.11f, -0.08f
    };
    /** 导航光标单位顶点（左卡兜底大箭头与导航卡箭头共用，原比例不动）。 */
    static final float[] NAV_ARROW_UNIT = {
        0f, -0.48f, 0.36f, 0.40f, 0f, 0.20f, -0.36f, 0.40f
    };

    private final Resources resources;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();
    private final Paint.FontMetrics speedMetrics = new Paint.FontMetrics();
    private final Paint.FontMetrics unitMetrics = new Paint.FontMetrics();

    private final RectF ringRect = new RectF();
    private final RectF workRect = new RectF();
    private final RectF barTrackRect = new RectF();
    private final RectF barFillRect = new RectF();
    private final RectF tickDstRect = new RectF();
    private final Path workArrowPath = new Path();

    private final float[] leftRect = new float[4];
    private final float[] navRect = new float[4];
    private final float[] lyricRect = new float[4];
    private final float[] laneRect = new float[4];
    private final float[] barTrack = new float[4];
    private final float[] barFill = new float[4];
    private final float[] pointXY = new float[2];

    private final TextSlot titleSlot = new TextSlot();
    private final TextSlot laneHintSlot = new TextSlot();
    private final TextSlot fallbackHintSlot = new TextSlot();
    private final TextSlot lyricSlot = new TextSlot();
    private final TextSlot distanceSlot = new TextSlot();

    private final ClusterSkinText.WidthMeasurer widthMeasurer =
            new ClusterSkinText.WidthMeasurer() {
                @Override
                public float measure(String text, int start, int end) {
                    return measurePaint.measureText(text, start, end);
                }
            };

    private final Canvas tickCanvas = new Canvas();
    private Bitmap tickBitmap;
    private int tickViewW = -1;
    private int tickViewH = -1;
    private float tickScale = -1f;
    private boolean tickDayMode = true;

    // 调色板缓存（只在构造和日夜切换时刷新，onDraw 内不查资源）
    private boolean dayMode = true;
    private int mainFillColor;
    private int navFillColor;
    private int mainEdgeColor;
    private int navEdgeColor;
    private int textPrimaryColor;
    private int textSecondaryColor;
    private int textMutedColor;
    private int accentColor;
    private int accent20Color;
    private int dividerColor;

    ClusterSkinRenderer(Resources resources) {
        this.resources = resources;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.BUTT);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickTextPaint.setTypeface(Typeface.DEFAULT);
        tickTextPaint.setTextAlign(Paint.Align.CENTER);
        bitmapPaint.setFilterBitmap(true);
        ringRect.set(ClusterSkinGeometry.RING_CENTER_X - ClusterSkinGeometry.RING_RADIUS,
                ClusterSkinGeometry.RING_CENTER_Y - ClusterSkinGeometry.RING_RADIUS,
                ClusterSkinGeometry.RING_CENTER_X + ClusterSkinGeometry.RING_RADIUS,
                ClusterSkinGeometry.RING_CENTER_Y + ClusterSkinGeometry.RING_RADIUS);
        float half = ClusterSkinGeometry.TICK_BITMAP_LOGICAL / 2f;
        tickDstRect.set(ClusterSkinGeometry.RING_CENTER_X - half,
                ClusterSkinGeometry.RING_CENTER_Y - half,
                ClusterSkinGeometry.RING_CENTER_X + half,
                ClusterSkinGeometry.RING_CENTER_Y + half);
        loadPalette();
    }

    void setDayMode(boolean dayMode) {
        if (this.dayMode != dayMode) {
            this.dayMode = dayMode;
            loadPalette();
        }
    }

    boolean isDayMode() {
        return dayMode;
    }

    /** 释放缓存 Bitmap（皮肤摘窗 / 副屏不在时调，符合 §6.3 副屏不在 Bitmap 释放）。 */
    void release() {
        tickCanvas.setBitmap(null);
        if (tickBitmap != null && !tickBitmap.isRecycled()) {
            tickBitmap.recycle();
        }
        tickBitmap = null;
        tickViewW = -1;
        tickViewH = -1;
    }

    /**
     * 整屏入口：按 {@link ClusterSkinGeometry#scaleFor} 等比<b>完整放下</b>并居中留白，
     * 绘制中环 + 可见卡片（外层 View 负责 save/restore 之外的画布隔离）。
     *
     * <p>画布、刻度 Bitmap（{@code ensureTickCache} 收同一个 {@code scale}）与折字号
     * （{@link ClusterSkinGeometry#logicalTextSize}）共用<b>一个</b>缩放系数，
     * 任何一处自己另算都会出现「框缩了、字与刻度没跟着缩」。
     */
    void drawFrame(Canvas canvas, ClusterSkinState state, float progressFraction,
                   int fadeInMask, float fadeAlpha) {
        ClusterSkinState s = state == null ? ClusterSkinState.empty() : state;
        int w = canvas.getWidth();
        int h = canvas.getHeight();
        float scale = ClusterSkinGeometry.scaleFor(w, h);
        if (scale <= 0f) {
            return;
        }
        ensureTickCache(w, h, scale);
        canvas.save();
        canvas.translate(ClusterSkinGeometry.offsetXFor(w, h), ClusterSkinGeometry.offsetYFor(w, h));
        canvas.scale(scale, scale);
        drawBandDividers(canvas);
        drawCenterRing(canvas, s, progressFraction, scale);
        drawLeftCard(canvas, s, fadeAlphaFor(1, fadeInMask, fadeAlpha), scale);
        drawNavCard(canvas, s, fadeAlphaFor(2, fadeInMask, fadeAlpha), scale);
        drawLyricCard(canvas, s, fadeAlphaFor(4, fadeInMask, fadeAlpha), scale);
        canvas.restore();
    }

    private static float fadeAlphaFor(int cardBit, int fadeInMask, float fadeAlpha) {
        return (fadeInMask & cardBit) != 0 ? fadeAlpha : 1f;
    }

    // ---------------- 中环：270° 速度环 + 缓存刻度 + 读数 ----------------

    private void drawBandDividers(Canvas canvas) {
        strokePaint.setStrokeWidth(ClusterSkinGeometry.HAIRLINE_DP);
        // 日间裸底分带线用浅墨 textMutedColor（1dp 跨两像素 AA 后单列仍达 3.6:1），夜间沿用 dividerColor
        strokePaint.setColor(dayMode ? textMutedColor : dividerColor);
        canvas.drawLine(ClusterSkinGeometry.BAND_DIVIDER_1_X, ClusterSkinGeometry.TRACK_TOP, ClusterSkinGeometry.BAND_DIVIDER_1_X, ClusterSkinGeometry.TRACK_BOTTOM, strokePaint);
        canvas.drawLine(ClusterSkinGeometry.BAND_DIVIDER_2_X, ClusterSkinGeometry.TRACK_TOP, ClusterSkinGeometry.BAND_DIVIDER_2_X, ClusterSkinGeometry.TRACK_BOTTOM, strokePaint);
    }

    private void drawCenterRing(Canvas canvas, ClusterSkinState state, float fraction, float scale) {
        // 日间薄托底圆盘（夜间不画）：半径取刻度缓存画布半宽 210dp，盖住底弧/刻度/刻度数字且不碰分带线
        if (dayMode) {
            float discR = ClusterSkinGeometry.TICK_BITMAP_LOGICAL / 2f;
            fillPaint.setColor(mainFillColor);
            canvas.drawCircle(ClusterSkinGeometry.RING_CENTER_X, ClusterSkinGeometry.RING_CENTER_Y, discR, fillPaint);
            strokePaint.setStrokeWidth(ClusterSkinGeometry.HAIRLINE_DP);
            strokePaint.setColor(mainEdgeColor);
            canvas.drawCircle(ClusterSkinGeometry.RING_CENTER_X, ClusterSkinGeometry.RING_CENTER_Y, discR, strokePaint);
        }
        // 底弧（270° 槽）与进度弧共用 10dp 线宽，开口朝上；speed=0 时进度弧 sweep=0，底弧与刻度仍在
        strokePaint.setStrokeWidth(ClusterSkinGeometry.RING_STROKE);
        strokePaint.setColor(dividerColor);
        canvas.drawArc(ringRect, ClusterSkinGeometry.ARC_START_DEG, ClusterSkinGeometry.ARC_SPAN_DEG, false, strokePaint);
        float sweep = ClusterSkinGeometry.sweepForFraction(fraction);
        if (sweep > 0f) {
            strokePaint.setColor(accentColor);
            canvas.drawArc(ringRect, ClusterSkinGeometry.ARC_START_DEG, sweep, false, strokePaint);
        }
        if (tickBitmap != null && !tickBitmap.isRecycled()) {
            canvas.drawBitmap(tickBitmap, null, tickDstRect, bitmapPaint);
        }
        drawRingNumbers(canvas, state, scale);
    }

    private void drawRingNumbers(Canvas canvas, ClusterSkinState state, float scale) {
        float speedSize = spToLogicalPx(ClusterSkinGeometry.SPEED_TEXT_SP, scale);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(speedSize);
        textPaint.setColor(textPrimaryColor);
        textPaint.getFontMetrics(speedMetrics);
        float speedBase = ClusterSkinGeometry.centerBaseline(ClusterSkinGeometry.SPEED_CENTER_Y, speedMetrics.ascent, speedMetrics.descent);
        canvas.drawText(state.getSpeedText(), ClusterSkinGeometry.RING_CENTER_X, speedBase, textPaint);

        float unitSize = spToLogicalPx(ClusterSkinGeometry.UNIT_SP, scale);
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(unitSize);
        textPaint.setColor(textMutedColor);
        textPaint.getFontMetrics(unitMetrics);
        float unitBase = ClusterSkinGeometry.unitBaselineBelow(speedBase, speedMetrics.descent, unitMetrics.ascent);
        canvas.drawText(UNIT_LABEL, ClusterSkinGeometry.RING_CENTER_X, unitBase, textPaint);

        String top = state.getTopSlotText();
        if (!top.isEmpty()) {
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setTextSize(spToLogicalPx(ClusterSkinGeometry.TOP_SLOT_SP, scale));
            textPaint.setColor(accentColor);
            textPaint.getFontMetrics(unitMetrics);
            float topBase = ClusterSkinGeometry.centerBaseline(ClusterSkinGeometry.TOP_SLOT_CENTER_Y, unitMetrics.ascent, unitMetrics.descent);
            canvas.drawText(top, ClusterSkinGeometry.RING_CENTER_X, topBase, textPaint);
        }
    }

    // ---------------- 左卡：车道格阵 / 无车道大箭头兜底 ----------------

    private void drawLeftCard(Canvas canvas, ClusterSkinState state, float alpha, float scale) {
        if (!ClusterSkinGeometry.leftCardRect(state, leftRect)) {
            return;
        }
        drawGlassCard(canvas, leftRect, mainFillColor, mainEdgeColor, alpha);
        if (state.isLaneGridVisible()) {
            drawLaneGrid(canvas, state, alpha);
            drawLaneHint(canvas, state.getLaneHintText(), laneHintSlot, ClusterSkinGeometry.LANE_INNER_LEFT, ClusterSkinGeometry.LANE_HINT_CENTER_Y, Paint.Align.LEFT, alpha, scale);
        } else if (state.isLaneArrowFallback()) {
            drawArrow(canvas, NAV_ARROW_UNIT, ClusterSkinGeometry.FALLBACK_ARROW_X, ClusterSkinGeometry.FALLBACK_ARROW_Y, ClusterSkinGeometry.FALLBACK_ARROW_SIZE, accentColor, alpha);
            drawLaneHint(canvas, state.getLaneHintText(), fallbackHintSlot, ClusterSkinGeometry.FALLBACK_ARROW_X, ClusterSkinGeometry.FALLBACK_HINT_Y, Paint.Align.CENTER, alpha, scale);
        }
    }

    private void drawLaneHint(Canvas canvas, String text, TextSlot slot, float x, float centerY,
                              Paint.Align align, float alpha, float scale) {
        if (!text.isEmpty()) {
            drawFittedText(canvas, slot, text, x, centerY, ClusterSkinGeometry.LANE_INNER_WIDTH, spToLogicalPx(ClusterSkinGeometry.LYRIC_SP, scale), textMutedColor, false, align, alpha);
        }
    }

    private void drawLaneGrid(Canvas canvas, ClusterSkinState state, float alpha) {
        int visible = state.getVisibleLaneCount();
        for (int i = 0; i < visible; i++) {
            if (ClusterSkinGeometry.laneCellRect(visible, i, laneRect)) {
                boolean recommended = state.isLaneRecommended(i);
                drawLaneCellBox(canvas, recommended, alpha);
                float cx = (laneRect[0] + laneRect[2]) / 2f;
                float cy = (laneRect[1] + laneRect[3]) / 2f;
                drawArrow(canvas, LANE_ARROW_UNIT, cx, cy, ClusterSkinGeometry.LANE_ARROW_SIZE, recommended ? accentColor : textMutedColor, alpha);
            }
        }
        if (state.hasMoreLanesHint() && ClusterSkinGeometry.laneCellRect(visible, visible - 1, laneRect)) {
            drawMoreLaneDots(canvas, alpha);
        }
    }

    private void drawLaneCellBox(Canvas canvas, boolean recommended, float alpha) {
        setRect(workRect, laneRect);
        float r = ClusterSkinGeometry.LANE_CELL_RADIUS;
        if (recommended) {
            fillPaint.setColor(ClusterSkinGeometry.applyAlphaFactor(accent20Color, alpha));
            canvas.drawRoundRect(workRect, r, r, fillPaint);
        }
        strokePaint.setStrokeWidth(recommended ? 1.5f : 1f);
        int borderColor = recommended ? accentColor : textMutedColor;
        strokePaint.setColor(ClusterSkinGeometry.applyAlphaFactor(borderColor, alpha));
        canvas.drawRoundRect(workRect, r, r, strokePaint);
    }

    /** 超过 3 车道时，在最右格右缘内侧画竖排三点暗示「还有」，不滚动、不占额外文字空间。 */
    private void drawMoreLaneDots(Canvas canvas, float alpha) {
        float x = laneRect[2] - ClusterSkinGeometry.MORE_DOT_INSET;
        float cy = (laneRect[1] + laneRect[3]) / 2f;
        fillPaint.setColor(ClusterSkinGeometry.applyAlphaFactor(accentColor, alpha));
        for (int k = -1; k <= 1; k++) {
            canvas.drawCircle(x, cy + k * MORE_DOT_STEP, ClusterSkinGeometry.MORE_DOT_RADIUS, fillPaint);
        }
    }

    // ---------------- 右卡一：导航卡（独立 NAV 玻璃） ----------------

    private void drawNavCard(Canvas canvas, ClusterSkinState state, float alpha, float scale) {
        if (!ClusterSkinGeometry.navCardRect(state, navRect)) {
            return;
        }
        drawGlassCard(canvas, navRect, navFillColor, navEdgeColor, alpha);
        float cardW = navRect[2] - navRect[0];
        float cardH = navRect[3] - navRect[1];
        float top = navRect[1];
        float left = navRect[0];
        drawArrow(canvas, NAV_ARROW_UNIT, ClusterSkinGeometry.navArrowCenterX(left), ClusterSkinGeometry.navTitleCenterY(top, cardH), ClusterSkinGeometry.NAV_ARROW_SIZE, accentColor, alpha);
        String title = state.getNavTitleText();
        if (!title.isEmpty()) {
            drawFittedText(canvas, titleSlot, title, ClusterSkinGeometry.navTitleLeftX(left), ClusterSkinGeometry.navTitleCenterY(top, cardH),
                    ClusterSkinGeometry.navTitleMaxWidth(cardW), spToLogicalPx(ClusterSkinGeometry.ROAD_NAME_SP, scale), textSecondaryColor, true, Paint.Align.LEFT, alpha);
        }
        drawFittedText(canvas, distanceSlot, state.getDistanceText(), left + cardW / 2f, ClusterSkinGeometry.navDistanceCenterY(top, cardH),
                cardW - 2f * ClusterSkinGeometry.CARD_INSET, spToLogicalPx(ClusterSkinGeometry.TOP_SLOT_SP, scale), textMutedColor, false, Paint.Align.CENTER, alpha);
    }

    // ---------------- 右卡二：歌词卡（独立 NAV 玻璃 + 单行省略 + 进度高亮条） ----------------

    private void drawLyricCard(Canvas canvas, ClusterSkinState state, float alpha, float scale) {
        if (!ClusterSkinGeometry.lyricCardRect(state, lyricRect)) {
            return;
        }
        drawGlassCard(canvas, lyricRect, navFillColor, navEdgeColor, alpha);
        float cardW = lyricRect[2] - lyricRect[0];
        float cardH = lyricRect[3] - lyricRect[1];
        float left = lyricRect[0];
        float top = lyricRect[1];
        drawFittedText(canvas, lyricSlot, state.getLyricText(), left + ClusterSkinGeometry.CARD_INSET,
                ClusterSkinGeometry.lyricTextCenterY(top, cardH), cardW - 2f * ClusterSkinGeometry.CARD_INSET,
                spToLogicalPx(ClusterSkinGeometry.LYRIC_SP, scale), textMutedColor, false, Paint.Align.LEFT, alpha);
        ClusterSkinGeometry.lyricBarRects(lyricRect, state.getLyricProgress(), barTrack, barFill);
        drawBarRect(canvas, barTrack, dividerColor, alpha);
        if (barFill[2] > barFill[0]) {
            drawBarRect(canvas, barFill, accentColor, alpha);
        }
    }

    private void drawBarRect(Canvas canvas, float[] ltrb, int color, float alpha) {
        workRect.set(ltrb[0], ltrb[1], ltrb[2], ltrb[3]);
        fillPaint.setColor(ClusterSkinGeometry.applyAlphaFactor(color, alpha));
        float r = ClusterSkinGeometry.LYRIC_BAR_HEIGHT / 2f;
        canvas.drawRoundRect(workRect, r, r, fillPaint);
    }

    // ---------------- 基础绘制原语（全部预分配对象，零 new） ----------------

    private void drawGlassCard(Canvas canvas, float[] ltrb, int fillColor, int edgeColor, float alpha) {
        setRect(workRect, ltrb);
        float r = ClusterSkinGeometry.CARD_RADIUS_DP;
        fillPaint.setColor(ClusterSkinGeometry.applyAlphaFactor(fillColor, alpha));
        canvas.drawRoundRect(workRect, r, r, fillPaint);
        strokePaint.setStrokeWidth(ClusterSkinGeometry.HAIRLINE_DP);
        strokePaint.setColor(ClusterSkinGeometry.applyAlphaFactor(edgeColor, alpha));
        canvas.drawRoundRect(workRect, r, r, strokePaint);
    }

    private void drawArrow(Canvas canvas, float[] unitXY, float cx, float cy,
                           float size, int color, float alpha) {
        fillPaint.setColor(ClusterSkinGeometry.applyAlphaFactor(color, alpha));
        buildArrowPath(unitXY, size, cx, cy, workArrowPath);
        canvas.drawPath(workArrowPath, fillPaint);
    }

    private void drawFittedText(Canvas canvas, TextSlot slot, String raw, float x, float centerY,
                                float maxW, float textSize, int color, boolean bold,
                                Paint.Align align, float alpha) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        textPaint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        textPaint.setTextAlign(align);
        textPaint.setTextSize(textSize);
        textPaint.setColor(ClusterSkinGeometry.applyAlphaFactor(color, alpha));
        String shown = slot.resolve(raw, maxW, textSize, align, widthMeasurer, measurePaint, bold);
        if (shown.isEmpty()) {
            return;
        }
        textPaint.getFontMetrics(fontMetrics);
        float baseline = ClusterSkinGeometry.centerBaseline(centerY, fontMetrics.ascent, fontMetrics.descent);
        canvas.drawText(shown, x, baseline, textPaint);
    }

    private float spToPx(float sp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                resources.getDisplayMetrics());
    }

    private float spToLogicalPx(float sp, float scale) {
        return ClusterSkinGeometry.logicalTextSize(spToPx(sp), scale);
    }

    private static void setRect(RectF dst, float[] ltrb) {
        dst.set(ltrb[0], ltrb[1], ltrb[2], ltrb[3]);
    }

    // ---------------- 调色板与箭头 Path（顶点乘 size 直接落逻辑像素） ----------------

    private void loadPalette() {
        if (dayMode) {
            loadDayPalette();
            return;
        }
        int mode = dayMode ? 0 : 1; // DayNightHelper.MODE_DAY=0 / MODE_NIGHT=1
        mainFillColor = GlassArea.fillColorWithAlpha(resources, GlassArea.MAIN, mode);
        navFillColor = GlassArea.fillColorWithAlpha(resources, GlassArea.NAV, mode);
        mainEdgeColor = GlassArea.edgeColor(resources, GlassArea.MAIN, mode);
        navEdgeColor = GlassArea.edgeColor(resources, GlassArea.NAV, mode);
        textPrimaryColor = roleColor(SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        textSecondaryColor = roleColor(SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        textMutedColor = roleColor(SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        accentColor = roleColor(SoftGlassScheme.ROLE_ACCENT, mode);
        accent20Color = (accentColor & COLOR_RGB_MASK) | ACCENT_20_ALPHA_MASK;
        dividerColor = roleColor(SoftGlassScheme.ROLE_DIVIDER, mode);
    }

    /**
     * 日间「薄托底 + 浅墨」（规则与数值推导见 {@link ClusterSkinBacking} 与 §6.2）：
     * 托底填充只取 {@code MAIN}/{@code NAV} 黑玻璃 RGB + 现有 {@code sg_scrim_night} alpha（0xB3），
     * 不叠白玻璃层；边取夜间极性亮发丝边；分带线/环底弧取日间玻璃白 RGB + 现有 DOCK alpha（0x66）。
     * 仅日间走这里，夜间 {@link #loadPalette()} 分支逐字未动。
     */
    private void loadDayPalette() {
        int scrimAlpha = ClusterSkinBacking.alphaOf(roleColor(SoftGlassScheme.ROLE_SCRIM, 1));
        mainFillColor = GlassArea.fillColor(resources, GlassArea.MAIN, 1, scrimAlpha);
        navFillColor = GlassArea.fillColor(resources, GlassArea.NAV, 1, scrimAlpha);
        mainEdgeColor = GlassArea.edgeColor(resources, GlassArea.MAIN, 1);
        navEdgeColor = GlassArea.edgeColor(resources, GlassArea.NAV, 1);
        double ref = ClusterSkinBacking.referenceSurfaceLuminance(mainFillColor, navFillColor);
        textPrimaryColor = dayInk(ref, SoftGlassScheme.ROLE_TEXT_PRIMARY);
        textSecondaryColor = dayMutedInk(ref, SoftGlassScheme.ROLE_TEXT_SECONDARY);
        textMutedColor = dayMutedInk(ref, SoftGlassScheme.ROLE_TEXT_MUTED);
        accentColor = dayInk(ref, SoftGlassScheme.ROLE_ACCENT);
        accent20Color = (accentColor & COLOR_RGB_MASK) | ACCENT_20_ALPHA_MASK;
        dividerColor = GlassArea.fillColor(resources, GlassArea.NAV, 0, GlassArea.DOCK_MAX_FILL_ALPHA);
    }

    private int dayInk(double ref, int role) {
        return ClusterSkinBacking.ink(ref, roleColor(role, 0), roleColor(role, 1));
    }

    private int dayMutedInk(double ref, int role) {
        return ClusterSkinBacking.mutedInk(ref, roleColor(role, 0), roleColor(role, 1),
                roleColor(SoftGlassScheme.ROLE_TEXT_PRIMARY, 0), roleColor(SoftGlassScheme.ROLE_TEXT_PRIMARY, 1));
    }

    private int roleColor(int role, int mode) {
        return SoftGlassScheme.color(resources, role, mode);
    }

    /**
     * 按逻辑像素尺寸直接构建 Path 顶点（cx + u*size、cy + v*size），复用 out.reset() 零分配。
     * 改前先把 [-0.5,0.5] 单位 Path（宽不足 1px）交给 canvas.scale(size,size)，
     * API 19 硬件加速会把亚像素 bounds 光栅成小图再放大，箭头糊成一片；现在 Path 自身就是像素尺寸。
     */
    static void buildArrowPath(float[] unitXY, float size, float cx, float cy, Path out) {
        out.reset();
        for (int i = 0; i + 1 < unitXY.length; i += 2) {
            float x = cx + unitXY[i] * size;
            float y = cy + unitXY[i + 1] * size;
            if (i == 0) {
                out.moveTo(x, y);
            } else {
                out.lineTo(x, y);
            }
        }
        out.close();
    }

    /** 箭头逻辑像素 LTRB 外框（纯数学零分配，JVM 可直接断言）：与 buildArrowPath 顶点一一对应。 */
    static void arrowBounds(float[] unitXY, float size, float cx, float cy, float[] outLtrb) {
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        for (int i = 0; i + 1 < unitXY.length; i += 2) {
            float x = cx + unitXY[i] * size;
            float y = cy + unitXY[i + 1] * size;
            if (x < minX) { minX = x; }
            if (x > maxX) { maxX = x; }
            if (y < minY) { minY = y; }
            if (y > maxY) { maxY = y; }
        }
        outLtrb[0] = minX;
        outLtrb[1] = minY;
        outLtrb[2] = maxX;
        outLtrb[3] = maxY;
    }

    // ---------------- 刻度 Bitmap 缓存（只在尺寸 / 缩放 / 日夜变化时重建） ----------------

    private void ensureTickCache(int viewW, int viewH, float scale) {
        if (tickBitmap != null && !tickBitmap.isRecycled()
                && viewW == tickViewW && viewH == tickViewH
                && Float.compare(scale, tickScale) == 0 && dayMode == tickDayMode) {
            return;
        }
        rebuildTickCache(viewW, viewH, scale);
    }

    private void rebuildTickCache(int viewW, int viewH, float scale) {
        float scaled = ClusterSkinGeometry.TICK_BITMAP_LOGICAL * scale;
        int px = Math.max(1, Math.min(ClusterSkinGeometry.TICK_BITMAP_MAX_PX, Math.round(scaled)));
        Bitmap fresh = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        tickCanvas.setBitmap(fresh);
        fresh.eraseColor(0);
        float unitScale = px / ClusterSkinGeometry.TICK_BITMAP_LOGICAL;
        float center = px / 2f;
        int tickColor = textMutedColor;
        tickPaint.setColor(tickColor);
        tickPaint.setStrokeWidth(ClusterSkinGeometry.TICK_WIDTH * unitScale);
        // 缓存 Bitmap 按 420*scale 物理像素 1:1 贴回画布，故位图内字号直接取物理 spPx（字号不随逻辑缩放缩）
        tickTextPaint.setTextSize(spToPx(ClusterSkinGeometry.UNIT_SP));
        tickTextPaint.setColor(tickColor);
        for (int v = 0; v <= (int) ClusterSkinGeometry.MAX_SPEED_KMH;
                v += ClusterSkinGeometry.TICK_STEP_KMH) {
            boolean major = ClusterSkinGeometry.isMajorTickKmh(v);
            float angle = ClusterSkinGeometry.angleForSpeed(v);
            ClusterSkinGeometry.pointOnCircle(center, center,
                    ClusterSkinGeometry.tickInnerRadius(major) * unitScale, angle, pointXY);
            float x1 = pointXY[0];
            float y1 = pointXY[1];
            ClusterSkinGeometry.pointOnCircle(center, center,
                    ClusterSkinGeometry.TICK_OUTER_RADIUS * unitScale, angle, pointXY);
            tickCanvas.drawLine(x1, y1, pointXY[0], pointXY[1], tickPaint);
            drawTickNumber(center, unitScale, v, angle);
        }
        Bitmap old = tickBitmap;
        tickBitmap = fresh;
        tickViewW = viewW;
        tickViewH = viewH;
        tickScale = scale;
        tickDayMode = dayMode;
        if (old != null && !old.isRecycled()) {
            old.recycle();
        }
    }

    private void drawTickNumber(float center, float unitScale, int speedKmh, float angle) {
        String label = TICK_LABELS[speedKmh / ClusterSkinGeometry.TICK_STEP_KMH];
        if (label.isEmpty()) {
            return;
        }
        ClusterSkinGeometry.pointOnCircle(center, center,
                ClusterSkinGeometry.TICK_NUMBER_RADIUS * unitScale, angle, pointXY);
        tickTextPaint.getFontMetrics(fontMetrics);
        float baseline = ClusterSkinGeometry.centerBaseline(
                pointXY[1], fontMetrics.ascent, fontMetrics.descent);
        tickCanvas.drawText(label, pointXY[0], baseline, tickTextPaint);
    }

    /** 省略缓存槽：命中时 0 次 measureText、0 次 substring 分配。 */
    private static final class TextSlot {
        private String lastRaw;
        private float lastMaxW = Float.NaN;
        private float lastSize = Float.NaN;
        private Paint.Align lastAlign;
        private String result = "";

        String resolve(String raw, float maxW, float size, Paint.Align align,
                       ClusterSkinText.WidthMeasurer measurer, Paint measurePaint, boolean bold) {
            if (raw.equals(lastRaw) && Float.compare(maxW, lastMaxW) == 0
                    && Float.compare(size, lastSize) == 0 && align == lastAlign) {
                return result;
            }
            measurePaint.setTextSize(size);
            measurePaint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            result = ClusterSkinText.ellipsize(raw, maxW, measurer);
            lastRaw = raw;
            lastMaxW = maxW;
            lastSize = size;
            lastAlign = align;
            return result;
        }
    }
}
