package com.lykeke.launcher.ui;

import android.graphics.drawable.Drawable;
import android.view.View;

/**
 *
 * <p><b>为什么要有这个接口</b>：桌面上有两类卡片底——
 * ① 走 {@link CardChrome} 的五张核心卡（胎压 / 天气 / 音乐 / 车辆 / 导航）；
 * ② 自己 {@code setBackgroundResource} 的小磁贴与组合卡（时钟 / 里程 / 能量 / 组合 / 小部件）。
 * 两类底的结构一样、判定一样、alpha 一样，只是<b>持有者</b>不同：
 * 第一类由 {@code CardChrome} 持有并重建，第二类由视图自己持有。
 * 没有这个接口，采样结果就要按类型分两路推；有了它，
 * {@code desktop/CardBackdropHost} 只认这一个接口，两类都接得上。
 *
 * <p><b>实现方各自只回答三件事</b>：现在是不是 柔和玻璃 外观、底在哪、底怎么落。
 * 判定（多不透明）与取值（怎么算 alpha）都不在这里——
 * 判定在纯函数 {@link CardBackdropOpacity}，取值在 {@link CardGlassBackdrop}。
 */
public interface AdaptiveGlassCard {

    /**
     * 当前是不是 柔和玻璃 外观。
     *
     * <p><b>为什么要问这一句</b>：非 柔和玻璃 外观的底是既有的浅 / 深选择器，
     * 那是本工程既有的另一套外观，<b>本轮的自适应不碰它</b>——
     * 改了会让「不启用新外观」这条退路走样。
     *
     * @return true 表示当前是 柔和玻璃 外观
     */
    boolean isSoftGlassLook();

    /**
     *
     * <p><b>两个入参各管一层</b>：
     * <ul>
     *   <li>{@code alpha} 是卡片自己那层玻璃着色的不透明度（早期迭代的
     *       {@link CardBackdropOpacity} 判定）；</li>
     *   <li>{@code blurredBase} 是从<b>共享的那张模糊壁纸</b>上取来的、卡片压着的那一块
     *       （视频 / 动态壁纸、还没解码完），卡片保留既有的不模糊玻璃底。</li>
     * </ul>
     * 值都没变时实现方应当什么都不做。
     *
     * @param alpha        卡片底不透明度（0~255）
     * @param blurredBase  卡片那块区域的模糊底；没有时为 null
     */
    void setBackdrop(int alpha, Drawable blurredBase);

    /**
     * 卡片底所在的视图——采样区域按它算（卡片压在壁纸上哪一块）。
     *
     * @return 底所在的视图；布局缺件时返回 null
     */
    View glassSurface();
}