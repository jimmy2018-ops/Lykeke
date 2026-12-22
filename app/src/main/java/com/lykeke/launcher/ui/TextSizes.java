package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;

/**
 *
 * <p><b>为什么需要这个类</b>：{@code Canvas.drawText} 只认像素，而
 * {@code Paint.setTextSize(16f)} 里的 {@code 16f} 是<b>像素</b>，不是 sp。
 * 三档车机屏（1024×600 / 1080×600 / 1280×720）密度不同，同一个 16px
 * 在 160dpi 上是 10sp、在 320dpi 上只有 8sp——同一份代码在小密度屏上字大得压行、
 * 正是踩了这个坑：数值看着像 sp，实际是 px。
 *
 * <p><b>两条口径</b>：
 * <ol>
 *   <li><b>一律 sp 起步</b>：{@link #sp(Context, float)} 把 sp 换成当前屏的像素，
 *       系统字体缩放（{@code scaledDensity}）也一并生效；</li>
 *   <li><b>再随控件尺寸收放</b>：{@link #fit(Context, float, float, float, float)}
 *       按控件实际尺寸与设计基准的比例缩放，并夹在上下限之间。
 *       只写死一个 sp 在窄卡上会溢出、在高卡上会显得空，所以两者都要。</li>
 * </ol>
 *
 * <p><b>为什么不放 {@code dimens.xml}</b>：{@code getDimension()} 返回的是已换算的像素，
 * 拿不到「sp 数值」也就没法再按控件尺寸缩放；而这里要的是「先按 sp 定义、再按控件缩放」
 * 两步，中间那一步必须在代码里做。字号档仍有 {@code dimens.xml} 作为唯一来源，
 * 本类只负责把 sp 串到像素那一步换算一次。
 *
 * <p>无状态、无字段，与 {@code ui/PagePanelStyle} 同一口径。
 */
public final class TextSizes {

    /**
     * 自绘文字的下限（sp）：再小就不该出现在车机上——行驶中读不清等于没有。
     *
     * <p>取 10sp 而不是 11sp：11sp 是 {@code docs/设计基线-排版与质感.md} 的
     * <b>注释档</b>，而下限要挡的是「缩放算出来只有 6~8sp」这类异常，
     * 不是把注释档本身顶上去。
     */
    public static final float MIN_SP = 10f;

    /** 上限（sp）：车机是横屏近距离观看，超过这个值的数字反而会压掉同行其它信息。 */
    public static final float MAX_SP = 40f;

    /** 设计基准宽度（px）：与 {@code DesignerViewport} 的 1280 基准同一口径。 */
    public static final float DESIGN_WIDTH = 1280f;

    /** 设计基准高度（px）：1280×720 是目标车机里最大的一档。 */
    public static final float DESIGN_HEIGHT = 720f;

    private TextSizes() {
    }

    /**
     * sp → 当前屏像素（含系统字体缩放）。
     *
     * @param context 取 DisplayMetrics；为 null 时返回入参本身（调用方已在像素空间）
     * @param sp      sp 数值
     */
    public static float sp(Context context, float sp) {
        if (context == null) {
            return sp;
        }
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                context.getResources().getDisplayMetrics());
    }

    /**
     * 把 sp 数值换算成像素，并按控件实际尺寸与设计基准的比例缩放，最后夹在
     * {@link #MIN_SP}~{@link #MAX_SP} 之间。
     *
     * <p><b>缩放依据取「宽高的几何均值」</b>：只按宽算，矮而宽的卡字号会大到压掉两行；
     * 只按高算，高而窄的卡字号会溢出宽度。几何均值对两种极端都更稳。
     *
     * <p><b>任一维为 0 时不缩放</b>（控件还没量过，或调用方在 {@code onSizeChanged} 之前
     * 就要字号线）：此时直接返回 sp 换算结果，不猜一个比例出来。
     *
     * @param context  取 DisplayMetrics，可为 null
     * @param baseSp   设计基准下的 sp 数值
     * @param widthPx  控件当前宽（px）；≤0 表示未知
     * @param heightPx 控件当前高（px）；≤0 表示未知
     */
    public static float fit(Context context, float baseSp, int widthPx, int heightPx) {
        if (widthPx <= 0 || heightPx <= 0) {
            return sp(context, clampSp(baseSp));
        }
        float widthRatio = widthPx / DESIGN_WIDTH;
        float heightRatio = heightPx / DESIGN_HEIGHT;
        float scale = (float) Math.sqrt(widthRatio * heightRatio);
        return sp(context, clampSp(baseSp * scale));
    }

    /**
     * 按「占某个参照尺寸的比例」定字号，并夹在上下限之间。
     *
     * <p>用于圆盘 / 刻度这类<b>尺寸本身就是参照</b>的自绘控件：字号天然该跟半径或高度走，
     * 但直接写 {@code radius * 0.42f} 得到的是像素——下限 {@code Math.max(24f, …)} 里的
     * 24 也是像素，在 320dpi 上只有 12sp、在 160dpi 上却有 24sp，同一句代码在两档屏上
     * 差一倍。这里把参照尺寸折回 sp 再乘回密度，<b>上限比例一分不改</b>，
     * 变的只是那个下限变成密度无关的 {@value #MIN_SP}sp。
     *
     * @param context  取 DisplayMetrics，可为 null（此时按密度 1 处理）
     * @param extentPx 参照尺寸（px），可以是控件高、也可以是圆盘半径；≤0 返回 {@link #MIN_SP}
     * @param ratio    字号占参照尺寸的比例（如 0.15）
     */
    public static float byExtent(Context context, float extentPx, float ratio) {
        float density = densityOf(context);
        float spValue = extentPx <= 0f || Float.isNaN(extentPx)
                ? MIN_SP : (extentPx / density) * ratio;
        // 只保下限：比例是调用方的设计意图（见上方注释「上限比例一分不改」），
        // 套 MAX_SP 会把「半径 100 圆盘的 42%」压成 40，比例便不再成立。
        if (Float.isNaN(spValue) || spValue < MIN_SP) {
            return sp(context, MIN_SP);
        }
        return sp(context, spValue);
    }

    /** 当前屏密度；取不到时按 1 处理（不抛异常）。 */
    public static float densityOf(Context context) {
        if (context == null) {
            return 1f;
        }
        float density = context.getResources().getDisplayMetrics().density;
        return density > 0f ? density : 1f;
    }

    /** 夹在 {@link #MIN_SP}~{@link #MAX_SP} 之间；NaN 按 {@link #MIN_SP} 处理。 */
    public static float clampSp(float sp) {
        if (Float.isNaN(sp)) {
            return MIN_SP;
        }
        if (sp < MIN_SP) {
            return MIN_SP;
        }
        return sp > MAX_SP ? MAX_SP : sp;
    }
}
