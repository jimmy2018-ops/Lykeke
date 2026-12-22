package com.lykeke.launcher.wallpaper;

import android.content.Context;

import com.lykeke.launcher.storage.StorageRepository;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 壁纸控制器（对应 ARCHITECTURE.md 2.5 / 2.5.1 节数据流）。
 *
 * <p>职责边界：本类属于 domain 层，只维护壁纸状态、做合法性校验、通过
 * {@link StorageRepository} 同步落盘（commit()），并向 UI 层派发
 * {@link IWallpaperController.WallpaperListener}。本类不 new View、不碰播放器。
 * 唯一的 Context 入口 {@link #getInstance(Context)} 只用于自取存储源，
 * 避免 UI 层自己 new 数据层对象。
 *
 * <p>老车机防护：任何一次切换都立即 commit() 落盘，防止熄火断电丢配置；
 * 非法视频路径一律回落静态壁纸，绝不让壁纸配置处于失效态。
 *
 * <p>用户自选图（P1-4）单独占一档 {@link WallpaperKind#CUSTOM}：索引 0~STATIC_MAX_INDEX 与内置资源
 * 硬绑定，塞进索引区间会出现「这张是内置还是用户图」的二义性。自选图路径单独落盘，
 * 非法路径整体忽略并返回 false（不静默回落内置图，否则用户会觉得「选了没用」）。
 */
public class WallpaperController implements IWallpaperController {

    /** 落盘 key：壁纸种类（"static" / "video" / "live" / "custom"）。 */
    public static final String KEY_KIND = "wallpaper_kind";
    /** 落盘 key：壁纸索引。 */
    public static final String KEY_INDEX = "wallpaper_index";
    /** 落盘 key：视频绝对路径。 */
    public static final String KEY_VIDEO_PATH = "wallpaper_video_path";
    /** 落盘 key：用户自选图片绝对路径（P1-4）。 */
    public static final String KEY_CUSTOM_PATH = "wallpaper_custom_path";

    /** 序列化分隔符，不使用正则元字符，避免转义问题。 */
    private static final String SEP = "|";

    /** 视频扩展名白名单（小写比较，覆盖大小写混写）。 */
    private static final String[] VIDEO_EXTS = {".mp4", ".mkv", ".webm", ".3gp"};

    /** 图片扩展名白名单：只认解码器普遍支持的四种位图格式。 */
    private static final String[] IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp"};

    private static volatile WallpaperController instance;

    private final StorageRepository storage;
    private final List<WallpaperListener> listeners = new CopyOnWriteArrayList<WallpaperListener>();

    private WallpaperKind kind = WallpaperKind.STATIC;
    private int index = 0;
    private String videoPath = null;
    private String customPath = null;

    public WallpaperController(StorageRepository storage) {
        this.storage = storage;
        restore();
    }

    /** 进程内单例（与项目其他 Controller 一致，允许 Application 级单例）。 */
    public static WallpaperController getInstance(StorageRepository storage) {
        if (instance == null) {
            synchronized (WallpaperController.class) {
                if (instance == null) {
                    instance = new WallpaperController(storage);
                }
            }
        }
        return instance;
    }

    /**
     * 进程内单例：从 Context 自取存储源。
     *
     * @param context 为空时退化为不落盘态
     */
    public static WallpaperController getInstance(Context context) {
        if (instance == null) {
            synchronized (WallpaperController.class) {
                if (instance == null) {
                    instance = new WallpaperController(context != null
                            ? StorageRepository.getInstance(context) : null);
                }
            }
        }
        return instance;
    }

    // ---------------- IWallpaperController 实现 ----------------

    @Override
    public void setStaticWallpaper(int index) {
        apply(WallpaperKind.STATIC, index, null);
    }

    @Override
    public void setVideoWallpaper(String path) {
        if (!isVideoFile(path)) {
            // 非法路径（空 / 不存在 / 非视频扩展名 / 是目录）→ 回落静态壁纸 0
            apply(WallpaperKind.STATIC, 0, null);
            return;
        }
        apply(WallpaperKind.VIDEO, 0, path);
    }

    @Override
    public void setLiveWallpaper(int index) {
        apply(WallpaperKind.LIVE, index, null);
    }

    @Override
    public boolean setCustomWallpaper(String path) {
        // 非法路径整体忽略并返回 false：不静默回落内置图，否则用户会觉得「选了没用」
        return apply(WallpaperKind.CUSTOM, 0, path);
    }

    @Override
    public String getCustomPath() {
        return kind == WallpaperKind.CUSTOM ? customPath : null;
    }

    @Override
    public void clearCustomWallpaper() {
        apply(WallpaperKind.STATIC, 0, null);
    }

    @Override
    public int getCurrentIndex() {
        return index;
    }

    @Override
    public WallpaperKind getCurrentKind() {
        return kind;
    }

    @Override
    public String getVideoPath() {
        return kind == WallpaperKind.VIDEO ? videoPath : null;
    }

    @Override
    public void addListener(WallpaperListener l) {
        if (l == null) {
            return;
        }
        if (!listeners.contains(l)) {
            listeners.add(l);
        }
        // 注册即回调当前态
        l.onWallpaperChanged(kind, index, payload());
    }

    @Override
    public void removeListener(WallpaperListener l) {
        listeners.remove(l);
    }

    // ---------------- 序列化（供 UI 层 / 测试直接构造配置串） ----------------

    /**
     * 序列化为 "kind|index|path" 形式，path 只在 VIDEO / CUSTOM 态出现。
     * 分隔符为 '|'，路径中若含 '|' 会被剥离（Windows 路径不合法字符之一，安全）。
     */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        sb.append(kind.token()).append(SEP).append(index);
        String path = kind == WallpaperKind.VIDEO ? videoPath
                : (kind == WallpaperKind.CUSTOM ? customPath : null);
        if (path != null) {
            sb.append(SEP).append(sanitize(path));
        }
        return sb.toString();
    }

    /**
     * 从序列化串还原状态。格式非法（种类未知 / 索引不可解析）时整体忽略并保持当前状态；
     * 视频 / 自选图路径非法时按各自口径处理；任何情况都不抛异常。
     */
    public void deserialize(String raw) {
        if (raw == null) {
            return;
        }
        String[] parts = raw.split("\\|", -1);
        if (parts.length < 2) {
            return;
        }
        WallpaperKind parsed = matchKind(parts[0]);
        Integer parsedIndex = parseIndex(parts[1]);
        if (parsed == null || parsedIndex == null) {
            return;
        }
        String parsedPath = parts.length >= 3 ? parts[2] : null;
        if (parsed == WallpaperKind.VIDEO) {
            apply(parsed, 0, isVideoFile(parsedPath) ? parsedPath : null);
        } else if (parsed == WallpaperKind.CUSTOM) {
            apply(parsed, 0, parsedPath);   // 非法自选图路径由 apply 整体忽略
        } else {
            apply(parsed, parsedIndex.intValue(), null);
        }
    }

    // ---------------- 内部实现 ----------------

    /**
     * 状态落点（唯一写入口）。
     *
     * @return true 已应用并落盘；false 自选图路径非法、整体忽略且未做任何改动
     */
    private boolean apply(WallpaperKind newKind, int newIndex, String newPath) {
        int clamped = clamp(newIndex);
        if (newKind == WallpaperKind.VIDEO && !isVideoFile(newPath)) {
            newKind = WallpaperKind.STATIC;
            clamped = 0;
            newPath = null;
        } else if (newKind == WallpaperKind.CUSTOM && !isImageFile(newPath)) {
            return false;   // 非法自选图：整体忽略，一个字段都不动（不静默回落内置图）
        }
        String nextVideo = newKind == WallpaperKind.VIDEO ? newPath : null;
        String nextCustom = newKind == WallpaperKind.CUSTOM ? newPath : null;
        // 纯 JDK 比较，避免 domain 层依赖 android.text（JVM 单测下是 Stub）
        boolean changed = (this.kind != newKind) || (this.index != clamped)
                || !sameText(this.videoPath, nextVideo) || !sameText(this.customPath, nextCustom);
        this.kind = newKind;
        this.index = clamped;
        this.videoPath = nextVideo;
        this.customPath = nextCustom;
        persist();
        if (changed) {
            notifyListeners();
        }
        return true;
    }

    private void persist() {
        if (storage == null) {
            return;
        }
        storage.putString(KEY_KIND, kind.token());
        storage.putInt(KEY_INDEX, index);
        storage.putString(KEY_VIDEO_PATH, videoPath == null ? "" : videoPath);
        storage.putString(KEY_CUSTOM_PATH, customPath == null ? "" : customPath);
    }

    private void restore() {
        if (storage == null) {
            return;
        }
        WallpaperKind saved = WallpaperKind.fromToken(storage.getString(KEY_KIND, null));
        int savedIndex = storage.getInt(KEY_INDEX, 0);
        String savedPath = storage.getString(KEY_VIDEO_PATH, null);
        String savedCustom = storage.getString(KEY_CUSTOM_PATH, null);
        if (saved == WallpaperKind.VIDEO && isVideoFile(savedPath)) {
            this.kind = WallpaperKind.VIDEO;
            this.index = 0;
            this.videoPath = savedPath;
            this.customPath = null;
        } else if (saved == WallpaperKind.CUSTOM && isImageFile(savedCustom)) {
            this.kind = WallpaperKind.CUSTOM;
            this.index = 0;
            this.videoPath = null;
            this.customPath = savedCustom;
        } else {
            // 文件被删 / 旧版本读不懂 custom：回落内置第 0 张，绝不留在失效态
            this.kind = WallpaperKind.STATIC;
            this.index = clamp(savedIndex);
            this.videoPath = null;
            this.customPath = null;
        }
    }

    private void notifyListeners() {
        for (WallpaperListener l : listeners) {
            l.onWallpaperChanged(kind, index, payload());
        }
    }

    private String payload() {
        if (kind == WallpaperKind.VIDEO) {
            return videoPath;
        }
        if (kind == WallpaperKind.CUSTOM) {
            return customPath;
        }
        return String.valueOf(index);
    }

    // ---------------- 静态工具（便于单测直接覆盖） ----------------

    /** 索引钳制到 0 ~ STATIC_MAX_INDEX。 */
    public static int clamp(int index) {
        if (index < 0) {
            return 0;
        }
        if (index > STATIC_MAX_INDEX) {
            return STATIC_MAX_INDEX;
        }
        return index;
    }

    /**
     * 视频文件判定：路径非空 + 文件存在 + 不是目录 + 扩展名命中白名单。
     * 只按扩展名判断，不解码文件内容（老车机 IO 敏感）。
     */
    public static boolean isVideoFile(String path) {
        if (path == null || path.length() == 0) {
            return false;
        }
        File f = new File(path);
        return f.isFile() && hasVideoExtension(path);
    }

    /**
     * 只看扩展名的纯判定（不做任何文件访问）。
     *
     * <p>给扫盘类组件预先过滤候选路径用，避免每条都去碰一次磁盘。
     */
    public static boolean hasVideoExtension(String path) {
        if (path == null || path.length() == 0) {
            return false;
        }
        return hasExtension(path, VIDEO_EXTS);
    }

    /**
     * 图片文件判定：路径非空 + 文件存在 + 不是目录 + 扩展名命中白名单
     * （jpg / jpeg / png / webp，大小写不敏感）。
     *
     * <p>只看扩展名不解码内容（老车机 IO 敏感）；内容损坏由
     * {@link WallpaperBitmaps#decodeFile(File, int, int)} 返回 null 后另行回落。
     */
    public static boolean isImageFile(String path) {
        if (path == null || path.length() == 0) {
            return false;
        }
        File f = new File(path);
        return f.isFile() && hasImageExtension(path);
    }

    /**
     * 只看扩展名的图片判定（不做任何文件访问）：jpg / jpeg / png / webp，大小写不敏感。
     *
     * <p>扩展名必须是路径的<b>最后一段</b>：{@code photo.jpg.txt} 不算图片，
     * 否则一个改了后缀的文本文件也能混进来。
     */
    public static boolean hasImageExtension(String path) {
        return imageExtension(path) != null;
    }

    /**
     * 取图片扩展名（小写、带点），不在白名单内返回 null。
     *
     * <p>给落盘类组件决定「副本存成什么后缀」用，与 {@link #hasImageExtension(String)}
     * 共用同一份白名单，避免两处各写一份。
     */
    public static String imageExtension(String path) {
        if (path == null || path.length() == 0) {
            return null;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        for (String ext : IMAGE_EXTS) {
            if (lower.endsWith(ext)) {
                return ext;
            }
        }
        return null;
    }

    /** 扩展名白名单比对（大小写不敏感），两条判定共用同一份实现。 */
    private static boolean hasExtension(String path, String[] whitelist) {
        String lower = path.toLowerCase(Locale.ROOT);
        for (String ext : whitelist) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /** 严格匹配 token，未知返回 null（供 deserialize 区分"未知种类"与"回落静态"）。 */
    private static WallpaperKind matchKind(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        for (WallpaperKind kind : WallpaperKind.values()) {
            if (kind.token().equals(t)) {
                return kind;
            }
        }
        return null;
    }

    /** 解析索引，不可解析返回 null（不静默当 0，避免合法索引被悄悄改掉）。 */
    private static Integer parseIndex(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String sanitize(String s) {
        return s.replace('|', '_');
    }

    /** null 安全的字符串相等比较（等价于 TextUtils.equals，但不依赖 android 框架类）。 */
    private static boolean sameText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
