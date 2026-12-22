package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;
import com.lykeke.launcher.cluster.ClusterLyricOverlay;
import com.lykeke.launcher.dashboard.IDashboardCast;
import com.lykeke.launcher.dashboard.LaneCastInfo;
import com.lykeke.launcher.dashboard.NaviCastInfo;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.INaviCastSwitch;
import com.lykeke.launcher.domain.NaviClientFactory;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.pip.NavBridgeSubscriber;

/**
 * 仪表投屏接线点（desktop 层）：过能力门、把高德引导数据翻成值对象、判导航起停。
 *
 * <p><b>唯一翻译点</b>：本类是唯一同时认识 {@link AmapBridge} 与 {@link IDashboardCast} 的地方。
 * 不拼 OEM 类名、不 {@code Class.forName}、不改契约——反射细节全在 domain 层 {@link NaviClientFactory#dashboardCast} 背后的实现。
 *
 * <p><b>能力门判一次</b>：{@link #attach()} 里问 {@code gate.can(FEATURE_DASHBOARD_CAST)}，
 * 不过就<b>不构造客户端、不注册监听</b>，整条链路不存在。门过但设备无平台签名时
 * {@link IDashboardCast#isSupported()} 为 false，同样不注册监听（省掉每包一次无谓翻译）。
 *
 * <p><b>判停</b>：高德不发「导航结束」明文包，两条兜底——①空引导包（路名空 + 到终点距离
 * {@code <= 0} + 箭头 0）立即判停；②导航中每收到一包就重置一个 20 秒延迟消息
 * （复用 {@link NavBridgeSubscriber#DEFAULT_STALE_MS}），到点判停。{@code casting} 标志
 * 保证「停止」只推一次；停止后立刻摘掉延迟消息，不留后台常驻轮询。
 *
 * <p><b>兜底</b>：翻译与推送全程 try-catch，任何异常只记类型名，绝不向
 * {@link AmapBridge} 的监听循环外抛——投屏挂了不能连累桌面导航卡。
 *
 * <p><b>生命周期</b>：内部只持 {@code getApplicationContext()}，不持 Activity；
 * {@link AmapBridge} 是进程级单例，两者天然对齐，因此没有 {@code detach()}。
 *
 * <p><b>无 UI 入口</b>：不显示按钮、不加设置项、不弹提示，旋钮 / 方向键路径不受影响。
 *
 * 它实现 {@link INaviCastSwitch}——方控那一侧要的是「能不能<b>开停</b>投屏」，
 * 与「能不能推数据」不是同一件事。判据统一收在 {@link #isAvailable()}：
 * 能力门过 + 客户端 {@link IDashboardCast#canSetPresentation()} 为真，两条都成立才接管。
 * 所以「只读订阅」这种半截能力不会被当成可开关。
 *
 * {@code notifyTurnByTurnStarted/Stopped} 上做状态切换——那只通知仪表「进入逐向导航态」，
 * 并没有把仪表画面拨过去，于是出现「页面说能用、按下去没反应」的假可用。现在改调
 * {@link IDashboardCast#setPresentation(boolean)}（data 层按 OEM 接口的既有调用链走，两条出口），
 * 并且<b>把返回值真用起来</b>：失败就返回 false，不吞。
 */
final class DashboardCastHost implements IAmapBridge.GuideListener, INaviCastSwitch {

    private static final String TAG = "DashboardCast";

    /**
     * 日志里标识本动作的名字（脱敏口径：只带动作名，不带车架号 / 定位 / 账号）。
     *
     * <p>为什么不引 {@code ICustomKeyManager.ACTION_NAVI_CAST}：desktop 层只做接线，
     * 把方控的整数常量引进来会让「这个执行口属于哪个动作」变成跨层耦合。
     */
    private static final String ACTION_NAME = "ACTION_NAVI_CAST";

    /** 导航中连续无新引导包的判停阈值，与悬浮小窗同口径。 */
    static final long STALE_MS = NavBridgeSubscriber.DEFAULT_STALE_MS;

    /** 超时调度出口：生产走主线程 Handler，单测注入假实现，状态机不必等真 20 秒。 */
    interface Scheduler {

        void schedule(Runnable task, long delayMs);

        void cancel(Runnable task);
    }

    private final Context context;
    private final AmapBridge bridge;
    private final ICapabilityGate gate;
    private final Scheduler scheduler;

    /** 能力门与开关出口都过才有值；null 表示本机不投屏。 */
    private IDashboardCast cast;

    /** {@link #attach()} 是否已跑过（幂等标记，不是投屏状态）。 */
    private boolean attached;

    /** 导航中标记：true 时才会判停，保证「停止」只推一次。 */
    private boolean casting;

    private final Runnable onStale = new Runnable() {
        @Override
        public void run() {
            stopCasting();
        }
    };

    DashboardCastHost(Context context, AmapBridge bridge, ICapabilityGate gate) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.bridge = bridge;
        this.gate = gate;
        this.scheduler = handlerScheduler();
    }

    /** 单测构造：直接注入实现与调度器，跳过能力门与反射。 */
    DashboardCastHost(AmapBridge bridge, IDashboardCast cast, Scheduler scheduler) {
        this.context = null;
        this.bridge = bridge;
        this.gate = null;
        this.cast = cast;
        this.scheduler = scheduler;
        this.attached = true;
    }

    /** 主线程调度：Handler 首次真正用到时才建，能力门不过时一次都不创建。 */
    private static Scheduler handlerScheduler() {
        return new Scheduler() {
            private Handler mainHandler;

            private Handler handler() {
                if (mainHandler == null) {
                    mainHandler = new Handler(Looper.getMainLooper());
                }
                return mainHandler;
            }

            @Override
            public void schedule(Runnable task, long delayMs) {
                handler().postDelayed(task, delayMs);
            }

            @Override
            public void cancel(Runnable task) {
                if (mainHandler != null) {
                    mainHandler.removeCallbacks(task);
                }
            }
        };
    }

    /**
     * 装配：能力门通过 → 建客户端 → 按能力分别接两条路。重复调用无副作用。
     *
     * <p>门不过时连 {@code Class.forName} 都不做（非 820A 车机上零开销）。
     *
     * <ul>
     *   <li>能<b>推数据</b>（{@link IDashboardCast#isSupported()}）→ 注册引导监听，
     *       否则每包翻译都白做；</li>
     *   <li>能<b>开关</b>（{@link IDashboardCast#canSetPresentation()}）→ 留住客户端，
     *       方控动作才有执行口。</li>
     * </ul>
     * 只有两条都不成立才整条链路不存在。把两者当成一件事，就会出现「能开关但推不了数据
     * 的机器上，开关也一起没了」这种过度保守的错判。
     */
    void attach() {
        if (attached) {
            return;
        }
        attached = true;
        if (bridge == null || gate == null || !gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST)) {
            return;
        }
        IDashboardCast client = NaviClientFactory.dashboardCast(context);
        boolean canPush = client.isSupported();
        boolean canSwitch = client.canSetPresentation();
        if (!canPush && !canSwitch) {
            AppLog.w(TAG, "投屏接口不可用，跳过注册");
            return;
        }
        cast = client;
        if (canPush) {
            bridge.registerGuideListener(this);
        }
    }

    @Override
    public void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {
        try {
            if (cast == null) {
                return;
            }
            NaviCastInfo info = toNaviCast(nextRoad, iconType,
                    bridge != null ? bridge.segRemainDist() : 0,
                    bridge != null ? bridge.routeRemainDist() : 0, remainTime);
            if (info.status == NaviCastInfo.STATUS_IDLE) {
                stopCasting();
                return;
            }
            startIfNeeded();
            cast.updateNavigationInfo(info);
            restartTimeout();
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏翻译失败: " + t.getClass().getSimpleName());
        }
    }

    @Override
    public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
        try {
            if (cast == null) {
                return;
            }
            cast.updateLaneInfo(toLaneCast(laneCount, laneTypes, laneStatus));
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏车道失败: " + t.getClass().getSimpleName());
        }
    }

    @Override
    public void onDayNightModeChanged(int dayNightMode) {
        // 仪表自带日夜样式，本工程只推导航数据，不跟着高德日夜档重绘
    }

    // ---------------- 状态机 ----------------

    private void startIfNeeded() {
        if (casting) {
            return;
        }
        casting = true;
        cast.notifyStarted();
        notifyLyricLayer(true);
    }

    /**
     * 判停：退出逐向导航 + 清数据。
     *
     * <p>只调 {@link IDashboardCast#clear()}——契约里它已经把「状态置 0 + 车道清空 +
     * 退出逐向导航」三件事都做完，这里再单独补一次 {@code notifyStopped()} 只会多一次
     * binder 调用，没有语义收益。
     */
    private void stopCasting() {
        if (!casting || cast == null) {
            return;
        }
        casting = false;
        scheduler.cancel(onStale);
        cast.clear();
        notifyLyricLayer(false);
    }

    /**
     *
     * <p><b>本类是投屏状态的唯一真相源</b>：它按引导包判停（空包 + 20 秒超时），
     * 比任何别处都更早、更准地知道导航结束了。层序那边只收结论，不自己猜——
     * 两边各持一份布尔量必然漂，那会让歌词永远压在导航下面。
     *
     * <p>失败全吞：层序是可视效果，不该让投屏本身失败。
     *
     * @param casting 导航是否在投屏
     */
    private void notifyLyricLayer(boolean casting) {
        try {
            ClusterLyricOverlay.restackClusterLyricAfterNavi(casting);
        } catch (Throwable t) {
            AppLog.w(TAG, "副屏层序上报失败: " + t.getClass().getSimpleName());
        }
    }

    private void restartTimeout() {
        scheduler.cancel(onStale);
        scheduler.schedule(onStale, STALE_MS);
    }


    /**
     * 本机有没有一条真能<b>下发</b>的投屏开关出口。
     *
     * <p>判据是客户端 {@link IDashboardCast#canSetPresentation()}——它回答的正是
     * 「有没有一条能拨动仪表画面开关的出口」，与「能不能把数据推进去」
     * 于是出现了「能推数据 ⇒ 说能开关」的假可用；现在按开关自己的判据问。
     *
     * <p>注意本条<b>不</b>要求 {@code isSupported()} 同时为真：只读客户端也能开关
     * （两条出口都不依赖 {@code getNaviInteraction()}），那是合法的能力组合。
     */
    @Override
    public boolean isAvailable() {
        return cast != null && cast.canSetPresentation();
    }

    @Override
    public boolean isCasting() {
        return casting;
    }

    /**
     * 开 / 关一次投屏。
     *
     * <p>动作只做一件事：调 {@link IDashboardCast#setPresentation(boolean)}。仪表画面拨过去
     * 与否由它如实返回——<b>返回值必须真用起来</b>：失败就返回 false，并把本地状态退回原位，
     * 绝不吞成成功（那是第 36~38 轮反复修过的假可用）。
     *
     * <p>导航数据本身仍由 {@link #onGuideUpdate} 推，两者互不替代：
     * 开关是「让仪表显示哪一路画面」，推数据是「画面里画什么」。
     *
     * @return 执行后的开态；不可用、调用失败、抛异常一律 false 且不改变状态
     */
    @Override
    public boolean toggle() {
        if (!isAvailable()) {
            return false;
        }
        boolean on = !casting;
        try {
            if (!cast.setPresentation(on)) {
                AppLog.w(TAG, "投屏开关失败 action=" + ACTION_NAME);
                return false;
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏开关失败 action=" + ACTION_NAME + " / " + t.getClass().getSimpleName());
            return false;
        }
        casting = on;
        notifyLyricLayer(on);
        if (on) {
            restartTimeout();
        } else {
            scheduler.cancel(onStale);
        }
        return casting;
    }

    // ---------------- 翻译（纯函数，单测入口） ----------------

    /**
     * 高德引导字段 → {@link NaviCastInfo}。
     *
     * <p>{@code turnSvg} 固定 null：Dim 箭头资源 id 与高德 {@code ICON} 的对应关系无公开
     * 依据，宁可不推也不推错。距离 / 剩余时间 {@code <= 0} 归一为 {@link NaviCastInfo#UNKNOWN}，
     * 不填 0 冒充「已到达」。
     */
    static NaviCastInfo toNaviCast(String nextRoad, int iconType, int segDist, int routeDist, int remainTime) {
        String road = nextRoad != null ? nextRoad : "";
        int turnId = iconType > 0 ? iconType : 0;
        long toNext = segDist > 0 ? segDist : NaviCastInfo.UNKNOWN;
        long toDest = routeDist > 0 ? routeDist : NaviCastInfo.UNKNOWN;
        long eta = remainTime > 0 ? remainTime : NaviCastInfo.UNKNOWN;
        int status = isIdlePacket(road, toDest, turnId)
                ? NaviCastInfo.STATUS_IDLE : NaviCastInfo.STATUS_NAVIGATING;
        return new NaviCastInfo(status, turnId, null, road, toNext, toDest, eta);
    }

    /** 空引导包：无下一路名 + 无到终点距离 + 无转向箭头，视为导航已结束。 */
    static boolean isIdlePacket(String nextRoad, long distToDest, int turnId) {
        boolean noRoad = nextRoad == null || nextRoad.isEmpty();
        return noRoad && distToDest <= 0 && turnId == 0;
    }

    /**
     * 高德车道数组 → {@link LaneCastInfo[]}：车道序号从 1 起，类型与状态原值透传不翻译。
     *
     * @return 无车道时返回 null（契约语义 = 清空车道）
     */
    static LaneCastInfo[] toLaneCast(int laneCount, int[] laneTypes, int[] laneStatus) {
        if (laneCount <= 0) {
            return null;
        }
        LaneCastInfo[] lanes = new LaneCastInfo[laneCount];
        for (int i = 0; i < laneCount; i++) {
            lanes[i] = new LaneCastInfo(i + 1, valueAt(laneTypes, i), valueAt(laneStatus, i));
        }
        return lanes;
    }

    /** 高德偶尔给短数组，缺位按 0 处理，不越界。 */
    private static int valueAt(int[] values, int index) {
        return values != null && index < values.length ? values[index] : 0;
    }
}
