package com.lykeke.launcher.music;

/** 音乐来源。 */
public enum Source {
    QQ("qq", "QQ音乐"),
    NETEASE("netease", "网易云"),
    KUGOU("kugou", "酷狗");

    private final String id;
    private final String label;

    Source(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public static Source parse(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim().toLowerCase();
        for (Source src : values()) {
            if (src.id.equals(t)) {
                return src;
            }
        }
        return null;
    }
}
