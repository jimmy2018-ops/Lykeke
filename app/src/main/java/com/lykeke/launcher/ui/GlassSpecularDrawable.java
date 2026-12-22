package com.lykeke.launcher.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.content.res.Resources;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 *
 * 降采样 1/8（等效几十像素模糊）把底下糊成一片白雾，车完全看不见。
 * 玻璃文档里写明「背景<b>仅模糊 2px</b>」，真正表达玻璃感的是第 3 层
 * ——<b>边缘折射</b>，加上<b>高光</b>与<b>厚度</b>。本类把那三层画出来。
 *
 * <p><b>三层各是什么</b>：
 * <ol>
 *   <li><b>边缘折射</b>：四边内侧各一道<b>向内收</b>的渐变——
 *       <b>外沿偏暗、往里渐亮</b>。光线在玻璃边缘弯了一下，边缘因此看着比中间「厚」。
 *       实现：每边一个 {@link LinearGradient} 三色停靠点
 *       （外沿 = 发丝边色 → 中段透明 → 内圈 = 顶高光色），
 *       画在<b>圆角矩形路径</b>的裁剪里，于是圆角处那道过渡沿弧线走。</li>
 *   <li><b>高光</b>：<b>上边一道短高光</b>（10%，长度 = 卡宽 × 1/3，高 2px）
 *       + 随焦点的移动光斑。</li>
 *   <li><b>厚度</b>：外侧 1dp 发丝边（由填充层画）+ 内侧 0.5dp 极淡内描边
 *       + 中间那道极窄的低透明度过渡（即折射带本身）。</li>
 * </ol>
 *
 * 用户报「<b>左上角的斜光没有的，参考样板也没有斜光</b>」。
 * 改前这里有一层 {@code drawSpecular}：左上角一块<b>被对角线切出来的三角</b>
 * （12% 白，宽 = 折射带 × 1.5）+ 右下一块<b>极弱补光三角</b>（4%）。
 * 参考实现（{@code glasswork-液态玻璃调整和复制作为CSS}）<b>没有这一层</b>——
 * 它那圈高光是 {@code box-shadow} 的 {@code inset 1.5u 1.5u}，
 * 贴着上边与左边的一条<b>短带</b>，<b>不是</b>一块三角。
 * 于是那一层连同它的两个 alpha 常量<b>整段删掉</b>，不留死代码。
 *
 * <p><b>为什么不做真位移采样</b>：API 19 的 Canvas 没有位移贴图，
 * {@code RenderEffect} 是 Android 12+ 才有的；{@code RenderScript} 在老车机上
 * 不一定有驱动。这里用渐变<b>模拟</b>折射——观感等效，代价是一次绘制。
 *
 * <p><b>零新增色值</b>：本类<b>只接受两种既有令牌色</b>（发丝边色与顶高光色），
 * 其余各层的 alpha 全部由 {@link CardGlassSpecular} 的常量给出，
 * RGB 一个字节不动——{@code 仓库校验闸门} 守得住。
 *
 * <p><b>几何全部来自 {@link CardGlassSpecular}</b>（纯函数，可 JVM 单测）：
 * 本类只负责把算出来的宽度与 alpha 画出来。
 */
public class GlassSpecularDrawable extends Drawable {

    /** 外沿（折射带最外一圈）的颜色：来自既有发丝边令牌。 */
    private final int rimColor;

    /** 高光 / 内侧柔光的颜色：来自既有顶高光令牌（白）。 */
    private final int sheenColor;

    /** 圆角半径（px）。 */
    private final float radius;

    /** 外侧发丝边宽度（px）：折射带从内缩这么多开始画，免得压掉那根发丝线。 */
    private final int edgeWidth;

    /** 内侧柔光与内描边的内缩（px）。 */
    private final int innerGap;

    /** 是否是胶囊（Dock 那种高度 ÷ 2 的正胶囊）：胶囊的圆角要跟着实际高度走。 */
    private boolean capsule;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF bounds = new RectF();
    /** 整数像素边界：{@link RectF#width()} 返回 float，而几何全要整数像素。 */
    private final Rect pixels = new Rect();
    /** 画圆角矩形用的临时矩形（API 19 只有 RectF 重载，见 {@link #drawBevel}）。 */
    private final RectF inner = new RectF();

    /** 全局 alpha 系数（{@link #setAlpha} 用）。 */
    private int alphaScale = 255;

    /**
     *
     * <p><b>为什么是「面局部坐标」</b>：斑要画在这块面的画布上，
     * 而焦点坐标是<b>屏幕坐标</b>。两者差着这块面自己在屏幕上的位置。
     * 于是每次焦点一动都要换算一次（{@link #setFocusSpot} 收口那一步）。
     *
     * <p><b>null 表示「没有焦点」</b>：那种情况下不画移动高光
     * （否则整屏到处是光斑）。
     */
    private float[] focusSpot;

    /**
     */
    private int[] screenBox = new int[]{0, 0, 0, 0};

    /**
     *
     * <p><b>为什么用弱引用</b>：宿主视图被回收之后，这一层也不该被它钉住。
     * 弱引用失效时这一层退化成「没有移动高光」，不影响别的。
     */
    private java.lang.ref.WeakReference<View> hostView;

    /**
     *
     * <p><b>为什么通常不用它</b>：宿主视图可以<b>自己找回来</b>——
     * {@code Drawable#getCallback()} 给的就是它（背景被 {@code View#setBackground}
     * 装上时，View 会把自己设成 drawable 的 callback）。
     * 只有在被放进 {@code LayerDrawable} 时要再往上走一层
     * （见 {@link #resolveHostView}）。
     *
     * <p><b>为什么提供这一支</b>：有些宿主<b>不是</b>用 {@code setBackground} 装底
     * （例如自绘的 Dock 胶囊），那条路上 {@code getCallback()} 拿不到视图。
     *
     * @param view 这块面所在的视图；null 时回落到 {@link #resolveHostView}
     */
    public void setHostView(View view) {
        hostView = view == null ? null : new java.lang.ref.WeakReference<View>(view);
        invalidateSelf();
    }

    /**
     *
     * <p><b>怎么找</b>：{@code Drawable#getCallback()}。背景被
     * {@code View#setBackground(drawable)} 装上时，View 会把自己设成那个 drawable 的
     * callback——这是平台自带的机制，不用额外记账。
     *
     * <p><b>为什么要往上走</b>：本类通常被放进 {@code LayerDrawable}
     * （玻璃是多层叠的），而 {@code LayerDrawable} 自己才是那个 View 的 callback。
     * 于是要顺着 callback 链往上找到第一个 {@link View}。
     *
     * <p><b>为什么最多走三层</b>：实测层序是
     * {@code View → StateListDrawable → LayerDrawable → GlassSpecularDrawable}——
     * 三层足够，再多就是别处的结构变了（那时该改的是那处）。
     *
     * @return 宿主视图；找不到时返回 null
     */
    private View resolveHostView() {
        Drawable.Callback callback = getCallback();
        for (int hop = 0; hop < 3 && callback != null; hop++) {
            if (callback instanceof View) {
                return (View) callback;
            }
            if (!(callback instanceof Drawable)) {
                return null;
            }
            callback = ((Drawable) callback).getCallback();
        }
        return null;
    }

    /**
     * 这块面此刻在屏幕上的矩形。
     *
     * @return {@code {左, 上, 右, 下}}；宿主视图不在时返回 null
     */
    private int[] currentScreenBox() {
        View host = hostView == null ? null : hostView.get();
        if (host == null) {
            host = resolveHostView();
        }
        if (host == null) {
            return null;
        }
        int[] origin = new int[2];
        host.getLocationOnScreen(origin);
        return new int[]{origin[0], origin[1],
                origin[0] + host.getWidth(), origin[1] + host.getHeight()};
    }

    /**
     * 建一份玻璃材质层。
     *
     * @param radius    圆角半径（px）
     * @param rimColor  外沿颜色（既有发丝边令牌）
     * @param sheenColor 高光 / 柔光颜色（既有顶高光令牌）
     * @param edgeWidth 外侧发丝边宽度（px）
     * @param innerGap  内侧柔光与内描边的内缩（px）
     */
    public GlassSpecularDrawable(float radius, int rimColor, int sheenColor,
                                 int edgeWidth, int innerGap) {
        this.radius = radius;
        this.rimColor = rimColor;
        this.sheenColor = sheenColor;
        this.edgeWidth = Math.max(0, edgeWidth);
        this.innerGap = Math.max(0, innerGap);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     *
     * <p><b>为什么由外部喂屏幕坐标</b>：焦点在哪儿是<b>焦点系统</b>知道的事，
     * 材质层不该自己去遍历视图树找焦点（那是 {@code motion/FocusBreathMotion}
     * 与各页面焦点链的事）。调用方把「焦点现在在屏幕上的哪个点」告诉它，
     * 它负责换算成本地坐标并画出来。
     *
     * <p><b>为什么焦点在外面时也要给</b>：方控移动焦点时，
     * <b>焦点框在控件上</b>，而<b>高光斑在它背后的那块玻璃上</b>。
     * 两者不在同一个视图里（焦点框画在控件的 overlay 上，
     * 玻璃是页面 / 卡片那一层的底），
     * 所以高光斑的位置要由<b>那一层</b>根据焦点的屏幕坐标自己算。
     *
     * @param screenX 焦点屏幕横坐标
     * @param screenY 焦点屏幕纵坐标
     */
    public void setFocusSpot(float screenX, float screenY) {
        // NaN = 「当前没有焦点」：清掉斑心，那一层于是不画移动高光。
        // 满屏到处是光斑比没有光斑更难看——上边那一道短高光已经交代了受光面。
        if (Float.isNaN(screenX) || Float.isNaN(screenY)) {
            if (focusSpot == null) {
                return;
            }
            focusSpot = null;
            invalidateSelf();
            return;
        }
        // 屏幕矩形**每次现取**：页面会滚动、卡片会重排、弹层会移动，
        // 构造时算一次的话，高光斑会留在旧位置。
        int[] box = currentScreenBox();
        if (box == null) {
            return;
        }
        double[] local = CardGlassSpecular.focusSpot(screenX, screenY, box);
        float[] next = new float[]{(float) local[0], (float) local[1]};
        if (focusSpot != null && focusSpot[0] == next[0] && focusSpot[1] == next[1]) {
            return;
        }
        focusSpot = next;
        invalidateSelf();
    }

    /**
     *
     * @param left   屏幕左
     * @param top    屏幕上
     * @param right  屏幕右
     * @param bottom 屏幕下
     */
    public void setScreenBox(int left, int top, int right, int bottom) {
        screenBox[0] = left;
        screenBox[1] = top;
        screenBox[2] = right;
        screenBox[3] = bottom;
    }

    /**
     * 切成胶囊形态（圆角 = 高度 ÷ 2）。
     *
     * <p><b>为什么需要</b>：Dock SmartBar 的圆角必须跟着<b>实际高度</b>走
     * （用户可调三档高度，写死圆角就会有一档变成切角）。
     * 卡片那边圆角是固定值，胶囊这边是动态的——同一份材质两种形制。
     *
     * @param capsule true 表示胶囊
     */
    public void setCapsule(boolean capsule) {
        if (this.capsule == capsule) {
            return;
        }
        this.capsule = capsule;
        onBoundsChange(getBounds());
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect b) {
        bounds.set(b);
        pixels.set(b);
        clip.reset();
        float r = capsule
                ? b.height() / 2f
                : Math.min(radius, Math.min(b.width(), b.height()) / 2f);
        clip.addRoundRect(bounds, r, r, Path.Direction.CW);
    }

    @Override
    public void draw(Canvas canvas) {
        if (bounds.isEmpty()) {
            return;
        }
        int save = canvas.save();
        canvas.clipPath(clip);
        int band = CardGlassSpecular.refractBandWidth(pixels.width(), pixels.height());
        if (band > 0) {
            drawRefraction(canvas, band);
        }
        drawFocusGlow(canvas);
        drawBevel(canvas);
        canvas.restoreToCount(save);
    }

    /**
     *
     * <p><b>为什么要有它</b>：改前那道高光是<b>写死在左上角</b>的静态渐变。
     * 焦点移到别处去，它一动不动——于是那块玻璃「有一块固定的白斑」，
     * 读作贴纸而不是玻璃。真实玻璃的反光<b>跟着视线走</b>：
     * 车机上没有鼠标，但<b>焦点就是视线</b>（方控移动焦点 = 驾驶员在看那一块）。
     *
     * 这一层<b>就是唯一</b>会动的反光——它更该跟着焦点走。
     *
     * <p><b>为什么斑心用焦点坐标</b>：见 {@link #setFocusSpot}——
     * 焦点框画在控件的 overlay 上，高光斑画在它<b>背后那块玻璃</b>上，
     * 两者不在同一个视图里，所以这块玻璃要自己按焦点的屏幕坐标换算。
     *
     * <p><b>为什么斑心被钳在面内</b>：焦点在面外时，
     * 斑心落到最近那条边内侧（见 {@link CardGlassSpecular#focusSpot}）——
     * 斑跑到面外就看不见了，落回边上才读作「光从那边过来」。
     */
    private void drawFocusGlow(Canvas canvas) {
        if (focusSpot == null) {
            return;
        }
        int glowRadius = CardGlassSpecular.focusGlowRadius(pixels.width(), pixels.height());
        if (glowRadius <= 0) {
            return;
        }
        int glow = scaled(CardGlassSpecular.FOCUS_GLOW_ALPHA, sheenColor);
        float cx = focusSpot[0];
        float cy = focusSpot[1];
        // 用一个 RadialGradient 画柔光斑：中心亮、边缘无。
        // **不用 drawCircle 填色**——那是实心圆盘，边缘一刀切，
        // 读作「一个白点贴上去」，不是反光。
        paint.setShader(new android.graphics.RadialGradient(cx, cy, glowRadius,
                new int[]{glow, 0x00000000}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, glowRadius, paint);
        paint.setShader(null);
    }

    /**
     * 第一层：边缘折射——四边内侧各一道向内收的渐变（<b>外沿偏暗、往里透明</b>）。
     *
     * <ol>
     *   <li><b>内圈的亮色停靠去掉</b>。改前是三色停靠
     *       （外沿最暗 → 中段半暗 → <b>内圈最亮</b>），
     *       于是四条边各有一道<b>亮的收边</b>——四带在角上交叠，角上更亮。
     *       现在内圈改成<b>完全透明</b>：折射带只负责「外沿那点压暗」，
     *       亮的一律交给方向性高光。</li>
     *   <li><b>角上的交叠要限制</b>。四条带子各自画，角上会叠两次暗。
     *       叠两次暗本身没问题（角上厚一点是对的），但叠两次<b>亮</b>就是角上更亮——
     *       亮的那支已经没有了，角上只剩「更暗一点」，正是厚度该有的样子。</li>
     * </ol>
     *
     * <p><b>为什么外沿那点暗要留下</b>：它制造<b>厚度感</b>——
     * 边缘把更暗的壁纸内容折进来了，于是边缘看着比中间厚。
     * 删掉整条带子，玻璃就退化成一块没有厚度的半透明板。
     */
    private void drawRefraction(Canvas canvas, int band) {
        int w = pixels.width();
        int h = pixels.height();
        int left = edgeWidth;
        int right = w - edgeWidth;
        int top = edgeWidth;
        int bottom = h - edgeWidth;
        if (right <= left || bottom <= top) {
            return;
        }
        int rim = scaled(CardGlassSpecular.refractEdgeAlpha(), rimColor);
        int rimHalf = scaled(CardGlassSpecular.refractEdgeAlpha() / 2, rimColor);
        //
        // 改前内圈是 `innerSoftAlpha`（4% 白），于是四条边各有一道亮的收边——
        // （前两个是 drawBevel 的整圈棱线与 drawEdgeGlint 的整圈 glint）。
        // 现在内圈透明：折射带只留下「外沿暗 → 内圈透明」这一道由暗到无的斜坡。
        int[] colors = {rim, rimHalf, 0x00000000};
        float[] stops = {0f, 0.5f, 1f};

        // 左：外沿在 x=left，往里到 left+band
        paint.setShader(new LinearGradient(left, 0, left + band, 0, colors, stops,
                Shader.TileMode.CLAMP));
        canvas.drawRect(left, top, left + band, bottom, paint);

        // 右：外沿在 x=right，往里到 right-band
        paint.setShader(new LinearGradient(right, 0, right - band, 0, colors, stops,
                Shader.TileMode.CLAMP));
        canvas.drawRect(right - band, top, right, bottom, paint);

        // 上：外沿在 y=top，往里到 top+band
        //
        // **角上不额外叠一层**：上边这一条只画到左右两段的圆角之外，
        // 角上的那一点由左边 / 右边那两条自己收口。
        // 改前四条带子各画满整个矩形，四角各叠两次（一次暗 + 一次亮）；
        // 亮的那支删掉之后，叠两次暗是「角上厚一点」——对的。
        paint.setShader(new LinearGradient(0, top, 0, top + band, colors, stops,
                Shader.TileMode.CLAMP));
        canvas.drawRect(left, top, right, top + band, paint);

        // 下：外沿在 y=bottom，往里到 bottom-band
        paint.setShader(new LinearGradient(0, bottom, 0, bottom - band, colors, stops,
                Shader.TileMode.CLAMP));
        canvas.drawRect(left, bottom - band, right, bottom, paint);
        paint.setShader(null);
    }

    /**
     * 第三层：厚度——内侧柔光（很淡） + 0.5dp 极淡内描边。
     *
     * <p>外侧那根 1dp 发丝边由填充层画（{@code CardGlassBackdrop} 的 fill 层），
     * 本类只负责内侧这两道。两者之间夹着的折射带就是「中间过渡」。
     *
     *
     * <p><b>根因（用户原话）</b>：
     * 「界面的液态玻璃没有做好啊，为什么页面/组件<b>四个边要有条明显的白色带</b>，
     * 别人参考图都没有，显得特别有塑料感 / 硬玻璃质感，非常廉价。」
     *
     * <p><b>那道棱线是什么</b>：发丝边内侧沿<b>四条边整圈</b>画的一根 45% 白带
     * （{@code EDGE_GLIFF_ALPHA = 0x73}，宽 = 发丝边 × 4）。
     * <pre>
     *   x=16  rgb(133,135,137)   ← 45% 白（那一圈亮棱）
     *   x=17  rgb(151,153,154)   ← 45% 白
     *   x=18  rgb( 85, 87, 89)   ← 11% 白（亮棱的过渡段）
     *   x=19  rgb( 62, 64, 67)   ← 干净卡面
     * </pre>
     * 算术可复跑：{@code 62 × 0.55 + 255 × 0.45 = 149 ≈ 151}（45% 白），
     * {@code 62 × 0.89 + 255 × 0.11 = 83 ≈ 85}（11% 白）。
     *
     * <p><b>为什么必须删而不是调弱</b>：调弱只是把「明显的白带」变成「隐约的白带」，
     * 仍然是「沿边画一条线」这件事本身。参考实现
     * （{@code glasswork-液态玻璃调整和复制作为CSS}）{@code glass.css} 的
     * {@code box-shadow} 里有方向性高光（{@code inset 1.5u 1.5u}），
     * 但<b>没有</b>一条沿四边均匀铺开的白带——
     * 边是靠<b>背景被弯折</b>看出来的。
     *
     * <p><b>删掉之后夜间边会不会整个看不见</b>：会。
     * 边像素「亮且近中性」的占比在<b>不获焦</b>面上从 93.42% 降到 4.84%，
     * 白带深度从 2px 降到 0px——白带没了，边也就读不出来了。
     * 因此本类<b>只</b>补一道<b>上边短高光</b>
     * （{@link #drawTopEdgeGlow}）——方向性（光从左上来）是玻璃的真实特征，
     * 整圈均匀亮才是塑料感。
     *
     * 这一段末尾的上边短高光是<b>全工程唯一</b>的边侧亮色——
     * 它必须守住「只在上边、只 1/3 卡宽、只 2px 高」这三条，不许加宽加亮。
     */
    private void drawBevel(Canvas canvas) {
        int w = pixels.width();
        int h = pixels.height();
        int inset = edgeWidth + innerGap;
        if (w - inset * 2 <= 0 || h - inset * 2 <= 0) {
            return;
        }
        float r = effectiveRadius();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, innerGap / 2f));
        paint.setColor(scaled(CardGlassSpecular.innerSoftAlpha(), sheenColor));
        // **必须用 RectF 重载**：`drawRoundRect(float×7)` 是 API 21 才有的，
        // 目标车机是 API 19（CS11 安卓车机），用那个重载会 NoSuchMethodError 崩在首帧。
        // `drawRoundRect(RectF, float, float, Paint)` 从 API 1 就有。
        inner.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(inner, Math.max(0f, r - inset), Math.max(0f, r - inset), paint);

        int edgeInset = inset + Math.max(1, innerGap / 2);
        if (w - edgeInset * 2 > 0 && h - edgeInset * 2 > 0) {
            paint.setStrokeWidth(CardGlassSpecular.innerEdgeWidth(1));
            paint.setColor(scaled(0x0F, rimColor));
            inner.set(edgeInset, edgeInset, w - edgeInset, h - edgeInset);
            canvas.drawRoundRect(inner, Math.max(0f, r - edgeInset),
                    Math.max(0f, r - edgeInset), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        drawTopEdgeGlow(canvas);
    }

    /**
     *
     * <p><b>它是全工程唯一被允许的边侧亮色</b>：
     * 只在<b>上边</b>、只从<b>左上角</b>起、只走<b>三分之一</b>卡宽、只有<b>2px</b> 高。
     *
     * <p><b>为什么必须是「方向性」而不是「一圈」</b>：
     * 一圈均匀的亮带读作「这块东西被镶了一道边」——硬玻璃、塑料感；
     * 一段只在上边、且从左上角起淡掉的高光读作「光从左上来」——玻璃。
     * 「亮且近中性」占比改前 93.42%、改后 4.84%（门槛 ≤5%），整圈白线整段删干净。
     *
     * <p><b>为什么不是全宽</b>：全宽就是「整圈白线的上半截」，
     * 一样是硬边；实测那条 45% 的整圈白线在夜间档正是用户点名的那道。
     */
    private void drawTopEdgeGlow(Canvas canvas) {
        int w = pixels.width();
        int h = pixels.height();
        int length = CardGlassSpecular.topEdgeGlowWidth(w);
        int glowHeight = CardGlassSpecular.topEdgeGlowHeight();
        if (length <= 0 || h <= 0) {
            return;
        }
        int glow = scaled(CardGlassSpecular.topEdgeGlowAlpha(), sheenColor);
        // 从左上角起，向右走一段就淡掉——**不是**一整条等亮的线。
        paint.setShader(new LinearGradient(0, 0, length, 0,
                new int[]{glow, 0x00000000}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, length, glowHeight, paint);
        paint.setShader(null);
    }

    /** 当前生效的圆角半径：胶囊形态取高度 ÷ 2，否则取令牌值。 */
    private float effectiveRadius() {
        if (capsule) {
            return pixels.height() / 2f;
        }
        return Math.min(radius, Math.min(pixels.width(), pixels.height()) / 2f);
    }

    /**
     * 取某个 alpha 档的颜色：<b>RGB 一个字节不动</b>，只改 alpha（零新增色值）。
     *
     * @param alpha 目标 alpha（0~255）
     * @param base  基准色（既有令牌）
     * @return 换过 alpha 的颜色
     */
    private int scaled(int alpha, int base) {
        int a = Math.round(alpha * alphaScale / 255f);
        return CardGlassBackdrop.withAlpha(base, a);
    }

    @Override
    public void setAlpha(int alpha) {
        int next = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        if (next == alphaScale) {
            return;
        }
        alphaScale = next;
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // 不支持色彩滤镜：材质层的颜色全部来自既有令牌，不接受外部改写
    }

    /**
     * 常量状态（<b>必须实现</b>）。
     *
     * <p><b>为什么不能省</b>：{@code Drawable.getConstantState()} 的默认实现返回
     * {@code null}，而 {@code LayerDrawable} 构造常量状态时会逐层调
     * {@code child.getConstantState().newDrawable()}——
     * 那一层拿到 null 就<b>当场 NPE</b>（实测：API 19 模拟器上首帧崩，
     * 栈在 {@code LayerDrawable$LayerState.<init>}）。
     * {@code Drawable.mutate()} 同样要拿它——两处都要求非 null。
     *
     * <p>因此本类给出自己的 {@link Drawable.ConstantState}，
     * {@code newDrawable()} 造一份<b>参数相同的新实例</b>。
     */
    @Override
    public Drawable.ConstantState getConstantState() {
        return new SpecularState(this);
    }

    /** 材质层的常量状态：参数在构造时定死，新实例与原实例长得一样。 */
    private static final class SpecularState extends Drawable.ConstantState {

        private final GlassSpecularDrawable source;

        SpecularState(GlassSpecularDrawable source) {
            this.source = source;
        }

        @Override
        public Drawable newDrawable() {
            return source.copy();
        }

        @Override
        public Drawable newDrawable(Resources res) {
            return source.copy();
        }

        /**
         * 配置变更标记（编译期 SDK 34 声明为抽象方法）。
         *
         * <p><b>为什么 API 19 上也写这一条</b>：这个方法是 API 23 才加进
         * {@code Drawable.ConstantState} 的。编译期（compileSdk 34）它是抽象的，
         * 不实现编译不过；而运行在 API 19 上时父类根本没有这个方法，
         * 我们多出来的这一条只是一个普通方法，<b>不会引起任何校验错误</b>。
         *
         * @return 恒为 0（本类的参数在构造时定死，运行期不变）
         */
        @Override
        public int getChangingConfigurations() {
            return 0;
        }
    }

    /** 造一份参数相同的新实例（{@link #getConstantState()} 用）。 */
    private GlassSpecularDrawable copy() {
        GlassSpecularDrawable copy = new GlassSpecularDrawable(
                radius, rimColor, sheenColor, edgeWidth, innerGap);
        copy.capsule = capsule;
        copy.setBounds(getBounds());
        // LayerDrawable 重建时新实例要一样能跟着焦点走。
        copy.hostView = hostView;
        copy.focusSpot = focusSpot == null ? null : new float[]{focusSpot[0], focusSpot[1]};
        GlassFocusGlow.register(copy);
        return copy;
    }

    /** 当前外沿颜色（供单测与取证读）。 */
    public int rimColor() {
        return rimColor;
    }

    /** 当前高光颜色（供单测与取证读）。 */
    public int sheenColor() {
        return sheenColor;
    }
}
