package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.data.PlatformProbeImpl;

/**
 * 平台探测器工厂（domain 层）：业务层拿探测结果的唯一出口。
 *
 * <p><b>为什么需要这一层</b>：实现 {@link PlatformProbeImpl} 属数据层，业务层不许直接 {@code new}。
 * 但方控动作目录与驾驶模式确实各需要一个探测实例——单测里不可能把
 * {@code Application.onCreate} 跑一遍。本类只做「接口 → 实现」的绑定，
 * 与 {@link NaviClientFactory} / {@link SettingsStores} 同一套收口语义，逻辑一行都没有。
 *
 * <p><b>缓存语义</b>：{@code PlatformProbeImpl} 是不可变值对象（探测结果全在 final 字段里），
 * 进程内只算一次并缓存，与 {@code CapabilityGate} 启动时注入的同源。
 */
public final class PlatformProbes {

    private static volatile IPlatformProbe cached;

    private PlatformProbes() {
    }

    /**
     * 取平台探测结果（进程内缓存一份）。
     *
     * <p>没有 Context 时返回<b>不可用探测</b>而不是 null：调用方按「探测不到就置灰」处理，
     * 少一条判空路径，也就不存在「忘了判空于是误放行」。
     *
     * @param context 任意 Context；null 时得到一个五个动作全不可用的探测
     * @return 探测结果，永不为 null
     */
    public static IPlatformProbe create(Context context) {
        IPlatformProbe local = cached;
        if (local != null) {
            return local;
        }
        synchronized (PlatformProbes.class) {
            if (cached == null) {
                cached = context == null ? PlatformProbeImpl.unsupported()
                        : PlatformProbeImpl.create(context);
            }
            return cached;
        }
    }

    /** 单测入口：清掉缓存，让下一次 {@link #create(Context)} 重新探测。 */
    public static void resetForTest() {
        cached = null;
    }
}
