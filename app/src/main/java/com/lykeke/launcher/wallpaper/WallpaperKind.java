package com.lykeke.launcher.wallpaper;

/**
 * 壁纸四态枚举。
 * STATIC —— 静态壁纸（内置图片，索引 0~STATIC_MAX_INDEX 共 12 张）
 * VIDEO  —— 视频壁纸（本地视频文件，静音循环播放）
 * LIVE   —— 动态壁纸（ValueAnimator 驱动的色相/位移缓慢动画）
 * CUSTOM —— 用户自选本地图片（P1-4，与 STATIC 共用同一条解码与绘制管线）
 */
public enum WallpaperKind {
    STATIC("static", 0),
    VIDEO("video", 1),
    LIVE("live", 2),
    CUSTOM("custom", 3);

    private final String token;
    private final int code;

    WallpaperKind(String token, int code) {
        this.token = token;
        this.code = code;
    }

    /** 落盘用的短标记，序列化往返时使用。 */
    public String token() {
        return token;
    }

    /** 数值编码，兼容旧配置里以 int 存放的写法。 */
    public int code() {
        return code;
    }

    /**
     * 按 token 反序列化，无法识别时回落 STATIC（老车机防护：绝不让壁纸配置失效）。
     */
    public static WallpaperKind fromToken(String value) {
        if (value == null) {
            return STATIC;
        }
        String t = value.trim();
        for (WallpaperKind kind : values()) {
            if (kind.token.equals(t)) {
                return kind;
            }
        }
        return STATIC;
    }

    /**
     * 按数值编码反序列化，无法识别时回落 STATIC。
     */
    public static WallpaperKind fromCode(int code) {
        for (WallpaperKind kind : values()) {
            if (kind.code == code) {
                return kind;
            }
        }
        return STATIC;
    }
}
