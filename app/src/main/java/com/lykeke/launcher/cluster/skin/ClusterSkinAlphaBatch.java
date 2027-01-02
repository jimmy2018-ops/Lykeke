package com.lykeke.launcher.cluster.skin;

import android.graphics.Paint;

/**
 * 区域淡入系数统一乘到一组 {@link Paint} 的当前 alpha 上并在画完后精确还原。
 *
 * <p>调用方在构造器里一次性建好运算数组与 saved 缓冲，绘制方法里只做纯数值循环，
 * 不创建任何数组或 Paint；发丝线（自带 alpha 31/33）与实色字（alpha 255）乘完互不污染，
 * 下一帧也不会出现「alpha 连乘越来越小」的累积误差。
 */
final class ClusterSkinAlphaBatch {

    private ClusterSkinAlphaBatch() {
    }

    static void apply(Paint[] paints, int[] savedAlphas, float fade) {
        int limit = Math.min(paints.length, savedAlphas.length);
        for (int i = 0; i < limit; i++) {
            Paint p = paints[i];
            int base = p.getAlpha();
            savedAlphas[i] = base;
            p.setAlpha(ClusterSkinFormat.scaledAlpha(base, fade));
        }
    }

    static void restore(Paint[] paints, int[] savedAlphas) {
        int limit = Math.min(paints.length, savedAlphas.length);
        for (int i = 0; i < limit; i++) {
            paints[i].setAlpha(savedAlphas[i]);
        }
    }
}
