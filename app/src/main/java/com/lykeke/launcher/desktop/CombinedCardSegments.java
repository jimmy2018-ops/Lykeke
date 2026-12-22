package com.lykeke.launcher.desktop;

import java.util.ArrayList;
import java.util.List;

/**
 * 组合卡的分段模型（纯逻辑，零 Android import，差距表 #35）。
 *
 * <hr>
 * <p><b>补的是什么</b>：原来桌面上的每块卡片只表达一件事——天气卡只说天气、
 * 里程卡只说里程、时钟卡只说时间。本类补的是「一张卡里多段信息合一」的形态
 * （时间 + 天气 + 里程排在一张卡上）的<b>内容编排</b>：
 * 有哪几段、每段占多大比例、哪段在前、某段拿不到数据时怎么让位。
 *
 * <p><b>为什么编排要单独算</b>：三段信息长度差异很大（「08:24」四个字符，
 * 「晴 22℃」五六个字符，「总里程 12 345 km」十几个字符）。等宽分会让最长的
 * 那段被裁、最短的那段留白一片。本类按「每段的建议权重」算比例，再交给
 * {@link FitStripView} 落到像素——「比例算得对」与「像素分得准」两件事分开测。
 *
 * <p><b>某段没数据时怎么办</b>：<b>让位而不是画占位符</b>。一张组合卡上出现三个
 * 「--」比一个都没有更糟。所以没数据的段不进清单，其余段按原权重重新归一——
 * 剩下的段自动变宽，而不会留一个空洞。
 */
public final class CombinedCardSegments {

    /** 分段种类：时间。 */
    public static final String SEGMENT_CLOCK = "clock";

    /** 分段种类：天气。 */
    public static final String SEGMENT_WEATHER = "weather";

    /** 分段种类：里程。 */
    public static final String SEGMENT_MILEAGE = "mileage";

    /** 出厂分段顺序：时间 → 天气 → 里程（按最常看的排在前面）。 */
    public static final String[] DEFAULT_ORDER = {
            SEGMENT_CLOCK, SEGMENT_WEATHER, SEGMENT_MILEAGE,
    };

    /**
     * 各段的建议权重。
     *
     * <p>口径是「文字长度 × 字号档」的粗估，取整数便于断言：
     * 时间用大字号（4 字符），天气是中等字号（6 字符），里程是小字号（12 字符）。
     * 1:1:2 与实测版面最接近——里程那一行最长，给它两倍宽才不折行。
     */
    private static final int[] DEFAULT_WEIGHTS = {2, 2, 3};

    /** 一段的内容：种类 + 主读数 + 可选的副读数。 */
    public static final class Segment {

        private final String kind;
        private final String value;
        private final String caption;

        /**
         * @param kind    种类常量，取值见 {@link #SEGMENT_CLOCK} 等
         * @param value   主读数（如「08:24」）；null 或空串表示这段没数据
         * @param caption 副读数（如「晴」）；null 或空串表示没有
         */
        public Segment(String kind, String value, String caption) {
            this.kind = kind == null ? "" : kind;
            this.value = value == null ? "" : value;
            this.caption = caption == null ? "" : caption;
        }

        /** 种类常量。 */
        public String kind() {
            return kind;
        }

        /** 主读数；空串表示没数据。 */
        public String value() {
            return value;
        }

        /** 副读数；空串表示没有。 */
        public String caption() {
            return caption;
        }

        /** 这段有没有内容（主读数为空＝没内容）。 */
        public boolean hasValue() {
            return value.length() > 0;
        }

        /** 单行读数（无障碍朗读与单测断言用）。 */
        public String line() {
            return caption.length() > 0 ? value + " · " + caption : value;
        }
    }

    private CombinedCardSegments() {
    }

    /**
     * 按出厂顺序与权重排一份分段清单（只收有内容的段）。
     *
     * @param segments 待排的分段，允许 null
     * @return 排好的清单，永不为 null
     */
    public static List<Segment> arrange(List<Segment> segments) {
        List<Segment> out = new ArrayList<Segment>();
        if (segments == null) {
            return out;
        }
        for (String kind : DEFAULT_ORDER) {
            Segment found = findOf(segments, kind);
            if (found != null && found.hasValue()) {
                out.add(found);
            }
        }
        return out;
    }

    /**
     * 排好之后每段的权重（与 {@link #arrange} 的结果一一对应）。
     *
     * <p><b>为什么权重从种类查而不是从 {@link Segment} 上带</b>：权重是版面参数，
     * 不该跟着数据走——同一段数据在一张卡里出现两次不该有两个权重。
     *
     * @param arranged {@link #arrange} 的结果
     * @return 等长权重数组；未知种类的段给 1（至少占一格）
     */
    public static int[] weightsOf(List<Segment> arranged) {
        if (arranged == null || arranged.isEmpty()) {
            return new int[0];
        }
        int[] weights = new int[arranged.size()];
        for (int i = 0; i < arranged.size(); i++) {
            weights[i] = weightOf(arranged.get(i).kind());
        }
        return weights;
    }

    /**
     * 单段权重。
     *
     * @param kind 种类常量
     * @return 该段权重；未知种类返回 1
     */
    public static int weightOf(String kind) {
        for (int i = 0; i < DEFAULT_ORDER.length; i++) {
            if (DEFAULT_ORDER[i].equals(kind)) {
                return DEFAULT_WEIGHTS[i];
            }
        }
        return 1;
    }

    /**
     * 这一份分段够不够撑起一张组合卡。
     *
     * <p>至少两段才叫「组合」：只有一段时它就是一张普通卡，用户会奇怪
     * 「为什么这张卡空了一半」。所以不到两段时调用方该关掉组合卡。
     *
     * @param arranged 排好的分段
     * @return true 表示够（≥2 段）
     */
    public static boolean isCombined(List<Segment> arranged) {
        return arranged != null && arranged.size() >= 2;
    }

    /**
     * 整卡的读数（无障碍朗读与诊断用）：各段单行读数用分隔符连起来。
     *
     * @param arranged 排好的分段
     * @return 一行文字；空清单返回空串
     */
    public static String lineOf(List<Segment> arranged) {
        if (arranged == null || arranged.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Segment segment : arranged) {
            if (sb.length() > 0) {
                sb.append(" ｜ ");
            }
            sb.append(segment.line());
        }
        return sb.toString();
    }

    /** 在清单里找某一种类的第一段。 */
    private static Segment findOf(List<Segment> segments, String kind) {
        for (Segment segment : segments) {
            if (segment != null && kind.equals(segment.kind())) {
                return segment;
            }
        }
        return null;
    }
}
