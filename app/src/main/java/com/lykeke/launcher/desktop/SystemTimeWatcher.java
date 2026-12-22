package com.lykeke.launcher.desktop;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：用户实报「日期时间不能同步车机时间」。修时区那个坑（格式器缓存默认时区）
 * 之后还剩第二个坑——<b>刷新节拍只对齐整分钟</b>。用户在系统设置里把时间从 14:05 改成 22:26，
 * 桌面最多要等 60 秒才跟着变；这 60 秒里屏幕上挂的是一个<b>错的时刻</b>，车主会以为
 * 「这桌面根本不读系统时间」。
 *
 * <p>Android 对「用户改了时间」这件事有两个公开广播：{@link Intent#ACTION_TIME_CHANGED}
 * （时间被设置）与 {@link Intent#ACTION_TIMEZONE_CHANGED}（时区被改）。两者都动态注册、
 * 都不需要任何权限，API 1 起就有，因此在 API 19 车机上照常可用。
 *
 * <p><b>为什么不发 {@code ACTION_TIME_TICK}</b>：那条每分钟一次，用了它等于自己再造一个
 * 一分钟定时器，与既有的「对齐整分钟」ticker 重复（两套定时器必然在某个时间窗里各触发一次）。
 * 这里只要「时间被改」这一件事，改完立刻重画一次即可。
 *
 * <p><b>回调在主线程</b>：广播虽然也走主线程投递（动态注册、非 goAsync），但明确 post 一次
 * 不依赖投递线程的实现细节——回调里动的是 View。
 *
 * <p><b>与既有 ticker 的关系</b>：本类<b>不替换</b> ticker，只在「时间被改」时补一枪。
 * 平时的分钟推进仍由 ticker 对齐整分钟做，两套互不重叠。
 */
public final class SystemTimeWatcher {

    /** 时间被改 / 时区被改时回调（主线程）。 */
    public interface Listener {

        /** 系统时间或时区刚被改动，界面上的时刻该重算了。 */
        void onSystemTimeChanged();
    }

    private final Handler main = new Handler(Looper.getMainLooper());

    private Context app;
    private BroadcastReceiver receiver;

    /**
     * 开始监听；重复调用安全（已注册时直接返回）。
     *
     * <p>注册失败（极端 ROM 拒绝该广播）按「不监听」降级并静默：ticker 还在，
     * 最坏情况只是改时间后要等一分钟，功能没丢。
     *
     * @param context  任意 Context（内部只留应用上下文，不钉住 Activity）
     * @param listener 主线程回调；null 时什么都不做
     */
    public void start(Context context, final Listener listener) {
        if (receiver != null || context == null || listener == null) {
            return;
        }
        app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onSystemTimeChanged();
                    }
                });
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        try {
            app.registerReceiver(receiver, filter);
        } catch (RuntimeException e) {
            // 按「不监听」降级：ticker 仍会每分钟对齐一次，只是改完时间要等一分钟
            receiver = null;
            app = null;
        }
    }

    /**
     * 停止监听并清掉还没跑的回调；可重复调用。
     *
     * <p>宿主 {@code onDestroy} 必须调：广播持有的是 Activity 里的回调对象，
     * 不摘会把已销毁的视图一直钉在内存里。
     */
    public void stop() {
        main.removeCallbacksAndMessages(null);
        if (receiver != null && app != null) {
            try {
                app.unregisterReceiver(receiver);
            } catch (RuntimeException ignored) {
                // 已注销 / 进程正在退：静默
            }
        }
        receiver = null;
        app = null;
    }
}
