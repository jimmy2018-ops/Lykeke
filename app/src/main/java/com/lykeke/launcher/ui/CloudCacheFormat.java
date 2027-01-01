package com.lykeke.launcher.ui;

import com.lykeke.launcher.cloud.CloudConfig;

import java.util.Locale;

/**
 * 云盘「音频缓存」区的纯 Java 展示与顺序守卫逻辑（零 {@code android.*}，JVM 直接单测）。
 *
 * <p>守三条口径：
 * <ol>
 *   <li>字节数走 MB / GB 两档：{@code 0} 恒显示 {@code "0 MB"}，非零不足 1 MB 显示
 *       {@code "< 1 MB"}（不让一点点残留伪装成 0），整 MB 不带小数，其余保留一位小数；</li>
 *   <li>档位只认 {@link CloudConfig#CACHE_LIMIT_CHOICES_MB} 里的五档，其余已存值不高亮任何档；</li>
 *   <li>{@link Tickets} 给每次异步磁盘任务发票：只有最新一张票且页面未销毁才允许回写界面，
 *       旧 {@code totalBytes()} 结果不会盖掉「清空缓存」之后的新占用。</li>
 * </ol>
 */
final class CloudCacheFormat {

    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;

    private CloudCacheFormat() {
    }

    /** 字节数转人话（{@code 0} → {@code "0 MB"}，{@code 1024 MB} → {@code "1 GB"}）。 */
    static String formatBytes(long bytes) {
        if (bytes <= 0L) {
            return "0 MB";
        }
        if (bytes < MB) {
            return "< 1 MB";
        }
        if (bytes >= GB) {
            return decimal(bytes / (double) GB) + " GB";
        }
        return decimal(bytes / (double) MB) + " MB";
    }

    /** 缓存上限落在 {@link CloudConfig#CACHE_LIMIT_CHOICES_MB} 第几档；非五档返回 {@code -1}。 */
    static int choiceIndexOf(int limitMb) {
        int[] choices = CloudConfig.CACHE_LIMIT_CHOICES_MB;
        for (int i = 0; i < choices.length; i++) {
            if (choices[i] == limitMb) {
                return i;
            }
        }
        return -1;
    }

    /** 是否五档之一（页面按钮只发五档值，这里再拦一道非档位值）。 */
    static boolean isChoice(int limitMb) {
        return choiceIndexOf(limitMb) >= 0;
    }

    /** 一位小数格式化成固定点号，整值去掉 {@code ".0"}（如 1.0 → "1"、1.5 → "1.5"）。 */
    private static String decimal(double value) {
        String text = String.format(Locale.US, "%.1f", value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    /**
     * 最新票据守卫：只在主线程调用。{@code next()} 开新动作（或销毁作废），
     * 后台线程带着旧票回来时 {@code valid} 返回 false，界面保持新动作的结果不动。
     */
    static final class Tickets {
        private int latest;

        int next() {
            latest++;
            return latest;
        }

        boolean valid(int ticket, boolean stopped) {
            return !stopped && ticket == latest;
        }
    }
}
