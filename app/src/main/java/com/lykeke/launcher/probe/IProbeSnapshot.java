package com.lykeke.launcher.probe;

import java.util.Map;

/**
 * 一次属性快照（纯 Java 契约，零 Android 依赖）。
 *
 * <p><b>为什么需要这层契约</b>：{@code data/GetpropSource} 负责「怎么拿到原始文本」，
 * {@code ui/ProbePage} 负责「怎么显示」，中间这份不可变的键值表是两者唯一的共同语言。
 * 有了它，界面层不必知道数据的来路，数据层也不必知道界面要什么格式。
 *
 * <p><b>不可变</b>：{@link #properties()} 返回只读视图，任何调用方都改不动快照本身——
 * 对比两次快照时如果底层表能被外部改写，差异结果就不可复现了。
 *
 * <p><b>不解释语义</b>：本契约只记「键 → 值」与「什么时候采的」。什么键是转向灯、
 * 什么值代表开，本轮一概不猜（见派单第二章「明确不做」）。
 */
public interface IProbeSnapshot {

    /**
     * 全部属性，键为属性名（如 {@code ro.build.version.sdk}），值为原始字符串。
     *
     * <p>值可能为空串（属性存在但没有值），键与值都不会是 null。
     *
     * @return 只读键值视图，永不返回 null
     */
    Map<String, String> properties();

    /**
     * 采集完成时刻（毫秒时间戳，取自 {@code System.currentTimeMillis()}）。
     *
     * <p>用作落盘文件名与列表标题，不做时区换算。
     *
     * @return 毫秒时间戳
     */
    long capturedAtMs();

    /** 属性条数，等于 {@code properties().size()}。 */
    int size();
}
