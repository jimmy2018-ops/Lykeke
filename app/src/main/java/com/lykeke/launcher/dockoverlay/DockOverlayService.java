package com.lykeke.launcher.dockoverlay;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.HvacPanelManager;
import com.lykeke.launcher.data.GlobalActionBridge;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.desktop.DockAppSlots;
import com.lykeke.launcher.desktop.IDockAppSlots;
import com.lykeke.launcher.desktop.ILauncherManager;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.desktop.QuickActions;
import com.lykeke.launcher.data.AndroidForegroundProbe;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.MediaKeys;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 悬浮 Dock 栏的服务（UI 表现层）：只做接线，不做判断。
 *
 * <p><b>状态迁移全在 {@link DockOverlayController}</b>（纯 JVM 可测）：本类只把平台事件翻成
 * 四个入口——用户开关、本应用前台 / 后台、展开、收起；窗口动作落 {@link DockOverlayWindow}，
 * 定时器是本类的一个 {@code Handler}。本类<b>一行状态判断都不写</b>，否则改两处必然走样。
 *
 * <p><b>为什么用 Service 承载</b>：Dock 要盖在<b>别的应用</b>上，桌面退到后台时它自己的视图树
 * 已经不可见，只能靠一块独立窗口；窗口必须活过 Activity 的生命周期。
 * <b>它不是前台服务</b>：车机熄火即断电，常驻通知只会碍事；它的存亡完全由
 * 「用户开关 × 本应用是否在前台」决定，回到前台就摘窗。
 *
 * <p><b>什么时候起、什么时候停</b>：用户打开开关时 {@code startService}、关掉时
 * {@code stopService}；开关关着被系统拉起也立刻自杀（见 {@link #onCreate()}），不留空服务。
 *
 * <p><b>前台判定不用无障碍</b>：见 {@link DockOverlayForeground}——本应用自己就是桌面，
 * 数一下自家 Activity 起停就够了，零权限。
 *
 * <p><b>不落盘任何用户数据</b>：配置读写全走 {@link DockOverlaySettings}
 * （底层 {@code commit()} 同步写闪存）。播放信息只用来显示，不落盘、不外发。
 */
public class DockOverlayService extends Service {

    private static final String TAG = "DockOverlay";

    /** 时间行走的节拍：一分钟一次（只显示 HH:mm，秒级刷新纯属浪费老车机的电）。 */
    private static final long CLOCK_TICK_MS = 60_000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private DockOverlaySettings settings;

    /**
     *
     * <p>与 {@link #settings} 分开：那是 Dock 自己的开关与样式，这是隐藏名单，
     * 两者的默认值与生命周期都不一样（Dock 关着时名单也该保留）。
     */
    private DockHideSettings hideSettings;

    /** #39 的节拍驱动器：问探测器、折算、喂状态机。null 表示本功能没启用。 */
    private ForegroundHideTicker hideTicker;

    /**
     *
     * <p>它与 {@link #hideTicker} 是<b>两条互斥的路</b>：全局隐藏生效时系统自己判前台，
     * 本类一次探测都不跑；写不进去（没有 {@code WRITE_SECURE_SETTINGS}）才回退到探测节拍。
     */
    private NavImmersiveWiring navWiring;

    /** 本应用此刻是否有 Activity 在前台（最近的 {@code foregroundListener} 回调值）。 */
    private boolean selfForeground;

    private IDockAppSlots slots;
    private ILauncherManager launcher;
    private DockOverlayController controller;
    private DockOverlayWindow window;

    /** 当前挂着的自动收回任务；与 {@link #cancelAutoCollapse()} 成对，保证同时只有一个。 */
    private Runnable pendingAutoCollapse;

    /** 最近一次读到的应用槽位快照；点击时按下标回查。 */
    private List<AppItem> slotSnapshot = new ArrayList<AppItem>();

    /** 前台节拍接收方：桌面回前台就摘窗，退到后台就挂窗。 */
    private final DockOverlayForeground.Listener foregroundListener =
            new DockOverlayForeground.Listener() {
                @Override
                public void onSelfForegroundChanged(boolean selfForeground) {
                    DockOverlayService.this.selfForeground = selfForeground;
                    if (controller != null) {
                        controller.setSelfForeground(selfForeground);
                    }
                    // 自己回到前台时 Dock 已经被第二条熔断挡住，#39 的隐藏标记要复位，
                    // 否则下次退到后台会带着上一轮的 true 回来、一上来就先藏一下
                    if (selfForeground && controller != null && hideTicker != null) {
                        hideTicker.tick(true);
                        controller.setHiddenByPackage(false);
                    }
                }
            };

    /** #39 的节拍：每 {@link ForegroundHideTicker#TICK_MS} 问一次前台是谁。 */
    private final Runnable hideTick = new Runnable() {
        @Override
        public void run() {
            // 续命由「还要不要判」决定：关掉 / 改走全局隐藏之后这一拍就停表。
            // 无条件 postDelayed 会让 removeCallbacks 被紧接着的下一次 post 覆盖，
            if (applyPackageHide()) {
                mainHandler.postDelayed(this, ForegroundHideTicker.TICK_MS);
            }
        }
    };

    /** 应用槽位变化：展开态内容跟着换。 */
    private final IDockAppSlots.Listener slotsListener = new IDockAppSlots.Listener() {
        @Override
        public void onSlotsChanged(List<AppItem> updated) {
            slotSnapshot = updated != null ? updated : new ArrayList<AppItem>();
            renderContent();
        }
    };

    /** 播放态变化：展开态右侧那一行跟着换。 */
    private final PlayingListener.Callback playingListener = new PlayingListener.Callback() {
        @Override
        public void onPlaying(NowPlaying now) {
            renderContent();
        }
    };

    /** 一分钟一次的时钟节拍：只更新时间行。 */
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            renderClock();
            mainHandler.postDelayed(this, CLOCK_TICK_MS);
        }
    };

    /** 窗口回调：三个动作全部转发给控制器，本类不自己判断该展开还是该收起。 */
    private final DockOverlayWindow.Host windowHost = new DockOverlayWindow.Host() {
        @Override
        public void onExpandRequest() {
            if (controller != null && controller.expand()) {
                renderContent();
            }
        }

        @Override
        public void onAppSlotActivate(int index) {
            launchSlot(index);
        }

        /**
         * 点了车控读数段 → 打开<b>既有</b>空调面板（{@link HvacPanelManager#toggle(Context)}，
         * 与桌面底栏空调快控段的长按同一个入口）。
         *
         * <p>不在这里 new 面板、不改面板行为：面板的窗口、自动消失、日夜主题
         * 全在 {@link HvacPanelManager} 一处实现。
         */
        @Override
        public void onClimateActivate() {
            HvacPanelManager.toggle(DockOverlayService.this);
        }

        /** 播放控制三键 → 既有 {@link MediaKeys}，随后重置自动收回倒计时。 */
        @Override
        public void onMediaAction(int action) {
            performMediaAction(action);
        }

        @Override
        public void onInteraction() {
            if (controller != null) {
                controller.onInteraction();
            }
        }

        /**
         * 长按收起态横条：回桌面（派单 #345 A组）。
         *
         * <p>优先走 {@link GlobalActionBridge#deliver(int)}（无障碍 HOME 全局动作，
         * 任何应用在前台都有效）；无障碍未授权时退到
         * {@link QuickActions#goHome(Context)}（HOME Intent，本应用为默认桌面时才可靠）。
         * 两条路都不通时只记日志，不 Toast、不弹设置页——悬浮窗是 Service 场景，
         * 弹界面打断当前应用，属于超范围行为；兜底由悬浮球那边已有的完整链路承担。
         */
        @Override
        public void onHomeRequested() {
            performHomeAction();
        }
    };

    /** 定时器实现：展开态无操作到时收回。 */
    private final DockOverlayController.Scheduler handlerScheduler =
            new DockOverlayController.Scheduler() {
                @Override
                public void postDelayed(long delayMs, Runnable task) {
                    cancelAutoCollapse();
                    pendingAutoCollapse = task;
                    mainHandler.postDelayed(task, delayMs);
                }

                @Override
                public void cancel() {
                    cancelAutoCollapse();
                }
            };

    // ---------------- 静态入口（设置页 / 磁贴 / 桌面共用） ----------------

    /**
     * 按落盘的开关启停本服务；重复调用安全。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    public static void sync(Context context) {
        if (context == null) {
            return;
        }
        boolean wanted = isEnabled(context);
        Intent intent = new Intent(context, DockOverlayService.class);
        try {
            if (wanted) {
                context.startService(intent);
            } else {
                context.stopService(intent);
            }
        } catch (RuntimeException e) {
            AppLog.w(TAG, "sync failed: " + e.getClass().getSimpleName());
        }
    }

    /**
     * 用户开关：先落盘再启停（熄火断电时「用户关掉了」这件事不能丢）。
     *
     * @param context 任意 Context；null 时什么都不做
     * @param enabled true 表示以后都要这条 Dock
     */
    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        ISettingsStore store = SettingsStores.get(context);
        new DockOverlaySettings(store).setEnabled(enabled);
        sync(context);
    }

    /** 用户是否开着这条 Dock（落盘的开关值）。 */
    public static boolean isEnabled(Context context) {
        if (context == null) {
            return DockOverlaySettings.DEFAULT_ENABLED;
        }
        return new DockOverlaySettings(SettingsStores.get(context)).isEnabled();
    }

    /** 窗口此刻是否真在屏上（冒烟与降级判定用）。 */
    public static boolean isShowing() {
        DockOverlayService service = instance;
        return service != null && service.controller != null && service.controller.isAttached();
    }

    /**
     * 本机现在有没有「显示在其他应用上层」的授权。
     *
     * <p>设置页要据此写一句「横条显示不出来」，避免用户开了开关却等不到横条。
     * 判定口径与 {@code floatball/FloatBallService} 完全一致（API 23+ 才要单独放行）。
     *
     * @param context 任意 Context；null 时按「没授权」处理
     */
    public static boolean hasOverlayPermission(Context context) {
        // 走 OverlayPermission：API 23 的方法引用关在独立类里，API 19 的 Dalvik
        return OverlayPermission.canDrawOverlays(context);
    }

    /** 当前在屏实例；只给 {@link #isShowing()} 用，不在别处扩散。 */
    private static volatile DockOverlayService instance;

    // ---------------- 生命周期 ----------------

    @Override
    public void onCreate() {
        super.onCreate();
        settings = new DockOverlaySettings(SettingsStores.get(this));
        if (!settings.isEnabled()) {
            // 开关关着被系统拉起：先还账再退出。盘上那笔 pending 若不还，
            // 就再没人认领它——导航栏会留在我们写过的状态里。
            NavImmersiveWiring.restoreOnProcessStart(this);
            StatusBarImmersiveWiring.sync(this);
            stopSelf();             // 立刻退出，不留空服务、不加窗
            return;
        }
        if (!hasOverlayPermission(this)) {
            AppLog.w(TAG, "no overlay permission, dock overlay disabled");
            NavImmersiveWiring.restoreOnProcessStart(this);
            StatusBarImmersiveWiring.sync(this);
            stopSelf();
            return;
        }
        instance = this;
        slots = DockAppSlots.getInstance(this);
        launcher = LauncherManager.getInstance(this);
        // 底样式与日夜档由窗口在每次挂窗 / 重画时现读落盘值，本类不在这里预置一份缓存：
        window = new DockOverlayWindow(this, (WindowManager) getSystemService(WINDOW_SERVICE),
                settings, ClimateModel.getInstance(this), windowHost);
        controller = new DockOverlayController(window, handlerScheduler,
                settings.autoCollapseMs());
        slots.addListener(slotsListener);       // 注册即回调一次，slotSnapshot 在这里就有值
        PlayingListener.addCallback(playingListener);
        DockOverlayForeground.install(this);
        // 注册即回调一次当前前台态，所以必须先挂监听、再置「用户开着」：
        // 反过来的话会先按「不在前台」挂一次窗，若此刻桌面正在前台就白挂一次、还闪一下。
        DockOverlayForeground.addListener(foregroundListener);
        controller.setEnabled(true);
        wirePackageHide();
        renderClock();
        mainHandler.postDelayed(clockTick, CLOCK_TICK_MS);
    }

    /**
     *
     * <p><b>只在需要时起节拍</b>：功能关着或名单为空时一次都不跑
     * （{@link ForegroundHideTicker#shouldTick}）。这条对老车机最实在——
     * 用户没配过名单的话，本功能对一个字节的 CPU 都不该占用。
     *
     * <p>探测器是<b>全工程唯一</b>那一份（{@code data/AndroidForegroundProbe}）：
     * 返回球那边用的是同一个实现，两处不会各说各话。
     */
    private void wirePackageHide() {
        hideSettings = new DockHideSettings(SettingsStores.get(this));
        hideTicker = new ForegroundHideTicker(new AndroidForegroundProbe(this), hideSettings);
        boolean wanted = ForegroundHideTicker.shouldTick(hideSettings.isEnabled(),
                !hideSettings.hiddenPackages().isEmpty());
        // 名单非空时按包名白名单写（immersive.navigation=a,b），交给系统去做「哪个应用算前台」。
        navWiring = new NavImmersiveWiring(this, hideSettings.hiddenPackages());
        if (navWiring.attach(wanted)) {
            return;                 // 全局隐藏生效：不起探测节拍，也不藏自己的 Dock
        }
        if (wanted) {
            mainHandler.post(hideTick);
        }
    }

    /**
     * 跑一拍并喂给状态机。
     *
     * <p><b>每拍都重读开关与名单</b>：设置页刚改完名单，活服务不用重启就该跟上。
     * 代价是一次布尔读取 + 一次短字符串解析，两秒一次可以忽略。
     */
    private boolean applyPackageHide() {
        if (controller == null || hideTicker == null || hideSettings == null) {
            return false;
        }
        if (navWiring != null && navWiring.isGlobalHideActive()) {
            // 全局隐藏在生效：系统自己判前台，本类不许再拿「自己猜的结果」去藏 Dock，
            controller.setHiddenByPackage(false);
            return false;
        }
        if (!ForegroundHideTicker.shouldTick(hideSettings.isEnabled(),
                !hideSettings.hiddenPackages().isEmpty())) {
            // 用户刚关掉 / 刚清空名单：这一拍就把隐藏标记撤掉，Dock 立刻回来
            controller.setHiddenByPackage(false);
            return false;
        }
        controller.setHiddenByPackage(hideTicker.tick(selfForeground));
        return true;
    }

    /**
     * 用户刚在设置页改了「按应用隐藏」：让活服务当场重新接线。
     *
     * <p><b>为什么必须有这个入口</b>：全局隐藏生效时服务<b>不起节拍</b>（那是设计），
     * 于是「用户关掉隐藏」这件事没有任何人会发现——{@code policy_control} 会一直留到服务销毁。
     * 那正是本项目最不能出的故障。所以设置页改完必须推一次，由服务当场
     * {@code detach}（还回原值）再按新状态重新接线。
     *
     * <p>服务没在跑时什么都不用做：那种情况下盘上不会有我们的改动
     * （没有服务就不会写；真写了的话进程启动时的补账会还回去）。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    public static void refreshPackageHide(Context context) {
        DockOverlayService service = instance;
        if (service == null) {
            NavImmersiveWiring.restoreOnProcessStart(context);
            return;
        }
        service.rewirePackageHide();
    }

    /**
     * 重新接线：先把上一轮写进去的值还回去，再按当前开关与名单重新决定走哪条路。
     *
     * <p><b>顺序不能反</b>：先 detach 才能拿到干净的原值。反过来的话，
     * 新一次快照会把「我们自己写的值」当成原值记下来，恢复时就永远回不到用户原来的样子。
     */
    private void rewirePackageHide() {
        mainHandler.removeCallbacks(hideTick);
        if (navWiring != null) {
            navWiring.detach();
            navWiring = null;
        }
        if (controller != null) {
            controller.setHiddenByPackage(false);
        }
        wirePackageHide();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 已在屏就不再挂第二个窗口；被系统杀掉后不自动重启（熄火即断电，重启时机由前台事件给）
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        pendingAutoCollapse = null;
        // 后面的每一步都可能抛，而导航栏不能因此留在一个我们写过的状态里。
        if (navWiring != null) {
            navWiring.detach();
            navWiring = null;
        }
        // Dock 与状态栏是两个独立开关，这里的职责是「把上一次的账平掉」，
        // 至于要不要按用户的开关重新武装，由那个开关自己的值决定——
        // 无条件摘掉会让「用户只关了 Dock」连带把状态栏功能静默关掉。
        StatusBarImmersiveWiring.sync(this);
        DockOverlayForeground.removeListener(foregroundListener);
        PlayingListener.removeCallback(playingListener);
        if (slots != null) {
            slots.removeListener(slotsListener);
        }
        if (controller != null) {
            controller.release();
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- 打开应用 ----------------

    /**
     * 打开第几格应用：<b>唯一出口是既有 {@code LauncherManager#launchApp}</b>。
     *
     * <p>本包零 {@code startActivity}——路由、最近任务记录、未安装兜底全在那一处，
     * 这里再写一遍等于把规则分叉。
     *
     * @param index 槽位下标；越界与空表都静默忽略
     * @return 是否成功发起
     */
    boolean launchSlot(int index) {
        if (launcher == null || index < 0 || index >= slotSnapshot.size()) {
            return false;
        }
        AppItem item = slotSnapshot.get(index);
        if (item == null || item.getPackageName() == null) {
            return false;
        }
        // 内容只打一条：失败时是「点了没反应」的唯一线索，成功时说明路由确实发出去了。
        // 不写包名与歌名之外的任何字段，也不写任何用户身份信息。
        boolean ok = launcher.launchApp(this, item.getPackageName(), item.getActivityName());
        AppLog.w(TAG, "launch slot " + index + (ok ? " ok" : " failed"));
        return ok;
    }

    // ---------------- 内容刷新 ----------------

    /** 展开态内容全刷：应用槽位 + 时间 + 当前播放。 */
    private void renderContent() {
        if (window == null) {
            return;
        }
        window.bindContent(slotSnapshot, new Date(), mediaState());
    }

    /** 只刷时间行（每分钟一次，不碰槽位与播放）。 */
    private void renderClock() {
        if (window != null) {
            window.bindContent(null, new Date(), null);
        }
    }

    /**
     * 当前播放状态：数据来源是既有的 {@link PlayingListener#current()}，不新增第二份通知监听。
     *
     * <p>拼字与「有没有曲目」「在不在播」全部由业务层 {@link DockOverlayMediaState} 一次算完，
     * 本类只把结果交给窗口——界面那边因此不会再出现「文字有、键没有」这种半截状态。
     */
    private static DockOverlayMediaState mediaState() {
        return DockOverlayMediaState.of(PlayingListener.current());
    }

    /**
     * 执行一个播放控制动作：只调用既有 {@link MediaKeys}，随后重置自动收回倒计时。
     *
     * <p><b>不新写广播</b>：上一首 / 播放暂停 / 下一首的键码、DOWN/UP 成对发送、
     * 异常降级全在 {@code domain/MediaKeys} 一处；本包再写一遍就是两份规则各说各话。
     *
     * <p><b>动作后复位倒计时</b>（派单 B1 第 6 条）：点完键还有 5 秒才收回，
     * 否则第一下点完、第二下就够不着了。
     *
     * @param action 三键之一；越界静默忽略
     * @return 是否真的发出了一个媒体键
     */
    boolean performMediaAction(int action) {
        switch (action) {
            case DockOverlayMediaControls.ACTION_PREVIOUS:
                MediaKeys.previous(this);
                break;
            case DockOverlayMediaControls.ACTION_PLAY_PAUSE:
                MediaKeys.playPause(this);
                break;
            case DockOverlayMediaControls.ACTION_NEXT:
                MediaKeys.next(this);
                break;
            default:
                return false;
        }
        // 已发出动作，记录交互
        if (controller != null) {
            controller.onInteraction();
        }
        return true;
    }

    /** 撤掉还挂着的自动收回任务；没有时是空操作。 */
    private void cancelAutoCollapse() {
        if (pendingAutoCollapse != null) {
            mainHandler.removeCallbacks(pendingAutoCollapse);
            pendingAutoCollapse = null;
        }
    }

    /**
     * 执行回桌面动作（派单 #345 A组）。
     *
     * <p>先收起 Dock（让 HOME 动作落到 Dock 下面的应用上），再延一帧发 HOME。
     * 两条路径：无障碍全局动作（任意前台应用皆有效）/ HOME Intent（本应用为默认桌面时有效）。
     */
    private void performHomeAction() {
        // 先收起展开态，别让 Dock 遮住 HOME 切换动画
        if (controller != null) {
            controller.collapse();
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (GlobalActionBridge.isAvailable()) {
                    GlobalActionBridge.deliver(GlobalActionBridge.ACTION_HOME);
                    return;
                }
                QuickActions.goHome(DockOverlayService.this);
            }
        });
    }
}
