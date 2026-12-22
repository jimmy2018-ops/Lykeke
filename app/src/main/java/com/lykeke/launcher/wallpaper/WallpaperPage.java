package com.lykeke.launcher.wallpaper;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.GlassDialog;

import java.util.List;

/**
 * 桌面壁纸选择页（UI 层）。
 *
 * <p>在 {@link WallpaperPickerView} 的网格之上接上 {@link IWallpaperController}：点缩略图 →
 * 写 domain → domain 立即 commit() 落盘 → 回调刷新本页预览，桌面背景跟着换。
 * 条目来自 {@link VideoLibrary}），车机上没有本地视频时直接给提示，不假装成功。
 *
 * <p>「选择本地图片」（P1-4）走 {@code Intent.ACTION_GET_CONTENT}（API 1 起可用，
 * <b>不需要任何新权限</b>，由系统选择器授权）：拿到 URI 后交给
 * {@link CustomWallpaperStore} 复制进应用私有目录，再写 domain。
 * 系统选择器返回时本页可能已被销毁，故结果经
 * {@link WallpaperImagePicker} 暂存，回到本页再消费。
 *
 * <p><b>分辨率校验</b>：选中某条视频后先交给 {@link VideoValidator} 读宽高，超限才弹一句
 * 「可能卡顿发热，是否继续」，用户点「继续」才写 domain；读不到宽高静默放行。
 * 校验期间又选了别的视频时，旧结果按 {@link #pendingPath} 丢弃。
 */
public class WallpaperPage extends WallpaperPickerView
        implements IWallpaperController.WallpaperListener {

    private final IWallpaperController controller;
    private final VideoValidator validator;

    /** 最近一次发起校验的路径：回调带回来的路径不一致即为过期结果。 */
    private String pendingPath;

    public WallpaperPage(Context context, IWallpaperController wallpaperController) {
        super(context);
        this.controller = wallpaperController;
        this.validator = MediaVideoValidator.getInstance();
        setOnWallpaperPickListener(new OnWallpaperPickListener() {
            @Override
            public void onStaticPicked(int index) {
                if (controller != null) {
                    controller.setStaticWallpaper(index);
                }
            }

            @Override
            public void onLivePicked(int index) {
                if (controller != null) {
                    controller.setLiveWallpaper(index);
                }
            }

            @Override
            public void onPickImageRequested() {
                pickImage();
            }

            @Override
            public void onClearCustomRequested() {
                if (controller != null) {
                    controller.clearCustomWallpaper();
                    Toast.makeText(getContext(), R.string.wallpaper_image_cleared,
                            Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onPickVideoRequested() {
                pickVideo();
            }

            @Override
            public void onVideoPicked(String path) {
                checkThenApply(path);
            }
        });
        if (controller != null) {
            controller.addListener(this);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        consumePickedImage();     // 选择器返回后本页可能重建：挂上时补收一次
    }

    /**
     * 窗口重新拿到焦点 = 用户从系统选择器回来了，再收一次。
     *
     * 壁纸页所在的 Dialog 一直开着、**没有被销毁也没有被重建**，
     * 而 {@link #consumePickedImage()} 只在 {@link #onAttachedToWindow()} 调一次（上）——
     * 于是用户选了图回到本页，什么都不发生：不提示、不应用、prefs 一动不动；
     * 只有把壁纸页关掉再重新打开，结果才被消费到。
     *
     * <p>用 {@code onWindowFocusChanged} 而不是给静态桥加监听器注册表：
     * 选择器是独立窗口，回来时本窗口必然重新获焦，这是系统保证的时序；
     * 也不新增静态强引用（静态桥里挂本 View 会把整棵界面树泄漏到进程结束）。
     */
    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            consumePickedImage();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pendingPath = null;                       // 页面已关：后续校验结果一律作废
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onWallpaperChanged(WallpaperKind kind, int index, String payload) {
        applyState(kind, index, payload);
    }

    // ---------------- 自选本地图片（P1-4） ----------------

    /**
     * 拉起系统图片选择器。
     *
     * <p>用 {@code ACTION_GET_CONTENT} 而不是 {@code ACTION_PICK}：前者不依赖相册应用，
     * 车机上常装的是文件管理器；也不新增任何权限，授权由系统选择器完成。
     */
    private void pickImage() {
        Context context = getContext();
        Activity activity = findActivity(context);
        if (activity == null) {
            Toast.makeText(context, R.string.wallpaper_image_no_picker,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            activity.startActivityForResult(
                    WallpaperImagePicker.buildIntent(context.getString(R.string.wallpaper_image_pick)),
                    WallpaperImagePicker.REQUEST_PICK_IMAGE);
        } catch (RuntimeException noPicker) {
            // 车机固件把文件选择器裁掉了：明确提示，不做假成功
            Toast.makeText(context, R.string.wallpaper_image_no_picker,
                    Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 把选择器交回的 URI 存成私有副本，再写 domain。
     *
     * <p>复制要几秒（老车机闪存慢），全程后台线程，成功后主线程回调。
     */
    private void importPickedImage(Uri uri) {
        if (uri == null) {
            return;
        }
        final Context context = getContext();
        CustomWallpaperStore.getInstance(context).importImage(uri, getWidth(), getHeight(),
                new CustomWallpaperStore.Callback() {
                    @Override
                    public void onImported(String path) {
                        if (!isAttachedToWindow()) {
                            return;                   // 页面已关：不写、不弹
                        }
                        applyCustom(path);
                    }
                });
    }

    /** 写 domain：非法路径整体忽略并提示，不静默回落内置图。 */
    private void applyCustom(String path) {
        Context context = getContext();
        if (controller == null || path == null || !controller.setCustomWallpaper(path)) {
            Toast.makeText(context, R.string.wallpaper_image_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(context, R.string.wallpaper_image_applied, Toast.LENGTH_SHORT).show();
    }

    /** 取走 {@link WallpaperImagePicker} 暂存的结果（选择器返回时本页可能已被销毁）。 */
    private void consumePickedImage() {
        Uri uri = WallpaperImagePicker.consume();
        if (uri != null) {
            importPickedImage(uri);
        }
    }

    /** 沿 Context 链找宿主 Activity（Dialog 里挂的 View，getContext() 常是 ContextThemeWrapper）。 */
    private static Activity findActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return current instanceof Activity ? (Activity) current : null;
    }

    // ---------------- 本地视频 ----------------

    /** 后台取本地视频清单，回到主线程展开本页的清单段。 */
    private void pickVideo() {
        VideoLibrary.getInstance(getContext()).load(new VideoLibrary.Callback() {
            @Override
            public void onLoaded(List<String> paths) {
                if (paths == null || paths.isEmpty()) {
                    // Toast 的问题是用户还没读完「放 U 盘的 Movies 文件夹」这句，
                    // 它已经没了、也没有第二次机会；弹窗里直接给「重新找一次」，
                    // 插好 U 盘再点一下就重新扫，不用退出本页再进来。
                    showEmptyDialog();
                    return;
                }
                showVideoSection(paths);
            }
        });
    }

    /** 没找到视频时的说明框：「放哪儿」+「现在重新找一次」。 */
    private void showEmptyDialog() {
        Activity activity = findActivity(getContext());
        if (activity == null) {
            return;
        }
        // 系统对话框是系统窗口、实色底，与桌面卡片 / Dock 的玻璃材质无关。
        //
        // **「重新找一次」在右**（执行的那一枚），「取消」在左——
        // 与 `GlassDialog` 的主 / 次分层一致（执行 = 实心墨色底，取消 = 描边）。
        new GlassDialog(activity).show(
                activity.getString(R.string.wallpaper_no_video_title),
                activity.getString(R.string.wallpaper_no_video),
                activity.getString(R.string.cancel),
                activity.getString(R.string.wallpaper_video_retry),
                new Runnable() {
                    @Override
                    public void run() {
                        pickVideo();
                    }
                });
    }

    /** 先校验再落 domain：超限弹提示，其余直接写。 */
    private void checkThenApply(String path) {
        pendingPath = path;
        validator.validateAsync(path, new VideoValidator.Callback() {
            @Override
            public void onValidated(String validatedPath, ValidationResult result) {
                if (!isCurrent(validatedPath)) {
                    return;                       // 过期结果 / 页面已关：不写、不弹
                }
                if (result != null && result.shouldWarn()) {
                    confirmOversize(validatedPath);
                    return;
                }
                applyVideo(validatedPath);
            }
        });
    }

    /** 超限提示：不阻断，用户点「继续」照样写 domain（无触摸屏时正按钮即默认焦点）。 */
    private void confirmOversize(final String path) {
        Activity activity = findActivity(getContext());
        if (activity == null) {
            return;
        }
        // 「继续」在右（执行的那一枚），「取消」在左——与 `GlassDialog` 的主 / 次分层一致。
        new GlassDialog(activity).show(
                activity.getString(R.string.wallpaper_oversize_title),
                activity.getString(R.string.wallpaper_oversize_message),
                activity.getString(R.string.cancel),
                activity.getString(R.string.wallpaper_oversize_continue),
                new Runnable() {
                    @Override
                    public void run() {
                        applyVideo(path);
                    }
                });
    }

    private void applyVideo(String path) {
        if (controller != null) {
            controller.setVideoWallpaper(path);
        }
    }

    /**
     * 回调是否还该生效：路径仍是最近一次发起校验的那条，且页面还挂着。
     *
     * <p>连点两条视频时先返回的旧结果必须丢掉，否则会把用户刚选的新视频顶掉；
     * 页面已关（{@link #onDetachedFromWindow} 把 pendingPath 清空）后同样作废。
     */
    private boolean isCurrent(String path) {
        return pendingPath != null && pendingPath.equals(path) && isAttachedToWindow();
    }
}
