package com.lykeke.launcher.cluster.skin;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.lykeke.launcher.R;

import java.util.TimeZone;

/**
 * 三带新能源 HMI 渲染协调器：构造时一次性解码中央车图、预建日夜薄底板/光晕位图、
 * 各区域画笔与渐变 shader；昼夜切换只切色板引用与预建位图选择，不重建 bitmap/shader/Path。
 * 所有字符串格式化、单位拆分与路名限宽截断都在 {@link #render(ClusterSkinState)} 完成。
 */
public final class ClusterSkinRenderer {

    private static final int FIXED_BACKING_COUNT = 3;
    private static final float NUM_SP = 38f;
    private static final float UNIT_SP = 24f;
    private static final float ROAD_SP = 30f;

    private final ClusterSkinPalette paletteDay;
    private final ClusterSkinPalette paletteNight;
    private final ClusterSkinSnapshot snapshot = new ClusterSkinSnapshot();
    private final Typeface typeface;
    private final Paint backingPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint measureNumPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measureUnitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measureRoadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RoadMeasurer roadMeasurer = new RoadMeasurer();
    private final Bitmap[] fixedBackings = new Bitmap[FIXED_BACKING_COUNT];
    private final RectF[] fixedBackingDsts = new RectF[FIXED_BACKING_COUNT];

    private final ClusterSkinTimeSpeedZone timeSpeedZone;
    private final ClusterSkinNavZone navZone;
    private final ClusterSkinCenterZone centerZone;
    private final ClusterSkinTpmsZone tpmsZone;
    private final ClusterSkinEnergyZone energyZone;

    private boolean dayMode = true;
    private ClusterSkinState latestState = ClusterSkinState.empty();
    private long cachedClockBucket = Long.MIN_VALUE;
    private String cachedClockFallback = "";
    private boolean cachedHasPower;
    private int cachedPowerKw = Integer.MIN_VALUE;
    private String cachedDistRaw;
    private float cachedNumAdv;
    private float cachedUnitAdv;
    private String cachedRoadRaw;
    private float cachedRoadMaxW = -1f;
    private boolean cachedHasBatt;
    private int cachedBattPct = Integer.MIN_VALUE;
    private boolean cachedHasFuel;
    private int cachedFuelPct = Integer.MIN_VALUE;
    private final int[] cachedTireBits = new int[]{Integer.MIN_VALUE, Integer.MIN_VALUE,
            Integer.MIN_VALUE, Integer.MIN_VALUE};

    public ClusterSkinRenderer(Resources resources) {
        paletteDay = new ClusterSkinPalette(resources, true);
        paletteNight = new ClusterSkinPalette(resources, false);
        typeface = Typeface.create("sans-serif", Typeface.NORMAL);
        measureNumPaint.setTypeface(typeface);
        measureUnitPaint.setTypeface(typeface);
        measureRoadPaint.setTypeface(typeface);
        roadMeasurer.paint = measureRoadPaint;
        Bitmap car = BitmapFactory.decodeResource(resources, R.drawable.cluster_skin_car);
        timeSpeedZone = new ClusterSkinTimeSpeedZone(typeface, paletteDay);
        navZone = new ClusterSkinNavZone(typeface, paletteDay.scrimDayColor, paletteDay);
        centerZone = new ClusterSkinCenterZone(car, paletteDay, paletteNight);
        tpmsZone = new ClusterSkinTpmsZone(resources, typeface, paletteDay.scrimDayColor, paletteDay);
        energyZone = new ClusterSkinEnergyZone(typeface, paletteDay);
        initFixedBackings(paletteDay.scrimDayColor);
        render(ClusterSkinState.empty());
    }

    private void initFixedBackings(int scrimArgb) {
        for (int i = 0; i < FIXED_BACKING_COUNT; i++) {
            fixedBackings[i] = buildBackingBitmap(i, scrimArgb);
            fixedBackingDsts[i] = backingOuterRect(i);
        }
    }

    static Bitmap buildBackingBitmap(int index, int scrimArgb) {
        float[] inner = new float[4];
        float[] outer = new float[4];
        ClusterSkinGeometry.backingInnerLtrb(index, inner);
        ClusterSkinGeometry.backingOuterLtrb(index, outer);
        float feather = ClusterSkinGeometry.backingFeather(index);
        int cap = ClusterSkinBacking.dayPlateauAlpha(scrimArgb);
        int w = Math.max(1, Math.round(outer[2] - outer[0]));
        int h = Math.max(1, Math.round(outer[3] - outer[1]));
        int rgb = scrimArgb & 16777215;
        int[] pixels = new int[w * h];
        float il = inner[0];
        float it = inner[1];
        float ir = inner[2];
        float ib = inner[3];
        for (int y = 0; y < h; y++) {
            float sy = outer[1] + y + 0.5f;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                float sx = outer[0] + x + 0.5f;
                int a = ClusterSkinBacking.plateauAlphaAt(sx, sy, il, it, ir, ib, feather, cap);
                pixels[row + x] = (a << 24) | rgb;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.setPixels(pixels, 0, w, 0, 0, w, h);
        return bmp;
    }

    static RectF backingOuterRect(int index) {
        float[] r = new float[4];
        ClusterSkinGeometry.backingOuterLtrb(index, r);
        return new RectF(r[0], r[1], r[2], r[3]);
    }

    /** 昼夜切换：只换色板引用与预建日夜位图选择，不重建 bitmap/shader/Path。 */
    public void setDayMode(boolean day) {
        dayMode = day;
        ClusterSkinPalette p = day ? paletteDay : paletteNight;
        timeSpeedZone.setPalette(p);
        navZone.setPalette(p);
        centerZone.setPalette(p);
        tpmsZone.setPalette(p);
        energyZone.setPalette(p);
        snapshot.dayMode = day;
        snapshot.nightMode = !day;
        render(latestState);
    }

    /** 非破坏性释放：预建位图/画笔/路径继续持有供下一帧立即重绘，从不 recycle。 */
    public void release() {
        // 长期持有对象无需销毁，避免离窗或尺寸变化后下一帧出现位图失效或重建抖动。
    }

    /** 非绘制阶段预同步快照字符串与几何填充端点：所有字符串缓存/截断只在这里做。 */
    void render(ClusterSkinState st) {
        ClusterSkinState s = st != null ? st : ClusterSkinState.empty();
        latestState = s;
        snapshot.dayMode = dayMode;
        snapshot.nightMode = !dayMode;
        snapshot.hasNav = s.hasNav();
        snapshot.centerVisible = s.isCenterCarVisible();
        snapshot.tpmsVisible = s.isTpmsVisible();
        syncClock(s);
        snapshot.speedText = s.getSpeedText();
        syncPower(s);
        if (s.hasNav()) {
            syncNav(s);
        }
        syncBattery(s);
        syncFuel(s);
        snapshot.gearIndex = ClusterSkinFormat.selectedGearIndex(s.hasGear(), s.getGear());
        syncTires(s);
    }

    private void syncClock(ClusterSkinState st) {
        if (st.hasClock() && st.getClockText() != null && !st.getClockText().isEmpty()) {
            snapshot.clockText = st.getClockText();
            cachedClockBucket = Long.MIN_VALUE;
            return;
        }
        long now = System.currentTimeMillis();
        long bucket = ClusterSkinFormat.clockMinuteBucket(now);
        if (bucket != cachedClockBucket) {
            cachedClockBucket = bucket;
            cachedClockFallback = ClusterSkinFormat.formatClockHm(now, TimeZone.getDefault());
        }
        snapshot.clockText = cachedClockFallback;
    }

    private void syncPower(ClusterSkinState st) {
        boolean has = st.hasPowerKw();
        int kw = st.getPowerKw();
        snapshot.drawPowerBar = ClusterSkinFormat.shouldDrawPowerBar(has, kw);
        float frac = ClusterSkinFormat.powerFraction(has, kw);
        snapshot.powerBarEndX = ClusterSkinFormat.powerBarEndX(frac);
        if (has != cachedHasPower || kw != cachedPowerKw) {
            cachedHasPower = has;
            cachedPowerKw = kw;
            snapshot.powerText = ClusterSkinFormat.powerText(has, kw);
        }
    }

    private void syncNav(ClusterSkinState st) {
        snapshot.navTurnKind = ClusterSkinFormat.turnKind(st.getNavActionText());
        String dist = st.getDistanceText();
        if (!sameText(dist, cachedDistRaw)) {
            cachedDistRaw = dist;
            snapshot.navNum = ClusterSkinFormat.distanceNumber(dist);
            snapshot.navUnit = ClusterSkinFormat.distanceUnit(dist);
            measureNumPaint.setTextSize(NUM_SP);
            cachedNumAdv = measureNumPaint.measureText(snapshot.navNum);
            measureUnitPaint.setTextSize(UNIT_SP);
            cachedUnitAdv = snapshot.navUnit.isEmpty() ? 0f : measureUnitPaint.measureText(snapshot.navUnit);
        }
        float unitX = ClusterSkinFormat.navUnitX(cachedNumAdv);
        snapshot.navUnitX = unitX;
        boolean hasUnit = !snapshot.navUnit.isEmpty();
        float roadX = ClusterSkinFormat.navRoadX(unitX, cachedUnitAdv, hasUnit);
        snapshot.navRoadX = roadX;
        float maxW = ClusterSkinFormat.navRoadMaxWidth(roadX);
        snapshot.navRoadMaxWidth = maxW;
        String road = st.getNavTitleText();
        if (!sameText(road, cachedRoadRaw) || maxW != cachedRoadMaxW) {
            cachedRoadRaw = road;
            cachedRoadMaxW = maxW;
            measureRoadPaint.setTextSize(ROAD_SP);
            snapshot.navRoad = ClusterSkinText.ellipsize(road, maxW, roadMeasurer);
        }
    }

    private static boolean sameText(String a, String b) {
        return a == b || (a != null && a.equals(b));
    }

    private void syncBattery(ClusterSkinState st) {
        boolean has = st.hasBattery();
        int pct = st.getBatteryPercent();
        if (has != cachedHasBatt || pct != cachedBattPct) {
            cachedHasBatt = has;
            cachedBattPct = pct;
            snapshot.battText = ClusterSkinFormat.percentText(has, pct);
        }
        float bw = ClusterSkinGeometry.BATT_INNER_R - ClusterSkinGeometry.BATT_INNER_L;
        float tw = ClusterSkinGeometry.BATT_BAR_R - ClusterSkinGeometry.BATT_BAR_L;
        snapshot.battInnerRight = ClusterSkinFormat.filledRight(ClusterSkinGeometry.BATT_INNER_L, bw, has, pct);
        snapshot.battBarRight = ClusterSkinFormat.filledRight(ClusterSkinGeometry.BATT_BAR_L, tw, has, pct);
    }

    private void syncFuel(ClusterSkinState st) {
        boolean has = st.hasFuel();
        int pct = st.getFuelPercent();
        if (has != cachedHasFuel || pct != cachedFuelPct) {
            cachedHasFuel = has;
            cachedFuelPct = pct;
            snapshot.fuelText = ClusterSkinFormat.percentText(has, pct);
        }
        float tw = ClusterSkinGeometry.FUEL_BAR_R - ClusterSkinGeometry.FUEL_BAR_L;
        snapshot.fuelBarRight = ClusterSkinFormat.filledRight(ClusterSkinGeometry.FUEL_BAR_L, tw, has, pct);
    }

    private void syncTires(ClusterSkinState st) {
        for (int i = 0; i < 4; i++) {
            float bar = st.getTirePressureBar(i);
            int bits = Float.floatToIntBits(bar);
            if (bits != cachedTireBits[i]) {
                cachedTireBits[i] = bits;
                snapshot.tireText[i] = ClusterSkinFormat.tireValueText(bar);
            }
            int level = st.getTireLevel(i);
            snapshot.tireLevels[i] = level;
            snapshot.tireColorSlot[i] = ClusterSkinFormat.tireColorSlot(level);
        }
    }

    public void drawFrame(Canvas canvas, ClusterSkinState state, float displayedProgress,
            int cardFadeInMask, float cardFadeAlpha) {
        if (canvas == null) {
            return;
        }
        int w = canvas.getWidth();
        int h = canvas.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float scale = ClusterSkinGeometry.scaleFor(w, h);
        float dx = ClusterSkinGeometry.offsetXFor(w, h);
        float dy = ClusterSkinGeometry.offsetYFor(w, h);
        int save = canvas.save();
        canvas.translate(dx, dy);
        canvas.scale(scale, scale);
        drawDayBackings(canvas);
        float navFade = ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_NAV, cardFadeInMask, cardFadeAlpha);
        float centerFade = ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_CENTER, cardFadeInMask, cardFadeAlpha);
        float tpmsFade = ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_TPMS, cardFadeInMask, cardFadeAlpha);
        timeSpeedZone.draw(canvas, snapshot, 1f);
        navZone.draw(canvas, snapshot, navFade);
        centerZone.draw(canvas, snapshot, centerFade);
        tpmsZone.draw(canvas, snapshot, tpmsFade);
        energyZone.draw(canvas, snapshot);
        canvas.restoreToCount(save);
    }

    private void drawDayBackings(Canvas canvas) {
        if (!dayMode) {
            return;
        }
        for (int i = 0; i < FIXED_BACKING_COUNT; i++) {
            canvas.drawBitmap(fixedBackings[i], null, fixedBackingDsts[i], backingPaint);
        }
    }

    private static final class RoadMeasurer implements ClusterSkinText.WidthMeasurer {
        private Paint paint;

        @Override
        public float measure(String text, int start, int end) {
            return paint.measureText(text, start, end);
        }
    }
}
