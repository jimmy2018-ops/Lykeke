package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.wallpaper.IWallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperDimOverlay;
import com.lykeke.launcher.wallpaper.WallpaperDimSettings;
import com.lykeke.launcher.wallpaper.WallpaperKind;
import com.lykeke.launcher.wallpaper.WallpaperView;

/**
 * 模式视图共享的壁纸底座（复用现有静态/视频/动态壁纸机制）。
 *
 * <p>壁纸/车辆两个模式各嵌一块，同一时刻只有一块是 active：
 * active 时注册监听（注册即回调当前态）并开始渲染，非 active 时摘监听并
 * 强制回静态态释放播放器与动画，避免两块壁纸同时播视频压垮老车机。</p>
 *
 * <p><b>夜间变暗</b>：{@link WallpaperView} 之上叠一块兄弟节点遮罩
 * （{@link WallpaperDimOverlay}），只在「夜间 + 视频壁纸 + 本块 active」三条件同时成立时显示。
 * 日夜档由宿主 {@link WallpaperModeView#setDayNightMode(int)} /
 * {@link VehicleModeView#setDayNightMode(int)} 沿既有链路转发进来，本类不自己算日夜；
 * 壁纸态变化走 {@link IWallpaperController.WallpaperListener} 重算一次。
 * 遮罩放在父容器而不是 {@link WallpaperView} 内部，故壁纸视图一行不动。</p>
 *
 * {@link WallpaperView}，因此压在壁纸上的字该用什么色，由本类在壁纸变更 / 位图解码完成 /
 * 尺寸变化 / 日夜切换这四个时机重算一次。测哪块区域由宿主经 {@link InkRegionProvider} 给出
 * （只有宿主知道文字摆在哪儿），结果经 {@link InkSampler} 交回去。
 * 本类<b>不碰 TextView、不判色、不读日夜令牌</b>，只搬一个亮度数字。</p>
 */
public class WallpaperBackdropView extends FrameLayout
        implements IWallpaperController.WallpaperListener {

    /**
     * 告诉底座「压在壁纸上的文字占哪块区域」。
     *
     * <p>只认一块矩形：壁纸上的字是同一片区域、同一个视觉层级，一次判定就够。
     * 实现方返回 {@code null} 表示此刻没有可测区域（布局未完成），底座就跳过本次采样。
     */
    public interface InkRegionProvider {
        /**
         * @param viewWidth  底座当前宽（= 壁纸绘制宽度）
         * @param viewHeight 底座当前高
         * @return {@code {left, top, right, bottom}}（本视图坐标系）；无可测区域返回 null
         */
        int[] inkRegion(int viewWidth, int viewHeight);
    }

    /** 接收一次底亮度重算的结果。 */
    public interface InkSampler {
        /**
         * @param luminance 0~1 的相对亮度；{@link Double#NaN} 表示此刻采不到
         *                  （视频 / 动态壁纸、位图未解码、布局未完成），调用方走日夜档兜底
         */
        void onBackdropLuminance(double luminance);
    }

    /**
     *
     * <p><b>为什么单开一个回调而不是把方差塞进 {@link InkSampler}</b>：
     * {@code BackdropInkHost} 与时钟那一整条链。本回调是<b>另一个消费者</b>
     * （卡片底的自适应）。两条回调各走各的，
     * 采样算法仍只有一份（{@code wallpaper/BackdropInk}）。
     *
     * 均值与灰度 σ，判「是不是花壁纸」用<b>原壁纸</b>的方差与灰度 σ
     * （模糊把高频细节抹平了，拿模糊图判会把照片也判成纯色）。
     */
    public interface BackdropStatsSampler {
        /**
         * @param meanLuminance   模糊位图上该区域的平均相对亮度（0~1）；采不到时为 {@link Double#NaN}
         * @param graySigma        模糊位图上该区域的 sRGB 灰度标准差（0~255）；采不到时为 {@link Double#NaN}
         * @param sourceVariance   原壁纸上该区域的相对亮度<b>方差</b>；采不到时为 {@link Double#NaN}
         * @param sourceGraySigma  原壁纸上该区域的 sRGB 灰度<b>标准差</b>（0~255）；采不到时为 {@link Double#NaN}
         */
        void onBackdropStats(double meanLuminance, double graySigma,
                             double sourceVariance, double sourceGraySigma);
    }

    private final WallpaperController controller;
    private final WallpaperView wallpaperView;
    private final WallpaperDimOverlay dimOverlay;
    private final WallpaperDimSettings dimSettings;
    /**
     *
     * 日间压**白**蒙层、夜间压**黑**蒙层，整屏读作「白」或「黑」。
     */
    private final View softGlassScrim;
    /** 蒙层当前按哪一档上色；{@link #flyMode} 为负表示还没上色过。 */
    private int flyMode = Integer.MIN_VALUE;
    private boolean active;
    private boolean nightMode;
    private boolean videoActive;
    /**
     *
     * <p><b>为什么底座要记这一句</b>：卡片底的照片下限要知道「这是不是用户自选的图」——
     * 用户选的图默认就是照片，壁纸位图还没解码完时采样拿不到方差，
     * 种类由 {@link #onWallpaperChanged} 灌进来，本类不自己读存储。
     */
    private WallpaperKind wallpaperKind = WallpaperKind.STATIC;
    private InkRegionProvider inkRegionProvider;
    private InkSampler inkSampler;
    private BackdropStatsSampler statsSampler;
    /**
     *
     * <p><b>为什么要分开</b>：时钟那块只框住两行字，判的是「字压着什么底」；
     * 卡片底自适应要判的是「这一带壁纸是不是花壁纸」，那得框住<b>卡片覆盖的那一整片</b>。
     * 用时钟那块去判，一张「大字时钟正好落在纯色天空上、下方卡片压在城市剪影上」的壁纸
     * 会被判成纯色壁纸——卡片的字照样读不清。
     */
    private InkRegionProvider statsRegionProvider;
    /** 上一次报出去的亮度：值没变就不再通知，免得每分钟刷一次字色。 */
    private double lastLuminance = Double.NaN;
    /** 上一次测的那块矩形：区域没变、亮度也没变时直接跳过。 */
    private int[] lastRegion;
    /** 是否已经有过一次采样结果：没有结果时无论区域是否相同都必须通知。 */
    private boolean hasResult;
    private double lastBlurredMean = Double.NaN;
    private double lastBlurredGraySigma = Double.NaN;
    private double lastSourceVariance = Double.NaN;
    private double lastSourceGraySigma = Double.NaN;

    public WallpaperBackdropView(Context context) {
        this(context, null);
    }

    public WallpaperBackdropView(Context context, AttributeSet attrs) {
        super(context, attrs);
        controller = WallpaperController.getInstance(context);
        dimSettings = new WallpaperDimSettings(SettingsStores.get(context));
        wallpaperView = new WallpaperView(context);
        // 自选图文件被删 / 损坏：交回 domain 回落内置第 0 张并落盘改正，不留黑屏
        wallpaperView.setCustomDecodeFallback(new WallpaperView.CustomDecodeFallback() {
            @Override
            public void onCustomDecodeFailed(String path) {
                controller.clearCustomWallpaper();
            }
        });
        wallpaperView.setBackdropReadyListener(new WallpaperView.BackdropReadyListener() {
            @Override
            public void onBackdropBitmapReady() {
                invalidatePinSample();        // 换了张图，缓存值作废
                resampleInk();
            }
        });
        addView(wallpaperView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        // 兄弟节点叠在视频上层：SurfaceView 默认把画面放在窗口之后，窗口内的 View 仍能压住它
        dimOverlay = new WallpaperDimOverlay(context);
        dimOverlay.setAlphaFraction(dimSettings.alphaFraction());
        addView(dimOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        //
        // **为什么需要它**：柔和玻璃 的桌面是「同档基调 + 浮在上面的近透明卡片」。
        // 卡片底是 **10% 不透明**（用户口径「透明底或者透明度非常低」），
        // 它压不住任何壁纸——**底色全靠这一层蒙层定调**。
        // 没有它，卡片底下就是壁papers原色，卡片于是「贴」在底上而不是「浮」在底上。
        //
        // 这一层与夜间视频遮罩（dimOverlay）是两回事：那个只在夜间视频态压暗，
        // 这个在 柔和玻璃 外观下**日夜都压**，且压的是**同档**的页根底色
        softGlassScrim = new View(context);
        softGlassScrim.setBackgroundColor(SoftGlassScheme.color(context, SoftGlassScheme.ROLE_PAGE_BG, 0));
        softGlassScrim.setAlpha(SG_SCRIM_ALPHA_DAY);
        softGlassScrim.setFocusable(false);
        softGlassScrim.setFocusableInTouchMode(false);
        softGlassScrim.setClickable(false);
        softGlassScrim.setVisibility(GONE);
        addView(softGlassScrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /**
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        if (softGlassScrim == null) {
            return;
        }
        applySoftGlassScrim(mode);
    }

    /**
     *
     * <p><b>为什么档没变就不重设</b>：蒙层是整屏一层 View，重设背景会触发一次
     * 重新布局；档位不变时那一次布局是白付的。
     *
     * @param mode 日夜档（未判定按日间）
     */
    private void applySoftGlassScrim(int mode) {
        if (softGlassScrim == null) {
            return;
        }
        // 保留这个 View 与调用链只是为了不牵动别处的空判断；
        // 恒置 GONE，壁纸原样透出，可读性交给 InkOnBackdrop 与卡片发丝边。
        flyMode = SoftGlassScheme.night(mode) ? 1 : 0;
        softGlassScrim.setVisibility(View.GONE);
    }

    /**
     *
     * <p><b>为什么现在不用了（用户 2026-11-20 明确指出）</b>：
     * 「为什么组件跟壁纸之间还要加一层蒙版？导致了壁纸看不清。」
     *
     * <p>这层蒙版是**自相矛盾的设计**：桌面的初衷是让壁纸当背景（用户能换壁纸、
     * 看得出换没换），却又拿 68% 白的整屏蒙版把它盖住——盖完壁纸只剩三成，
     * 等于既没保住壁纸、又白付一次全屏合成。当年加它的理由是
     * 「卡片底只有 10% 不透明，压不住壁纸，整屏基调全靠这一层」，
     * 但那个前提**不成立**：
     * <ul>
     *   <li>文字可读性由 {@code ui/InkOnBackdrop} 负责——它按壁纸局部亮度、
     *       用 WCAG 对比度在两个候选字色里挑更清楚的那个，本来就不需要压暗；
     *   <li>卡片可读性由卡片自己那 1dp 发丝边 + 10% 玻璃底负责，
     *       不需要整屏垫一层白。
     * </ul>
     *
     * <p>因此蒙层现在**恒为 GONE**，两个常量保留只为记录历史取值（有单测引用）。
     * 若将来真需要「壁纸太花时压一点」，正确做法是**按壁纸自适应**（取样后决定压多少，
     * 纯色壁纸压 0），而不是固定 68%。
     */
    private static final float SG_SCRIM_ALPHA_DAY = 0.68f;

    /** 夜间档蒙层不透明度（历史取值，现已不启用，见上一段）。 */
    private static final float SG_SCRIM_ALPHA_NIGHT = 0.72f;

    /**
     * 绑定底亮度采样：谁给出文字区域、算出来的亮度交给谁。可重复调用。
     *
     * @param provider 文字区域提供者；null 时不做任何采样
     * @param sampler  结果接收者；null 时不做任何采样
     */
    public void bindInkSampling(InkRegionProvider provider, InkSampler sampler) {
        this.inkRegionProvider = provider;
        this.inkSampler = sampler;
        invalidatePinSample();
        resampleInk();
    }

    /**
     *
     * <p><b>区域与时钟那条一样</b>：卡片就压在壁纸上，测的那块矩形必须是
     * 「卡片覆盖到的那一块」——用它来判「这里是花壁纸吗」才准。
     * 整屏平均会把「一片蓝天 + 一片深树」掺成中间值，两处都判错。
     *
     * @param provider 文字 / 卡片区域提供者；null 时不做任何采样
     * @param sampler  结果接收者；null 时不做任何采样
     */
    public void bindBackdropStats(InkRegionProvider provider, BackdropStatsSampler sampler) {
        this.statsRegionProvider = provider;
        this.statsSampler = sampler;
        invalidatePinSample();
        resampleInk();
    }

    /**
     *
     * <p>宿主在布局完成后调一次：文字的位置由布局决定，布局跑完才知道该测哪块矩形。
     * 区域没变、亮度也没变时底座自己会跳过，重复调用不产生额外代价。
     */
    public void requestInkResample() {
        resampleInk();
    }

    /**
     * 模式显隐时由宿主调用：true 登记监听并同步当前壁纸态，false 摘监听并释放播放资源。
     */
    public void setActive(boolean active) {
        if (this.active == active) {
            return;
        }
        this.active = active;
        if (active) {
            controller.addListener(wallpaperView);
            controller.addListener(this);          // 注册即回调当前态，遮罩立即算一次
        } else {
            controller.removeListener(wallpaperView);
            controller.removeListener(this);
            wallpaperView.setWallpaperState(WallpaperKind.STATIC, 0, null);
            videoActive = false;
            applyDim();
        }
    }

    /**
     * 日夜档变化时由宿主转发（0 日 / 1 夜）。
     *
     * <p>只重算遮罩显隐，不碰播放器：日夜切换常发生在播放中，任何重播都会黑屏一次。
     * 同时补算一次底亮度——采不到底的兜底路径正是按日夜档选的，档变了兜底色也得跟着变。
     *
     * 否则切到夜间后墙上还压着白蒙层，整屏是「黑字压亮底」。
     */
    public void setNightMode(int dayNightMode) {
        this.nightMode = DayNightHelper.isNightMode(dayNightMode);
        applyDim();
        resampleInk();
    }

    /**
     *
     * <p><b>为什么单独一个入口而不并进 {@link #setNightMode(int)}</b>：
     * {@code setNightMode} 管的是「夜间视频壁纸压暗」，
     * 本方法管的是「柔和玻璃 外观的同档蒙层」——两件事的触发时机不同
     * （前者由模式视图转发，后者由外观装配与切档驱动）。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassDayNight(int mode) {
        applySoftGlassScrim(mode);
    }

    @Override
    public void onWallpaperChanged(WallpaperKind kind, int index, String payload) {
        videoActive = kind == WallpaperKind.VIDEO;
        wallpaperKind = kind == null ? WallpaperKind.STATIC : kind;
        applyDim();
        invalidatePinSample();                     // 换了壁纸，上一次的亮度作废
        resampleInk();
    }

    /**
     * 当前是不是<b>用户自选</b>的图（{@code WallpaperKind.CUSTOM}）。
     *
     * <p>供 {@code desktop/CardBackdropHost} 判照片下限用：自选图默认按照片档兜底，
     * 避免壁纸位图还没解码完时落回 10% 让花纹透出来。本类只搬种类，不判色、不读存储。
     *
     * @return true 表示当前是用户自选的图
     */
    public boolean isUserPhoto() {
        return wallpaperKind == WallpaperKind.CUSTOM;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // 尺寸变了 centerCrop 的缩放跟着变，文字区域在位图上的落点也变了
        if (w != oldw || h != oldh) {
            invalidatePinSample();
            resampleInk();
        }
    }

    /**
     * 重算一次底亮度并交给宿主。
     *
     * <p>触发时机（壁纸变更 / 位图就绪 / 尺寸变化 / 日夜切换，外加宿主在布局完成后主动请求）
     * 全部走这里，采样算法只写一处。区域与值都没变时不再通知。
     */
    private void resampleInk() {
        InkRegionProvider provider = inkRegionProvider;
        InkSampler sampler = inkSampler;
        BackdropStatsSampler stats = statsSampler;
        InkRegionProvider statsProvider = statsRegionProvider;
        if ((provider == null || sampler == null) && (statsProvider == null || stats == null)) {
            return;
        }
        int[] region = inkRegionOf(provider);
        double luminance = luminanceOf(region);
        double[] measured = statsOf(stats, statsProvider);
        double blurredMean = measured == null ? Double.NaN : measured[0];
        double blurredGraySigma = measured == null ? Double.NaN : measured[1];
        double sourceVariance = measured == null ? Double.NaN : measured[2];
        double sourceGraySigma = measured == null ? Double.NaN : measured[3];
        // 有上一次结果、且区域与值都没变才跳过。没有结果时必须通知：
        // 「上一次算出来是 NaN」与「这次还是 NaN」不是同一件事——字色可能还挂在旧壁纸的判定上
        if (hasResult && sameRegion(region, lastRegion)
                && sameLuminance(luminance, lastLuminance)
                && sameLuminance(blurredMean, lastBlurredMean)
                && sameLuminance(blurredGraySigma, lastBlurredGraySigma)
                && sameLuminance(sourceVariance, lastSourceVariance)
                && sameLuminance(sourceGraySigma, lastSourceGraySigma)) {
            return;
        }
        remember(region, luminance, blurredMean, blurredGraySigma, sourceVariance, sourceGraySigma);
        if (sampler != null) {
            sampler.onBackdropLuminance(luminance);
        }
        if (stats != null) {
            stats.onBackdropStats(blurredMean, blurredGraySigma, sourceVariance, sourceGraySigma);
        }
    }

    /** 取区域：宿主播好区域则原样用，否则 null（视图未量出尺寸也不取）。 */
    private int[] inkRegionOf(InkRegionProvider provider) {
        int w = getWidth();
        int h = getHeight();
        return (provider == null || w <= 0 || h <= 0) ? null : provider.inkRegion(w, h);
    }

    /** 采样亮度：区域为 null 时是 NaN（此刻采不到），否则交给壁纸视图算。 */
    private double luminanceOf(int[] region) {
        return region == null ? Double.NaN
                : wallpaperView.luminanceIn(region[0], region[1], region[2], region[3]);
    }

    /** 采样统计：没有采样器 / 没有区域 / 视图未量出尺寸、或壁纸视图给不出四个值时返回 null。 */
    private double[] statsOf(BackdropStatsSampler stats, InkRegionProvider statsProvider) {
        int w = getWidth();
        int h = getHeight();
        if (stats != null && statsProvider != null && w > 0 && h > 0) {
            int[] cardRegion = statsProvider.inkRegion(w, h);
            if (cardRegion != null) {
                double[] measured = wallpaperView.backdropStatsIn(
                        cardRegion[0], cardRegion[1], cardRegion[2], cardRegion[3]);
                if (measured != null && measured.length >= 4) {
                    return measured;
                }
            }
        }
        return null;
    }

    /** 回写：记下这次结果（下次去重要用），并当场置「有结果」。 */
    private void remember(int[] region, double luminance, double blurredMean,
                          double blurredGraySigma, double sourceVariance,
                          double sourceGraySigma) {
        hasResult = true;
        lastRegion = region;
        lastLuminance = luminance;
        lastBlurredMean = blurredMean;
        lastBlurredGraySigma = blurredGraySigma;
        lastSourceVariance = sourceVariance;
        lastSourceGraySigma = sourceGraySigma;
    }

    /**
     * 作废上一次结果（换了壁纸 / 位图刚解出来 / 尺寸变了）：下一次必须重算并通知。
     *
     * <p>只清 {@code lastLuminance} 是不够的——区域没变时会被「去重」挡掉，
     * 于是位图就绪这条最关键的时机反而收不到通知。所以一并清掉「有没有结果」这个标记。
     */
    private void invalidatePinSample() {
        hasResult = false;
        lastRegion = null;
        lastLuminance = Double.NaN;
        lastBlurredMean = Double.NaN;
        lastBlurredGraySigma = Double.NaN;
        lastSourceVariance = Double.NaN;
        lastSourceGraySigma = Double.NaN;
    }

    /** 两块矩形是否完全相同；都为 null 也算相同（都是「此刻没有可测区域」）。 */
    private static boolean sameRegion(int[] a, int[] b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        return java.util.Arrays.equals(a, b);
    }

    /** NaN 与 NaN 视为相同（都是「采不到」）；其余按值比。 */
    private static boolean sameLuminance(double a, double b) {
        if (Double.isNaN(a) || Double.isNaN(b)) {
            return Double.isNaN(a) && Double.isNaN(b);
        }
        return Math.abs(a - b) < 1e-4;
    }

    /** 遮罩显隐的唯一判定点：条件全在 {@link WallpaperDimSettings#shouldDim} 里，本类只搬状态。 */
    private void applyDim() {
        dimOverlay.setAlphaFraction(dimSettings.alphaFraction());
        dimOverlay.setDim(dimSettings.shouldDim(active, nightMode, videoActive));
    }
}
