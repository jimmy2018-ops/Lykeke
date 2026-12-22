package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.AlertTextSource;

/**
 * 胎压告警文案的生产实现（纯 Java，只依赖 {@link CardTextSource} 这个取值口）。
 *
 * <p><b>为什么住在 {@code desktop}</b>：本类是「文案取值口 → 告警文案」的适配器，
 * 与 {@link CardStateMapper} / {@link CardRowMapper} 同族（三者都只做映射、零 Android 依赖，
 * 只因要读 {@link R} 而落在本包）。domain 层只认 {@link AlertTextSource} 这个端口，
 * 不知道文案从哪来。
 *
 * <p><b>不新增任何字符串资源</b>：两句话全部由 {@code strings.xml} 里已有的胎压文案
 * 与 {@link CardStateMapper} 的格式化拼出来，因此本类不引入新的措辞真源，
 * 也不会与界面侧后续的文案调整打架。
 *
 * <p><b>单位可换</b>：胎压卡的单位（bar / psi / kPa）由 {@code desktop/TireHost} 统一持有，
 * 用户按一下卡就换一档。本类跟它读同一份值，切换后由 {@link #setUnit(int)} 推进来，
 * 带上的数字才会跟着变——各存一份就会出现「卡片是 psi、带上是 bar」。
 *
 * <p>无读数（离线）时 {@link #value(String, float)} 返回空串——聚合器本来也不会为离线
 * 发起一条带（§4A.9），这里是第二道兜底，避免任何路径画出「0.0 bar」这种假读数。
 */
public final class TireAlertTexts implements AlertTextSource {

    private final CardTextSource texts;

    /** 当前显示单位；与胎压卡同源，由 {@link #setUnit(int)} 覆盖。 */
    private volatile int unit;

    /**
     * @param texts 文案取值口（生产路径 {@link CardTextSource#of}，单测塞内存实现）
     * @param unit  当前显示单位（{@link CardStateMapper#UNIT_BAR} 等）
     */
    public TireAlertTexts(CardTextSource texts, int unit) {
        this.texts = texts;
        this.unit = CardStateMapper.isValidUnit(unit) ? unit : CardStateMapper.UNIT_BAR;
    }

    /**
     * 跟随胎压卡切换显示单位。
     *
     * @param value 新单位；非法值整笔丢弃（留着旧单位继续显示，好过显示一个没有单位含义的数）
     */
    public void setUnit(int value) {
        if (CardStateMapper.isValidUnit(value)) {
            unit = value;
        }
    }

    @Override
    public String value(String source, float bar) {
        if (texts == null || CardStateMapper.isOffline(bar)) {
            return "";
        }
        String number = CardStateMapper.formatPressure(bar, unit);
        if (CardStateMapper.PLACEHOLDER.equals(number)) {
            return "";
        }
        return number + " " + CardStateMapper.unitLabel(unit);
    }

    @Override
    public String detail(String source, int level, int wheelIndex) {
        if (texts == null) {
            return "";
        }
        String part = wheel(wheelIndex);
        String state = CardStateMapper.tireStatusText(texts, levelToTireStatus(level));
        String sentence = texts.get(R.string.card_tire_summary, state);
        // 轮位答「哪儿」，摘要答「怎么了」；两段之间用中点分隔，与卡片族的既有写法一致。
        return part.isEmpty() ? sentence : part + " · " + sentence;
    }

    @Override
    public String wheel(int wheelIndex) {
        if (texts == null || wheelIndex < 0 || wheelIndex >= CardStateMapper.TIRE_WHEEL_COUNT) {
            return "";
        }
        return CardStateMapper.wheelName(texts, wheelIndex);
    }

    /** 告警等级 → 胎压档位（只为取那条已有的档位文案，不是第二套判级）。 */
    private static int levelToTireStatus(int level) {
        switch (level) {
            case AlertState.DANGER:
                return CardStateMapper.TIRE_DANGER;
            case AlertState.WARN:
                return CardStateMapper.TIRE_WARN;
            default:
                return CardStateMapper.TIRE_NORMAL;
        }
    }
}
