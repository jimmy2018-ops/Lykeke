package com.lykeke.launcher.desktop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 应用清单的共用存取工具（同包，包内可见）。
 *
 * <p><b>为什么单独成类</b>：底栏应用槽位（{@link DockAppSlots}）与桌面快捷方式
 * （{@link DesktopShortcuts}）在存储层是同一份 {@code AppItem} 清单，只差上限与落盘 key
 * （见 {@code docs/ARCHITECTURE.md} §2.2.1 / §2.2.2）。清理规则、JSON 口径、快照复制
 * 三件事<b>只在这里写一份</b>，两个实现都调它，不许各抄一遍——否则改一处漏一处，
 * 两条清单的行为会悄悄分叉。
 *
 * <p>本类不碰存储、不持有状态、不 import 任何 android 类型：给什么算什么是纯函数，
 * JVM 单测直接覆盖。
 */
final class AppItems {

    private static final String FIELD_PACKAGE = "packageName";
    private static final String FIELD_LABEL = "label";

    /**
     *
     * <p><b>为什么必须落盘</b>：出厂底栏的第四格「工具箱」就是「同一个包名、
     * 但入口不是 LAUNCHER activity」的项（{@code com.lykeke.launcher} 的
     * {@code com.lykeke.launcher.MainActivity}）。旧版只存 packageName + label，
     * 落盘再读回时 {@code activityName} 变成 null，点击后按 LAUNCHER intent 启动
     * 会拉回 {@code LauncherActivity} 自己——**用户看到的就是「点工具箱没反应」**。
     *
     * <p>它只是个显式入口类名字符串，与「图标 / Intent 一律不落盘」不矛盾：
     * 不存 Intent，拼 Intent 仍由调用方做。
     */
    private static final String FIELD_ACTIVITY = "activityName";

    private AppItems() {
    }

    /**
     * 清理：丢 null / 丢空白包名 / 按包名去重 / 截断到 {@code limit}。
     *
     * <p>顺序保持不变（第一个出现的同名应用占位），用户挑的顺序就是显示顺序。
     *
     * @param apps  原始清单，可为 null
     * @param limit 上限，取 {@link IDockAppSlots#MAX_APP_SLOTS} 或 {@link IDesktopShortcuts#MAX_SHORTCUTS}
     * @return 清理后的新清单，永不为 null；{@code limit <= 0} 时为空表
     */
    static List<AppItem> clean(List<AppItem> apps, int limit) {
        List<AppItem> result = new ArrayList<AppItem>();
        if (apps == null || limit <= 0) {
            return result;
        }
        Set<String> seen = new HashSet<String>();
        for (AppItem item : apps) {
            if (result.size() >= limit) {
                break;
            }
            if (item == null || isBlank(item.getPackageName())) {
                continue;
            }
            String pkg = item.getPackageName().trim();
            if (!seen.add(pkg)) {
                continue;
            }
            result.add(new AppItem(pkg, item.getActivityName(),
                    isBlank(item.getLabel()) ? pkg : item.getLabel().trim()));
        }
        return result;
    }

    /** 只序列化 packageName + label：图标、Intent 与用户身份字段一律不落盘。 */
    /** 序列化 packageName + label + activityName（非空时）。
     *
     * <p>图标、Intent 与用户身份字段仍不落盘；activityName 只是入口类名字符串，
     * 空白时不下 key（旧档兼容：读回仍是 null）。
     */
    static String toJson(List<AppItem> apps) {
        JsonArray array = new JsonArray();
        if (apps != null) {
            for (AppItem item : apps) {
                JsonObject obj = new JsonObject();
                obj.addProperty(FIELD_PACKAGE, item.getPackageName());
                obj.addProperty(FIELD_LABEL, item.getLabel());
                if (!isBlank(item.getActivityName())) {
                    obj.addProperty(FIELD_ACTIVITY, item.getActivityName());
                }
                array.add(obj);
            }
        }
        return array.toString();
    }

    /**
     * 解析落盘串。
     *
     * @param raw 落盘串
     * @return 解析出的清单（可能是空表）；JSON 坏掉、不是数组、元素不是对象时返回 null，
     *         由调用方决定回落什么（底栏回落默认表，桌面快捷方式回落空表）
     */
    static List<AppItem> fromJson(String raw) {
        if (raw == null) {
            return null;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (RuntimeException e) {
            return null;
        }
        if (root == null || !root.isJsonArray()) {
            return null;
        }
        List<AppItem> result = new ArrayList<AppItem>();
        for (JsonElement element : root.getAsJsonArray()) {
            if (element == null || !element.isJsonObject()) {
                return null;
            }
            JsonObject obj = element.getAsJsonObject();
            result.add(new AppItem(stringOf(obj, FIELD_PACKAGE),
                    stringOf(obj, FIELD_ACTIVITY),
                    stringOf(obj, FIELD_LABEL)));
        }
        return result;
    }

    /** 快照：清单与元素都复制一份，调用方改不动内部状态。 */
    static List<AppItem> copyOf(List<AppItem> source) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        List<AppItem> copy = new ArrayList<AppItem>(source.size());
        for (AppItem item : source) {
            AppItem one = new AppItem(item.getPackageName(), item.getActivityName(), item.getLabel());
            one.setDock(item.isDock());
            one.setOrder(item.getOrder());
            copy.add(one);
        }
        return copy;
    }

    /** 取字符串字段；缺失 / null 一律返回 null（交给 {@link #clean} 判定）。 */
    private static String stringOf(JsonObject obj, String field) {
        JsonElement value = obj.get(field);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
