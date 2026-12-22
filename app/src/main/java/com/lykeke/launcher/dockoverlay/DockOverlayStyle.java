package com.lykeke.launcher.dockoverlay;

/**
 * 悬浮 Dock 栏的外观与时长档位（业务领域层，纯 Java，零 android import）。
 *
 * <p><b>底样式三档</b>：{@link #STYLE_TRANSPARENT} 透明 / {@link #STYLE_SEMI} 半透明 /
 * {@link #STYLE_GRADIENT} 渐变。三档的区别只有一条——<b>底有多实</b>：
 * 透明档只留一圈极淡的底、半透明档是常规档、渐变档从底边往上收拢。
 * 具体 ARGB 由 UI 层用本类给出的不透明度叠在工程既有色板上，
 * <b>本类不产生任何新色值</b>，也不认识 {@code R.color}。
 *
 * <p><b>为什么要有 clamp</b>：落盘值是用户可能手改、也可能是旧版本写下的整数，
 * 越界样式若直接喂给绘制代码就是「什么都不画」或数组越界。所有入参一律先夹到合法区间，
 * 越界回落 {@link #DEFAULT_STYLE}——这一条是所有样式读取的唯一入口。
 *
 * <p><b>自动收回时长</b>：派单定的是 5 秒（人读完一行、够点一个应用）。这里给出上下限，
 * 落盘值越界或为 0 时同样回落默认值，避免「0 毫秒」把展开态立刻收掉。
 */
public final class DockOverlayStyle {

    /** 透明档：底几乎全透，只留极淡的一层。 */
    public static final int STYLE_TRANSPARENT = 0;

    /** 半透明档（默认）：看得见底，又不遮住下面的应用。 */
    public static final int STYLE_SEMI = 1;

    /** 渐变档：底边实体、往上渐隐。 */
    public static final int STYLE_GRADIENT = 2;

    /** 样式档位个数，界面按它建按钮、单测按它遍历。 */
    public static final int STYLE_COUNT = 3;

    /** 出厂档位：半透明。 */
    public static final int DEFAULT_STYLE = STYLE_SEMI;

    /** 展开后无操作自动收回的出厂时长（毫秒）：派单写死的 5 秒。 */
    public static final long AUTO_COLLAPSE_DEFAULT_MS = 5000L;

    /** 自动收回的允许下限（毫秒）：低于 2 秒人还没看清就收了。 */
    public static final long AUTO_COLLAPSE_MIN_MS = 2000L;

    /** 自动收回的允许上限（毫秒）：高于 20 秒等于常驻，不如关掉功能。 */
    public static final long AUTO_COLLAPSE_MAX_MS = 20000L;

    /** 一行最多放几个应用槽位：与底栏应用槽位同一个上限，再多就挤不下时间与播放。 */
    public static final int MAX_APP_SLOTS = 4;

    // 三档底的叠色不透明度（对齐 GlassArea.DOCK 上限 0x66=40%）：透明极淡、半透明常规、渐变封顶
    private static final float ALPHA_TRANSPARENT = 0.15f;
    private static final float ALPHA_SEMI = 0.32f;
    private static final float ALPHA_GRADIENT = 0.40f;

    private DockOverlayStyle() {
    }

    /**
     * 把任意整数夹进三档样式区间。
     *
     * @param style 可能是落盘脏值、越界值
     * @return 一定是三档之一；越界回落 {@link #DEFAULT_STYLE}
     */
    public static int clampStyle(int style) {
        if (style < STYLE_TRANSPARENT || style >= STYLE_COUNT) {
            return DEFAULT_STYLE;
        }
        return style;
    }

    /**
     * 该档位底色的不透明度（0~1）。
     *
     * @param style 样式档位，越界按 {@link #DEFAULT_STYLE} 算
     * @return 叠在既有色板上的不透明度
     */
    public static float baseAlpha(int style) {
        switch (clampStyle(style)) {
            case STYLE_TRANSPARENT:
                return ALPHA_TRANSPARENT;
            case STYLE_GRADIENT:
                return ALPHA_GRADIENT;
            default:
                return ALPHA_SEMI;
        }
    }

    /** 该档位是不是渐变底（UI 层据它决定画纯色还是渐变）。 */
    public static boolean isGradient(int style) {
        return clampStyle(style) == STYLE_GRADIENT;
    }

    /**
     * 把任意时长夹进允许区间。
     *
     * @param ms 落盘时长，可能是 0、负数或离谱的大数
     * @return 一定落在 [{@link #AUTO_COLLAPSE_MIN_MS}, {@link #AUTO_COLLAPSE_MAX_MS}]
     */
    public static long clampAutoCollapseMs(long ms) {
        if (ms < AUTO_COLLAPSE_MIN_MS) {
            return AUTO_COLLAPSE_DEFAULT_MS;
        }
        return ms > AUTO_COLLAPSE_MAX_MS ? AUTO_COLLAPSE_MAX_MS : ms;
    }

    /**
     * 把应用槽位清单裁到本行上限（多出来的丢掉，保持原顺序）。
     *
     * @param count 原清单长度
     * @return 实际会显示几个槽位，取值 0 ~ {@link #MAX_APP_SLOTS}
     */
    public static int slotCount(int count) {
        if (count <= 0) {
            return 0;
        }
        return count > MAX_APP_SLOTS ? MAX_APP_SLOTS : count;
    }
}
