package com.lykeke.launcher.cluster.skin;

/**
 * 「三带新能源 HMI」附章 §C 逻辑几何与缩放换算（1920×720 基准，纯 Java 零 Android 依赖）。
 *
 * <p>坐标系为 1920×720 逻辑画布；渲染器按 {@code min(w/1920, h/720)} 等比完整放下并居中留白。
 * 本类所有矩形输出均写入调用方传入的 {@code float[]{l,t,r,b}} 数组，绝不 new RectF，
 * 因此同一组方法同时服务 Android 绘制端与纯 JVM 单测。
 */
public final class ClusterSkinGeometry {

    public static final float BASE_WIDTH = 1920f;
    public static final float BASE_HEIGHT = 720f;
    public static final int MIN_DISPLAY_WIDTH_PX = 1024;
    public static final int MIN_DISPLAY_HEIGHT_PX = 600;
    public static final float MAX_SPEED_KMH = 200f;

    /** 历史状态车道字段的收敛上限（State 内部复用做掩码截断；本皮肤 UI 不画车道格）。 */
    public static final int MAX_VISIBLE_LANES = 3;

    /** 中央底台窄带文字与 READY/挡位字色对比参考用的绘制区域编号。 */
    public static final int ZONE_SPEED = 0;
    public static final int ZONE_CENTER = 1;
    public static final int ZONE_TPMS = 2;
    public static final int ZONE_NAV = 3;
    public static final int ZONE_COUNT = 4;

    /** 可随存在性/让位淡入淡出的 3 个可选区域位掩码（时间与速度等常驻区不在掩码内）。 */
    public static final int MASK_NAV = 1;
    public static final int MASK_CENTER = 2;
    public static final int MASK_TPMS = 4;

    // ---- 左上时间 / 左带速度功率 / 竖向发丝线 ----
    public static final float CLOCK_X = 90f;
    public static final float CLOCK_BASELINE_Y = 92f;
    public static final float CLOCK_SP = 34f;

    public static final float SPEED_CENTER_X = 225f;
    public static final float SPEED_BASELINE_Y = 352f;
    public static final float SPEED_SP = 212f;
    public static final float SPEED_UNIT_X = 225f;
    public static final float SPEED_UNIT_BASELINE_Y = 404f;
    public static final float SPEED_UNIT_SP = 28f;

    public static final float POWER_TRACK_LEFT = 92f;
    public static final float POWER_TRACK_RIGHT = 358f;
    public static final float POWER_TRACK_Y = 470f;
    public static final float POWER_TRACK_WIDTH = 5f;
    public static final float POWER_ZERO_X = 225f;
    public static final float POWER_ZERO_TOP = 462f;
    public static final float POWER_ZERO_BOTTOM = 478f;
    public static final float POWER_ZERO_WIDTH = 2f;
    public static final float POWER_LABEL_X = 358f;
    public static final float POWER_LABEL_BASELINE_Y = 452f;
    public static final float POWER_LABEL_SP = 20f;

    public static final float DIVIDER_X = 430f;
    public static final float DIVIDER_TOP = 190f;
    public static final float DIVIDER_BOTTOM = 520f;
    public static final float DIVIDER_WIDTH = 2f;

    // ---- 顶部导航窄带（仅 hasNav 时出现） ----
    public static final float NAV_BAND_LEFT = 430f;
    public static final float NAV_BAND_TOP = 0f;
    public static final float NAV_BAND_RIGHT = 1490f;
    public static final float NAV_BAND_BOTTOM = 132f;
    public static final float NAV_ICON_CENTER_X = 784f;
    public static final float NAV_ICON_CENTER_Y = 44f;
    public static final float NAV_ICON_STROKE = 4.5f;
    public static final float NAV_UNIT_BASELINE_Y = 80f;
    public static final float NAV_TEXT_BASELINE_Y = 80f;
    public static final float NAV_TEXT_SP_DISTANCE = 38f;
    public static final float NAV_TEXT_SP_UNIT = 24f;
    public static final float NAV_TEXT_SP_ROAD = 30f;

    // ---- 中央底台：车图（不旋转）/ 暖光晕 / 地影 / 底部能量波浪 ----
    public static final float CAR_DST_LEFT = 624f;
    public static final float CAR_DST_TOP = 170f;
    public static final float CAR_DST_RIGHT = 1296f;
    public static final float CAR_DST_BOTTOM = 510f;
    public static final float CAR_CENTER_X = (CAR_DST_LEFT + CAR_DST_RIGHT) * 0.5f;
    public static final float CAR_DST_WIDTH = CAR_DST_RIGHT - CAR_DST_LEFT;
    public static final float CAR_DST_HEIGHT = CAR_DST_BOTTOM - CAR_DST_TOP;

    public static final float GLOW_CENTER_X = 960f;
    public static final float GLOW_CENTER_Y = 370f;
    public static final float GLOW_RX = 400f;
    public static final float GLOW_RY = 210f;
    public static final int GLOW_BMP_WIDTH = 800;
    public static final int GLOW_BMP_HEIGHT = 420;
    public static final float GLOW_DRAW_LEFT = GLOW_CENTER_X - GLOW_RX;
    public static final float GLOW_DRAW_TOP = GLOW_CENTER_Y - GLOW_RY;

    public static final float SHADOW_CENTER_X = 960f;
    public static final float SHADOW_CENTER_Y = 500f;
    public static final float SHADOW_RX = 255f;
    public static final float SHADOW_RY = 16f;
    public static final int SHADOW_BMP_WIDTH = 510;
    public static final int SHADOW_BMP_HEIGHT = 32;
    public static final float SHADOW_DRAW_LEFT = SHADOW_CENTER_X - SHADOW_RX;
    public static final float SHADOW_DRAW_TOP = SHADOW_CENTER_Y - SHADOW_RY;

    // 能量波浪精确路径：M 500 690 C 600 690, 622 632, 720 632 L 1200 632 C 1298 632, 1320 690, 1420 690
    public static final float WAVE_START_X = 500f;
    public static final float WAVE_START_Y = 690f;
    public static final float WAVE_C1_X = 600f;
    public static final float WAVE_C1_Y = 690f;
    public static final float WAVE_C2_X = 622f;
    public static final float WAVE_C2_Y = 632f;
    public static final float WAVE_P2_X = 720f;
    public static final float WAVE_P2_Y = 632f;
    public static final float WAVE_P3_X = 1200f;
    public static final float WAVE_P3_Y = 632f;
    public static final float WAVE_C3_X = 1298f;
    public static final float WAVE_C3_Y = 632f;
    public static final float WAVE_C4_X = 1320f;
    public static final float WAVE_C4_Y = 690f;
    public static final float WAVE_END_X = 1420f;
    public static final float WAVE_END_Y = 690f;
    public static final float WAVE_LINE_WIDTH = 3.5f;
    public static final float WAVE_GLOW_WIDTH = 16f;

    // ---- 右胎压区（LynkCarPainter 旋转 90° 四值读数） ----
    public static final float TPMS_CENTER_X = 1690f;
    public static final float TPMS_CENTER_Y = 330f;
    public static final float TPMS_ROTATION_DEG = 90f;
    public static final float TPMS_CAR_LEN = 162f;
    public static final float TPMS_CAR_ASPECT = 1.95f;
    public static final float TPMS_CAR_HALF_W = 81f;
    public static final float TPMS_CAR_HALF_H = TPMS_CAR_HALF_W / TPMS_CAR_ASPECT;

    public static final float TPMS_LEFT_VALUE_X = 1572f;
    public static final float TPMS_RIGHT_VALUE_X = 1808f;
    public static final float TPMS_FL_VALUE_Y = 212f;
    public static final float TPMS_FL_BAR_Y = 236f;
    public static final float TPMS_FR_VALUE_Y = 212f;
    public static final float TPMS_FR_BAR_Y = 236f;
    public static final float TPMS_RL_VALUE_Y = 437f;
    public static final float TPMS_RL_BAR_Y = 461f;
    public static final float TPMS_RR_VALUE_Y = 437f;
    public static final float TPMS_RR_BAR_Y = 461f;
    public static final float TPMS_VALUE_SP = 38f;
    public static final float TPMS_UNIT_SP = 17f;

    // ---- 左下电量 / 油量 / 底部分隔发丝线 ----
    public static final float BATT_CIRCLE_X = 105f;
    public static final float BATT_CIRCLE_Y = 679f;
    public static final float BATT_CIRCLE_R = 17f;
    public static final float BATT_FRAME_L = 126f;
    public static final float BATT_FRAME_T = 668f;
    public static final float BATT_FRAME_R = 172f;
    public static final float BATT_FRAME_B = 694f;
    public static final float BATT_FRAME_RADIUS = 5f;
    public static final float BATT_ICON_STROKE = 2f;
    public static final float BATT_CAP_L = 173f;
    public static final float BATT_CAP_T = 675f;
    public static final float BATT_CAP_R = 177f;
    public static final float BATT_CAP_B = 687f;
    public static final float BATT_INNER_L = 128f;
    public static final float BATT_INNER_T = 670f;
    public static final float BATT_INNER_R = 170f;
    public static final float BATT_INNER_B = 692f;
    public static final float BATT_BAR_L = 126f;
    public static final float BATT_BAR_T = 702f;
    public static final float BATT_BAR_R = 276f;
    public static final float BATT_BAR_B = 706f;
    public static final float BATT_BAR_RADIUS = 2f;
    public static final float BATT_PCT_X = 192f;

    public static final float FUEL_BODY_L = 350f;
    public static final float FUEL_BODY_T = 662f;
    public static final float FUEL_BODY_R = 374f;
    public static final float FUEL_BODY_B = 694f;
    public static final float FUEL_BODY_RADIUS = 4f;
    public static final float FUEL_ICON_STROKE = 2.4f;
    public static final float FUEL_WIN_L = 355f;
    public static final float FUEL_WIN_T = 669f;
    public static final float FUEL_WIN_R = 369f;
    public static final float FUEL_WIN_B = 678f;
    public static final float FUEL_BAR_L = 366f;
    public static final float FUEL_BAR_T = 702f;
    public static final float FUEL_BAR_R = 502f;
    public static final float FUEL_BAR_B = 706f;
    public static final float FUEL_BAR_RADIUS = 2f;
    public static final float FUEL_PCT_X = 402f;

    public static final float ENERGY_TEXT_BASELINE_Y = 691f;
    public static final float ENERGY_TEXT_SP = 30f;
    public static final float HAIRLINE_Y = 624f;
    public static final float HAIRLINE_LEFT_L = 90f;
    public static final float HAIRLINE_LEFT_R = 560f;
    public static final float HAIRLINE_RIGHT_L = 1510f;
    public static final float HAIRLINE_RIGHT_R = 1830f;
    public static final float HAIRLINE_WIDTH = 1.5f;

    // ---- 右下 READY 与 PRND ----
    public static final float READY_X = 1548f;
    public static final float READY_BASELINE_Y = 688f;
    public static final float READY_SP = 21f;
    public static final float GEAR_P_X = 1652f;
    public static final float GEAR_R_X = 1704f;
    public static final float GEAR_N_X = 1756f;
    public static final float GEAR_D_X = 1808f;
    public static final float GEAR_BASELINE_Y = 688f;
    public static final float GEAR_SP = 22f;
    public static final float GEAR_SELECTED_SP = 23f;
    public static final float GEAR_BOX_HALF_W = 20f;
    public static final float GEAR_BOX_TOP = 660f;
    public static final float GEAR_BOX_BOTTOM = 698f;
    public static final float GEAR_BOX_RADIUS = 8f;

    // ---- 日间薄底板台阶（8 块内芯全平面区 + 羽化半宽；夜间一律不画） ----
    public static final int BACKING_PLATE_COUNT = 8;
    public static final int BACKING_LEFT_MAIN = 0;
    public static final int BACKING_BOTTOM_LEFT = 1;
    public static final int BACKING_BOTTOM_RIGHT = 2;
    public static final int BACKING_NAV = 3;
    public static final int BACKING_TPMS_FIRST = 4;

    private static final float[][] BACKING_INNER = {
            {80f, 58f, 366f, 480f},
            {82f, 656f, 484f, 706f},
            {1538f, 654f, 1834f, 706f},
            {758f, 18f, 1448f, 92f},
            {1494f, 172f, 1576f, 244f},
            {1804f, 172f, 1890f, 244f},
            {1494f, 398f, 1576f, 470f},
            {1804f, 398f, 1890f, 470f}
    };
    private static final float[] BACKING_FEATHER = {24f, 12f, 12f, 16f, 10f, 10f, 10f, 10f};

    private ClusterSkinGeometry() {
    }

    /** 0~1 截断：NaN 归 0，负值归 0，超 1 归 1。 */
    public static float clamp01(float v) {
        if (Float.isNaN(v) || v <= 0f) {
            return 0f;
        }
        return v >= 1f ? 1f : v;
    }

    /** 0~200 km/h 进度比例（兼容 State/View 车速进度接口；皮肤数字直读 getSpeedText）。 */
    public static float speedFraction(float speedKmh) {
        if (Float.isNaN(speedKmh) || speedKmh <= 0f) {
            return 0f;
        }
        return Math.min(speedKmh / MAX_SPEED_KMH, 1f);
    }

    /** 逻辑画布缩放系数：min(w/1920, h/720)，非正尺寸返回 0（等比完整放下不裁切）。 */
    public static float scaleFor(int viewWidthPx, int viewHeightPx) {
        if (viewWidthPx <= 0 || viewHeightPx <= 0) {
            return 0f;
        }
        float byWidth = (float) viewWidthPx / BASE_WIDTH;
        float byHeight = (float) viewHeightPx / BASE_HEIGHT;
        return Math.min(byWidth, byHeight);
    }

    /** 逻辑画布水平居中留白偏移：(w - 1920*scale) / 2，恒非负。 */
    public static float offsetXFor(int viewWidthPx, int viewHeightPx) {
        float scale = scaleFor(viewWidthPx, viewHeightPx);
        return scale <= 0f ? 0f : (viewWidthPx - BASE_WIDTH * scale) / 2f;
    }

    /** 逻辑画布垂直居中留白偏移：(h - 720*scale) / 2，恒非负。 */
    public static float offsetYFor(int viewWidthPx, int viewHeightPx) {
        float scale = scaleFor(viewWidthPx, viewHeightPx);
        return scale <= 0f ? 0f : (viewHeightPx - BASE_HEIGHT * scale) / 2f;
    }

    /** 一次算出 [scale, dx, dy] 写进长度 >=3 的数组，返回是否成功写入。 */
    public static boolean viewportTransform(int viewWidthPx, int viewHeightPx, float[] outScaleDxDy) {
        if (outScaleDxDy == null || outScaleDxDy.length < 3) {
            return false;
        }
        outScaleDxDy[0] = scaleFor(viewWidthPx, viewHeightPx);
        outScaleDxDy[1] = offsetXFor(viewWidthPx, viewHeightPx);
        outScaleDxDy[2] = offsetYFor(viewWidthPx, viewHeightPx);
        return true;
    }

    /** 副屏小于 1024×600 不启用皮肤（纯函数，View.isDisplaySupported 直接委托此处）。 */
    public static boolean isDisplaySupported(int displayWidthPx, int displayHeightPx) {
        return displayWidthPx >= MIN_DISPLAY_WIDTH_PX && displayHeightPx >= MIN_DISPLAY_HEIGHT_PX;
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

    /** 颜色 alpha 乘以系数（纯位运算零分配；与低位掩码等价的位移写法不留十六进制掩码）。 */
    public static int applyAlphaFactor(int color, float factor) {
        float f = clamp01(factor);
        if (f >= 1f) {
            return color;
        }
        int alpha = Math.round(((color >>> 24) & 255) * f);
        return (alpha << 24) | ((color << 8) >>> 8);
    }

    /** 兼容 ClusterSkinState 车道掩码截断（保留原语义，不在本皮肤绘制车道格）。 */
    public static int visibleLaneCount(int laneCount) {
        if (laneCount <= 0) {
            return 0;
        }
        return Math.min(laneCount, MAX_VISIBLE_LANES);
    }

    /** 兼容 ClusterSkinState 车道字段判断（保留原语义，不在本皮肤绘制提示点）。 */
    public static boolean hasMoreLanesHint(int laneCount) {
        return laneCount > MAX_VISIBLE_LANES;
    }

    /** 兼容 ClusterSkinState 推荐掩码判断（保留原语义，不在本皮肤绘制推荐态）。 */
    public static boolean isLaneRecommended(int recommendedMask, int laneIndex) {
        if (laneIndex < 0 || laneIndex >= 31) {
            return false;
        }
        return (recommendedMask & (1 << laneIndex)) != 0;
    }

    /** 三个可选区域的当前可见掩码：导航 hasNav、中央 isCenterCarVisible、胎压 isTpmsVisible。 */
    public static int cardVisibilityMask(ClusterSkinState state) {
        if (state == null) {
            return 0;
        }
        int mask = 0;
        if (state.hasNav()) {
            mask |= MASK_NAV;
        }
        if (state.isCenterCarVisible()) {
            mask |= MASK_CENTER;
        }
        if (state.isTpmsVisible()) {
            mask |= MASK_TPMS;
        }
        return mask;
    }

    /** 某可选区域的当前淡入系数：fadeInMask 含该位时取 clamp01(fadeAlpha)，否则恒 1。 */
    public static float zoneFade(int zoneBit, int fadeInMask, float fadeAlpha) {
        return (fadeInMask & zoneBit) != 0 ? clamp01(fadeAlpha) : 1f;
    }

    /** 挡位序号 0..3 的中心 x（P=1652、R=1704、N=1756、D=1808），越界返回 -1。 */
    public static float gearCenterX(int index) {
        return index == 0 ? GEAR_P_X : index == 1 ? GEAR_R_X : index == 2 ? GEAR_N_X
                : index == 3 ? GEAR_D_X : -1f;
    }

    /** 中央底台车图目标矩形 (624,170,1296,510) 写入 outLtrb。 */
    public static boolean centerCarRect(float[] outLtrb) {
        return writeRect(outLtrb, CAR_DST_LEFT, CAR_DST_TOP, CAR_DST_RIGHT, CAR_DST_BOTTOM);
    }

    /** 顶部导航薄渐变带外框 (430,0,1490,132) 写入 outLtrb（文字仅在其中 x<=1446 内芯）。 */
    public static boolean navBandRect(float[] outLtrb) {
        return writeRect(outLtrb, NAV_BAND_LEFT, NAV_BAND_TOP, NAV_BAND_RIGHT, NAV_BAND_BOTTOM);
    }

    /** 四个区域内容外接框写入 outLtrb：各框严格落在逻辑 (0,0,1920,720) 内部。 */
    public static boolean zoneContentRect(int zone, float[] outLtrb) {
        switch (zone) {
            case ZONE_SPEED:
                return writeRect(outLtrb, 50f, 40f, 410f, 515f);
            case ZONE_CENTER:
                return writeRect(outLtrb, 540f, 160f, 1380f, 700f);
            case ZONE_TPMS:
                return writeRect(outLtrb, 1480f, 160f, 1904f, 484f);
            case ZONE_NAV:
                return writeRect(outLtrb, 434f, 4f, 1486f, 130f);
            default:
                return false;
        }
    }

    /** 第 index 块薄底板的内芯全平面矩形（该矩形内部 alpha 恒等于 plateauAlpha）。 */
    public static boolean backingInnerLtrb(int index, float[] outLtrb) {
        if (index < 0 || index >= BACKING_PLATE_COUNT || !isValidOut(outLtrb)) {
            return false;
        }
        float[] r = BACKING_INNER[index];
        return writeRect(outLtrb, r[0], r[1], r[2], r[3]);
    }

    /** 第 index 块薄底板的羽化外扩半径。 */
    public static float backingFeather(int index) {
        return index >= 0 && index < BACKING_PLATE_COUNT ? BACKING_FEATHER[index] : 0f;
    }

    /** 第 index 块薄底板的外接绘制框：内芯向外扩 feather+2，因此外边缘一圈 alpha 恰为 0。 */
    public static boolean backingOuterLtrb(int index, float[] outLtrb) {
        if (index < 0 || index >= BACKING_PLATE_COUNT || !isValidOut(outLtrb)) {
            return false;
        }
        float[] r = BACKING_INNER[index];
        float pad = BACKING_FEATHER[index] + 2f;
        float l = Math.max(0f, r[0] - pad);
        float t = Math.max(0f, r[1] - pad);
        float right = Math.min(BASE_WIDTH, r[2] + pad);
        float b = Math.min(BASE_HEIGHT, r[3] + pad);
        return writeRect(outLtrb, l, t, right, b);
    }

    /** 该薄底板此刻是否参与绘制：仅日间且对应区域存在（夜间恒 false，夜色薄底 alpha 为 0）。 */
    public static boolean backingRectVisible(int index, boolean dayMode, ClusterSkinState state) {
        if (!dayMode || state == null || index < 0 || index >= BACKING_PLATE_COUNT) {
            return false;
        }
        if (index < BACKING_NAV) {
            return true;
        }
        if (index == BACKING_NAV) {
            return state.hasNav();
        }
        return state.isTpmsVisible();
    }

    /** 当前可见薄底板外接面积之和占整块屏幕的比例（衡量「局部薄底板」占比是否 <40%）。 */
    public static float backingFootprintRatio(boolean dayMode, ClusterSkinState state) {
        float area = 0f;
        for (int i = 0; i < BACKING_PLATE_COUNT; i++) {
            if (backingRectVisible(i, dayMode, state)) {
                area += plateOuterArea(i);
            }
        }
        return area / (BASE_WIDTH * BASE_HEIGHT);
    }

    private static float plateOuterArea(int index) {
        float[] r = BACKING_INNER[index];
        float pad = BACKING_FEATHER[index] + 2f;
        float w = Math.min(BASE_WIDTH, r[2] + pad) - Math.max(0f, r[0] - pad);
        float h = Math.min(BASE_HEIGHT, r[3] + pad) - Math.max(0f, r[1] - pad);
        return Math.max(0f, w) * Math.max(0f, h);
    }

    private static boolean writeRect(float[] out, float l, float t, float r, float b) {
        if (!isValidOut(out)) {
            return false;
        }
        out[0] = l;
        out[1] = t;
        out[2] = r;
        out[3] = b;
        return true;
    }

    private static boolean isValidOut(float[] out) {
        return out != null && out.length >= 4;
    }
}
