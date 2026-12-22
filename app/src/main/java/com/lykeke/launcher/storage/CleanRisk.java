package com.lykeke.launcher.storage;

import com.lykeke.launcher.R;

/**
 * 清理项的风险分档（storage 层，纯逻辑）。
 *
 * <p><b>为什么要分档</b>：清缓存与清日志不是一回事——缓存删了系统会自己重建，
 * 日志删了下次出问题就没现场了。车主看一眼就知道该不该勾的，只有分档；
 * 「全部一键清空」是这类工具最伤人的形态。
 *
 * <p><b>三档的勾选语义</b>：{@link #SAFE} / {@link #LOW} 扫出来<b>默认勾上</b>，
 * {@link #REVIEW} <b>默认不勾</b>——凡是需要人判断的东西，默认就不许替他决定。
 * 这条规则只在 {@link #defaultChecked()} 一处实现，界面与单测问同一个答案。
 */
public enum CleanRisk {

    /** 安全：删了系统或本应用会自己重建，不影响任何用户数据。 */
    SAFE(R.string.clean_risk_safe),

    /** 低风险：删了能用，但丢掉的是排查线索（日志这类）。 */
    LOW(R.string.clean_risk_low),

    /** 需人工确认：体积大、内容由用户决定，默认不勾选。 */
    REVIEW(R.string.clean_risk_review);

    private final int labelRes;

    CleanRisk(int labelRes) {
        this.labelRes = labelRes;
    }

    /** 界面上给车主看的两字档位名。 */
    public int labelRes() {
        return labelRes;
    }

    /**
     * 扫出来后要不要默认勾选。
     *
     * @return 仅 {@link #REVIEW} 返回 false，其余两档为 true
     */
    public boolean defaultChecked() {
        return this != REVIEW;
    }
}
