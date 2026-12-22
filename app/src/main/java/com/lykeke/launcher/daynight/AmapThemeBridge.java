package com.lykeke.launcher.daynight;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;
import com.lykeke.launcher.theme.ThemeApplier;

/**
 * 让「单页」也能跟着车机日夜广播换档（UI 表现层接线）。
 *
 * <p><b>要解决什么</b>：本工程不写系统 UiMode（见 {@code daynight/DayNightApplier} 类注释），
 * 日夜档的唯一来源是车机高德广播 {@code AUTONAVI_STANDARD_BROADCAST_SEND}。
 * 桌面 {@code LauncherActivity} 订阅了这条广播，其余页面没有——于是从桌面切到夜间档
 * 再进工具箱，页面还是日间配色。落盘值只在整点调度时更新，广播切档不落盘，
 * 所以单页「只读落盘值」也拿不到当前档。</p>
 *
 * <p><b>为什么不让每页各写一份</b>：{@link IAmapBridge.GuideListener} 有三个回调，
 * 页面真正关心的只有 {@link IAmapBridge.GuideListener#onDayNightModeChanged(int)}，
 * 另两个是空实现。三个回调写五遍就是五份会走样的副本。本类把这段固定逻辑收成一处，
 * 页面只调 {@link #bind(Context)} / {@link #release()}。</p>
 *
 * <p><b>为什么线程要切回主线程</b>：广播在 binder 线程触发，{@link ThemeApplier}
 * 会回调所有页面的上色方法，那些方法动的是 View。直接在 binder 线程上色会抛
 * {@code CalledFromWrongThreadException}，所以统一 post 到主线程。</p>
 *
 * <p><b>与桌面不冲突</b>：桌面有自己的 {@code amapListener}（还要收导航与车道），
 * 两处各自注册、各自注销，{@link AmapBridge} 内部是监听列表，不会互相摘掉。</p>
 */
public final class AmapThemeBridge {

    /** 只有日夜档被转发；导航与车道归桌面，这里空实现。 */
    private final IAmapBridge.GuideListener listener = new IAmapBridge.GuideListener() {
        @Override
        public void onGuideUpdate(String curRoad, String nextRoad, int iconType,
                                  int remainDist, int remainTime) {
            // 导航信息归桌面导航卡，本页不关心
        }

        @Override
        public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
            // 车道信息归桌面导航卡，本页不关心
        }

        @Override
        public void onDayNightModeChanged(final int dayNightMode) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    ThemeApplier applier = ThemeApplier.getInstance();
                    if (applier != null) {
                        applier.onDayNightChanged(dayNightMode);
                    }
                }
            });
        }
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private AmapBridge bridge;

    /**
     * 注册日夜广播；可重复调用（已注册时直接返回）。
     *
     *
     * <p>改前只调 {@link AmapBridge#registerGuideListener}——那只是往
     * {@link IAmapBridge.GuideListener} 的监听表里加一项，<b>不会让广播到达本进程</b>。
     * 真正调 {@code Context.registerReceiver} 的是
     * {@link AmapBridge#startListening()}，而全工程只有桌面
     * （{@code desktop/LauncherWiring#wireServices}）会调它。
     *
     * <p>后果是一条完整的「看起来都对、就是不生效」链：工具箱页冷启动
     * （快捷方式直达 / 桌面进程已被回收）时，进程里<b>一个运行时接收器都没有</b>，
     * 车机的 {@code AUTONAVI_STANDARD_BROADCAST_SEND} 根本进不来；
     * {@link PageGlassBinder} 那侧的回调注册得再对也永远收不到通知，
     * 页面就冻在打开那一刻的档位上——日/夜两张截图的 SHA-256 一字不差。
     *
     * <p><b>实测证据</b>（模拟器 API 35，本应用<b>不是</b> HOME 时
     * {@code am start -n .MainActivity} 冷启动）：
     * {@code dumpsys activity broadcasts} 里本 pid 的运行时 filter <b>0 条</b>，
     * 开页后连发 37/38 两档，三帧像素完全相同。
     *
     * <p><b>为什么不把本类当「监听者」而把接收器当别人的事</b>：本类对外只承诺
     * 「页面调 {@link #bind} 就能跟着车机换档」。一个自己不去登记接收器的
     * 日夜接线，等于把契约兑现在别人的调用顺序上——桌面先起就灵、桌面没起就哑。
     * 所以由本类负责把接收器拉起来。
     *
     * <p><b>与桌面不冲突</b>：{@link AmapBridge#startListening()} 幂等
     * （已监听直接 return），桌面那条路径照旧；它注册在
     * <b>Application Context</b> 上，不钉住任何 Activity，不会泄漏页面。
     *
     * <p><b>为什么 {@link #release()} 不反向摘接收器</b>：接收器是进程级的、
     * 不持有任何视图，摘掉只会让「关掉一页 → 整个进程又聋了」。它的生命周期归
     * 「进程里还有没有 UI」这条线，由桌面销毁时的
     * {@code LauncherTeardown} 统一收尾。
     *
     * @param context 宿主页；为 null 时什么都不做
     */
    public void bind(Context context) {
        if (bridge != null || context == null) {
            return;
        }
        //
        // 顺序不是随手写的。广播抵达时 AmapBridge 用 peekInstance() 找调度器去记档，
        // peek 不到就只派发给界面——于是「页面换了档、落盘没变、重启又翻回去」这条
        // 缺陷会从另一个门进来。getInstance 只是构造单例（构造时读一次落盘值），
        // 不 start、不挂闹钟、不注册任何监听，放在这里不增加启动负担。
        DayNightController.getInstance(context);
        bridge = AmapBridge.getInstance(context);
        if (bridge != null) {
            bridge.registerGuideListener(listener);
            // 关键一步：只登记监听者 = 广播永远进不来（见上面的根因说明）。
            bridge.startListening();
        }
    }

    /** 摘掉注册；可重复调用。宿主销毁时必须调，否则广播会一直往已销毁的页面推。 */
    public void release() {
        if (bridge != null) {
            bridge.unregisterGuideListener(listener);
            bridge = null;
        }
    }

    /**
     * 确保车机日夜广播的接收器还挂着（页面每次回前台叫一次）。
     *
     * <p><b>为什么光有 {@link #bind(Context)} 还不够</b>：{@code bind} 只在页面
     * <b>创建</b>时跑一次，而接收器会被另一条路径摘掉——桌面
     * {@code LauncherActivity} 销毁时，{@code LauncherTeardown.releaseSignals()}
     * 会调 {@link AmapBridge#stopListening()}。那一刻若工具箱里还开着页面，
     * 页面自己的监听者还在、接收器却没了：又是「回调注册得对、广播进不来」。
     *
     * <p>所以把「还挂着吗」这件事在<b>每次回前台</b>重新申明一次。
     * {@link AmapBridge#startListening()} 幂等（已监听直接 return），
     * 多调一次不产生第二个接收器、不重复请求广播。
     *
     * <p>没 {@code bind} 过时什么都不做：本方法只补接收器，不替调用方登记监听者——
     * 一个没有监听者的接收器收下来也没人消费。
     */
    public void ensureListening() {
        if (bridge != null) {
            bridge.startListening();
        }
    }
}
