package com.lykeke.launcher.widget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 「已挂载实例」落盘串的编解码（业务层纯函数，零 android import）。
 *
 * <p><b>落盘格式</b>：{@code widgetId:包名:类名}，多条以 {@code ,} 分隔，顺序即挂载顺序。
 * 例：{@code "3:com.android.deskclock:com.android.alarmclock.AnalogAppWidgetProvider"}。
 * 三段都不含 {@code :} 与 {@code ,}（widgetId 是十进制整数，包名与类名是 Java 标识符），
 * 因此不需要转义。
 *
 * <p><b>坏条目不容忍</b>：段数不对、widgetId 不是非负整数、包名或类名为空、
 * 同一条实例出现两次——整条丢弃。<b>不因为一条坏数据就清掉整张表</b>：
 * 熄火断电最容易写出半条记录，把用户的其它挂载一起丢掉是不可接受的。
 *
 * <p>与 {@code designer/DesignerTileCatalog} 的坏配置策略刻意不同，理由就在这里：
 * 那边坏一条会整体回落出厂（磁贴顺序错位的代价是看得见的重排），
 * 这边坏一条只丢那一条（丢一条的代价是少一块小部件，丢整张的代价是用户重挂一遍）。
 */
public final class WidgetBindingCodec {

    /** 条目分隔符。 */
    private static final String ITEM_SEP = ",";

    /** 字段分隔符。 */
    private static final String FIELD_SEP = ":";

    /** 一条记录的字段数：widgetId / 包名 / 类名。 */
    private static final int FIELD_COUNT = 3;

    private WidgetBindingCodec() {
    }

    /**
     * 序列化。
     *
     * @param instances 已挂载实例；null 或空表返回空串
     * @return 落盘串
     */
    public static String encode(List<WidgetInstance> instances) {
        if (instances == null || instances.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (WidgetInstance instance : instances) {
            if (instance == null || !instance.isValid()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(ITEM_SEP);
            }
            sb.append(instance.widgetId()).append(FIELD_SEP)
                    .append(instance.packageName()).append(FIELD_SEP)
                    .append(instance.className());
        }
        return sb.toString();
    }

    /**
     * 反序列化。
     *
     * @param raw 落盘串，null / 空串视为没有挂载
     * @return 合法记录组成的清单（不可修改）；坏条目已丢弃，不抛异常
     */
    public static List<WidgetInstance> decode(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.<WidgetInstance>emptyList();
        }
        List<WidgetInstance> result = new ArrayList<WidgetInstance>();
        for (String part : raw.split(ITEM_SEP)) {
            WidgetInstance one = parseOne(part);
            if (one != null && !result.contains(one)) {
                result.add(one);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 解析单条记录。
     *
     * @param text 形如 {@code 3:包名:类名}
     * @return 合法时返回实例，否则 null
     */
    private static WidgetInstance parseOne(String text) {
        if (text == null) {
            return null;
        }
        String[] fields = text.trim().split(FIELD_SEP, -1);
        if (fields.length != FIELD_COUNT) {
            return null;
        }
        int widgetId = parseId(fields[0].trim());
        if (widgetId < 0) {
            return null;
        }
        WidgetInstance instance = new WidgetInstance(widgetId, fields[1].trim(), fields[2].trim());
        return instance.isValid() ? instance : null;
    }

    /** 绑定号解析；非数字或负数返回 -1（由调用方判坏）。 */
    private static int parseId(String text) {
        if (text.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
