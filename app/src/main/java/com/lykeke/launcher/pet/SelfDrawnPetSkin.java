package com.lykeke.launcher.pet;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * 自绘光球精灵（零图片素材、零 {@code R.drawable} 引用）。
 *
 * <p><b>形象怎么来的</b>：取本工程 logo 的<b>「光」与配色</b>，不取它的形。logo 是
 * 144×144 带圆角底的方形位图，塞进圆形悬浮球会露方角、而且动不了；所以这里画的是
 * <b>正圆核心 + 外圈柔光 + 两只发光眼睛</b>的光球：核心用青→蓝的对角线性渐变
 * （{@code accent_cyan} → {@code accent_blue}，都是既有令牌），外圈是同心径向渐变，
 * 只用 {@code alpha} 控强度。不做嘴、不做手、不做腿。
 *
 * <p><b>四态只靠形状 + 亮度 + 位移</b>：
 * <table border="1">
 *   <tr><th>状态</th><th>眼睛</th><th>光晕</th><th>额外交代</th></tr>
 *   <tr><td>IDLE</td><td>半睁（55% 高）</td><td>4 秒一个来回的缓慢呼吸</td><td>—</td></tr>
 *   <tr><td>ACTIVE</td><td>睁大 + 更亮</td><td>600ms 一拍脉动，核心随拍微胀</td><td>—</td></tr>
 *   <tr><td>SLEEPING</td><td>闭成两条下弯弧</td><td>恒定压到 35%</td><td>右侧飘两个小点</td></tr>
 *   <tr><td>ALERT</td><td>瞳孔向圆心内侧收 12%（像在看人）</td><td>先亮后收</td><td>900ms 一圈外扩消失环</td></tr>
 * </table>
 *
 * <p><b>颜色从哪来</b>：{@link PetPalette} 一处收口——核心两端色取 {@code colors.xml} 的
 * {@code accent_cyan} / {@code accent_blue}，眼睛用 {@code fg}。本类<b>不写任何颜色字面量</b>
 * （只有 alpha 掩码与 {@code Color.TRANSPARENT}），也不新增颜色令牌。
 *
 * <p><b>性能</b>：{@link Paint} 与 {@link Shader} 在构造与 {@link #resize} 时备好，
 * {@code draw} 里<b>一个对象都不 new</b>——20fps 下每秒 20 次 {@code new Paint()}
 * 在老车机上就是一路 GC。刷新节奏由 {@link PetSurface} 统一控制，本类只负责「画一帧」。
 */
public final class SelfDrawnPetSkin implements PetSkin {

    /** 休眠态光晕亮度：压到 35%。 */
    private static final float SLEEP_GLOW_SCALE = 0.35f;

    /** 待机态光晕呼吸下限（与动效层 0.55 呼吸下限同一口径）。 */
    private static final float IDLE_GLOW_MIN = 0.55f;

    /**
     * 外圈柔光的半径（相对核心半径）：本类画到的<b>最外层</b>。
     *
     * <p>做「视图够不够大」的判据基准——它一旦超过视图内切圆，屏幕上就只剩中间那个核心，
     * 柔光与扩散环全被方框切掉。
     */
    static final float GLOW_OUTER_RATIO = 2.60f;

    /**
     * 为了让最外层图形完整落进视图，给边界留的余量（4%）：描边半宽 + 抗锯齿。
     */
    private static final float FIT_MARGIN = 0.96f;

    /**
     * 核心半径占视图短边的比例。
     *
     * 真因是一条纯算术：视图内切圆只有短边的一半（{@code 0.5}），而柔光画到
     * {@code 0.34 × 2.60 = 0.884}——<b>超过一半近一倍</b>。于是柔光与扩散环从第一帧起
     * 就在视图外，屏幕上只剩一个核心圆，动画压根没露过面。
     *
     * <p>这个值不再手写，而是由 {@link #GLOW_OUTER_RATIO} 反算：{@code 0.5 × 0.96 / 2.60 ≈ 0.185}。
     * 两者相乘刚好落在内切圆里，改任何一个另一个自动跟着对——这正是上一版出错的根因
     * （两个数字各写一份，谁也不知道谁跟谁有关）。容器尺寸由 {@code PetBubble.PET_SCALE}
     * 同比放大，因此核心在屏幕上的观感大小不变。
     */
    static final float CORE_SCALE = 0.5f * FIT_MARGIN / GLOW_OUTER_RATIO;

    /**
     * 扩散环的起止半径（相对核心半径）。
     *
     * <p><b>结束值从 2.85 收到 2.55</b>：它要落在柔光（{@link #GLOW_OUTER_RATIO} = 2.60）之内，
     * 否则环消失时仍会顶到视图边缘。收窄之后环依然是从核心外侧一路扩到接近边缘的完整一圈。
     */
    static final float ALERT_RING_START = 1.45f;
    static final float ALERT_RING_END = 2.55f;

    /** 眼睛中心的横 / 纵偏移（占核心半径）。 */
    private static final float EYE_OFFSET_X = 0.38f;
    private static final float EYE_OFFSET_Y = -0.10f;

    /** 眼睛半宽、满睁半高（占核心半径）。 */
    private static final float EYE_HALF_W = 0.13f;
    private static final float EYE_FULL_H = 0.11f;

    /** 待机「半睁」的高度比例。 */
    private static final float EYE_HALF_OPEN = 0.55f;

    /** 提醒态瞳孔内收比例（占眼睛宽）。 */
    private static final float ALERT_PUPIL_SHIFT = 0.12f;

    /** 休眠小点的半径（占核心半径）与横向间距。 */
    private static final float SLEEP_DOT_R = 0.075f;
    private static final float SLEEP_DOT_GAP = 0.48f;

    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eyePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF body = new RectF();

    private final int cyan;
    private final int blue;

    private float centerX;
    private float centerY;
    private float radius;

    private Shader coreGradient;
    private Shader outerGlow;
    private Shader innerGlow;

    /**
     * @param palette 配色来源；null 时用与令牌同值的兜底（见 {@link PetPalette}）
     */
    public SelfDrawnPetSkin(PetPalette palette) {
        PetPalette source = palette == null ? PetPalette.fallback() : palette;
        this.cyan = source.cyan();
        this.blue = source.blue();
        corePaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        eyePaint.setStyle(Paint.Style.FILL);
        eyePaint.setColor(source.eye());
        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(source.eye());
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setColor(source.eye());
    }

    /**
     * 视图尺寸变了：重算圆心、半径与三组渐变。
     *
     * <p>只在 {@code onSizeChanged} 里调，不在 {@code draw} 里调——每帧重建
     * {@link Shader} 就是每帧分配一块内存。
     *
     * @param width  视图宽（像素）
     * @param height 视图高（像素）
     */
    public void resize(int width, int height) {
        int w = Math.max(0, width);
        int h = Math.max(0, height);
        centerX = w / 2f;
        centerY = h / 2f;
        radius = Math.min(w, h) * CORE_SCALE;
        if (radius <= 0f) {
            return;
        }
        coreGradient = new LinearGradient(centerX - radius, centerY - radius,
                centerX + radius, centerY + radius, cyan, blue, Shader.TileMode.CLAMP);
        outerGlow = ring(radius * GLOW_OUTER_RATIO, 110, 40);
        innerGlow = ring(radius * 1.75f, 150, 60);
    }

    /** 核心圆半径（供单测断言「眼睛画在圆内」与尺寸合理性）。 */
    public float radius() {
        return radius;
    }

    @Override
    public void draw(Canvas canvas, PetState state, long progressMs) {
        if (canvas == null || state == null || radius <= 0f) {
            return;
        }
        long cycle = state.cycleMs();
        long phase = cycle <= 0L ? 0L : progressMs % cycle;
        float breath = breathOf(state, phase, cycle);
        drawGlow(canvas, state, breath);
        if (state == PetState.ALERT) {
            drawPulseRing(canvas, (float) phase / (float) cycle);
        }
        drawCore(canvas, state, breath);
        if (state == PetState.SLEEPING) {
            drawClosedEyes(canvas);
            drawSleepDots(canvas, phase, cycle);
        } else {
            drawEyes(canvas, state);
        }
    }

    // ---------------- 分步绘制 ----------------

    /** 外圈柔光：两层同心径向渐变，只用 alpha 表达强度。 */
    private void drawGlow(Canvas canvas, PetState state, float breath) {
        int base = state == PetState.SLEEPING ? 34 : 96;
        int alpha = clampAlpha((int) (base * breath));
        glowPaint.setAlpha(alpha);
        glowPaint.setShader(outerGlow);
        canvas.drawCircle(centerX, centerY, radius * GLOW_OUTER_RATIO, glowPaint);
        glowPaint.setAlpha(clampAlpha(alpha + 40));
        glowPaint.setShader(innerGlow);
        canvas.drawCircle(centerX, centerY, radius * 1.75f, glowPaint);
    }

    /** 核心正圆：青 → 蓝的对角线性渐变；ACTIVE 时随节拍微胀。 */
    private void drawCore(Canvas canvas, PetState state, float breath) {
        float r = state == PetState.ACTIVE ? radius * (1f + breath * 0.04f) : radius;
        corePaint.setShader(coreGradient);
        corePaint.setAlpha(state == PetState.SLEEPING ? 210 : 255);
        canvas.drawCircle(centerX, centerY, r, corePaint);
    }

    /** 两只睁着的眼睛：同一段代码画两次，不复制两份。 */
    private void drawEyes(Canvas canvas, PetState state) {
        float offsetX = radius * EYE_OFFSET_X;
        float offsetY = radius * EYE_OFFSET_Y;
        float halfW = radius * EYE_HALF_W;
        float halfH = radius * EYE_FULL_H * (state == PetState.IDLE ? EYE_HALF_OPEN : 1f);
        float shift = state == PetState.ALERT ? halfW * ALERT_PUPIL_SHIFT : 0f;
        eyePaint.setAlpha(state == PetState.ACTIVE ? 255 : 235);
        fillOval(canvas, centerX - offsetX - shift, centerY + offsetY, halfW, halfH);
        fillOval(canvas, centerX + offsetX + shift, centerY + offsetY, halfW, halfH);
    }

    /** 休眠闭眼：两条向下弯的弧（用描边圆的一段画出来，不引 {@code Path}）。 */
    private void drawClosedEyes(Canvas canvas) {
        float offsetX = radius * EYE_OFFSET_X;
        float offsetY = radius * EYE_OFFSET_Y;
        float arcR = radius * EYE_HALF_W * 1.15f;
        arcPaint.setAlpha(200);
        arcPaint.setStrokeWidth(Math.max(1.5f, radius * 0.055f));
        drawArc(canvas, centerX - offsetX, centerY + offsetY, arcR);
        drawArc(canvas, centerX + offsetX, centerY + offsetY, arcR);
    }

    /** 休眠小点：右侧两个，随时间上下错峰浮动（极慢，一眼看去像在打呼）。 */
    private void drawSleepDots(Canvas canvas, long phase, long cycle) {
        float dotR = radius * SLEEP_DOT_R;
        long half = Math.max(1L, cycle / 2L);
        float liftA = liftOf(phase, half);
        float liftB = liftOf((phase + half / 2L) % Math.max(1L, cycle), half);
        float baseX = centerX + radius * (1f + SLEEP_DOT_GAP);
        float baseY = centerY - radius * 0.55f;
        dotPaint.setAlpha(170);
        canvas.drawCircle(baseX, baseY - liftA, dotR, dotPaint);
        dotPaint.setAlpha(110);
        canvas.drawCircle(baseX + dotR * 2.2f, baseY - dotR * 2.4f - liftB, dotR * 0.78f, dotPaint);
        dotPaint.setAlpha(255);
    }

    /** 提醒扩散环：从内向外扩并逐渐消失。 */
    private void drawPulseRing(Canvas canvas, float t) {
        float r = radius * (ALERT_RING_START + (ALERT_RING_END - ALERT_RING_START) * t);
        arcPaint.setStrokeWidth(Math.max(1.5f, radius * 0.09f));
        arcPaint.setAlpha(clampAlpha((int) (170f * (1f - t))));
        canvas.drawCircle(centerX, centerY, r, arcPaint);
        arcPaint.setAlpha(255);
    }

    // ---------------- 相位与亮度 ----------------

    /**
     * 本帧亮度系数（0~1）：四态各走一条曲线。
     *
     * <ul>
     *   <li>IDLE —— {@code 0.55 + 0.45 * cos²(πt)}，4 秒一个来回的缓慢呼吸；</li>
     *   <li>ACTIVE —— {@code 0.65 + 0.35 * 三角波}，600ms 一拍；</li>
     *   <li>SLEEPING —— 恒定 {@link #SLEEP_GLOW_SCALE}；</li>
     *   <li>ALERT —— {@code 1 - t}：先亮后收，配合同一帧的扩散环。</li>
     * </ul>
     *
     * <p>包级可见供单测直接验曲线端点。
     *
     * @param state 状态
     * @param phase 本状态内的相位（毫秒，已取模）
     * @param cycle 本状态的周期
     */
    static float breathOf(PetState state, long phase, long cycle) {
        if (state == null) {
            return 1f;
        }
        float t = cycle <= 0L ? 0f : (float) phase / (float) cycle;
        if (state == PetState.IDLE) {
            double wave = 0.5 + 0.5 * Math.cos(2 * Math.PI * t);
            return (float) (IDLE_GLOW_MIN + (1f - IDLE_GLOW_MIN) * wave);
        }
        if (state == PetState.ACTIVE) {
            return 0.65f + 0.35f * (1f - Math.abs(2f * t - 1f));
        }
        if (state == PetState.SLEEPING) {
            return SLEEP_GLOW_SCALE;
        }
        return Math.max(0f, 1f - t);
    }

    /** 小点浮起量：半周期一个来回，最高 0.16 个半径。 */
    private float liftOf(long phase, long half) {
        if (half <= 0L) {
            return 0f;
        }
        float t = (float) (phase % half) / (float) half;
        return radius * 0.16f * (1f - Math.abs(2f * t - 1f));
    }

    // ---------------- 小工具 ----------------

    private void fillOval(Canvas canvas, float cx, float cy, float halfW, float halfH) {
        body.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
        canvas.drawOval(body, eyePaint);
    }

    private void drawArc(Canvas canvas, float cx, float cy, float arcR) {
        body.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
        canvas.drawArc(body, 200f, 140f, false, arcPaint);
    }

    private Shader ring(float r, int alphaStart, int alphaEnd) {
        return new RadialGradient(centerX, centerY, r,
                new int[]{withAlpha(cyan, alphaStart), withAlpha(blue, alphaEnd), Color.TRANSPARENT},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    }

    private static int clampAlpha(int alpha) {
        return Math.max(0, Math.min(255, alpha));
    }

    /** 把既有令牌色补上 alpha；颜色本身一位不改。 */
    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
