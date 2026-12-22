package com.lykeke.launcher.desktop;

import android.app.Activity;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.music.LyricStageMode;
import com.lykeke.launcher.music.LyricStageView;
import com.lykeke.launcher.music.LyricWindowListener;

/**
 *
 * <p><b>为什么单独成类</b>：舞台要接四条线（挂载、展开、收起、取词窗口），加一次日夜档
 * 转发就要改一处，是典型的增长点；而桌面的行数预算已被单文件上限占满。抽出后宿主只剩
 * 「一行装配、一行引用」。
 *
 * <p><b>卡片配线由 {@link WallpaperModeView} 统一转发</b>：音乐卡是它的子视图、实例由它持有，
 * 宿主再 {@code findViewById} 等于在宿主里复制一遍「谁持有谁」的事实。
 *
 * <p><b>五行窗口不新增取词器</b>：歌词由音乐卡已持有的 {@code DesktopLyricController} 取，
 * 舞台只是同一 tick 上的第二个订阅者（{@link LyricWindowListener}）。
 *
 * 读落盘值 → 告诉取词器用几行 → 舞台按拿到的行数自适应。舞台本身不读盘
 * （它原先就写着「不落盘、不读配置」，那条约束不变）。
 *
 * <p><b>为什么形态不碰索引</b>：当前行每次 tick 由播放位置现算，形态只决定「以它为中心
 * 取几行」。切换时既不清空歌词、也不重启时钟，所以不会跳行。
 */
final class LyricStageHost {

    /** 挂载舞台的容器（壁纸模式根容器，舞台是它的最后一层）。 */
    private final WallpaperModeView container;

    /** 舞台本体；{@link #release()} 之后为 null。 */
    private LyricStageView stage;

    /** 形态的落盘口；{@link #release()} 之后保留（只是不再有人问它）。 */
    private LyricStageMode.Store mode;

    /**
     * 取词器（半径切换要告诉它）。由容器转交，可重复设置。
     *
     * <p>用 {@link WallpaperModeView} 的既有转发而不是自己 new 一个：
     * 全工程只能有一个取词器，建第二个就会出现两份歌词各走各的。
     */
    private LyricStageHost(WallpaperModeView container) {
        this.container = container;
    }

    /**
     * 建舞台并接满四条线。
     *
     * @param activity  宿主页面（舞台的 Context）；为 null 时返回空壳，后续调用全是安全空操作
     * @param container 壁纸模式视图，不可为 null
     * @return 宿主持有的接线对象，销毁时调 {@link #release()}
     */
    static LyricStageHost attach(Activity activity, WallpaperModeView container) {
        LyricStageHost host = new LyricStageHost(container);
        if (activity == null || container == null) {
            return host;
        }
        host.mode = LyricStageMode.real(SettingsStores.get(activity));
        host.stage = new LyricStageView(activity);
        container.attachLyricStage(host.stage);
        container.setOnLyricStageRequested(v -> container.showLyricStage());
        container.setLyricWindowListener(host.stage);
        host.stage.setOnStageClickListener(v -> host.hide());
        host.stage.setOnModeToggleListener(v -> host.toggleCompact());
        host.applyMode();
        return host;
    }

    /** 舞台是否正在显示（BACK 策略据此决定先收舞台而不是退桌面）。 */
    boolean isShowing() {
        return container != null && container.isLyricStageShowing();
    }

    /** 当前是否紧凑态。 */
    boolean isCompact() {
        return mode != null && mode.isCompact();
    }

    /**
     * 切换紧凑 / 展开并落盘（舞台上的形态按钮、方向键确认都走这里）。
     *
     * <p>落盘失败时界面不变：界面显示的形态必须等于盘上的形态，否则下次开机
     * 车主会发现「我设的紧凑态自己变回展开了」。
     *
     * @return true 表示形态真的变了且已落盘
     */
    boolean toggleCompact() {
        if (mode == null) {
            return false;
        }
        boolean target = LyricStageMode.toggle(mode.isCompact());
        if (!mode.setCompact(target) || mode.isCompact() != target) {
            return false;
        }
        applyMode();
        return true;
    }

    /** 把落盘的形态告诉取词器（只改取几行，不动任何索引）。 */
    private void applyMode() {
        if (stage == null || mode == null) {
            return;
        }
        boolean compact = mode.isCompact();
        stage.setCompact(compact);
        container.setLyricWindowRadius(LyricStageMode.radiusOf(compact));
    }

    /** 收起舞台并把焦点还给桌面，避免焦点停在已经 GONE 的舞台上。 */
    void hide() {
        if (container == null) {
            return;
        }
        container.hideLyricStage();
        container.requestInitialFocus();
    }

    /**
     * 摘掉舞台的窗口回调：取词器可能还活着（音乐卡在手），
     * 不摘就等于让曲子继续往一个已经销毁的视图里写文字。可重复调用。
     */
    void release() {
        if (container != null) {
            container.setLyricWindowListener(null);
        }
        if (stage != null) {
            stage.setOnStageClickListener(null);
            stage.setOnModeToggleListener(null);
            stage = null;
        }
    }
}
