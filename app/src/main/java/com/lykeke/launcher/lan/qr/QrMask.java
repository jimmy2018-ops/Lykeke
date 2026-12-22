package com.lykeke.launcher.lan.qr;

/**
 * 八种数据掩码条件（纯 Java，零 Android 依赖）：ISO/IEC 18004 表 10 的原文公式。
 *
 * <p><b>为什么单独一个类</b>：掩码条件既被排版用（决定翻哪些格），也要能被单测逐条钉住。
 * 抄在排版类里当私有方法时，只有「整条链读回来对不对」这一个粗糙判据；单独暴露成
 * {@link #matches} 之后，八个公式可以逐条对照规范核对——这是最容易被抄错、
 * 抄错了又最不容易被发现的地方（掩码写错时码图仍然漂亮）。
 */
final class QrMask {

    /** 掩码种类数。 */
    static final int COUNT = 8;

    private QrMask() {
    }

    /**
     * 第 {@code mask} 号掩码在（{@code row}, {@code col}）处是否要翻转。
     *
     * @param mask 掩码号 0~7，越界按 0 处理
     */
    static boolean matches(int mask, int row, int col) {
        switch (mask) {
            case 0:
                return (row + col) % 2 == 0;
            case 1:
                return row % 2 == 0;
            case 2:
                return col % 3 == 0;
            case 3:
                return (row + col) % 3 == 0;
            case 4:
                return (row / 2 + col / 3) % 2 == 0;
            case 5:
                return (row * col) % 2 + (row * col) % 3 == 0;
            case 6:
                return ((row * col) % 2 + (row * col) % 3) % 2 == 0;
            default:
                return ((row + col) % 2 + (row * col) % 3) % 2 == 0;
        }
    }
}
