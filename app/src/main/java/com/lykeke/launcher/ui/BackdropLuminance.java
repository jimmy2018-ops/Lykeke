package com.lykeke.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.View;

import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.wallpaper.BackdropInk;

/**
 *
 * 一次性提示条）的底从 {@code 95%} / {@code 80%} 的不透明板收回到
 * {@code 界面规范.md} §7 的 {@code 0x1A}（10%）<b>硬上限</b>。底一薄，压在上面的字
 * 就<b>直接对着壁纸</b>——而壁纸是用户自选图，「日间档配一张深色夜景」是常态
 *
 * <p>这些浮层不属于任何一张卡片，{@code desktop/CardBackdropHost} 那条
 * 「按卡片矩形采样」的链覆盖不到它们（而且贸然把它们并进卡片并集会改变
 * 卡片自己的采样结果）。因此需要一个<b>不依赖宿主接线</b>的读口：
 * 手里有一个 {@link View}，就能问出三件事——壁纸多亮、玻璃面多亮、这一块该贴哪张模糊底。
 *
 * <p><b>数据从哪来</b>：全工程唯一的那张模糊壁纸（{@link WallpaperBlur#current()}，
 * 按整屏尺寸 centerCrop 铺满）。因此只需把视图的<b>窗口坐标</b>递进去——
 * 桌面与全屏页上窗口坐标与壁纸坐标重合，取样算法（{@code wallpaper/BackdropInk}）
 * 与时钟那条链<b>完全同一份</b>，不新写一套。
 *
 * <p><b>采不到就返回 NaN / null</b>：没有模糊位图（视频 / 动态壁纸 / 还没解码完）、
 * 视图还没量出尺寸、视图不在窗口上，一律如此，由调用方退回<b>按档</b>的兜底。
 * <b>绝不编一个数</b>——编出来的亮度会让字色选错，比不选更糟。
 *
 * <p><b>分层</b>：只读视图几何与那张共享位图，不持色值、不落盘、不判系统版本。
 */
public final class BackdropLuminance {

    private BackdropLuminance() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 取块与采样用的<b>视口</b>（宽、高）——全工程只有这一个来源。
     *
     * {@link WallpaperBlur#region} 的头两个参数是<b>视口</b>，后四个是<b>区域坐标</b>。
     * 两者不在同一个参照系里时，换算出来的块整体偏移：
     * 模糊位图是按壁纸画布（实测 1280×768）centerCrop 铺出来的，
     * 而 {@code DisplayMetrics} 报的是<b>应用内容区</b>（实测 1280×720）——
     *
     * <p><b>为什么「视口只有一个答案」</b>：模糊位图当初是按多大的画布铺出来的，
     * 取块就只能用那个尺寸换算——记在 {@link WallpaperBlur#viewportWidth()} /
     * {@link WallpaperBlur#viewportHeight()} 里，由 {@code WallpaperBlur.prepare} 落库。
     *
     * <p><b>为什么不在各处各判一次</b>：取块的地方有五处（卡片 / Dock / 浮层 /
     * 亮度采样 ×2），每一处自己判断「该用屏幕还是内容区」，就一定会有某一处判断错。
     * 所以视口<b>只从这里取</b>。
     *
     * @param res 资源表（只用于没有模糊位图时的兜底）
     * @return {@code {视口宽, 视口高}}；没有模糊位图时退回 {@code DisplayMetrics}
     */
    static int[] viewportOf(android.content.res.Resources res) {
        int viewW = WallpaperBlur.viewportWidth();
        int viewH = WallpaperBlur.viewportHeight();
        if (viewW <= 0 || viewH <= 0) {
            // 还没有模糊位图（视频 / 动态壁纸 / 还没解码完）：此时取块本来就会返回 null，
            // 但视口仍要有一个「与区域同参照系」的合理值，避免调用方各自去猜。
            DisplayMetrics metrics = res.getDisplayMetrics();
            viewW = metrics.widthPixels;
            viewH = metrics.heightPixels;
        }
        return new int[]{viewW, viewH};
    }

    /**
     * 视图此刻压着的那块壁纸的相对亮度。
     *
     * @param view 要量的视图（用它自己的窗口矩形）；null 时返回 NaN
     * @return 0~1 的相对亮度；采不到时为 {@link Double#NaN}
     */
    public static double of(View view) {
        int[] box = screenBox(view);
        if (box == null) {
            return Double.NaN;
        }
        Bitmap blurred = WallpaperBlur.current();
        if (blurred == null || blurred.isRecycled()) {
            return Double.NaN;
        }
        // 不用 DisplayMetrics（内容区高 ≠ 壁纸画布高，实测差 24px 的错位）。
        int[] viewport = viewportOf(view.getResources());
        return BackdropInk.luminanceOf(blurred, true, viewport[0], viewport[1],
                box[0], box[1], box[2], box[3]);
    }

    /**
     * 视图压着的那块壁纸经<b>这一档的玻璃底</b>合成之后的「面亮度」——
     * 字真正压着的那层。
     *
     * <p><b>为什么不能直接拿壁纸亮度选字色</b>：底再薄也是叠了一层，
     * 合成后的面比壁纸本身亮（白玻璃）或暗（黑玻璃）；选字色的判据必须是
     * 「字压着什么」，不是「底下是什么」——与卡片主文字那条链同一口径。
     *
     * @param view  要量的视图；null 时返回 NaN
     * @param night true 表示夜间档（黑玻璃），false 表示日间档（白玻璃）
     * @return 合成面的相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    public static double glassSurfaceOf(View view, boolean night) {
        return glassSurfaceOf(view, night, GlassArea.MAIN);
    }

    /**
     * 视图压着的那块壁纸经<b>该区那一档的玻璃底</b>合成之后的「面亮度」。
     *
     * 合成面的亮度也就不同——**用 MAIN 那一档去算 TOP 区的面亮度会算错**，
     * 于是挑出来的字色可能在真实的那块面上不够读。
     * 顶条（TOP）比卡片厚一档，导航带（NAV）也比卡片厚一档，
     * 各自的字色必须按<b>自己那一档</b>算。
     *
     * @param view  要量的视图；null 时返回 NaN
     * @param night true 表示夜间档（黑玻璃），false 表示日间档（白玻璃）
     * @param area  玻璃区（{@link GlassArea#MAIN} 等）
     * @return 合成面的相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    public static double glassSurfaceOf(View view, boolean night, int area) {
        return DayNightSurface.surfaceLuminance(
                of(view), GlassArea.fillAlpha(area, night ? 1 : 0), night);
    }

    /**
     * 这块玻璃面上该用哪一支字色：<b>有实测就按实测挑，采不到按档兜底</b>。
     *
     * <p>与桌面时钟（{@code daynight/WallpaperInk}）、卡片主文字
     * （{@code desktop/CardBackdropHost}）同一个判定函数 {@link InkOnBackdrop}：
     * 把两支候选色各自与面亮度代进 WCAG 公式，谁对比度高用谁。
     * 于是「底要薄（玻璃要真）」与「字要读得清」两件事各归各的判据，
     * 不再靠「把玻璃加厚到不透」去换可读性。
     *
     * @param view     玻璃面所在的视图；null 时按 {@code night} 兜底
     * @param night    true 表示夜间档
     * @param darkInk  浅底候选字色（调用方从令牌取）
     * @param lightInk 深底候选字色（调用方从令牌取）
     * @return 该用的那一支字色
     */
    public static int inkOnGlass(View view, boolean night, int darkInk, int lightInk) {
        return inkOnGlass(view, night, darkInk, lightInk, GlassArea.MAIN);
    }

    /**
     * 这块玻璃面上该用哪一支字色（<b>按该区那一档的底厚</b>算面亮度）。
     *
     * @param view     玻璃面所在的视图；null 时按 {@code night} 兜底
     * @param night    true 表示夜间档
     * @param darkInk  浅底候选字色（调用方从令牌取）
     * @param lightInk 深底候选字色（调用方从令牌取）
     * @param area     玻璃区（{@link GlassArea#MAIN} 等）——决定用哪一档的底厚算面亮度
     * @return 该用的那一支字色
     */
    public static int inkOnGlass(View view, boolean night, int darkInk, int lightInk, int area) {
        double surface = glassSurfaceOf(view, night, area);
        if (Double.isNaN(surface)) {
            return night ? lightInk : darkInk;
        }
        return InkOnBackdrop.inkFor(surface, darkInk, lightInk) == InkOnBackdrop.DARK
                ? darkInk : lightInk;
    }

    /**
     * 弱文字档在这块玻璃面上够不着 3:1 时，<b>升级到主文字那一档</b>。
     *
     * <p><b>为什么是「升级」而不是「换色」</b>：弱文字档本来就只有一支
     * （日间 {@code #4A4A4A} / 夜间 {@code #CCCCCC}），它是按另一张底调的。
     * 换成「另一支灰」也救不回来——能救的只有一条：<b>要么够黑、要么够白</b>
     * （纯黑 / 纯白是 WCAG 里对比度最高的两支）。
     * 这与 {@code desktop/CardBackdropHost#applySecondaryFallback} 同一口径。
     *
     * {@code 0x40}（25.1%），顶条到 {@code 0x33}（20%）——比原来厚，
     * 面更亮（日间）或更暗（夜间），弱文字那一档在新底上的对比度需要重算。
     *
     * @param view        玻璃面所在的视图；null 时按 {@code night} 兜底
     * @param night       true 表示夜间档
     * @param mutedDark   弱文字档的日间色（深色候选）
     * @param mutedLight  弱文字档的夜间色（浅色候选）
     * @param primaryDark 主文字档的日间色（升级时用它）
     * @param primaryLight 主文字档的夜间色（升级时用它）
     * @param area        玻璃区（{@link GlassArea#MAIN} 等）
     * @return 该用的那一支弱文字色
     */
    public static int mutedInkOnGlass(View view, boolean night, int mutedDark, int mutedLight,
                                      int primaryDark, int primaryLight, int area) {
        double surface = glassSurfaceOf(view, night, area);
        if (Double.isNaN(surface)) {
            return night ? mutedLight : mutedDark;
        }
        int chosen = InkOnBackdrop.inkFor(surface, mutedDark, mutedLight) == InkOnBackdrop.DARK
                ? mutedDark : mutedLight;
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(chosen), surface);
        if (ratio >= SECONDARY_MIN_RATIO) {
            return chosen;
        }
        // 本色够不着门槛：升级到主文字那一档（纯黑 / 纯白里更清楚的那个）
        return InkOnBackdrop.inkFor(surface, primaryDark, primaryLight) == InkOnBackdrop.DARK
                ? primaryDark : primaryLight;
    }

    /**
     * 次要 / 弱文字的对比度门槛（WCAG 2.x AA 非文本与次要文字）。
     *
     * <p>与 {@code desktop/CardBackdropHost#SECONDARY_MIN_RATIO} 同一数值——
     * 「次要文字 ≥ 3.0」这条红线在卡片那条链与这条链上必须是同一个数，
     * 否则两处会各自漂移。
     */
    public static final double SECONDARY_MIN_RATIO = 4.5;

    /**
     * 这一块浮层该贴的<b>模糊壁纸底</b>（从全工程唯一那张模糊位图上取自己那一块）。
     *
     * <p><b>为什么要贴它</b>：10% 的玻璃底只是「色相」，玻璃感靠
     * {@link GlassSpecularDrawable} 的折射 / 高光 / 厚度；而「底下那层糊过的壁纸」
     * 让这块面与同屏卡片<b>长得一样</b>——卡片一直就是这么贴的
     * （{@code CardGlassBackdrop.build} 的 {@code blurredBase} 那一层）。
     *
     * @param view 要贴的视图；采不到时返回 null（此时只有玻璃着色，没有模糊底）
     * @return 可直接当图层用的模糊底；没有时返回 null
     */
    public static Drawable blurredBaseOf(View view) {
        int[] box = screenBox(view);
        if (box == null) {
            return null;
        }
        // 不用 DisplayMetrics——屏幕高与壁纸画布高差一个状态栏 / 导航栏的量
        // （实测 768 vs 720，折半 24px），拿内容区高去换算会让取到的块整体偏移。
        int[] viewport = viewportOf(view.getResources());
        return WallpaperBlur.region(viewport[0], viewport[1],
                box[0], box[1], box[2], box[3]);
    }

    /**
     * 视图压着的那块壁纸的<b>平均相对亮度</b>。
     *
     * 「这块壁纸有多亮」的口径，各答一个问题：
     * <ul>
     *   <li>{@link #of}（较亮那一段）→ 「这行字整体压着什么」；
     *   <li>「均值 − 2σ」→ 「<b>卡片底</b>最不利的位置有多暗」
     *       （{@code desktop/CardBackdropHost}，卡片底可以厚到 51%）；</li>
     *   <li><b>本方法（均值）</b> → 「<b>这几个字底下那块 wallpaper</b>有多亮」。</li>
     * </ul>
     * 第三个问题正是<b>近透明玻璃面上的文字</b>要问的：
     * 底被 §7 钉死在 10% 时，底几乎透出壁纸，
     * 字的可读性由「它底下那块 wallpaper」决定。
     *
     * <p><b>为什么按均值而不是「较亮那一段」</b>（本轮实拍实测校准）：
     * 在一张夜景街景上，那张卡横穿<b>暗处与车灯</b>两截——
     * 「较亮那一段」会被车灯拉高，<b>高估</b>字底下那块底，
     * 于是挑出来的字色在字真正所在的暗处读不清
     * （实测：夜间档那枚重扫出口被挑成黑字，压上去只有 1.41:1；
     * 换成均值口径后挑出白字，实测 14.89:1）。
     *
     * <p><b>为什么按给定矩形采</b>：一个 {@code match_parent} 宽的
     * {@code TextView}，它的<b>视图矩形</b>横跨整行，
     * 而字只有那么几个。按视图矩形采样，量到的是「整行压着什么」，
     * 不是「<b>这几个字</b>压着什么」。
     *
     * @param view 要量的视图；null 时返回 {@link Double#NaN}
     * @param rect <b>整屏坐标</b>里的矩形 {@code {left, top, right, bottom}}；
     *             null 时按视图自己的矩形采
     * @return 0~1 的相对亮度；采不到时为 {@link Double#NaN}
     */
    public static double meanOf(View view, int[] rect) {
        return backdropStatOf(view, rect, false);
    }

    /**
     * 采样视图指定矩形背后模糊壁纸的相对亮度中位数；采不到时返回 {@link Double#NaN}。
     *
     * @param view 要量的视图；null 时返回 {@link Double#NaN}
     * @param rect <b>整屏坐标</b>里的矩形 {@code {left, top, right, bottom}}；
     *             null 时按视图自己的矩形采
     * @return 0~1 的相对亮度中位数；采不到时为 {@link Double#NaN}
     */
    public static double medianOf(View view, int[] rect) {
        return backdropStatOf(view, rect, true);
    }

    private static double backdropStatOf(View view, int[] rect, boolean median) {
        int[] box = rect != null ? rect : screenBox(view);
        if (view == null || box == null) {
            return Double.NaN;
        }
        Bitmap blurred = WallpaperBlur.current();
        if (blurred == null || blurred.isRecycled()) {
            return Double.NaN;
        }
        // 这里原来传 DisplayMetrics（内容区 1280×720），与壁纸画布（1280×768）不同源，
        // 采样区会整体偏移 24px——挑出来的字色是在错的底上挑的。
        int[] viewport = viewportOf(view.getResources());
        if (median) {
            return BackdropInk.medianLuminanceOf(blurred, true,
                    viewport[0], viewport[1], box[0], box[1], box[2], box[3]);
        }
        double[] stats = BackdropInk.meanVarianceAndSigmaOf(blurred, true,
                viewport[0], viewport[1], box[0], box[1], box[2], box[3]);
        return stats == null || stats.length == 0 ? Double.NaN : stats[0];
    }

    /**
     * 视图在<b>整屏坐标系</b>里的矩形。
     *
     * @param view 视图；未测量 / 不在窗口上时返回 null
     * @return {@code {left, top, right, bottom}}；取不到时返回 null
     */
    private static int[] screenBox(View view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return null;
        }
        if (view.getWindowToken() == null) {
            return null;
        }
        int[] origin = new int[2];
        view.getLocationOnScreen(origin);
        return new int[]{origin[0], origin[1], origin[0] + view.getWidth(),
                origin[1] + view.getHeight()};
    }


    /**
     * <b>多层</b>合成之后、字真正压着的那张面的相对亮度。
     *
     * 往往<b>不止一层</b>——二级页整页那层（{@link GlassArea#MAIN}）下面，
     * 还压着它自己那一层（分类页签 / 行底是 {@link GlassArea#NAV}，
     * 空态卡又是 {@link GlassArea#MAIN}）。
     * <b>日间档每加一层白玻璃，合成面就亮一点</b>；
     * 只算一层等于把这张面算<b>暗</b>了，挑出来的墨色于是<b>偏亮</b>。
     *
     * 走的是 {@code ui/EmptyStateInk} 那条链，而那条链只算<b>一层</b>
     * （卡自己那层 MAIN），<b>漏了底下整页那层 MAIN</b>——
     * 真实面比算出来的面亮一档，于是挑出来的墨色偏亮，
     * 实测只有 <b>4.25:1</b>，差一点点够不着 4.5 的红线。
     *
     * 「玻璃」（白 / 黑按档定极性 + 一个 alpha），而分类片<b>选中</b>时
     * 压着的那层是<b>强调墨色</b>（日间黑 12% / 夜间白 12%）——
     * <b>极性正好相反</b>。于是层改成一支自带 alpha 的 ARGB：
     * 玻璃层由 {@link GlassArea#fillOf} 取，强调墨色层由
     * {@link SoftGlassScheme#ROLE_ACCENT_SOFT} 取，两者走<b>同一份</b>合成公式。
     *
     * <p><b>与 {@link #glassSurfaceOf(View, boolean, int)} 的关系</b>：
     * 那一支算的是<b>一层</b>（调用方自己已经知道自己底下有没有别的层）；
     * 本方法算的是<b>若干层</b>，层序由调用方按<b>自下而上</b>给出。
     * 两者的合成公式完全一样（{@link DayNightSurface#surfaceLuminanceOver}），
     * <b>没有第二份算法</b>。
     *
     * @param view   采样所在的视图；null 时返回 NaN
     * @param layers <b>自下而上</b>的层（每层一支 ARGB，自带 alpha）；
     *               null 或空数组时只按壁纸本身算（不合成任何一层）
     * @param rect   采样矩形（整屏坐标）；null 时按视图自己的矩形采
     * @return 面相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    public static double stackedSurfaceOf(View view, int[] layers, int[] rect) {
        return view == null ? Double.NaN : stackLayers(meanOf(view, rect), layers);
    }

    /**
     * 基于壁纸相对亮度中位数按顺序叠加半透玻璃层，求表面合成相对亮度；采不到时返回 {@link Double#NaN}。
     *
     * @param view   要量的视图
     * @param layers <b>自下而上</b>的层（每层一支 ARGB，自带 alpha）；null 或空数组时不合成
     * @param rect   采样矩形（整屏坐标）；null 时按视图自己的矩形采
     * @return 面相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    public static double medianStackedSurfaceOf(View view, int[] layers, int[] rect) {
        return view == null ? Double.NaN : stackLayers(medianOf(view, rect), layers);
    }

    private static double stackLayers(double surface, int[] layers) {
        if (Double.isNaN(surface) || layers == null) {
            return surface;
        }
        for (int i = 0; i < layers.length; i++) {
            int argb = layers[i];
            surface = DayNightSurface.surfaceLuminanceOver(surface, argb,
                    (argb >>> 24) & 0xFF);
        }
        return surface;
    }
}
