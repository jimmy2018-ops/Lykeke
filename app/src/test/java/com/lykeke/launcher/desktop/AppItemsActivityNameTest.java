package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 *
 * <p>用户报告的「点工具箱没反应」根因在此：出厂底栏第四格是
 * {@code com.lykeke.launcher / com.lykeke.launcher.MainActivity}，
 * 而旧 {@code AppItems.toJson/fromJson} 只序列化 packageName + label，
 * {@code activityName} 读回固定为 {@code null}。点下去就拿 LAUNCHER intent 启动，
 * 拉回的是 {@code LauncherActivity} 自己 —— 用户看到「点了没反应」。
 *
 * <p>本节锁的契约：
 * <ul>
 *   <li>activityName 非空时 round-trip 一字不差；</li>
 *   <li>activityName 为空/空白时序列化不下 key（旧档兼容），读回仍需是空/null；</li>
 *   <li>旧档（不含 activityName 字段）仍能读回，不报错。</li>
 * </ul>
 */
public class AppItemsActivityNameTest {

    private static AppItem item(String pkg, String activity, String label) {
        return new AppItem(pkg, activity, label);
    }

    // ---- 1. round-trip：入口类名一字节不丢 ----

    @Test
    public void activityNameSurvivesRoundTrip() {
        List<AppItem> in = Arrays.asList(
                item("com.lykeke.launcher", "com.lykeke.launcher.MainActivity", "工具箱"),
                item("com.android.settings", null, "设置"));
        String json = AppItems.toJson(in);
        List<AppItem> out = AppItems.fromJson(json);
        assertEquals(2, out.size());
        assertEquals("com.lykeke.launcher.MainActivity", out.get(0).getActivityName());
        assertEquals("工具箱", out.get(0).getLabel());
        assertEquals("com.lykeke.launcher", out.get(0).getPackageName());
        assertNull("没入口类的条目读回仍是 null", out.get(1).getActivityName());
    }

    // ---- 2. 空白入口类不落 key（旧档 / 普通应用一致） ----

    @Test
    public void blankActivityNameIsNotSerialized() {
        String json = AppItems.toJson(Arrays.asList(
                item("com.autonavi.amapauto", null, "高德地图"),
                item("com.ecarx.avm", "  ", "360环视")));
        assertTrue("空白 activityName 不落 key：" + json,
                !json.contains("activityName"));
    }

    // ---- 3. 旧档（无 activityName 字段）能读回 ----

    @Test
    public void legacyJsonWithoutActivityNameStillLoads() {
        String legacy = "[{\"packageName\":\"com.android.settings\",\"label\":\"设置\"}]";
        List<AppItem> out = AppItems.fromJson(legacy);
        assertEquals(1, out.size());
        assertEquals("com.android.settings", out.get(0).getPackageName());
        assertNull(out.get(0).getActivityName());
    }

    // ---- 4. 落盘位是唯一一处：过 clean 之后仍然带得上 ----

    @Test
    public void cleanPreservesActivityName() {
        List<AppItem> cleaned = AppItems.clean(Arrays.asList(
                item("com.lykeke.launcher", "com.lykeke.launcher.MainActivity", "工具箱")
        ), IDockAppSlots.MAX_APP_SLOTS);
        assertEquals(1, cleaned.size());
        assertEquals("com.lykeke.launcher.MainActivity", cleaned.get(0).getActivityName());
    }
}
