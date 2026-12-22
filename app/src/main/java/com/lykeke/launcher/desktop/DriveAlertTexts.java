package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;
import com.lykeke.launcher.door.DoorAlertSource;
import com.lykeke.launcher.energy.BatteryAlertSource;
import com.lykeke.launcher.domain.AlertTextSource;

/**
 * 车门 / 电池两条告警源的文案生产实现（纯 Java，只依赖 {@link CardTextSource}）。
 *
 * <p><b>为什么住在 {@code desktop}</b：与 {@link TireAlertTexts} 同族——它是
 * 「文案取值口 → 告警文案」的适配器，只因要读 {@link R} 而落在本包。domain 层只认
 * {@link AlertTextSource} 这个端口，不知道文案从哪来。
 *
 * <p><b>不新增措辞真源</b：两句话全部由 {@code strings.xml} 里既有的车门 / 电池文案
 *
 * <p><b>电池不写百分比</b>：{@link BatteryAlertSource} 报的是厂商<b>提醒状态码</b>
 * （充电异常），不是电量百分比。本类的电池文案只描述状态码语义，绝不出现百分比数字。
 *
 * <p>无文案取值口（null）时一律返回空串：聚合器本来也不会为没有文案的来源发带，
 * 这里是第二道兜底，避免画出「一条没有字的带」。
 */
public final class DriveAlertTexts implements AlertTextSource {

    private final CardTextSource texts;

    /**
     * @param texts 文案取值口（生产路径 {@link CardTextSource#of}，单测塞内存实现）
     */
    public DriveAlertTexts(CardTextSource texts) {
        this.texts = texts;
    }

    @Override
    public String value(String source, float bar) {
        if (texts == null) {
            return "";
        }
        if (DoorAlertSource.ID.equals(source)) {
            return texts.get(R.string.alert_door_title, (int) bar);
        }
        if (BatteryAlertSource.ID.equals(source)) {
            return texts.get(R.string.alert_battery_title);
        }
        return "";
    }

    @Override
    public String detail(String source, int level, int wheelIndex) {
        if (texts == null) {
            return "";
        }
        if (DoorAlertSource.ID.equals(source)) {
            return texts.get(R.string.alert_door_detail);
        }
        if (BatteryAlertSource.ID.equals(source)) {
            return texts.get(R.string.alert_battery_detail);
        }
        return "";
    }

    @Override
    public String wheel(int wheelIndex) {
        // 车门与电池都不是「轮位」概念，这里没有可答的部位名。
        return "";
    }
}
