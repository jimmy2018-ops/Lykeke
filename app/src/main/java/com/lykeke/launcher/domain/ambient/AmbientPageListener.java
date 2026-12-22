package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯页面结果回调契约（domain 层，纯 Java）。
 *
 * <p>UI 的 onResult 先检查页面已绑定句柄、未关闭且 generation 相等，再消费结果。
 */
public interface AmbientPageListener {

    /** 收到一次不可变结果；close 后不再回调。 */
    void onResult(AmbientPageResult result);
}
