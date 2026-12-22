package com.lykeke.launcher.wallpaper;

/**
 * 视频分辨率校验契约（domain 层）。
 *
 * <p>用户选中本地视频后，先问一句「这条视频车机放得动吗」，超限才提示，
 * 由用户决定继续还是换一条。校验只读宽高，不转码、不裁剪、不替用户做决定。
 *
 * <p>实现方必须遵守两条：读不到宽高时返回 {@link ValidationResult#unknown()}
 * 而不是抛异常；异步入口的回调一律回主线程。
 */
public interface VideoValidator {

    /**
     * 同步读宽高。
     *
     * @param path 本地视频绝对路径
     * @return 判定结果；路径非法或读不到元数据时返回 {@link ValidationResult#unknown()}，绝不返回 null
     */
    ValidationResult validate(String path);

    /**
     * 后台读宽高 + 主线程回调。
     *
     * @param path 本地视频绝对路径，原样带回，便于调用方丢弃过期结果
     * @param cb   结果回调；为 null 时直接返回
     */
    void validateAsync(String path, Callback cb);

    /** 校验结果回调。 */
    interface Callback {
        /**
         * @param path   发起校验时的路径，原样带回
         * @param result 判定结果，不为 null
         */
        void onValidated(String path, ValidationResult result);
    }
}
