package com.lykeke.launcher.domain.ambient;

import java.util.concurrent.Executor;

/**
 * 氛围灯页面会话提供者契约（domain 层，纯 Java）。
 *
 * <p>ARCHITECTURE.md §2.24.8 / §2.24.8.1：
 * <ul>
 *   <li>open 即时返回非 null 句柄；仅进行短锁 + 内存准入 + 有界投递，不访问存储或 controller。</li>
 *   <li>拒绝句柄（DENIED / BUSY）也可 close。</li>
 *   <li>close 后丢弃一切结果，不发 onClosed 回调。</li>
 *   <li>禁止使用 API 24+ 的 java.util.function 类型。</li>
 * </ul>
 */
public interface IAmbientSessionProvider {

    /**
     * 打开一个页面会话。
     *
     * @param delivery 结果投递器（UI 侧用 Handler.post 包装，禁止 Runnable::run）
     * @param listener 结果回调
     * @return 非 null 句柄；拒绝时 kind = DENIED / BUSY，句柄仍可 close
     */
    IAmbientPageSession open(Executor delivery, AmbientPageListener listener);
}
