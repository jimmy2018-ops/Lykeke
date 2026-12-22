package com.lykeke.launcher.daynight;

/**
 *
 * <ul>
 *   <li>柔和玻璃 外观 → <b>跟档走</b>（日间纯黑 / 夜间纯白）；</li>
 *   <li>既有外观 → <b>按实测底亮度选</b>（深字 / 浅字里挑对比度高的）。</li>
 * </ul>
 * 「跟档」那条的前提是<b>壁纸之上压着一层同档蒙层</b>（日间白 68% / 夜间黑 72%），
 * 整屏已被压成「白场 / 黑场」，壁纸自身的明暗不再决定字色。
 * 导致了壁纸看不清。」），<b>这个前提没了</b>——壁纸原样透出，日间档 + 深色壁纸时
 * 「跟档的黑字」压上去只有 2.05:1，读不清（实拍：纯色壁纸日间档的大字时钟）。
 * <p>于是判据统一回到<b>按实测底亮度选</b>：这与卡片主文字走的是同一条链
 * （{@code ui/CardBackdropHost} → {@link InkOnBackdrop}），屏幕上不会一半跟档一半跟采样。
 *
 * 采不到的那一态恰恰是<b>视频壁纸</b>（没有静态位图）——那一态的底要么是解出来的画面、
 * 要么是 {@code drawVideoBackdrop} 铺的深色兜底，<b>两种都不是亮底</b>。
 * 现在无论哪一档都取浅字：白字压纯黑底 21:1，黑字压纯黑底 1:1——
 * <b>两种错法里选错得少的那一种</b>。
 *
 * <p><b>分层</b>：纯函数，不 import 任何 {@code android.*}，也不持有色板——
 * 四个候选色由调用方从 {@code colors.xml} 令牌取好后递进来
 * （与 {@link InkOnBackdrop} 同一约定：色板只有一份真相，本类不复制）。
 * 因此可以在 JVM 单测里直接跑。
 */
public final class WallpaperInk {

    /**
     * 跟档口径 · 日间那一支（柔和玻璃 外观：纯黑）。
     *
     * （见类注释）。字段留着是为了<b>不改构造签名</b>——
     * {@code DayNightText} 与既有单测都按四个候选色传参，
     * 改签名就要连带动一批调用方，而本轮真正要改的只是判据那一支。
     */
    private final int tierDayInk;

    /**
     * 跟档口径 · 夜间那一支（柔和玻璃 外观：纯白）。
     *
     */
    private final int tierNightInk;

    /** 采样口径 · 深字候选（既有外观：日间的深字）。 */
    private final int darkInk;

    /** 采样口径 · 浅字候选（既有外观：夜间的浅字）。 */
    private final int lightInk;

    /**
     * @param tierDayInk   跟档口径 · 日间那一支
     * @param tierNightInk 跟档口径 · 夜间那一支
     * @param darkInk      采样口径 · 深字候选
     * @param lightInk     采样口径 · 浅字候选
     */
    public WallpaperInk(int tierDayInk, int tierNightInk, int darkInk, int lightInk) {
        this.tierDayInk = tierDayInk;
        this.tierNightInk = tierNightInk;
        this.darkInk = darkInk;
        this.lightInk = lightInk;
    }

    /**
     *
     * @param mode              日夜档（{@link DayNightHelper} 的 0 日 / 1 夜 / -1 未判定）
     * @param backdropLuminance 这块壁纸的实测相对亮度（0~1）；{@link Double#NaN} 表示采不到。
     * @return 该用的那一支字色
     *
     * <b>壁纸之上压着一层同档蒙层</b>（日间白 68% / 夜间黑 72%），
     * 整屏已被压成「白场 / 黑场」，壁纸自身的明暗不再决定字色。
     * 还要加一层蒙版？导致了壁纸看不清。」），<b>这个前提没了</b>——
     * 壁纸原样透出，日间档 + 深色壁纸时「跟档的黑字」压上去只有 2.05:1，
     * 读不清（实拍：纯色壁纸日间档的大字时钟）。
     * <p>于是判据统一回到<b>按实测底亮度选</b>：这与卡片主文字走的是同一条链
     * （{@code ui/CardBackdropHost} → {@link InkOnBackdrop}），屏幕上不会一半跟档一半跟采样。
     *
     * <p>旧口径是「采不到 → 日间深字 / 夜间浅字」，可<b>采不到</b>的那一态
     * 恰恰是<b>视频壁纸</b>（没有静态位图）——那一态的底要么是解出来的画面、
     * 要么是 {@code drawVideoBackdrop} 铺的深色兜底（{@code @color/bg_night}），
     * <b>两种都不是亮底</b>。于是日间档取深字（纯黑）压黑底 = <b>1.03:1</b>，
     * <p>改法：采不到时<b>按纯黑面处理</b>，无论哪一档都取<b>浅字</b>。
     * 理由是「两种错法里选错得少的那一种」：白字压纯黑底是 <b>21:1</b>，
     * 黑字压纯黑底是 <b>1:1</b>。
     */
    public int colorFor(boolean softGlassLook, int mode, double backdropLuminance) {
        if (Double.isNaN(backdropLuminance)) {
            // 采不到底（视频 / 动态壁纸 / 首帧未解码）：按「底是黑的」处理，取浅字。
            // 绝不空指针、绝不崩；也与卡片那条链（CardBackdropHost#applyInkFallback）同源。
            return lightInk;
        }
        return InkOnBackdrop.preferDarkInk(backdropLuminance, darkInk, lightInk)
                ? darkInk : lightInk;
    }
}
