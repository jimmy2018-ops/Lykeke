package com.lykeke.launcher.desktop;

import android.content.Context;

import com.lykeke.launcher.wallpaper.IWallpaperController;
import com.lykeke.launcher.wallpaper.VideoLibrary;
import com.lykeke.launcher.wallpaper.VideoRotation;
import com.lykeke.launcher.wallpaper.WallpaperKind;

import java.util.ArrayList;
import java.util.List;

/**
 * 手势切视频壁纸（ui 层）：清单缓存 + 按手势切上一条 / 下一条并落盘。
 *
 * <p>只做「换哪一个」，不碰界面：不弹提示、不做切换动画、不缩略图预览。
 * 清单归 {@link VideoLibrary}（异步查盘、主线程回调），下标算术归 {@link VideoRotation}（纯函数），
 * 落盘归 {@link IWallpaperController#setVideoWallpaper(String)}（内部立即 commit，
 * 熄火断电不丢）——本类只是把三者按顺序串起来，自己不存任何新字段、不新增落盘 key。</p>
 *
 * <p><b>为什么缓存清单</b>：查一次 MediaStore 要几十毫秒，手势切一次就查一次在车机上会顿。
 * 缓存只在「当前视频不在清单里」（用户删了文件 / 换了存储卡）时清掉重查一次，
 * 平时一次手势就是纯下标运算 + 一次落盘。</p>
 */
public final class WallpaperVideoSwitch {

    private final IWallpaperController controller;
    private final VideoLibrary library;

    /** 视频清单缓存；null 表示还没加载或刚被清掉。 */
    private List<String> videos;

    /** 是否已有一趟查询在跑：防止一次手势连开几个扫盘。 */
    private boolean loading;

    public WallpaperVideoSwitch(Context context, IWallpaperController controller) {
        this.controller = controller;
        this.library = context == null ? null : VideoLibrary.getInstance(context);
    }

    /**
     * 竖直滑切换视频。
     *
     * @param up true = 上滑取下一个；false = 下滑取上一个
     * @return true = 本笔手势已认领（无论是否真的换了视频）；false = 当前不是视频壁纸，放行
     */
    public boolean switchVideo(boolean up) {
        if (controller == null || controller.getCurrentKind() != WallpaperKind.VIDEO) {
            return false;                   // 非视频壁纸：不拦手势，原样放行
        }
        if (videos == null) {
            load();                         // 清单没加载过：本次只发起查询，不动壁纸
            return true;
        }
        int current = videos.indexOf(controller.getVideoPath());
        if (current < 0) {
            videos = null;                  // 落盘路径不在清单里：清缓存重查，本次不动壁纸
            load();
            return true;
        }
        int next = VideoRotation.nextIndex(videos.size(), current, up ? 1 : -1);
        if (next < 0) {
            return true;                    // 无视频：认领但不动作
        }
        controller.setVideoWallpaper(videos.get(next));
        return true;
    }

    /** 异步查一次清单；已经有一趟在跑就不再重复开。 */
    private void load() {
        if (library == null || loading) {
            return;
        }
        loading = true;
        library.load(new VideoLibrary.Callback() {
            @Override
            public void onLoaded(List<String> paths) {
                loading = false;
                videos = paths == null ? new ArrayList<String>() : paths;
            }
        });
    }
}
