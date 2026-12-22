package com.lykeke.launcher.wallpaper;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

/**
 * 系统图片选择器的结果桥（UI 层的薄接线，无状态机）。
 *
 * <p>{@code ACTION_GET_CONTENT} 的结果只能由 Activity 的 {@code onActivityResult} 收到，
 * 而发起选择的是 Dialog 里的 {@link WallpaperPage} 视图。这里做一层静态桥：
 * 宿主 Activity 把结果交给 {@link #deliver(int, int, Intent)}，页面挂载时用
 * {@link #consume()} 取走——页面在结果返回前被销毁也不会丢，下次打开照样补收。
 *
 * <p>只暂存一枚 URI，不读文件、不做校验、不碰配置；真正的复制与落盘在
 * {@link CustomWallpaperStore}，合法性由 {@link WallpaperController#setCustomWallpaper(String)} 卡。
 */
public final class WallpaperImagePicker {

    /** 本模块独占的请求码；其它模块用别的码，不会串。 */
    public static final int REQUEST_PICK_IMAGE = 0x5101;

    /** 待消费的 URI；同一时刻最多一枚，后到的覆盖先到的。 */
    private static volatile Uri pending;

    private WallpaperImagePicker() {
    }

    /** 组装选择器 Intent：只收可打开的单张图片，不限定来源应用。 */
    public static Intent buildIntent(String chooserTitle) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (chooserTitle == null) {
            return intent;
        }
        return Intent.createChooser(intent, chooserTitle);
    }

    /**
     * 宿主 Activity 在 {@code onActivityResult} 里转发进来。
     *
     * @return true 表示这是本模块的选择结果（已被收下），调用方可据此跳过自身逻辑
     */
    public static boolean deliver(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_IMAGE) {
            return false;
        }
        Uri uri = (resultCode == Activity.RESULT_OK && data != null) ? data.getData() : null;
        pending = uri;      // 用户取消时置空，避免上一次的旧图被误用
        return true;
    }

    /** 取走待消费的 URI（取走即清空）；没有结果时返回 null。 */
    public static Uri consume() {
        Uri uri = pending;
        pending = null;
        return uri;
    }
}
