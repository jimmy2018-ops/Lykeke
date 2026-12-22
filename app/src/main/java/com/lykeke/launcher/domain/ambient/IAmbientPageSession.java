package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯页面会话句柄契约（domain 层，纯 Java）。
 *
 * <p>ARCHITECTURE.md §2.24.8.1：构造完成前页面也必须立即持有可关闭句柄；
 * close 原子失效并改变 generation、清空 listener 与 delivery 引用。
 */
public interface IAmbientPageSession {

    /** 该会话的唯一序号。 */
    long generation();

    /** 是否已关闭。 */
    boolean isClosed();

    /** 触发一次刷新（结果经 AmbientPageListener 回投，关闭后不执行）。 */
    void refresh();

    /** 关闭会话：立即标记关闭并投递后台清理，不等待 release 返回。 */
    void close();
}
