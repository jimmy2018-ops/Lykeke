package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯操作方向：读或写。
 *
 * <p>能力按 (功能 × 操作) 分别描述，颜色可读不可写时应可分别暴露，
 * 不笼统写一个「分区控制有/无」。详见 ARCHITECTURE.md §2.24.2。
 */
public enum AmbientOperation {
    READ,
    WRITE
}
