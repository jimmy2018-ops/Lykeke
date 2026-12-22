package com.lykeke.launcher.wallpaper;

/**
 * 壁纸控制器契约（对应 ARCHITECTURE.md 2.5 / 2.5.1 节）。
 *
 * <p>四态壁纸：静态 / 视频 / 动态 / 用户自选图。任何一次切换都由实现方立即 commit() 落盘，
 * 保证车机熄火瞬间断电不丢配置。
 */
public interface IWallpaperController {

    /** 静态壁纸索引区间：0 ~ STATIC_MAX_INDEX（共 12 个，对应 12 张内置壁纸）。 */
    int STATIC_MAX_INDEX = 11;

    /** 静态壁纸张数。 */
    int STATIC_COUNT = STATIC_MAX_INDEX + 1;

    /**
     * 静态壁纸：assets 自绘 PNG 或用户自选图。
     *
     * @param index 0 ~ STATIC_MAX_INDEX，越界时由实现方钳制到合法区间
     */
    void setStaticWallpaper(int index);

    /**
     * 视频壁纸：本地视频，静音循环。
     *
     * @param path 本地视频绝对路径，必须是存在的视频文件，否则回落静态
     */
    void setVideoWallpaper(String path);

    /**
     * 动态壁纸：自绘矢量动画。
     *
     * @param index 0 ~ STATIC_MAX_INDEX，越界时由实现方钳制到合法区间
     */
    void setLiveWallpaper(int index);

    /** 当前壁纸索引（STATIC / LIVE 时为 0~STATIC_MAX_INDEX，VIDEO 时为被选中视频时归零）。 */
    int getCurrentIndex();

    /** 当前壁纸种类。 */
    WallpaperKind getCurrentKind();

    /** 当前视频路径，非 VIDEO 态返回 null。 */
    String getVideoPath();

    /**
     * 用户自选本地图片做静态壁纸。
     *
     * <p>路径必须是存在的图片文件（扩展名白名单 jpg / jpeg / png / webp），
     * 否则<b>整体忽略、保持当前态不变</b>——不要静默回落内置图，用户会觉得「选了没用」。
     *
     * @param path 图片绝对路径；为空 / 不存在 / 扩展名不符时不生效
     * @return true 已生效并落盘；false 路径非法，未做任何改动
     */
    boolean setCustomWallpaper(String path);

    /** 当前自选图片路径；非 CUSTOM 态返回 null。 */
    String getCustomPath();

    /**
     * 清掉自选图并回到内置第 0 张。
     *
     * <p>给「想换回内置图」的用户一个明确出口，不必靠猜。
     */
    void clearCustomWallpaper();

    /**
     * 注册壁纸变化监听。新注册者立刻拿到当前态（与 2.8 节日夜模式一致）。
     */
    void addListener(WallpaperListener l);

    /** 注销监听。 */
    void removeListener(WallpaperListener l);

    /**
     * 壁纸变化回调。
     */
    interface WallpaperListener {
        /**
         * @param kind    新的壁纸种类
         * @param index   新的壁纸索引（VIDEO 态为 0）
         * @param payload STATIC / LIVE 时为索引字符串，VIDEO 时为视频绝对路径
         */
        void onWallpaperChanged(WallpaperKind kind, int index, String payload);
    }
}
