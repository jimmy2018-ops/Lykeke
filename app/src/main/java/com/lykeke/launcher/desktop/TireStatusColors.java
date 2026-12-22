package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么单开一个类</b>：{@link CardStateMapper} 已接近单文件 500 行红线，
 * 而「档位 → 颜色」是一块完整的、能单独讲清楚的职责。搬出来之后卡片视图仍只认
 * {@code CardStateMapper} 的转发口，调用点一处都不用改。
 *
 * <p><b>为什么每档有两个令牌</b>（这是本轮修复的核心）：
 * <ul>
 *   <li>{@link #strokeRes(int)}：功能色本值，给<b>图形元素</b>用——轮框描边、色点。
 *       它是高饱和色，亮度天生贴近浅底（压在日间胶囊上只有 1.01~2.10:1）。</li>
 *   <li>{@link #badgeRes(int)}：同一功能色的 15% 淡底，给<b>徽章胶囊</b>铺底用。</li>
 * </ul>
 *
 * 徽章的正确组合是「淡底 + 主文字令牌」（日间 {@code text_primary_light} /
 * 夜间 {@code fg_night}），见 {@code desktop/TireCardView#applyStatusBadge(int)}。
 * 这条口径由 {@code desktop/TireBadgeContrastTest} 钉住。
 *
 * <p>本类纯映射、不碰 {@code Resources}、不持状态，可 JVM 直接单测。
 */
public final class TireStatusColors {

    /** 功能色本值：正常（青绿）。 */
    public static final int STROKE_NORMAL = R.color.tire_status_normal;
    /** 功能色本值：警告（琥珀）。 */
    public static final int STROKE_WARN = R.color.tire_status_warn;
    /** 功能色本值：危险（红）。 */
    public static final int STROKE_DANGER = R.color.tire_status_danger;
    /** 功能色本值：离线（中性灰）。 */
    public static final int STROKE_OFFLINE = R.color.tire_status_offline;

    /** 徽章淡底：正常（同色 15%）。 */
    public static final int BADGE_NORMAL = R.color.badge_bg_tire_normal;
    /** 徽章淡底：警告。 */
    public static final int BADGE_WARN = R.color.badge_bg_tire_warn;
    /** 徽章淡底：危险。 */
    public static final int BADGE_DANGER = R.color.badge_bg_tire_danger;
    /** 徽章淡底：离线。 */
    public static final int BADGE_OFFLINE = R.color.badge_bg_tire_offline;

    private TireStatusColors() {
    }

    /**
     * 档位对应的功能色本值资源 id（给轮框描边、色点等图形元素用）。
     *
     * @param status {@code CardStateMapper.TIRE_*} 之一；越界值按离线处理
     */
    public static int strokeRes(int status) {
        switch (status) {
            case CardStateMapper.TIRE_NORMAL:
                return STROKE_NORMAL;
            case CardStateMapper.TIRE_WARN:
                return STROKE_WARN;
            case CardStateMapper.TIRE_DANGER:
                return STROKE_DANGER;
            case CardStateMapper.TIRE_OFFLINE:
                return STROKE_OFFLINE;
            default:
                return STROKE_OFFLINE;
        }
    }

    /**
     * 档位对应的徽章淡底资源 id（给状态徽章的胶囊铺底用）。
     *
     * <p>文字色<b>不</b>在这里给出：它固定是卡片主文字令牌，与档位无关——
     * 「功能色表达状态、主文字表达可读性」是本轮修复的分工。
     *
     * @param status {@code CardStateMapper.TIRE_*} 之一；越界值按离线处理
     */
    public static int badgeRes(int status) {
        switch (status) {
            case CardStateMapper.TIRE_NORMAL:
                return BADGE_NORMAL;
            case CardStateMapper.TIRE_WARN:
                return BADGE_WARN;
            case CardStateMapper.TIRE_DANGER:
                return BADGE_DANGER;
            case CardStateMapper.TIRE_OFFLINE:
                return BADGE_OFFLINE;
            default:
                return BADGE_OFFLINE;
        }
    }
}
