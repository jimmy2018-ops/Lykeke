package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 车机本地视频清单（data 层）。
 *
 * <p>视频壁纸需要一个真实存在的本地视频文件，{@link WallpaperController} 只接受
 * 绝对路径，不负责找文件。这里用 MediaStore 视频表查最近的若干条，
 * 只查 {@code DATA}（路径）与时间，不读视频内容、不做任何网络请求。
 *
 * <p>老车机防护：单条后台线程 + 结果条数上限，查询失败（无权限 / Provider 异常）
 * 一律返回空清单，由界面提示「没有找到本地视频」。
 */
public class VideoLibrary {

    /** 一次最多展示给用户的视频条数，避免老车机上开一个几百行的列表。 */
    public static final int MAX_ITEMS = 12;

    /** 只读文件名与路径，不加载缩略图。 */
    private static final String[] PROJECTION = {
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DATE_ADDED,
    };

    /** 排序：最近加入的在前。 */
    private static final String SORT_ORDER = MediaStore.Video.Media.DATE_ADDED + " DESC";

    public interface Callback {
        /** 主线程回调；无结果时为空列表。 */
        void onLoaded(List<String> paths);
    }

    private static volatile VideoLibrary instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r, "lykeke-video-library");
            thread.setPriority(Thread.MIN_PRIORITY + 2);
            return thread;
        }
    });

    private VideoLibrary(Context context) {
        this.app = context.getApplicationContext();
    }

    public static VideoLibrary getInstance(Context context) {
        if (instance == null) {
            synchronized (VideoLibrary.class) {
                if (instance == null) {
                    instance = new VideoLibrary(context);
                }
            }
        }
        return instance;
    }

    /** 后台查询视频清单，主线程回调。 */
    public void load(final Callback callback) {
        if (callback == null) {
            return;
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                final List<String> paths = query();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onLoaded(paths);
                    }
                });
            }
        });
    }

    /** 视频 URI → 绝对路径清单；查询异常返回空列表。 */
    private List<String> query() {
        List<String> raw = new ArrayList<String>();
        Cursor cursor = null;
        try {
            cursor = app.getContentResolver().query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, PROJECTION, null, null, SORT_ORDER);
            if (cursor != null) {
                int column = cursor.getColumnIndex(MediaStore.Video.Media.DATA);
                while (cursor.moveToNext()) {
                    if (column < 0) {
                        break;
                    }
                    raw.add(cursor.getString(column));
                }
            }
        } catch (SecurityException denied) {
            return new ArrayList<String>();
        } catch (RuntimeException ignored) {
            return new ArrayList<String>();
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return pickPaths(raw);
    }

    /**
     * 过滤 + 截断：只留扩展名合法的本地路径，最多 {@link #MAX_ITEMS} 条。
     *
     * <p>纯函数，单独抽出来是为了能在 JVM 上覆盖「脏路径不混进选择列表」这条规则；
     * 文件是否存在由 {@link WallpaperController#setVideoWallpaper(String)} 入口再卡一次。
     */
    public static List<String> pickPaths(List<String> candidates) {
        List<String> kept = new ArrayList<String>();
        if (candidates == null) {
            return kept;
        }
        for (String path : candidates) {
            if (!WallpaperController.hasVideoExtension(path)) {
                continue;
            }
            kept.add(path);
            if (kept.size() >= MAX_ITEMS) {
                break;
            }
        }
        return kept;
    }

    /** 供上层显示的精简文件名（去掉目录，只留文件名），纯函数。 */
    public static String displayName(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 && slash < path.length() - 1 ? path.substring(slash + 1) : path;
    }
}
