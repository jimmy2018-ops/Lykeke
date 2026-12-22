package com.lykeke.launcher.daynight;

import android.content.Context;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 * 压在壁纸上的文字上色：<b>一档色，按实测底亮度选深 / 浅</b>。
 *
 * <p><b>为什么只有一档</b>：壁纸是用户自选图，亮暗不可控，压在它上面的字只能靠
 * 下面的日期行走次档（日间 {@code text_secondary_light} #B3B3B3、
 * 日期行只有 <b>1.16:1</b>，几乎看不见；而<b>同一块区域、同一个视觉层级</b>的大时钟
 * 走主档是 <b>9.40:1</b>。两套口径落在同一层上，缺陷就出在这里，不是「壁纸太浅」的锅。
 * 次档因此整档删除：<b>壁纸上只有一档文字色</b>。
 *
 * 取哪一档仍按「日间拿深字 / 夜间拿浅字」。这个判据等于假设「日间壁纸一定浅、夜间一定深」，
 * 而壁纸是用户自选图，假设不成立：日间档 + 深色壁纸，深字压深底实测只有 <b>2.54:1</b>；
 * 夜间档 + 浅色壁纸同样会瞎。<b>日夜档该管别的 UI，不该管压在壁纸上的字</b>——
 * 真正的判据是「这块壁纸到底有多亮」，判定逻辑在纯函数 {@link InkOnBackdrop} 里。
 *
 * <p><b>日夜档还在用，但只作兜底</b>：视频 / 动态壁纸没有静态位图、位图首帧未解码完时
 * 采不到的那一态恰恰是视频壁纸，那一态的底不是亮底，于是两档都取<b>浅字</b>
 * （纯白压纯黑底 21:1，纯黑压纯黑底 1:1）。判据在 {@link WallpaperInk#colorFor}。
 *
 * <p><b>层级靠字号表达，不靠褪色</b>：日期比时钟低一档，用 52sp / 16sp 的字号差与
 * 不加粗的笔画表达就够；把颜色洗淡在浅壁纸上等于让它消失，那不是层级，是丢信息。
 *
 * 一层同档蒙层（日间白 68% / 夜间黑 72%），整屏已被压成「白场 / 黑场」，
 * 壁纸自身的明暗<b>不再决定</b>压在它上面的字色；用户口径原话就是
 * 「白天模式就是白，黑夜模式就是黑」。于是 柔和玻璃 外观下走
 * {@link WallpaperInk} 的<b>跟档</b>那支：日间纯黑 {@code sg_text_primary_day}、
 * 夜间纯白 {@code sg_text_primary_night}。
 *
 * <p>分层：只依赖 {@link TextView}、资源表与纯函数 {@link InkOnBackdrop} /
 * {@link WallpaperInk}，不碰布局、不落盘；
 * 取值全在 {@code colors.xml} 令牌里，本类不写魔数。布局里不得再写死字色——
 * 启动到首帧之间的那一帧若由布局决定，就是第二份配色真相。
 */
public final class DayNightText {

    private DayNightText() {
    }

    /**
     * 压在壁纸上的文字色（唯一一档）。
     *
     * @param mode               {@link DayNightHelper} 的 0 日 / 1 夜 / -1 未判定；未判定按日间算
     * @param backdropLuminance  这块壁纸的实测相对亮度（0~1）；{@link Double#NaN} 表示采不到，
     *                           {@link WallpaperInk#colorFor}）
     * @return 对比度更高的那一档：深底拿 {@code fg_night}（不透明亮字，对纯黑 17.0:1），
     *         浅底拿 {@code text_primary_light}（不透明深字，对纯白 17.4:1）
     */
    public static int onWallpaperColor(Context context, int mode, double backdropLuminance) {
        return onWallpaperColor(context, mode, backdropLuminance, false);
    }

    /**
     *
     * @param mode               同 {@link #onWallpaperColor(Context, int, double)}
     * @param backdropLuminance  同 {@link #onWallpaperColor(Context, int, double)}
     * @param softGlassLook          是否 柔和玻璃 外观。true 时<b>跟档走</b>
     *                           （蒙层已把整屏压成白场 / 黑场，采样失去意义）；
     * @return 该用的那一支字色
     */
    public static int onWallpaperColor(Context context, int mode, double backdropLuminance,
                                       boolean softGlassLook) {
        if (context == null) {
            return 0;
        }
        WallpaperInk ink = new WallpaperInk(
                tierDayInk(context), tierNightInk(context), darkInk(context), lightInk(context));
        return ink.colorFor(softGlassLook, mode, backdropLuminance);
    }

    /** 跟档口径 · 日间那一支：柔和玻璃 外观的主文字（纯黑）。 */
    private static int tierDayInk(Context context) {
        return context.getResources().getColor(R.color.sg_text_primary_day);
    }

    /** 跟档口径 · 夜间那一支：柔和玻璃 外观的主文字（纯白）。 */
    private static int tierNightInk(Context context) {
        return context.getResources().getColor(R.color.sg_text_primary_night);
    }

    /**
     * 兜底口径下的字色（不知道底有多亮时用）。
     *
     * {@code sg_text_primary_night}（纯白），不再按档分深浅。
     * 理由见 {@link WallpaperInk#colorFor}：采不到底的那一态恰恰是视频壁纸，
     * 那一态的底不是亮底。
     *
     * @param mode 同 {@link #onWallpaperColor}
     * @return {@code sg_text_primary_night}（纯白）
     */
    public static int onWallpaperColor(Context context, int mode) {
        return onWallpaperColor(context, mode, Double.NaN);
    }

    /**
     * 浅底候选字色：{@code colors.xml} 的 {@code sg_text_primary_day}（不透明<b>纯黑</b>）。
     *
     * 旧的那个是「卡片里的深字」，不是「压在壁纸上的字」——
     * 极端底上必须站得住。纯黑对纯白是 21:1，两端都够。
     *
     * @param context 任意 Context
     * @return 浅底上该用的那支字色（ARGB）
     */
    public static int darkInk(Context context) {
        return context.getResources().getColor(R.color.sg_text_primary_day);
    }

    /**
     * 深底候选字色：{@code colors.xml} 的 {@code sg_text_primary_night}（不透明<b>纯白</b>）。
     *
     * {@link #darkInk(Context)}：压在壁纸上的字要能站住极端底，纯黑 / 纯白是
     * WCAG 里对比度最高的两支。
     *
     * @param context 任意 Context
     * @return 深底上该用的那支字色（ARGB）
     */
    public static int lightInk(Context context) {
        return context.getResources().getColor(R.color.sg_text_primary_night);
    }

    /**
     * 把同一个字色一次套到压在同一张壁纸上的全部文字上。
     *
     * <p>同一块壁纸区域只有一次判定、一个取值：调用方不必自己判日夜，
     * 也不会因为「这一行走次档、那一行走主档」而漏掉其中一行。
     *
     * @param mode              同 {@link #onWallpaperColor}
     * @param backdropLuminance 同 {@link #onWallpaperColor}
     * @param views             同一块壁纸区域的文字；数组本身或某个元素为 null 时跳过
     */
    public static void applyTo(int mode, double backdropLuminance, TextView... views) {
        applyTo(mode, backdropLuminance, false, views);
    }

    /**
     *
     * @param mode              同 {@link #onWallpaperColor}
     * @param backdropLuminance 同 {@link #onWallpaperColor}
     * @param softGlassLook         是否 柔和玻璃 外观；true 时跟档走，false 时按底亮度选
     * @param views             同一块壁纸区域的文字；数组本身或某个元素为 null 时跳过
     */
    public static void applyTo(int mode, double backdropLuminance, boolean softGlassLook,
                               TextView... views) {
        if (views == null) {
            return;
        }
        for (TextView view : views) {
            if (view != null) {
                view.setTextColor(onWallpaperColor(view.getContext(), mode, backdropLuminance,
                        softGlassLook));
            }
        }
    }

    /**
     * 兜底口径的批量上色（不知道底亮度时用）。
     *
     * @param mode  同 {@link #onWallpaperColor}
     * @param views 同一块壁纸区域的文字
     */
    public static void applyTo(int mode, TextView... views) {
        applyTo(mode, Double.NaN, false, views);
    }
}
