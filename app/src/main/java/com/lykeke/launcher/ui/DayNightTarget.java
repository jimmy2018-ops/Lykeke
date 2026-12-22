package com.lykeke.launcher.ui;

/**
 * 能被推日夜档的视图（UI 表现层的窄接口）。
 *
 * <p><b>为什么要有它</b>：网格要把一个 {@code int} 档位转发给「实际挂着的那些磁贴」，
 * 而挂载结构是「行 → 格位」两级容器，直接问视图树永远与屏幕一致。但遍历需要能对
 * 收集到的东西统一发一句「换档」——用具体类做集合元素类型，单测就只能造真 {@code View}
 * （本项目没有 Robolectric，老车机 API 19 上也不打算引），遍历这件事就无从断言。
 *
 * <p>本接口只描述<b>一个方法</b>：收下一个日夜档。它不定义颜色、不定义档位取值、
 * 不继承任何框架类型——{@link ToolboxTileView} 是实现者，格位占位块与行容器不是。
 */
public interface DayNightTarget {

    /**
     * 切到指定日夜档。
     *
     * @param dayNightMode {@code 0} 日间 / {@code 1} 夜间，其余值按日间处理
     */
    void setDayNightMode(int dayNightMode);
}
