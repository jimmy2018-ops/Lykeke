package com.lykeke.launcher.task;

import android.content.Context;
import android.util.Log;

/**
 * 打开网址执行器（domain 层）：到点用 {@code Intent.ACTION_VIEW} 拉起浏览器。
 *
 * <p>骨架照 {@link LaunchAppExecutor}：先判入参与类型，再判网址合法，最后交给平台层跳转；
 * <b>不抛异常</b>，任何一步不成立都写一行脱敏日志并返回 false，由
 * {@link ScheduledTaskReceiver} 给用户一句人话。
 *
 * <p><b>到点再判一次合法性，不是重复劳动</b>：任务是在编辑页存下的，落盘串可能被手改、
 * 也可能来自更老的版本。执行器是闹钟真正落地的那一刻，白名单必须在这里再守一遍——
 * 编辑页的校验只保证「正常情况下存不进去」，不保证「存进去的一定干净」。
 *
 * <p><b>没有浏览器</b>：先问 {@link IUrlOpener#hasBrowser}，没有就返回 false，
 * 不去撞 {@code ActivityNotFoundException}——到点广播里抛一次异常，用户看到的是一个崩溃弹窗。
 *
 * <p>缓冲：与启动应用同一条口径，先等 {@link #DEFAULT_BUFFER_MS} 毫秒再跳，
 * 让驾驶员看清当前界面。缓冲时长构造注入，单测传 0 即同步执行。
 *
 * <p>分层：不碰 View、不碰 SharedPreferences、不判系统版本。
 */
public class OpenUrlExecutor implements ITaskExecutor {

    private static final String TAG = "OpenUrlExecutor";

    /** 默认缓冲：与 {@link LaunchAppExecutor} 保持一致，避免两种任务手感不同。 */
    public static final long DEFAULT_BUFFER_MS = LaunchAppExecutor.DEFAULT_BUFFER_MS;

    private final IUrlOpener opener;
    private final long bufferMs;

    /** 生产装配：走系统浏览器。 */
    public OpenUrlExecutor(Context context) {
        this(new PlatformUrlOpener(context), DEFAULT_BUFFER_MS);
    }

    /**
     * 测试装配：注入假的跳转实现与缓冲时长。
     *
     * @param opener   跳转实现，null 时一律失败
     * @param bufferMs 缓冲毫秒，0 表示不等待
     */
    public OpenUrlExecutor(IUrlOpener opener, long bufferMs) {
        this.opener = opener;
        this.bufferMs = Math.max(0L, bufferMs);
    }

    @Override
    public int type() {
        return ScheduledTask.TYPE_OPEN_URL;
    }

    @Override
    public boolean execute(Context ctx, ScheduledTask task) {
        if (task == null || task.getType() != ScheduledTask.TYPE_OPEN_URL) {
            return false;
        }
        if (opener == null) {
            Log.w(TAG, "没有可用的跳转实现，任务跳过");
            return false;
        }
        String url = task.getOpenUrl();
        int verdict = UrlRules.check(url);
        if (verdict != UrlRules.OK) {
            // 只记失败码与主机名，不记完整网址（路径里可能有令牌）
            Log.w(TAG, "网址不可执行 原因=" + verdict + " 主机=" + UrlRules.hostOf(url));
            return false;
        }
        if (!sleepBuffer()) {
            return false;
        }
        String target = UrlRules.normalize(url);
        if (!opener.hasBrowser(target)) {
            Log.w(TAG, "本机没有浏览器，已跳过 主机=" + UrlRules.hostOf(target));
            return false;
        }
        return opener.open(target);
    }

    /** 缓冲等待；被中断时恢复中断位并放弃执行（与启动应用执行器同一口径）。 */
    private boolean sleepBuffer() {
        if (bufferMs <= 0L) {
            return true;
        }
        try {
            Thread.sleep(bufferMs);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
