package com.lykeke.launcher.pip;

import com.lykeke.launcher.amap.IAmapBridge;

/**
 * 导航状态订阅器（domain 层）：把 {@link IAmapBridge} 的引导广播翻译成
 * 「导航开始 / 更新 / 结束」三种事件，驱动悬浮小窗显隐与内容刷新。
 *
 * <p><b>结束判定</b>：高德协议只在导航中发引导广播，没有独立的「导航结束」包，
 * 因此有两条兜底——①收到一条无引导信息的更新（路名空 / 距离 0 / 图标 0）立即判结束；
 * ②超过 {@link #DEFAULT_STALE_MS} 没有新引导信息，由宿主定时调用 {@link #tick(long)}
 * 判结束。两条都不轮询系统服务。
 *
 * <p><b>分层</b>：只依赖 {@link IAmapBridge}，不碰 View、不落盘、不发网络请求、不 import
 * {@code android.os.Build}。时钟经 {@link Clock} 注入，单测可把「超时」变成确定事件。
 */
public final class NavBridgeSubscriber implements IAmapBridge.GuideListener {

    /** 默认超时：20 秒没有新引导信息即判定导航结束（高德正常约 1 秒一包）。 */
    public static final long DEFAULT_STALE_MS = 20_000L;

    /** 时钟出口，单测注入假时钟。 */
    public interface Clock {
        long nowMs();
    }

    /** 小窗显隐出口。 */
    public interface Callback {
        void onNavStarted(NavState state);

        void onNavUpdated(NavState state);

        void onNavStopped();
    }

    /** 导航状态快照（不可变，字段全 final）。 */
    public static final class NavState {
        public final boolean navigating;
        public final String curRoad;
        public final String nextRoad;
        public final int iconType;
        public final int remainDist;
        public final int remainTime;

        NavState(boolean navigating, String curRoad, String nextRoad,
                 int iconType, int remainDist, int remainTime) {
            this.navigating = navigating;
            this.curRoad = curRoad != null ? curRoad : "";
            this.nextRoad = nextRoad != null ? nextRoad : "";
            this.iconType = iconType;
            this.remainDist = remainDist;
            this.remainTime = remainTime;
        }

        static NavState idle() {
            return new NavState(false, "", "", 0, 0, 0);
        }
    }

    private final IAmapBridge bridge;
    private final Clock clock;
    private final long staleMs;

    private Callback callback;
    private boolean attached;
    private boolean navigating;
    private NavState current = NavState.idle();
    private long lastUpdateMs;

    public NavBridgeSubscriber(IAmapBridge bridge) {
        this(bridge, null, DEFAULT_STALE_MS);
    }

    public NavBridgeSubscriber(IAmapBridge bridge, Clock clock, long staleMs) {
        this.bridge = bridge;
        this.clock = clock != null ? clock : defaultClock();
        this.staleMs = staleMs > 0 ? staleMs : DEFAULT_STALE_MS;
    }

    private static Clock defaultClock() {
        return new Clock() {
            @Override
            public long nowMs() {
                return System.currentTimeMillis();
            }
        };
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    /** 注册到高德总线；重复调用安全（不会拿到两份广播）。 */
    public void attach() {
        if (attached || bridge == null) {
            return;
        }
        bridge.registerGuideListener(this);
        attached = true;
    }

    /** 注销；重复调用安全。 */
    public void detach() {
        if (!attached || bridge == null) {
            return;
        }
        bridge.unregisterGuideListener(this);
        attached = false;
    }

    public boolean isNavigating() {
        return navigating;
    }

    public NavState currentState() {
        return current;
    }

    @Override
    public void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {
        lastUpdateMs = clock.nowMs();
        boolean active = isNavigating(nextRoad, iconType, remainDist);
        current = new NavState(active, curRoad, nextRoad, iconType, remainDist, remainTime);
        if (!active) {
            stopIfNavigating();
            return;
        }
        if (!navigating) {
            navigating = true;
            if (callback != null) {
                callback.onNavStarted(current);
            }
        } else if (callback != null) {
            callback.onNavUpdated(current);
        }
    }

    @Override
    public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
        // 小窗只显示下一转弯 / 距离 / 路名，车道线由桌面导航卡承担，这里不重复渲染
    }

    @Override
    public void onDayNightModeChanged(int dayNightMode) {
        // 小窗是独立深色浮层，日夜间都可读，不跟随高德日夜档重绘
    }

    /**
     * 兜底超时检查，由宿主定时调用。
     *
     * @return true 表示本次调用判定导航结束
     */
    public boolean tick(long nowMs) {
        if (!navigating) {
            return false;
        }
        if (nowMs - lastUpdateMs < staleMs) {
            return false;
        }
        navigating = false;
        current = NavState.idle();
        if (callback != null) {
            callback.onNavStopped();
        }
        return true;
    }

    /** 导航是否在进行：转向图标 / 剩余距离 / 下一路名 任一有效即为是。 */
    public static boolean isNavigating(String nextRoad, int iconType, int remainDist) {
        if (iconType > 0 || remainDist > 0) {
            return true;
        }
        return nextRoad != null && !nextRoad.isEmpty();
    }

    private void stopIfNavigating() {
        if (!navigating) {
            return;
        }
        navigating = false;
        if (callback != null) {
            callback.onNavStopped();
        }
    }
}
