package com.lykeke.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.IKeyCaptureSource;
import com.lykeke.launcher.domain.KeyCodeFormatter;
import com.lykeke.launcher.domain.KeyCaptureSourceRegistry;

/**
 * 无障碍后台抓取来源（data 层）：{@code KeyCaptureService} 收到的键码在这里落地。
 *
 * <p><b>为什么需要它</b>：前台 {@code Dialog.setOnKeyListener} 只能看见系统愿意投给
 * 本应用窗口的键；音量键、语音键、接挂电话键常被系统 UI 或车控服务先消费，窗口收不到。
 * 无障碍过滤发生在应用窗口之前，正好补上这一段，且 App 退到后台也能抓。
 *
 * <p><b>只观察不拦截</b>：{@code KeyCaptureService.onKeyEvent} 恒返回 false，按键继续
 * 流向原应用；本类也不做任何自动化操作。
 *
 * <p><b>static 桥</b>：{@code ui.KeyCaptureService} 由 Android Framework 实例化，
 * 无法构造注入，故本类提供 {@link #deliver(int)} 静态转发。这是
 * {@code 项目约定.md} §4「Framework 实例化的 Service 允许 static 桥」口径的第二处应用，
 * 与 {@code music/PlayingListener} 同型。类名以字符串登记（{@link #SERVICE_CLASS}），
 * 不 import ui 包任何类型——{@code ARCHITECTURE.md} §1.2 的红线。
 *
 * <p><b>后台语义</b>：缓冲是<b>进程级</b>的——页面关掉（甚至从没打开过）时按键照样进缓冲，
 * 下次 {@link #start} 先回放，因此「后台放歌时按的键」打开诊断页仍然看得见。
 * 若缓冲跟着实例走，页面没打开时就没有实例，回放语义根本无从谈起。
 *
 * <p><b>不落盘、不写日志、不加线程</b>：缓冲只有 20 个 int（&lt; 100 字节），进程重启即清空，
 * 熄火断电没有丢失面；键码是整数，不含定位 / 车架号 / 账号。
 */
public final class KeyCaptureAccessibilitySource implements IKeyCaptureSource,
        KeyCaptureSourceRegistry.Health {

    /**
     * 本应用无障碍服务的全限定类名。
     *
     * <p>写成字符串而非类字面量：data 层不得 import ui 包任何类型
     * （{@code ARCHITECTURE.md} §1.2），与 {@code EcarxKeyCaptureSource.CLS_INPUT} 同范式。
     * 与 {@code AndroidManifest} 里的 {@code ui.KeyCaptureService} 声明一一对应。
     */
    static final String SERVICE_CLASS = "com.lykeke.launcher.ui.KeyCaptureService";

    /** 后台缓冲容量，与页面记录上限同一个常量，避免两处各写一个数。 */
    static final int BUFFER_CAPACITY = KeyCodeFormatter.MAX_RECORDS;

    /** 环形缓冲：{@code buffer[0]} 恒为最新一条。进程级，因为服务先于页面存在。 */
    private static final int[] buffer = new int[BUFFER_CAPACITY];

    /**
     * 缓冲锁：{@link #push} 跑无障碍服务线程、{@link #replay} 跑主线程，
     * 无锁时回放顺序可能偶发错乱（读到移位中途的数组）。
     * 用独立锁对象而非 {@code KeyCaptureAccessibilitySource.class}，避免与外部类锁互串。
     */
    private static final Object BUFFER_LOCK = new Object();

    private static int bufferSize;

    /** 当前挂着的 listener（null = 没人在看，只写缓冲）。 */
    private static volatile IKeyCaptureSource.Listener listener;

    /** 服务是否已绑定：进程级事实，与是否有页面在听无关。 */
    private static volatile boolean serviceConnected;

    /** 主线程回调用的 Handler：进程级，静态桥也要用。 */
    private static volatile Handler mainHandler;

    private final Context context;

    /** 生产构造：授权检测读本进程 Context。 */
    public KeyCaptureAccessibilitySource(Context context) {
        this.context = context;
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
    }

    /**
     * 静态桥：由 {@code KeyCaptureService.onKeyEvent} 调用。
     *
     * <p>没有页面在听时（{@link #stop()} 之后）只写缓冲不回调——这正是「后台也能抓」的实现。
     *
     * @param keyCode 键码，可能是厂商自定义码（≥ {@link KeyCodeFormatter#VENDOR_CODE_BASE}）
     */
    public static void deliver(int keyCode) {
        push(keyCode);
        final IKeyCaptureSource.Listener target = listener;
        if (target == null) {
            return;
        }
        Handler handler = mainHandler;
        if (handler == null || Looper.myLooper() == Looper.getMainLooper()) {
            target.onKey(keyCode);
            return;
        }
        handler.post(new Runnable() {
            @Override
            public void run() {
                IKeyCaptureSource.Listener current = listener;
                if (current != null) {
                    current.onKey(keyCode);
                }
            }
        });
    }

    /**
     * 无障碍服务是否已在系统设置里被用户打开。
     *
     * <p>三判据（{@code 架构文档 §6.3} 的双判据 + 服务实际连接）：{@code Settings.Secure}
     * 的已启用列表、{@link AccessibilityManager} 的已启用服务列表、本进程是否真连上服务，
     * 任一为真即认为已授权——个别 ROM 的字符串格式与官方不同，单看字符串会假阴性。
     *
     * 同一套判据，抄第二份必有一份先腐烂）；本方法只是「带上本服务的已连接标志」的那层薄壳。
     *
     * @return true 表示用户已授权；不表示服务此刻已绑定
     */
    public static boolean isEnabled(Context context) {
        return AccessibilityServices.isEnabled(context, SERVICE_CLASS, serviceConnected);
    }

    /** {@code available()} 只表达授权态；用户刚打开时服务可能还没绑定，start 后自动生效。 */
    @Override
    public boolean available() {
        return isEnabled(context);
    }

    /**
     * 挂 listener 并回放缓冲。重复调用幂等：同一个 listener 不会重复回放、不叠加回调。
     */
    @Override
    public void start(IKeyCaptureSource.Listener listener) {
        if (listener == null) {
            stop();
            return;
        }
        boolean same = KeyCaptureAccessibilitySource.listener == listener;
        KeyCaptureAccessibilitySource.listener = listener;
        if (!same) {
            replay(listener);               // 换人就回放一次，同一人不重复回放
        }
    }

    /** 摘 listener，缓冲保留（后台继续收）。未 start 时调用不抛。 */
    @Override
    public void stop() {
        listener = null;
    }

    /**
     * 无障碍服务是否已绑定（状态行用，不入 {@link IKeyCaptureSource} 契约）。
     *
     * <p>服务连接时置 true、解绑时置 false；页面据此区分「已授权但还没连上」。
     */
    public boolean connected() {
        return serviceConnected;
    }

    /** {@code KeyCaptureService.onServiceConnected} 调：标记已连接（进程级事实）。 */
    public static void markConnected() {
        serviceConnected = true;
    }

    /** {@code KeyCaptureService.onUnbind} 调：标记断开，缓冲与 listener 均不清（重连即恢复）。 */
    public static void markDisconnected() {
        serviceConnected = false;
    }

    /**
     * 清空后台缓冲并摘掉 listener。
     *
     * <p>只给单测用：缓冲是进程级静态状态，用例之间必须归零，否则上一条用例的键会
     * 混进下一条的回放里。生产路径没有任何调用点——后台缓冲本来就该跨页面存活。
     */
    static void resetForTest() {
        listener = null;
        synchronized (BUFFER_LOCK) {
            bufferSize = 0;
        }
        serviceConnected = false;
    }

    /** {@link KeyCaptureSourceRegistry.Health}：无障碍只要授权了就一直在收，无需额外判定。 */
    @Override
    public boolean capturing() {
        return true;
    }

    // ---------------- 内部 ----------------

    /** 最新在前，写满丢最旧。静态桥与实例共用同一份缓冲；服务线程调用，须持锁。 */
    private static void push(int keyCode) {
        synchronized (BUFFER_LOCK) {
            int limit = Math.min(bufferSize + 1, BUFFER_CAPACITY);
            for (int i = limit - 1; i > 0; i--) {
                buffer[i] = buffer[i - 1];
            }
            buffer[0] = keyCode;
            bufferSize = limit;
        }
    }

    /**
     * 回放：<b>按时间先后</b>逐条交给页面。
     *
     * <p>页面 {@code record()} 是置顶插入，所以按旧→新回放，最新一条才会落在列表顶部。
     * 反过来回放会让最旧的键霸占顶部，用户看到的顺序就错了。
     *
     * <p>持锁只到拷贝出快照为止：回调页面期间不占锁，避免页面代码与按键线程互等。
     */
    private static void replay(IKeyCaptureSource.Listener target) {
        int[] snapshot;
        synchronized (BUFFER_LOCK) {
            snapshot = new int[bufferSize];
            System.arraycopy(buffer, 0, snapshot, 0, bufferSize);
        }
        for (int i = snapshot.length - 1; i >= 0; i--) {
            target.onKey(snapshot[i]);
        }
    }
}
