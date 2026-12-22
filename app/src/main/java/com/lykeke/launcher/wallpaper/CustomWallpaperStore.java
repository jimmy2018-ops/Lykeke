package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 用户自选图片的落盘仓库（data 层）。
 *
 * <p>系统选择器（{@code ACTION_GET_CONTENT}）交回来的是一枚 URI，重启后可能失效
 * （用户可能从 U 盘 / 相册临时目录选的），所以必须把内容复制进应用私有目录
 * {@code getFilesDir()/wallpaper/custom.<ext>}，只存副本不存 URI。
 *
 * <p>老车机防护三条：
 * <ul>
 *   <li>流式复制，绝不为判断大小把整张图读进堆；</li>
 *   <li>原图超过 {@link #MAX_BYTES} 时先按屏幕宽高降采样再存（闪存与内存都有限）；</li>
 *   <li>写完 {@code flush + fd.sync()}，熄火断电不丢文件。</li>
 * </ul>
 *
 * <p>异常一律吞掉转 {@code null}：选图这一步不该让桌面崩掉，界面据此提示「这张图用不了」。
 */
public class CustomWallpaperStore {

    /** 原图体积上限：超过先降采样到屏幕尺寸再存。 */
    public static final long MAX_BYTES = 8L * 1024L * 1024L;

    /** 应用私有目录下的子目录名。 */
    static final String DIR_NAME = "wallpaper";
    /** 固定文件名前缀，不接受任何用户输入的路径片段。 */
    static final String BASE_NAME = "custom";
    /** 复制中的临时文件：写完才改名，避免断电留下半个可读文件。 */
    private static final String TMP_NAME = "custom.tmp";

    private static final int JPEG_QUALITY = 85;
    private static final int BUFFER_SIZE = 8 * 1024;

    /** 导入结果回调：主线程；失败时 {@code path} 为 null。 */
    public interface Callback {
        void onImported(String path);
    }

    private static volatile CustomWallpaperStore instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r, "lykeke-custom-wallpaper");
            thread.setPriority(Thread.MIN_PRIORITY + 2);
            return thread;
        }
    });

    private CustomWallpaperStore(Context context) {
        this.app = context.getApplicationContext();
    }

    public static CustomWallpaperStore getInstance(Context context) {
        if (instance == null) {
            synchronized (CustomWallpaperStore.class) {
                if (instance == null) {
                    instance = new CustomWallpaperStore(context);
                }
            }
        }
        return instance;
    }

    /** 后台导入 + 主线程回调；不阻塞界面，老车机上大图复制要好几秒。 */
    public void importImage(final Uri uri, final int maxWidth, final int maxHeight,
                            final Callback callback) {
        if (callback == null) {
            return;
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                final String path = importNow(uri, maxWidth, maxHeight);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onImported(path);
                    }
                });
            }
        });
    }

    /**
     * 同步导入（调用方自行保证不在主线程）。
     *
     * @return 副本的绝对路径；URI 打不开 / 类型不支持 / 读写失败时返回 null
     */
    public String importNow(Uri uri, int maxWidth, int maxHeight) {
        if (uri == null) {
            return null;
        }
        String ext = resolveExtension(safeMimeType(uri), safeName(uri));
        if (ext == null) {
            return null;   // 不是白名单图片：SVG / GIF 等一律不收
        }
        InputStream in = null;
        try {
            in = app.getContentResolver().openInputStream(uri);
            return store(in, ext, dir(), maxWidth, maxHeight);
        } catch (IOException unreadable) {
            return null;
        } catch (SecurityException denied) {
            return null;
        } catch (RuntimeException vendorRom) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    /** 副本目录：{@code getFilesDir()/wallpaper/}。 */
    File dir() {
        return new File(app.getFilesDir(), DIR_NAME);
    }

    // ---------------- 复制与降采样 ----------------

    /**
     * 把输入流落到 {@code dir/custom.<ext>}。
     *
     * <p><b>无状态</b>（不碰 {@code app}），因此是静态方法：单测可以直接喂临时目录，
     * 不需要造 Context。这条管线曾因清理顺序把待改名文件删掉而整体失效，
     * 必须有能直连 {@code store()} 的用例兜住。
     *
     * @return 目标文件绝对路径；失败返回 null
     */
    static String store(InputStream in, String ext, File dir, int maxWidth, int maxHeight)
            throws IOException {
        if (in == null || ext == null || dir == null) {
            return null;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return null;
        }
        File tmp = new File(dir, TMP_NAME);
        long copied = copyLimited(in, tmp, MAX_BYTES);
        // copied == 0 也算失败：用户选了一张图却拿到 0 字节，等于什么都没存。
        // 若不拦，setCustomWallpaper 会因为「文件存在 + 扩展名合法」放行，
        // 界面提示「已设为壁纸」，实际渲染时解码失败再回落——用户会觉得功能是坏的。
        if (copied <= 0L) {
            deleteQuietly(tmp);
            return null;
        }
        if (copied > MAX_BYTES) {
            // 超 8MB：按屏幕宽高降采样后再存，原图不留在闪存里
            File scaled = downscale(tmp, ext, dir, maxWidth, maxHeight);
            deleteQuietly(tmp);
            return scaled == null ? null : scaled.getAbsolutePath();
        }
        // 原样复制：保留源格式后缀（webp 就存 .webp），不假装成 jpg
        File target = new File(dir, BASE_NAME + normalizeCopiedExt(ext));
        if (!replaceWith(tmp, target)) {
            deleteQuietly(tmp);
            return null;
        }
        return target.getAbsolutePath();
    }

    /**
     * 流式复制，最多写 {@code limit + 1} 字节。
     *
     * <p>多读 1 字节是为了区分「正好等于上限」与「超上限」，同时绝不为判断大小把整张图读进堆：
     * 最后一块按剩余额度截断，临时文件最大就是 {@code limit + 1} 字节。
     *
     * @return 实际写入字节数；IO 失败返回 -1
     */
    static long copyLimited(InputStream in, File dest, long limit) {
        if (in == null || dest == null || limit < 0L) {
            return -1L;
        }
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(dest);
            byte[] buffer = new byte[BUFFER_SIZE];
            long total = 0L;
            long cap = limit + 1L;
            while (total < cap) {
                int want = (int) Math.min(buffer.length, cap - total);
                int read = in.read(buffer, 0, want);
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                total += read;
            }
            out.flush();
            syncQuietly(out);
            return total;
        } catch (IOException e) {
            return -1L;
        } catch (RuntimeException e) {
            return -1L;
        } finally {
            closeQuietly(out);
        }
    }

    /** 降采样写盘：按屏幕宽高算 2 的幂系数，PNG 保无损、其余转 JPEG。 */
    private static File downscale(File src, String ext, File dir, int maxWidth, int maxHeight) {
        String path = src.getAbsolutePath();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = WallpaperFit.sampleSize(bounds.outWidth, bounds.outHeight,
                maxWidth, maxHeight);
        Bitmap bitmap = null;
        try {
            bitmap = BitmapFactory.decodeFile(path, options);
        } catch (OutOfMemoryError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
        if (bitmap == null) {
            return null;
        }
        File target = new File(dir, BASE_NAME + normalizeExt(ext));
        // 与 replaceWith 同一口径：先清掉上一张的其它扩展名副本，否则换扩展名后
        // 旧文件会永远留在闪存里（这条路径是直接写 target，不走 replaceWith）
        clearSiblings(dir, target);
        boolean written = writeBitmap(bitmap, target, ext);
        bitmap.recycle();
        return written ? target : null;
    }

    private static boolean writeBitmap(Bitmap bitmap, File target, String ext) {
        Bitmap.CompressFormat format = ".png".equals(ext)
                ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(target);
            if (!bitmap.compress(format, JPEG_QUALITY, out)) {
                return false;
            }
            out.flush();
            syncQuietly(out);
            return true;
        } catch (IOException e) {
            return false;
        } catch (RuntimeException e) {
            return false;
        } finally {
            closeQuietly(out);
        }
    }

    /**
     * 用临时文件原子替换目标，并清掉上一张留下的其它扩展名副本。
     *
     * <p><b>顺序不能反</b>：先清兄弟再改名。若先改名再清理，清理时 target 已存在，
     * {@link #clearSiblings} 会把刚写好的新文件连同旧副本一起判断，逻辑更绕。
     *
     * <p><b>必须先删 target 再 renameTo</b>：{@code File.renameTo} 在目标已存在时
     * 行为依平台而定（部分 Linux 文件系统上会直接失败），显式删掉才可靠。
     */
    private static boolean replaceWith(File tmp, File target) {
        // 清掉上一张留下的其它扩展名副本（如上次是 .png、这次是 .jpg）。
        // 注意：本方法必须跳过临时文件自身，否则会把待改名的源一起删掉、renameTo 必然失败。
        clearSiblings(target.getParentFile(), target);
        if (target.exists() && !target.delete()) {
            return false;
        }
        return tmp.renameTo(target);
    }

    /**
     * 删除目录里其它扩展名的旧副本，保留 {@code keep} 与**正在改名的临时文件**。
     *
     * <p>{@link #TMP_NAME} 与正式副本同样以 {@code custom.} 开头（{@link #BASE_NAME} + "."），
     * 只按前缀判断会把它一并删掉。少这个例外，{@code store()} 每次都会在
     * {@code renameTo} 处失败——选图功能整体不可用，且只在真机上暴露。
     */
    private static void clearSiblings(File dir, File keep) {
        if (dir == null) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName();
            if (f.equals(keep) || TMP_NAME.equals(name) || !name.startsWith(BASE_NAME + ".")) {
                continue;
            }
            deleteQuietly(f);
        }
    }

    // ---------------- 类型判定 ----------------

    /**
     * 扩展名归一：优先看 MIME，其次看文件名；两者都不在白名单里返回 null。
     *
     * <p>只认 jpg / jpeg / png / webp 四种位图——GIF 只出一帧、SVG 要解析 XML，
     * 老车机上都不值当，宁可不收。
     */
    static String resolveExtension(String mimeType, String fileName) {
        String fromMime = extensionOfMime(mimeType);
        if (fromMime != null) {
            return fromMime;
        }
        return WallpaperController.imageExtension(fileName);
    }

    private static String extensionOfMime(String mimeType) {
        if (mimeType == null) {
            return null;
        }
        String mime = mimeType.trim().toLowerCase(Locale.ROOT);
        if ("image/jpeg".equals(mime) || "image/jpg".equals(mime)) {
            return ".jpg";
        }
        if ("image/png".equals(mime)) {
            return ".png";
        }
        if ("image/webp".equals(mime)) {
            return ".webp";
        }
        return null;
    }

    /**
     * 降采样后只产出 jpg / png 两种：webp 走 JPEG 编码，避免低版本 {@code compress} 不支持。
     *
     * <p>只在 {@link #downscale} 路径用——那条路径真的重新编码了，改后缀才诚实。
     */
    private static String normalizeExt(String ext) {
        return ".png".equals(ext) ? ".png" : ".jpg";
    }

    /**
     * 原样复制的后缀：源是什么就存什么（jpg / png / webp 原样保留）。
     *
     * <p>与 {@link #normalizeExt} 分开是必须的：原样复制没有重新编码，把 webp 的字节
     * 命名成 {@code custom.jpg} 是在撒谎——虽然 {@code BitmapFactory} 按内容解码不影响显示，
     * 但下次排查问题的人会先被后缀误导。白名单外的值（理论上到不了这里）回落 .jpg。
     */
    private static String normalizeCopiedExt(String ext) {
        return ".png".equals(ext) || ".webp".equals(ext) ? ext : ".jpg";
    }

    private String safeMimeType(Uri uri) {
        try {
            return app.getContentResolver().getType(uri);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String safeName(Uri uri) {
        try {
            return uri.getLastPathSegment();
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------- IO 小工具 ----------------

    private static void syncQuietly(FileOutputStream out) {
        try {
            out.getFD().sync();   // 熄火断电防护：写完立刻刷到闪存
        } catch (IOException ignored) {
            // 部分车机 ROM 不支持 fsync，同步失败不影响已写入的内容
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 关闭失败无需处理
        }
    }

    private static void closeQuietly(OutputStream out) {
        if (out == null) {
            return;
        }
        try {
            out.close();
        } catch (IOException ignored) {
            // 关闭失败无需处理
        }
    }

    /**
     * 尽力删除，失败就算了。
     *
     * <p><b>不调 {@code File.deleteOnExit()}</b>：Android 上不会跑 JVM 退出钩子，
     * 它什么也删不掉；同时它把路径塞进一个 static 集合且永不释放——本应用是常驻桌面，
     * 每次删除失败就永久漏一个字符串。删不掉就留着，下次 {@code store()} 写同一个文件名时
     * {@link FileOutputStream} 会自动截断覆盖，不影响正确性。
     */
    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            // 返回值刻意不处理：应用私有目录里的残留不影响功能，只占一点空间
            file.delete();
        }
    }
}
