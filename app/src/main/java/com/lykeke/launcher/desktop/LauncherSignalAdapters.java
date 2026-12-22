package com.lykeke.launcher.desktop;

import com.lykeke.launcher.amap.IAmapBridge;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

/**
 * 桌面侧的两条信号订阅（UI 层适配器）：高德广播 + 播放态。
 *
 * 而这两段匿名类本质上是一件事——「系统信号 → 桌面视图」的翻译，
 * 既不读配置也不落盘，搬出来不改变任何数据流。
 *
 * <p><b>为什么两个订阅合成一个类</b>：只把其中一个搬出去，桌面那边仍然要留
 * 「订阅 / 退订」两处对称代码与两个字段，省不了几行；两者又都是「信号进来 → 转给某个视图」，
 * 生命周期完全一致（{@code onCreate} 挂、{@code onDestroy} 摘），合成一个适配器后
 * 桌面只剩一对 {@link #subscribe()} / {@link #unsubscribe()}。
 *
 * <p><b>视图目标用最小接口表达</b>：本类不知道 {@link MapModeView} / {@link WallpaperModeView} /
 * {@link LauncherPages} 长什么样，只认下面两个小接口，因此单测可替换、
 * 将来桌面换视图也不用改这里。
 */
final class LauncherSignalAdapters {

    /** 高德广播的落点：地图磁贴 + 导航小窗 + 主题跟随。 */
    interface GuideTarget {

        /** 导航引导更新。 */
        void onGuide(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime);

        /** 车道线更新。 */
        void onDriveWay(int laneCount, int[] laneTypes, int[] laneStatus);

        /** 日夜档切换。@param dayNightMode -1 表示还没收到广播 */
        void onDayNight(int dayNightMode);
    }

    /** 播放态的落点：壁纸播放磁贴 + Dock 媒体格 + 内置音乐页。 */
    interface PlayingTarget {

        /** @param now 当前播放态，可为 null（没有正在播放的歌） */
        void onPlaying(NowPlaying now);
    }

    private final GuideTarget guideTarget;
    private final PlayingTarget playingTarget;

    private final IAmapBridge.GuideListener guideListener = new IAmapBridge.GuideListener() {
        @Override
        public void onGuideUpdate(String curRoad, String nextRoad, int iconType,
                                  int remainDist, int remainTime) {
            guideTarget.onGuide(curRoad, nextRoad, iconType, remainDist, remainTime);
        }

        @Override
        public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
            guideTarget.onDriveWay(laneCount, laneTypes, laneStatus);
        }

        @Override
        public void onDayNightModeChanged(int dayNightMode) {
            guideTarget.onDayNight(dayNightMode);
        }
    };

    private final PlayingListener.Callback playingCallback = new PlayingListener.Callback() {
        @Override
        public void onPlaying(NowPlaying now) {
            playingTarget.onPlaying(now);
        }
    };

    /**
     * @param guideTarget   高德广播落点，不可为 null
     * @param playingTarget 播放态落点，不可为 null
     */
    LauncherSignalAdapters(GuideTarget guideTarget, PlayingTarget playingTarget) {
        this.guideTarget = guideTarget;
        this.playingTarget = playingTarget;
    }

    /** 把高德监听挂到总线、把播放回调挂到通知监听桥。重复调用会重复登记，宿主只调一次。 */
    void subscribe(IAmapBridge amapBridge) {
        if (amapBridge != null) {
            amapBridge.registerGuideListener(guideListener);
        }
        PlayingListener.addCallback(playingCallback);
    }

    /** 与 {@link #subscribe(IAmapBridge)} 成对：从两条总线上摘掉自己。 */
    void unsubscribe(IAmapBridge amapBridge) {
        if (amapBridge != null) {
            amapBridge.unregisterGuideListener(guideListener);
        }
        PlayingListener.removeCallback(playingCallback);
    }
}
