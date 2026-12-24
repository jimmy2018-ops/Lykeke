package com.lykeke.launcher.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewParent;

import com.lykeke.launcher.R;
import com.lykeke.launcher.wallpaper.WallpaperBitmaps;
import com.lykeke.launcher.wallpaper.WallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperKind;

import java.io.File;

/**
 *
 * <p>三件事：<b>裁</b>（把壁纸按面板在屏幕上的位置抠一块）、<b>糊</b>（交
 * {@link PanelBlurPainter}）、<b>压</b>（既有遮罩色 + 既有描边 + 既有圆角）。
 * 从 {@link PagePanelStyle} 抽出来只为它的行数上限；职责边界不变：
 * 本类不认识「开关」也不读配置，只回答「给我这一块面板的底图」。
 *
 * <p><b>为什么裁的是「屏幕上那一块」而不是整张壁纸</b>：面板在屏幕上有位置，
 * 糊过的底应当对得上它背后那块壁纸，才有「透过模糊底图看壁纸」的空间感；
 * 把整张壁纸缩成面板大小，看到的是一团没有位置信息的色块。
 *
 * <p><b>任何一步拿不到都返回 null</b>（壁纸解码失败、还没测量、OOM、RenderScript 缺席），
 * 由上层原样保留半透明面板——不为了「看起来有背景模糊」去画一块没有壁纸信息的色块。
 */
final class PanelBlurBackdrop {

    /**
     *
     * <p>原先不论日夜都用 {@code quick_menu_scrim}（#B305080E，70% 黑）——那是给浮层压暗底用的，
     * 底图模糊一默认开，日间卡片就被它染成黑卡（实拍：白壁纸上的卡片变成了深灰）。
     * 现在日间取 {@code glass_fill_day}（白 85%）、夜间取 {@code glass_fill_night}（深蓝 85%），
     * 与不走模糊时那块玻璃底同源同族，两档都不会再偏离 85% 不透明红线。
     */
    private static int tintColor(Context context, boolean night) {
        return context.getResources().getColor(night
                ? R.color.glass_fill_night : R.color.glass_fill_day);
    }

    private PanelBlurBackdrop() {
    }

    /**
     * 装配面板底图。
     *
     * 优先截「目标视图背后那一层」的像素快照（玻璃后面是活着的画面），
     * 内存不够时退回壁纸那一块，两条都不行就返回 null 让上层保留半透遮罩。
     *
     * <p><b>为什么截的是「父容器」而不是面板自己</b>：面板自己身上可能已经贴着上一轮的
     * 玻璃底，画进去就会一轮轮叠加（越糊越糊）。父容器里装着壁纸底 + 卡片，
     * 正是用户看到的那一层。
     *
     * @param panel 面板；须已测量（宽高为 0 时返回 null，由上层等一次布局）
     * @param night true 用夜间档描边
     * @return 面板背景；任何一步不可用返回 null
     */
    static Drawable of(View panel, boolean night) {
        if (panel == null) {
            return null;
        }
        Context context = panel.getContext();
        Rect rect = rectOf(panel);
        Rect screen = rectOf(rootOf(panel));
        if (context == null || rect == null || screen == null) {
            return null;        // 还没测量出尺寸：不拿 0×0 去建位图
        }
        PanelBlurPainter.bindContext(context);
        Bitmap wallpaper = wallpaperOf(context, screen);
        int source = BlurSource.choose(true, PanelBlurPainter.canBlur(),
                rect.width(), rect.height(), freeHeapBytes(), wallpaper != null);
        Bitmap raw = backdropFor(panel, source, rect, screen, wallpaper);
        if (raw == null) {
            recycleQuietly(wallpaper);
            return null;
        }
        Bitmap blurred = blurOf(raw);
        if (blurred != raw) {
            recycleQuietly(raw);
        }
        recycleQuietly(wallpaper);
        return blurred == null ? null : composite(context, blurred, night);
    }

    /** 当前可用堆（字节）；读不到按 0 处理（即「内存不够」，走保守路径）。 */
    private static long freeHeapBytes() {
        try {
            Runtime runtime = Runtime.getRuntime();
            return Math.max(0L, runtime.maxMemory() - (runtime.totalMemory()
                    - runtime.freeMemory()));
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    /** 按来源取一张「未糊的底图」；拿不到返回 null。 */
    private static Bitmap backdropFor(View panel, int source, Rect rect, Rect screen,
                                      Bitmap wallpaper) {
        if (source == BlurSource.SOURCE_SNAPSHOT) {
            Bitmap shot = snapshotOfPanel(panel);
            if (shot != null) {
                return shot;
            }
            // 快照失败（视图不在窗口上 / OOM）就地降级到壁纸，不再往上抛
        }
        return cropWallpaper(wallpaper, rect, screen);
    }

    /**
     * 截「面板背后那一层」，再把面板那块的像素裁出来。
     *
     * <p><b>为什么截父容器再裁</b>：面板自己身上可能已经贴着上一轮的玻璃底，
     * 直接画自己会一轮轮叠加（越糊越糊）；父容器里装着壁纸底与其它卡片，
     * 正是用户看到的那一层。裁的时候按面板相对父容器的偏移取，位置才对得上。
     *
     * @param panel 面板；父容器不存在时退回面板自己
     * @return 面板尺寸的未糊位图；任何一步失败返回 null
     */
    private static Bitmap snapshotOfPanel(View panel) {
        View layer = backdropOf(panel);
        if (layer == panel) {
            return BlurSnapshot.capture(panel);
        }
        Bitmap layerShot = BlurSnapshot.capture(layer);
        if (layerShot == null) {
            return null;
        }
        int[] panelOrigin = new int[2];
        int[] layerOrigin = new int[2];
        panel.getLocationInWindow(panelOrigin);
        layer.getLocationInWindow(layerOrigin);
        int scale = BlurSource.SNAPSHOT_SCALE;
        int left = (panelOrigin[0] - layerOrigin[0]) / scale;
        int top = (panelOrigin[1] - layerOrigin[1]) / scale;
        int width = Math.max(1, panel.getWidth() / scale);
        int height = Math.max(1, panel.getHeight() / scale);
        try {
            int maxLeft = Math.max(0, layerShot.getWidth() - 1);
            int maxTop = Math.max(0, layerShot.getHeight() - 1);
            int safeLeft = Math.min(Math.max(0, left), maxLeft);
            int safeTop = Math.min(Math.max(0, top), maxTop);
            int safeWidth = Math.min(width, layerShot.getWidth() - safeLeft);
            int safeHeight = Math.min(height, layerShot.getHeight() - safeTop);
            if (safeWidth <= 0 || safeHeight <= 0) {
                return null;
            }
            Bitmap crop = Bitmap.createBitmap(layerShot, safeLeft, safeTop, safeWidth, safeHeight);
            return crop;
        } catch (OutOfMemoryError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        } finally {
            recycleQuietly(layerShot);
        }
    }

    /**
     * 真正把底图糊掉：先走 {@code RenderScript}，它不可用时退到纯 Java。
     *
     * <p><b>为什么两条都要</b>：{@link BlurSource} 只回答「本机理论上有模糊路径」，
     * 而 {@code RenderScript.create} 在部分固件上会<b>装得上却建不起来</b>——
     * 那一刻 {@link PanelBlurPainter#blur} 返回 null。纯 Java 那条路慢一个数量级，
     * 但比「什么都没有」强：这是差距表 #27 里「无截图时降级为半透遮罩」之上的一档。
     */
    private static Bitmap blurOf(Bitmap raw) {
        if (raw == null) {
            return null;
        }
        int radius = PanelBlurPainter.radiusPx();
        Bitmap fast = PanelBlurPainter.blur(raw, radius);
        if (fast != null) {
            return fast;
        }
        return BlurGaussian.blur(raw, BlurGaussian.scaledRadius(radius,
                Math.max(raw.getWidth(), raw.getHeight()), BlurSource.SNAPSHOT_SCALE));
    }

    /** 面板背后那一层：父容器；没有父容器（极端情况）时退回面板自己。 */
    private static View backdropOf(View panel) {
        ViewParent parent = panel.getParent();
        return parent instanceof View ? (View) parent : panel;
    }

    /** 回收；null / 已回收都忽略。 */
    private static void recycleQuietly(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            try {
                bitmap.recycle();
            } catch (RuntimeException ignored) {
                // 中间产物回收失败不影响结果
            }
        }
    }

    // ---------------- 内部 ----------------

    /** 视图在窗口里的矩形；宽高为 0（未测量）时返回 null。 */
    private static Rect rectOf(View view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return null;
        }
        int[] origin = new int[2];
        view.getLocationInWindow(origin);
        return new Rect(origin[0], origin[1],
                origin[0] + view.getWidth(), origin[1] + view.getHeight());
    }

    /** 沿父链走到最外层 View：那就是「整屏」的参照系。 */
    private static View rootOf(View panel) {
        View root = panel;
        ViewParent parent = root.getParent();
        while (parent instanceof View) {
            root = (View) parent;
            parent = root.getParent();
        }
        return root;
    }

    /**
     * 当前壁纸位图：自选图优先读用户那份副本，读不到或失败退回内置静态壁纸索引。
     *
     * <p>读不到就返回 null，不编一张「像壁纸」的色块糊上去。
     */
    private static Bitmap wallpaperOf(Context context, Rect screen) {
        int width = screen.width();
        int height = screen.height();
        try {
            WallpaperController controller = WallpaperController.getInstance(context);
            if (controller != null && controller.getCurrentKind() == WallpaperKind.CUSTOM) {
                String path = controller.getCustomPath();
                Bitmap custom = path == null ? null
                        : WallpaperBitmaps.decodeFile(new File(path), width, height);
                if (custom != null) {
                    return custom;
                }
            }
            int index = controller == null ? 0 : controller.getCurrentIndex();
            return WallpaperBitmaps.decode(context, index, width, height);
        } catch (RuntimeException e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** 壁纸按 centerCrop 铺满屏幕后，把面板那一块画出来。 */
    private static Bitmap cropWallpaper(Bitmap wallpaper, Rect panel, Rect screen) {
        if (wallpaper == null || wallpaper.isRecycled()
                || wallpaper.getWidth() <= 0 || wallpaper.getHeight() <= 0) {
            return null;
        }
        try {
            float scale = Math.max((float) screen.width() / wallpaper.getWidth(),
                    (float) screen.height() / wallpaper.getHeight());
            int drawnW = Math.max(1, Math.round(wallpaper.getWidth() * scale));
            int drawnH = Math.max(1, Math.round(wallpaper.getHeight() * scale));
            int offsetX = screen.left - (drawnW - screen.width()) / 2;
            int offsetY = screen.top - (drawnH - screen.height()) / 2;
            Bitmap crop = Bitmap.createBitmap(Math.max(1, panel.width()),
                    Math.max(1, panel.height()), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(crop);
            canvas.drawBitmap(wallpaper,
                    new Rect(0, 0, wallpaper.getWidth(), wallpaper.getHeight()),
                    new Rect(panel.left - offsetX, panel.top - offsetY,
                            panel.right - offsetX, panel.bottom - offsetY),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            return crop;
        } catch (OutOfMemoryError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 糊好的底 + 既有遮罩色 + 玻璃边，切既有圆角。
     *
     * 压上去——圆角<b>外面</b>那圈模糊像素一直留在位图里，贴到卡片上就是四角糊成一片
     * （用户说的「边缘那么模糊」，装机实测圆角处过渡跨 20+ 像素）。
     * 现在先用圆角路径 {@code clipPath}，再画模糊底，圆角外的像素根本不会被画进来。</p>
     */
    private static Drawable composite(Context context, Bitmap blurred, boolean night) {
        try {
            Bitmap target = Bitmap.createBitmap(blurred.getWidth(), blurred.getHeight(),
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(target);
            float radius = context.getResources().getDimensionPixelSize(R.dimen.card_radius);
            // 合成位图若仍用 card_stroke_width 会在这条路径上把 1.5dp 边框带回来。
            float stroke = context.getResources().getDimensionPixelSize(R.dimen.glass_edge_width);
            RectF rect = new RectF(stroke / 2f, stroke / 2f,
                    blurred.getWidth() - stroke / 2f, blurred.getHeight() - stroke / 2f);

            // 关键：先裁成圆角，再画模糊底。顺序反了就等于没裁。
            Path clip = new Path();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);

            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            canvas.drawBitmap(blurred, 0f, 0f, paint);
            paint.setColor(tintColor(context, night));
            canvas.drawRect(rect, paint);
            canvas.restore();

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            // 底图模糊一默认开，卡片就会重新长出一圈青框——改成与常态同一个内发光色。
            paint.setColor(context.getResources().getColor(R.color.glass_edge));
            canvas.drawRoundRect(rect, radius, radius, paint);
            return new BitmapDrawable(context.getResources(), target);
        } catch (OutOfMemoryError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
