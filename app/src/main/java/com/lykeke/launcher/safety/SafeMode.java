package com.lykeke.launcher.safety;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.storage.StorageRepository;

/**
 * 进程级安全模式入口（safety 层接线：一个单例，零初始化成本）。
 *
 * <p><b>为什么要一个单例而不是到处 new</b>：{@code LauncherApp} 要问一次「这轮拉不拉服务」，
 * 启动页要读一次「进没进安全模式」，按钮要调一次「继续启动」。三处各建一个
 * {@link SafeModeGate} 就会各读一次盘、各自算一遍，还会出现「页面上写着安全模式、
 * 后台其实已经拉起来了」这种两份真相。
 *
 * <p><b>启动成本</b>：{@link #getInstance} 只拿一次 {@link StorageRepository}，不读盘；
 * 真正的读盘发生在第一次问 {@link #gate()} 的时候，而那个问题本身就是启动编排要回答的，
 * 不存在「为了初始化而初始化」。老车机冷启动预算见 {@code docs/ARCHITECTURE.md} 第 4 节。
 *
 * <p><b>稳定检查</b>：过了 {@link CrashLoopCounter#STABLE_MS}（5 分钟）才清零。
 * 由 {@link #startStableWatch} 挂在主线程消息队列上跑一次——不建线程、不设常驻闹钟，
 * 每次进程启动最多排一个延时消息，且只在需要时才排。
 */
public final class SafeMode {

    private static volatile SafeMode instance;

    private final CrashLoopCounter counter;
    private final SafeModeGate gate;

    private SafeMode(CrashLoopCounter counter) {
        this.counter = counter;
        this.gate = new SafeModeGate(counter);
    }

    /**
     * 进程单例。
     *
     * @param context 任意 Context；内部只用应用上下文
     * @return 单例，永不为 null
     */
    public static SafeMode getInstance(Context context) {
        if (instance == null) {
            synchronized (SafeMode.class) {
                if (instance == null) {
                    StorageRepository storage = context == null ? null
                            : StorageRepository.getInstance(context.getApplicationContext());
                    instance = new SafeMode(new CrashLoopCounter(storage));
                }
            }
        }
        return instance;
    }

    /** 判定与出口（纯逻辑层）。 */
    public SafeModeGate gate() {
        return gate;
    }

    /** 连续崩溃计数（设置页要显示「现在几次」时用）。 */
    public CrashLoopCounter counter() {
        return counter;
    }

    /**
     * 进程启动时调一次：记启动时刻；次数已到就进安全模式。
     *
     * @param nowMs 当前时刻
     * @return true 表示本轮处于安全模式
     */
    public boolean onProcessStart(long nowMs) {
        return gate.onProcessStart(nowMs);
    }

    /**
     * 挂一次稳定运行检查（一次性延时消息）。
     *
     * <p>为什么用 {@link Handler} 而不是闹钟：这条检查只需要「进程还活着的时候跑一次」，
     * 进程没了就该丢掉；闹钟会在下次开机重放，那时判断的已经是另一次启动了。
     *
     * @param nowMs 当前时刻
     */
    public void startStableWatch(final long nowMs) {
        if (!gate.isSafeMode() && counter.streak() <= 0) {
            return;
        }
        try {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        gate.settleIfStable(nowMs + CrashLoopCounter.STABLE_MS);
                    } catch (RuntimeException e) {
                        AppLog.w("SafeMode", "稳定运行检查失败: " + e.getClass().getSimpleName());
                    }
                }
            }, CrashLoopCounter.STABLE_MS);
        } catch (RuntimeException e) {
            AppLog.w("SafeMode", "稳定运行检查排不进队列: " + e.getClass().getSimpleName());
        }
    }
}
