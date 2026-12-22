package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.util.AttributeSet;

/**
 * 壁纸选择页顶部预览位。
 *
 * <p>只是 {@link WallpaperView} 的一层薄封装，把 domain 层的三态
 * (kind, index, videoPath) 直接转成 {@link WallpaperView} 已实现的回调入口，
 * 让选择页不必依赖控制器类型。生命周期完全复用 WallpaperView 的
 * onAttachedToWindow / onDetachedFromWindow 配对，不额外持有播放器。
 */
public class WallpaperPreview extends WallpaperView {

    public WallpaperPreview(Context context) {
        super(context);
    }

    public WallpaperPreview(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** 同步三态到预览。 */
    public void setState(WallpaperKind kind, int index, String videoPath) {
        onWallpaperChanged(kind, index, videoPath);
    }
}
