package com.lykeke.launcher.dockoverlay;

import com.lykeke.launcher.R;

/**
 * 悬浮 Dock 展开态那一行的文字 / 分隔线取色表（UI 表现层，纯静态查表）。
 *
 * <p><b>为什么要有本类</b>：早期迭代把行内文字直接写死成夜间令牌
 * （{@code fg_night} / {@code fg_secondary_night}），底却由 {@link DockOverlayPlate}
 * 按日夜档画（日间是近白的 {@code card_bg_light_alpha}）。于是白天档「浅字压浅底」，
 * 三格读数加进来后整行都发虚。取色规则集中到一处，日夜两档各自成对，就不会再有人
 * 单点改一行文字却忘了底。
 *
 * <p><b>不新增色值</b>：三组六项全部是工程既有令牌，本类只做「档位 → 令牌」的映射。
 *
 * <p><b>为什么不碰图标底板</b>：应用槽位的底板由 {@code desktop/AppIconPlate} 画成
 * 不透明浅色圆角板（{@code app_icon_plate_fill}），它压的是第三方图标的亮度，
 * 与文字色无关；日夜两档都保持同一块板。
 *
 * <p><b>纯函数、无状态</b>：入参只有一个布尔，返回值是 {@code R.color.*} 的 id，
 * 因此可以在 JVM 单测里直接核对映射，不需要 Context、不依赖资源表。
 */
final class DockOverlayPalette {

    private DockOverlayPalette() {
    }

    /**
     * 主文字色（时间 / 应用名 / 当前播放）。
     *
     * @param night true 取夜间档
     * @return {@code R.color.*} 的资源 id
     */
    static int textRes(boolean night) {
        return night ? R.color.fg_night : R.color.text_primary_light;
    }

    /**
     * 次文字色（「暂无媒体信息」占位与三格车控读数）。
     *
     * @param night true 取夜间档
     * @return {@code R.color.*} 的资源 id
     */
    static int secondaryRes(boolean night) {
        return night ? R.color.fg_secondary_night : R.color.text_secondary_light;
    }

    /**
     * 段间竖分隔线。
     *
     * @param night true 取夜间档
     * @return {@code R.color.*} 的资源 id
     */
    static int dividerRes(boolean night) {
        return night ? R.color.dock_divider : R.color.bg_card_stroke_light;
    }
}
