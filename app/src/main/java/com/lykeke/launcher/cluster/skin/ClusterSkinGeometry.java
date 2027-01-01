package com.lykeke.launcher.cluster.skin;

/**
 * 三带式仪表皮肤的纯几何与纯渲染计算（零 Android 依赖，JVM 单测可直接跑）。
 *
 * <p>所有矩形 / 坐标写进调用方给的 {@code float[]}（null 或长度不足安全返回 false），
 * 因此 {@code onDraw} 每帧调用本类不会产生任何对象分配。
 */
public final class ClusterSkinGeometry {

    private ClusterSkinGeometry() {
    }

    // 逻辑画布与 480dp 轨道带（§2.1 / §4.2）
    public static final float BASE_WIDTH = 1920f;
    public static final float BASE_HEIGHT = 720f;
    public static final float TRACK_TOP = 120f;
    public static final float TRACK_BOTTOM = 600f;
    public static final float TRACK_HEIGHT = TRACK_BOTTOM - TRACK_TOP;
    public static final float TRACK_CENTER_Y = (TRACK_TOP + TRACK_BOTTOM) / 2f;
    public static final int MIN_DISPLAY_WIDTH_PX = 1024;
    public static final int MIN_DISPLAY_HEIGHT_PX = 600;

    // 左卡片：车道示意（MAIN 玻璃，§2.1 / §2.3）
    public static final float LEFT_CARD_LEFT = 60f;
    public static final float LEFT_CARD_TOP = TRACK_TOP;
    public static final float LEFT_CARD_WIDTH = 360f;
    public static final float LEFT_CARD_HEIGHT = TRACK_HEIGHT;
    public static final float LEFT_CARD_RIGHT = LEFT_CARD_LEFT + LEFT_CARD_WIDTH;
    public static final float CARD_RADIUS_DP = 20f;
    public static final float LANE_INNER_INSET = 24f;
    public static final float LANE_INNER_LEFT = LEFT_CARD_LEFT + LANE_INNER_INSET;
    public static final float LANE_INNER_WIDTH = LEFT_CARD_WIDTH - 2f * LANE_INNER_INSET;

    public static final int MAX_VISIBLE_LANES = 3;
    public static final float LANE_CELL_WIDTH = 96f;
    public static final float LANE_CELL_HEIGHT = 160f;
    public static final float LANE_CELL_GAP = 12f;
    public static final float LANE_CELL_RADIUS = 8f;
    public static final float LANE_ARROW_SIZE = 56f;
    public static final float LANE_HINT_GAP = 28f;
    public static final float LANE_HINT_TEXT_HEIGHT = 22f;
    public static final float LANE_BLOCK_HEIGHT =
            LANE_CELL_HEIGHT + LANE_HINT_GAP + LANE_HINT_TEXT_HEIGHT;
    public static final float LANE_GRID_TOP =
            LEFT_CARD_TOP + (LEFT_CARD_HEIGHT - LANE_BLOCK_HEIGHT) / 2f;
    public static final float LANE_HINT_CENTER_Y =
            LANE_GRID_TOP + LANE_CELL_HEIGHT + LANE_HINT_GAP + LANE_HINT_TEXT_HEIGHT / 2f;
    public static final float MORE_DOT_RADIUS = 2.5f;
    public static final float MORE_DOT_DY = 9f;
    public static final float MORE_DOT_INSET = 11f;

    public static final float FALLBACK_ARROW_X = LEFT_CARD_LEFT + LEFT_CARD_WIDTH / 2f;
    public static final float FALLBACK_ARROW_Y = 330f;
    public static final float FALLBACK_ARROW_SIZE = 124f;
    public static final float FALLBACK_HINT_Y = 448f;

    // 中环 270° 速度环（§2.2）
    // Android drawArc 屏幕角：0° 在 3 点钟方向，正扫角顺时针（y 向下）。
    // 正上方 90° 开口即区间 (225°, 315°)，中点 270°（= -90°，十二点）。
    // 起点取 -45°（315°，右上 1:30），正扫 270° 到 225°（左上 10:30）：
    // 半量程 100km/h 在 90°（正下 6 点），左右对称，开口严格朝上。
    // 设计正文手写的 135° 是数学 y 向上坐标里的 10:30，直接填进 drawArc 会把开口画到下方。
    public static final float RING_CENTER_X = 960f;
    public static final float RING_CENTER_Y = 360f;
    public static final float RING_DIAMETER = 280f;
    public static final float RING_RADIUS = RING_DIAMETER / 2f;
    public static final float RING_STROKE = 10f;
    public static final float MAX_SPEED_KMH = 200f;
    public static final float ARC_START_DEG = -45f;
    public static final float ARC_SPAN_DEG = 270f;
    public static final float OPENING_CENTER_DEG = -90f;
    public static final float TOP_SLOT_CENTER_Y = 236f;
    public static final float SPEED_CENTER_Y = 352f;
    public static final float UNIT_GAP_DP = 4f;

    // 字号按设计文档定档（52 / 32 / 20 / 16sp，对齐 w900dp 横屏大桶设计口径；
    // 不读 values/ 小桶的 30.2 / 16.2 / 14sp 缩小档，也不取非大桶 text_number_main 的小值）。
    public static final float SPEED_TEXT_SP = 52f;
    public static final float TOP_SLOT_SP = 32f;
    public static final float UNIT_SP = 16f;
    public static final float ROAD_NAME_SP = 20f;
    public static final float LYRIC_SP = 16f;

    public static final int TICK_STEP_KMH = 20;
    public static final int TICK_MAJOR_STEP_KMH = 40;
    public static final float TICK_MAJOR_LENGTH = 12f;
    public static final float TICK_MINOR_LENGTH = 6f;
    public static final float TICK_WIDTH = 2f;
    public static final float TICK_OUTER_RADIUS = 164f;
    public static final float TICK_NUMBER_RADIUS = 186f;
    public static final float TICK_BITMAP_LOGICAL = 420f;
    public static final int TICK_BITMAP_MAX_PX = 1024;

    // 右侧两张独立 NAV 玻璃卡（§2.4）
    public static final float RIGHT_CARD_LEFT = 1500f;
    public static final float RIGHT_CARD_WIDTH = 360f;
    public static final float RIGHT_CARD_RIGHT = RIGHT_CARD_LEFT + RIGHT_CARD_WIDTH;
    public static final float CARD_INSET = 16f;
    public static final float NAV_CARD_WITH_LYRIC_H = 260f;
    public static final float LYRIC_CARD_WITH_NAV_H = 200f;
    public static final float LYRIC_CARD_ALONE_H = 260f;
    public static final float CARD_GAP = 20f;
    public static final float NAV_ARROW_SIZE = 34f;
    public static final float NAV_ARROW_TO_TEXT_GAP = 12f;
    public static final float NAV_TITLE_DY = 36f;
    public static final float NAV_DISTANCE_DY = 34f;
    public static final float LYRIC_TEXT_DY = -20f;
    public static final float LYRIC_BAR_DY = 22f;
    public static final float LYRIC_BAR_HEIGHT = 4f;

    public static final float RING_BOX_LEFT = RING_CENTER_X - 180f;
    public static final float RING_BOX_RIGHT = RING_CENTER_X + 180f;
    public static final float BAND_DIVIDER_1_X = (LEFT_CARD_RIGHT + RING_BOX_LEFT) / 2f;
    public static final float BAND_DIVIDER_2_X = (RING_BOX_RIGHT + RIGHT_CARD_LEFT) / 2f;
    public static final float HAIRLINE_DP = 1f;

    /** 0~1 截断：NaN 归 0，负值归 0，超 1 归 1。 */
    public static float clamp01(float v) {
        if (Float.isNaN(v) || v <= 0f) {
            return 0f;
        }
        return v >= 1f ? 1f : v;
    }

    /** 速度环满量程 200 km/h 的 0~1 进度比例。 */
    public static float speedFraction(float speedKmh) {
        if (Float.isNaN(speedKmh) || speedKmh <= 0f) {
            return 0f;
        }
        return Math.min(speedKmh / MAX_SPEED_KMH, 1f);
    }

    /** 比例对应的顺时针扫角（0~270°，恒非负，drawArc 传正 sweep 顺时针画）。 */
    public static float sweepForFraction(float fraction) {
        return ARC_SPAN_DEG * clamp01(fraction);
    }

    /** 速度对应的顺时针扫角（speed/200 封顶，最大 270°）。 */
    public static float progressSweepDegrees(float speedKmh) {
        return sweepForFraction(speedFraction(speedKmh));
    }

    /** 指定车速在屏幕上的角度（用于刻度定位）。 */
    public static float angleForSpeed(float speedKmh) {
        return ARC_START_DEG + progressSweepDegrees(speedKmh);
    }

    /** 动画中间比例对应的弧末端屏幕角。 */
    public static float arcEndAngleDegrees(float fraction) {
        return ARC_START_DEG + sweepForFraction(fraction);
    }

    /** 是否长刻度点（每 40 km/h 一个长刻度，其余每 20 km/h 是小刻度）。 */
    public static boolean isMajorTickKmh(int speedKmh) {
        return speedKmh >= 0 && speedKmh % TICK_MAJOR_STEP_KMH == 0;
    }

    /** 刻度内端半径：长刻度 12dp、小刻度 6dp，外端统一在 {@link #TICK_OUTER_RADIUS}。 */
    public static float tickInnerRadius(boolean major) {
        return TICK_OUTER_RADIUS - (major ? TICK_MAJOR_LENGTH : TICK_MINOR_LENGTH);
    }

    /** 圆上一点的坐标写入 {@code outXY[0..1]}；数组非法返回 false 不写。 */
    public static boolean pointOnCircle(float cx, float cy, float radius, float angleDeg, float[] outXY) {
        if (outXY == null || outXY.length < 2) {
            return false;
        }
        double rad = Math.toRadians(angleDeg);
        outXY[0] = (float) (cx + radius * Math.cos(rad));
        outXY[1] = (float) (cy + radius * Math.sin(rad));
        return true;
    }

    /**
     * 逻辑画布缩放系数：{@code min(w / 1920, h / 720)}；非正尺寸返回 0。
     *
     * <p><b>为什么不是「按短边除以 720」</b>（一期口径 {@code min(w, h) / 720}）：
     * 那个式子只保证<b>高度</b>能放下，宽度乘完可能是 1920×比值的负数偏移——
     * 1280×720 的副屏上画面是 1920×720，左右各被裁掉 320px，左卡（60..420）与
     * 右卡（1500..1860）<b>整块落在可视宽度之外</b>，车主看到的是只剩中环的皮肤。
     *
     * <p>等比「完整放下」取两条边比值的<b>较小者</b>，两张侧卡必定留在屏内，
     * 代价是横向或纵向留白——留白由 {@link #offsetXFor} / {@link #offsetYFor} 居中吸收。
     * 1920×720 与 1024×600 两种屏上结果与旧式相同（比值相等 / 旧式本就按高算大的那个），
     * 差异只出现在「宽高比大于 8:3」的屏上（1280×720、1600×720 这类）。
     */
    public static float scaleFor(int viewWidthPx, int viewHeightPx) {
        if (viewWidthPx <= 0 || viewHeightPx <= 0) {
            return 0f;
        }
        float byWidth = (float) viewWidthPx / BASE_WIDTH;
        float byHeight = (float) viewHeightPx / BASE_HEIGHT;
        return Math.min(byWidth, byHeight);
    }

    /** 逻辑画布水平居中留白偏移：{@code (w - 1920*scale) / 2}，恒非负（等比完整放下不裁切）。 */
    public static float offsetXFor(int viewWidthPx, int viewHeightPx) {
        float scale = scaleFor(viewWidthPx, viewHeightPx);
        return scale <= 0f ? 0f : (viewWidthPx - BASE_WIDTH * scale) / 2f;
    }

    /** 逻辑画布垂直居中留白偏移：{@code (h - 720*scale) / 2}，恒非负。 */
    public static float offsetYFor(int viewWidthPx, int viewHeightPx) {
        float scale = scaleFor(viewWidthPx, viewHeightPx);
        return scale <= 0f ? 0f : (viewHeightPx - BASE_HEIGHT * scale) / 2f;
    }

    /** 一次算出 {@code [scale, dx, dy]} 写进长度 >=3 的数组，返回是否成功写入。 */
    public static boolean viewportTransform(int viewWidthPx, int viewHeightPx, float[] outScaleDxDy) {
        if (outScaleDxDy == null || outScaleDxDy.length < 3) {
            return false;
        }
        outScaleDxDy[0] = scaleFor(viewWidthPx, viewHeightPx);
        outScaleDxDy[1] = offsetXFor(viewWidthPx, viewHeightPx);
        outScaleDxDy[2] = offsetYFor(viewWidthPx, viewHeightPx);
        return true;
    }

    /** §4.2：副屏小于 1024×600 不启用皮肤（供二期宿主挂窗前判断）。 */
    public static boolean isDisplaySupported(int displayWidthPx, int displayHeightPx) {
        return displayWidthPx >= MIN_DISPLAY_WIDTH_PX && displayHeightPx >= MIN_DISPLAY_HEIGHT_PX;
    }

    /**
     * 画布做了 scale 缩放后折算逻辑字号，使屏幕上仍是原 sp 对应的物理像素高度（字号不随缩放缩）。
     *
     * <p>与 {@link #scaleFor} 同口径：本类所有缩放口径（画布、刻度 Bitmap、折字号）
     * 都只认 {@link #scaleFor} 一个数，任何一处另算一遍就会「框缩了字没缩」。
     */
    public static float logicalTextSize(float screenTextSizePx, float scale) {
        return scale > 0f ? screenTextSizePx / scale : screenTextSizePx;
    }

    /** 稳定的 MeasureSpec 尺寸求解：EXACTLY 原值、AT_MOST 取小、UNSPECIFIED 默认值。 */
    public static int stableMeasureSize(int specSize, boolean exact, boolean atMost, int defaultPx) {
        if (exact) {
            return specSize;
        }
        if (atMost) {
            return Math.min(defaultPx, Math.max(0, specSize));
        }
        return Math.max(0, defaultPx);
    }

    /** 实际绘制的车道格数：收敛到 [0, MAX_VISIBLE_LANES=3]。 */
    public static int visibleLaneCount(int laneCount) {
        if (laneCount <= 0) {
            return 0;
        }
        return Math.min(laneCount, MAX_VISIBLE_LANES);
    }

    /** 车道数超过可见格数时，是否画右缘「更多车道」点状提示。 */
    public static boolean hasMoreLanesHint(int laneCount) {
        return laneCount > MAX_VISIBLE_LANES;
    }

    /** 推荐车道掩码某一位是否置位（bit i 对应从左数第 i 格，0 起）。 */
    public static boolean isLaneRecommended(int recommendedMask, int laneIndex) {
        if (laneIndex < 0 || laneIndex >= 31) {
            return false;
        }
        return (recommendedMask & (1 << laneIndex)) != 0;
    }

    /** 第 index 个可见车道格的逻辑坐标 LTRB；越界或车道为 0 时清零返回 false。 */
    public static boolean laneCellRect(int laneCount, int index, float[] outLtrb) {
        if (!isValidOut(outLtrb)) {
            return false;
        }
        int count = visibleLaneCount(laneCount);
        if (index < 0 || index >= count) {
            zeroOut(outLtrb);
            return false;
        }
        float groupW = count * LANE_CELL_WIDTH + (count - 1) * LANE_CELL_GAP;
        float groupLeft = (LEFT_CARD_LEFT + LEFT_CARD_RIGHT - groupW) / 2f;
        float left = groupLeft + index * (LANE_CELL_WIDTH + LANE_CELL_GAP);
        writeRect(outLtrb, left, LANE_GRID_TOP, left + LANE_CELL_WIDTH, LANE_GRID_TOP + LANE_CELL_HEIGHT);
        return true;
    }

    /** 左卡片 LTRB；不可见时写全 0 并返回 false（不可见卡片连背景玻璃都不画）。 */
    public static boolean leftCardRect(ClusterSkinState state, float[] outLtrb) {
        if (!isValidOut(outLtrb)) {
            return false;
        }
        if (state == null || !state.isLeftCardVisible()) {
            zeroOut(outLtrb);
            return false;
        }
        writeRect(outLtrb, LEFT_CARD_LEFT, LEFT_CARD_TOP, LEFT_CARD_RIGHT, LEFT_CARD_TOP + LEFT_CARD_HEIGHT);
        return true;
    }

    /** 右上导航卡 LTRB：有词 260、无词 480 满高（§2.4 / §5.2）。 */
    public static boolean navCardRect(ClusterSkinState state, float[] outLtrb) {
        if (!isValidOut(outLtrb)) {
            return false;
        }
        if (state == null || !state.isNavCardVisible()) {
            zeroOut(outLtrb);
            return false;
        }
        float bottom = state.isLyricCardVisible() ? TRACK_TOP + NAV_CARD_WITH_LYRIC_H : TRACK_BOTTOM;
        writeRect(outLtrb, RIGHT_CARD_LEFT, TRACK_TOP, RIGHT_CARD_RIGHT, bottom);
        return true;
    }

    /** 右下歌词卡 LTRB：与导航同挂 200 高、仅歌词时 260 高在 480 轨道内居中（§2.4 / §2.6）。 */
    public static boolean lyricCardRect(ClusterSkinState state, float[] outLtrb) {
        if (!isValidOut(outLtrb)) {
            return false;
        }
        if (state == null || !state.isLyricCardVisible()) {
            zeroOut(outLtrb);
            return false;
        }
        float top = state.isNavCardVisible() ? LYRIC_TOP_WITH_NAV : LYRIC_TOP_ALONE;
        float bottom = state.isNavCardVisible() ? TRACK_BOTTOM : LYRIC_TOP_ALONE + LYRIC_CARD_ALONE_H;
        writeRect(outLtrb, RIGHT_CARD_LEFT, top, RIGHT_CARD_RIGHT, bottom);
        return true;
    }

    public static final float LYRIC_TOP_WITH_NAV = TRACK_BOTTOM - LYRIC_CARD_WITH_NAV_H;
    public static final float LYRIC_TOP_ALONE = TRACK_TOP + (TRACK_HEIGHT - LYRIC_CARD_ALONE_H) / 2f;

    public static float navContentCenterY(float cardTop, float cardHeight) {
        return cardTop + cardHeight / 2f;
    }

    public static float navTitleCenterY(float cardTop, float cardHeight) {
        return cardTop + cardHeight / 2f - NAV_TITLE_DY;
    }

    public static float navDistanceCenterY(float cardTop, float cardHeight) {
        return cardTop + cardHeight / 2f + NAV_DISTANCE_DY;
    }

    public static float navArrowCenterX(float cardLeft) {
        return cardLeft + CARD_INSET + NAV_ARROW_SIZE / 2f;
    }

    public static float navTitleLeftX(float cardLeft) {
        return cardLeft + CARD_INSET + NAV_ARROW_SIZE + NAV_ARROW_TO_TEXT_GAP;
    }

    public static float navTitleMaxWidth(float cardWidth) {
        return cardWidth - 2f * CARD_INSET - NAV_ARROW_SIZE - NAV_ARROW_TO_TEXT_GAP;
    }

    public static float lyricTextCenterY(float cardTop, float cardHeight) {
        return cardTop + cardHeight / 2f + LYRIC_TEXT_DY;
    }

    public static float lyricBarCenterY(float cardTop, float cardHeight) {
        return cardTop + cardHeight / 2f + LYRIC_BAR_DY;
    }

    /** 歌词进度槽与前景高亮条矩形；progress 越界或 NaN 按 clamp01 收敛。 */
    public static boolean lyricBarRects(float[] cardLtrb, float progress,
                                       float[] outTrack, float[] outFill) {
        if (!isValidOut(cardLtrb) || !isValidOut(outTrack) || !isValidOut(outFill)) {
            return false;
        }
        float cardW = cardLtrb[2] - cardLtrb[0];
        float cardH = cardLtrb[3] - cardLtrb[1];
        float left = cardLtrb[0] + CARD_INSET;
        float width = cardW - 2f * CARD_INSET;
        float top = lyricBarCenterY(cardLtrb[1], cardH) - LYRIC_BAR_HEIGHT / 2f;
        writeRect(outTrack, left, top, left + width, top + LYRIC_BAR_HEIGHT);
        float fillRight = left + width * clamp01(progress);
        writeRect(outFill, left, top, fillRight, top + LYRIC_BAR_HEIGHT);
        return true;
    }

    /** 文字垂直居中于指定中心 y 时的基线（FontMetrics.ascent 为负值）。 */
    public static float centerBaseline(float centerY, float ascent, float descent) {
        return centerY - (ascent + descent) / 2f;
    }

    /** km/h 基线：速度数字底缘下方 4dp（§2.2 与数字间距 4dp）。 */
    public static float unitBaselineBelow(float speedBaseline, float speedDescent, float unitAscent) {
        return speedBaseline + speedDescent + UNIT_GAP_DP - unitAscent;
    }

    /** 颜色 alpha 乘以系数（fade 淡入不破坏玻璃底色自身的透明度，纯位运算零分配）。 */
    public static int applyAlphaFactor(int color, float factor) {
        float f = clamp01(factor);
        if (f >= 1f) {
            return color;
        }
        int alpha = Math.round(((color >>> 24) & 0xFF) * f);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** 卡片可见位掩码：bit0 左车道卡、bit1 右导航卡、bit2 右歌词卡。 */
    public static int cardVisibilityMask(ClusterSkinState state) {
        if (state == null) {
            return 0;
        }
        int mask = 0;
        if (state.isLeftCardVisible()) {
            mask |= 1;
        }
        if (state.isNavCardVisible()) {
            mask |= 2;
        }
        if (state.isLyricCardVisible()) {
            mask |= 4;
        }
        return mask;
    }

    private static void writeRect(float[] out, float l, float t, float r, float b) {
        out[0] = l;
        out[1] = t;
        out[2] = r;
        out[3] = b;
    }

    private static void zeroOut(float[] out) {
        writeRect(out, 0f, 0f, 0f, 0f);
    }

    private static boolean isValidOut(float[] out) {
        return out != null && out.length >= 4;
    }
}
