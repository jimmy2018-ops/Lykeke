package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.WindowManager;

/**
 * 告警浮层带的<b>触摸开关</b>（§4A.7 最后一行「收起后不拦触摸」的唯一落点）。
 *
 * <p><b>规格原文</b>：收起后带"**完全消失**：不占位、不拦触摸、下一帧背景即壁纸"，
 * 并点名"与 {@code floatball/FloatBallAutoHide} 同一纪律（隐藏必须同时加
 * {@code FLAG_NOT_TOUCHABLE}）"。
 *
 * <p><b>本工程的带是「桌面容器里的顶层浮层」，不是独立窗口</b>——§4A.4 第 1 条给了两条路
 * （{@code WindowManager} overlay 或桌面容器顶层浮层），本轮走后者：它不占版面、不需要
 * 悬浮窗权限、在 API 19 上零成本。因此「不拦触摸」在这里由三件事共同兑现，缺一条都会漏：
 * <ol>
 *   <li><b>{@link View#GONE}</b>——不测量、不绘制、不参与触摸命中；</li>
 *   <li><b>{@code clickable = false} 与 {@code focusable = false}</b>——
 *       防止残留属性让一个看不见的矩形继续吃事件（{@code floatball} 那个坑的同族）；</li>
 *   <li><b>命中判定只认矩形</b>（{@link AlertBandGeometry#contains}）——
 *       带以外的桌面区域照常到桌面（§4A.4 第 4 条）。</li>
 * </ol>
 *
 * <p><b>窗口那一档为什么也留着</b>：{@link #applyWindowFlags(int, boolean)} 是 {@code } 
 * {@code FLAG_NOT_TOUCHABLE} 的字面兑现，供把带挂成独立窗口时使用（§4A.4 允许的另一条路）。
 * 本轮生产路径不走它——写在这里是为了「这条纪律只有一处定义」，
 * 而不是让两套实现各自漂移。
 */
public final class AlertBandTouch {

    private AlertBandTouch() {
    }

    /**
     * 显示态该不该接触摸。
     *
     * <p>与 {@code FloatBallAutoHide#touchableWhen} 同一口径：不该显示就绝不吃触摸。
     *
     * @param shown 是否在屏上
     * @return true 表示可接触摸
     */
    public static boolean touchableWhen(boolean shown) {
        return shown;
    }

    /**
     * 把显隐落到视图属性上（桌面容器内浮层这一条路）。
     *
     * @param band  带视图；null 时什么都不做
     * @param shown 目标是否在屏上
     */
    public static void applyTo(View band, boolean shown) {
        if (band == null) {
            return;
        }
        boolean touchable = touchableWhen(shown);
        band.setVisibility(shown ? View.VISIBLE : View.GONE);
        band.setClickable(touchable);
        // <b>焦点永远不落在这个视图上</b>（§4A.8「带默认不进主焦点链」）。
        // 若显示时把它设成 focusable，系统的几何焦点搜索就可能从 Dock 任意一格按 UP
        // 直接落上去——而 §4A.8.2 明写「非最后一站的 UP 不跳到带」。那是框架行为，拦不住。
        // 「焦点在『查看』上」因此由 AlertBandHost 的布尔表示、由 AlertBandView 自己画焦点环，
        // 真正的系统焦点只在「回 Dock 最后一站」时才移动。
        band.setFocusable(false);
        if (!shown && band.isFocused()) {
            // 收起时不留焦点：焦点必须回 Dock 最后一站（§4A.8.2「焦点不许掉到桌面」）。
            band.clearFocus();
        }
    }

    /**
     * 把显隐落到窗口标志位上（独立窗口那一条路）。
     *
     * <p>显示时撤掉 {@code FLAG_NOT_TOUCHABLE}，收起时加上——只改这一个位，别的标志原样保留。
     *
     * @param flags 原窗口标志位
     * @param shown 目标是否在屏上
     * @return 新窗口标志位
     */
    public static int applyWindowFlags(int flags, boolean shown) {
        if (touchableWhen(shown)) {
            return flags & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        return flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    }

    /**
     * 目标标志位里带不带 {@code FLAG_NOT_TOUCHABLE}（供单测与诊断读）。
     *
     * @param flags 窗口标志位
     * @return true 表示这个窗口不吃触摸
     */
    public static boolean isNotTouchable(int flags) {
        return (flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0;
    }
}
