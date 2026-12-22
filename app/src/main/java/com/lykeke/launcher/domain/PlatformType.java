package com.lykeke.launcher.domain;

/**
 * 平台类型枚举（仅日志/提示用，不参与判定逻辑）。
 *
 * <p><b>仅用于日志和用户提示</b>，能力判定逻辑不看平台名，只看接口探测结果。
 * 这样避免「按平台名分支」的反模式（见 docs/平台分档架构改造.md §5.2 规则4）。
 *
 * <p>能力判定一律用 {@link IPlatformProbe} 的接口探测结果，本类型不参与任何判定分支。
 */
public enum PlatformType {
    UNKNOWN("未识别车机"),
    CS11("CS11 安卓车机"),
    E03("E03 车机"),
    A820A("820A 车机"),
    E01("E01 车机");

    private final String displayName;

    PlatformType(String displayName) {
        this.displayName = displayName;
    }

    /** 平台显示名，仅供日志与用户提示使用。 */
    public String displayName() {
        return displayName;
    }
}