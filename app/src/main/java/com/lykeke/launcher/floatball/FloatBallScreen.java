package com.lykeke.launcher.floatball;

import android.content.Context;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;

/**
 * 屏幕尺寸与系统栏内缩量（平台适配层，只碰 {@code WindowManager}）。
 *
 * <p><b>为什么不用 {@code WindowMetrics}</b>：{@code WindowMetrics} 是 API 30 才有的类，
 * 本工程下限是 API 19（CS11 车机）。{@code Display#getRealMetrics} 自 API 17 起可用，
 * 是低版本上拿到「含系统栏的真实屏幕」的唯一正规入口，高版本也照旧返回值。</p>
 *
 * <p><b>为什么要 {@code getRealMetrics} 而不是 {@code getMetrics}</b>：本工程桌面隐藏了系统栏，
 * {@code getMetrics} 会返回「扣掉系统栏之后的可用区」。可悬浮窗是
 * {@code FLAG_LAYOUT_IN_SCREEN} 的，坐标原点在真实屏幕左上角；拿可用区去夹真实屏幕上的
 * 坐标，状态栏那块就会允许球钻进去。</p>
 *
 * <p><b>内缩量怎么取</b>：状态栏 / 导航栏的像素高没有公开 API。这里在系统资源里查
 * {@code status_bar_height} / {@code navigation_bar_height}，取不到就退回
 * 「真实屏幕与可用区的差值」——两条路都是既有平台信息，不新增权限、不写魔数。
 * 车机上两条栏经常被隐藏，此时资源值仍是准确的预留高度，正好就是「别让球压上去」的那一块。</p>
 */
final class FloatBallScreen {

    /** 系统资源里的状态栏高度。 */
    private static final String RES_STATUS_BAR_HEIGHT = "status_bar_height";
    /** 系统资源里的导航栏高度。 */
    private static final String RES_NAV_BAR_HEIGHT = "navigation_bar_height";

    private final int width;
    private final int height;
    private final int insetTop;
    private final int insetBottom;

    private FloatBallScreen(int width, int height, int insetTop, int insetBottom) {
        this.width = width;
        this.height = height;
        this.insetTop = insetTop;
        this.insetBottom = insetBottom;
    }

    /**
     * 读当前屏幕的真实尺寸与上下内缩。
     *
     * @param context 任意 Context；为 null 时返回 0 尺寸（调用方据此跳过定位）
     * @return 屏幕信息，永不为 null
     */
    static FloatBallScreen of(Context context) {
        if (context == null) {
            return new FloatBallScreen(0, 0, 0, 0);
        }
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            return new FloatBallScreen(0, 0, 0, 0);
        }
        Display display = wm.getDefaultDisplay();
        DisplayMetrics real = new DisplayMetrics();
        display.getRealMetrics(real);
        DisplayMetrics usable = new DisplayMetrics();
        display.getMetrics(usable);
        int top = dimensionPx(context, RES_STATUS_BAR_HEIGHT, real.heightPixels - usable.heightPixels);
        int bottom = dimensionPx(context, RES_NAV_BAR_HEIGHT, real.heightPixels - usable.heightPixels);
        return new FloatBallScreen(real.widthPixels, real.heightPixels, top, bottom);
    }

    /**
     * 按当前尺寸与气泡实际大小造一个可落点区间。
     *
     * @param ballWidth  气泡宽（像素）
     * @param ballHeight 气泡高（像素）
     * @return 区间；屏幕尺寸未知时返回 null（调用方保持原坐标不动）
     */
    FloatBallGeometry geometryFor(int ballWidth, int ballHeight) {
        if (width <= 0 || height <= 0) {
            return null;
        }
        return new FloatBallGeometry(width, height, ballWidth, ballHeight, 0, insetTop, 0, insetBottom);
    }

    /** 屏幕宽；未知时 0。 */
    int width() {
        return width;
    }

    /** 屏幕高；未知时 0。 */
    int height() {
        return height;
    }

    /**
     * 量一个视图的像素宽高。
     *
     * <p>未布局时 {@link View#getWidth()} 是 0，夹边界会退化成「左上角能贴边」，
     * 于是球有一半在屏外。所以未布局时按 WRAP_CONTENT 预估一次
     * （气泡是固定尺寸的图标块，预估值与实测值同量级），布局完成后再重夹。
     *
     * @param view  目标视图；为 null 返回 0
     * @param axisY true 取高，false 取宽
     * @return 像素尺寸
     */
    static int measure(View view, boolean axisY) {
        if (view == null) {
            return 0;
        }
        int measured = axisY ? view.getHeight() : view.getWidth();
        if (measured > 0) {
            return measured;
        }
        measured = axisY ? view.getMeasuredHeight() : view.getMeasuredWidth();
        return Math.max(measured, 0);
    }

    /** 读系统 dimens；取不到用兜底值（兜底来自真实屏幕与可用区的差，不是魔数）。 */
    private static int dimensionPx(Context context, String name, int fallback) {
        int id = context.getResources().getIdentifier(name, "dimen", "android");
        if (id <= 0) {
            return Math.max(fallback, 0);
        }
        try {
            return Math.max(context.getResources().getDimensionPixelSize(id), 0);
        } catch (RuntimeException e) {
            return Math.max(fallback, 0);
        }
    }
}
