package com.lykeke.launcher.desktop;

import android.content.res.Resources;

/**
 * 卡片文案取值口（UI 层实现，映射层只依赖这个接口）。
 *
 * <p>为什么不让映射类直接吃 {@link Resources}：{@link CardStateMapper} /
 * {@link CardRowMapper} 是本工程卡片族 JVM 单测的被测对象，直接依赖
 * {@code Resources} 会把它们绑在 Android 框架上，纯 JVM 单测就跑不动了。
 * 抽这一层后，生产路径由 {@link #of(Resources)} 包一层真实资源，
 * 单测路径塞一个内存实现即可，文案本身仍然全部住在 {@code strings.xml}。
 *
 * <p>实现方不得返回 null：资源缺失属打包期错误，AAPT 已拦住。
 */
public interface CardTextSource {

    /** 取字符串资源。 */
    String get(int resId);

    /** 取带格式参数的字符串资源。 */
    String get(int resId, Object... args);

    /** 生产路径：包一层真实资源表。 */
    static CardTextSource of(final Resources resources) {
        return new CardTextSource() {
            @Override
            public String get(int resId) {
                return resources.getString(resId);
            }

            @Override
            public String get(int resId, Object... args) {
                return resources.getString(resId, args);
            }
        };
    }
}
