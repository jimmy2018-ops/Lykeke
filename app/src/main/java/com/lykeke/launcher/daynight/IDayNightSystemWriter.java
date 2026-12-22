package com.lykeke.launcher.daynight;

/**
 * 系统昼夜模式写入器接口（domain 层）。
 *
 * <p>820A 车控存在时：写 ECarXCarSystemsettingManager.CB_DayNightMode(int)。
 * 非 820A / 能力门关闭时：注入 null，DayNightApplier 跳过调用，不影响应用内日夜切换。
 *
 * <p>分层约定：本接口只在 daynight 包内使用，调用方（DayNightApplier）不 import data 层；
 * 生产实现由 DayNightController.create() 通过 VehicleSignalSources 注入。
 */
public interface IDayNightSystemWriter {

    /**
     * 写昼夜模式到车控系统设置。
     *
     * @param mode {@link DayNightHelper#MODE_DAY} (0) / {@link DayNightHelper#MODE_NIGHT} (1)；
     *             非法值不写，不抛，幂等
     * @return true 写入调用成功（不代表车机已响应）；false 跳过（非法值或反射失败）
     */
    boolean write(int mode);
}
