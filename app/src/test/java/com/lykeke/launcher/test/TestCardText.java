package com.lykeke.launcher.test;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.CardTextSource;

import java.util.HashMap;
import java.util.Map;

/**
 * 单测用文案来源：把 {@code strings.xml} 里与卡片文案相关的那几条按资源 id 映射成内存表。
 *
 * <p>为什么要有这个：卡片映射类（{@code CardStateMapper} / {@code CardRowMapper}）的文案
 * 已全部收口到 {@code strings.xml}，但纯 JVM 单测拿不到 Android 的 {@code Resources}。
 * 本类按「资源 id → 中文文案」把生产值抄一份进内存，于是单测既能锁住
 * 「协议码 → 哪条资源」，又能验证拼接结果与真实资源一致。
 *
 * <p><b>口径</b>：本表必须与 {@code app/src/main/res/values/strings.xml} 同步。
 * 表里少一条，对应单测会以占位符断言失败（而不是静默通过），因此不会悄悄漂移。
 */
final class TestCardText implements CardTextSource {

    private static final Map<Integer, String> STATIC = new HashMap<Integer, String>();
    private static final Map<Integer, String> FORMATTED = new HashMap<Integer, String>();

    static {
        STATIC.put(R.string.card_row_placeholder, "--");
        STATIC.put(R.string.card_row_battery_charging, "充电中");
        STATIC.put(R.string.card_row_battery_complete, "已充满");
        STATIC.put(R.string.card_row_battery_error, "充电异常");
        STATIC.put(R.string.card_row_drive_electric, "纯电");
        STATIC.put(R.string.card_row_drive_fuel, "纯油");
        STATIC.put(R.string.card_row_drive_parallel, "混动");
        STATIC.put(R.string.card_row_drive_charging, "行车充电");
        STATIC.put(R.string.card_row_handbrake_lock, "手刹");
        STATIC.put(R.string.card_row_handbrake_release, "松刹");
        STATIC.put(R.string.card_row_acc_off, "熄火");
        STATIC.put(R.string.card_row_acc_on, "ACC");
        STATIC.put(R.string.card_row_acc_crank, "启动");
        STATIC.put(R.string.card_row_acc_run, "行驶");
        STATIC.put(R.string.card_row_lamp_dipped, "近光");
        STATIC.put(R.string.card_row_lamp_main, "远光");
        STATIC.put(R.string.card_row_lamp_front_fog, "前雾");
        STATIC.put(R.string.card_row_lamp_rear_fog, "后雾");
        STATIC.put(R.string.card_row_lamp_daytime, "日行");
        STATIC.put(R.string.card_row_lamp_hazard, "双闪");
        STATIC.put(R.string.card_row_lamp_all_off, "全关");
        STATIC.put(R.string.card_row_doors_closed, "已关好");
        STATIC.put(R.string.card_tire_normal, "正常");
        STATIC.put(R.string.card_tire_warn, "警告");
        STATIC.put(R.string.card_tire_danger, "危险");
        STATIC.put(R.string.card_tire_offline, "离线");
        STATIC.put(R.string.card_wheel_front_left, "左前");
        STATIC.put(R.string.card_wheel_front_right, "右前");
        STATIC.put(R.string.card_wheel_rear_left, "左后");
        STATIC.put(R.string.card_wheel_rear_right, "右后");
        STATIC.put(R.string.card_handbrake_engaged, "已拉紧");
        STATIC.put(R.string.card_handbrake_released, "已释放");

        FORMATTED.put(R.string.card_row_range_electric, "纯电 %1$s");
        FORMATTED.put(R.string.card_row_range_fuel, "纯油 %1$s");
        FORMATTED.put(R.string.card_row_distance_km, "%1$dkm");
        FORMATTED.put(R.string.card_row_total_mileage, "总 %1$dkm");
        FORMATTED.put(R.string.card_row_trip_mileage, "小计 %1$dkm");
        FORMATTED.put(R.string.card_row_fuel_level, "油 %1$d%%");
        FORMATTED.put(R.string.card_row_doors_open, "%1$d门未关·%2$d窗未关");
    }

    @Override
    public String get(int resId) {
        String value = STATIC.get(resId);
        return value != null ? value : "--";
    }

    @Override
    public String get(int resId, Object... args) {
        String pattern = FORMATTED.get(resId);
        return pattern == null ? "--" : String.format(pattern, args);
    }

    /** 单例入口：单测里省一次 new。 */
    static CardTextSource source() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final CardTextSource INSTANCE = new TestCardText();
    }

    private TestCardText() {
    }
}
