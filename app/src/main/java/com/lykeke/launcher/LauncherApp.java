package com.lykeke.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.multidex.MultiDexApplication;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.composition.ambient.AmbientSessionProviderFactory;
import com.lykeke.launcher.data.CarClimateBridge;
import com.lykeke.launcher.data.CompositeClimateSignalSource;
import com.lykeke.launcher.data.EcarxClimateSignalSource;
import com.lykeke.launcher.data.FactoryResetRunner;
import com.lykeke.launcher.data.PlatformProbeImpl;
import com.lykeke.launcher.dockoverlay.DockOverlayForeground;
import com.lykeke.launcher.dockoverlay.DockOverlayService;
import com.lykeke.launcher.dockoverlay.NavImmersiveWiring;
import com.lykeke.launcher.dockoverlay.StatusBarImmersiveWiring;
import com.lykeke.launcher.pip.FlyScreenService;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.CarModelSettings;
import com.lykeke.launcher.domain.ColorPickerSettings;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.ambient.IAmbientSessionProvider;
import com.lykeke.launcher.keepalive.KeepAliveController;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.log.CrashHandler;
import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.safety.SafeMode;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemePaletteStore;
import com.lykeke.launcher.update.UpdateManager;

/**
 * 进程入口：只做老车机启动路径上必须同步完成的两件事。
 *
 * <p>按 docs/ARCHITECTURE.md 第 4 节，{@code onCreate} 里禁止网络请求、扫盘、蓝牙扫描。
 * 这里只：
 * <ol>
 *   <li>{@link AppLog#init} 挂日志通道与崩溃处理器——只建对象，不解析目录、不打开文件，
 *       所以不占冷启动；真正的目录创建与写盘在第一次有日志时的后台线程。</li>
 *   <li>{@link MotionGate#attach} 读一次系统「动画时长缩放」并挂上设置监听——
 *       一次设置读取，远轻于任何业务初始化，却是所有动效降级的唯一依据。</li>
 *   <li>注册前后台监听，应用退到后台时把日志刷完（车机熄火就是断电，拿不到 onDestroy）。</li>
 * </ol>
 *
 * <p>保活编排也在这里发起，但<b>扔到后台线程</b>执行：它要 commit 一次开关状态、
 * 挂两个闹钟、拉起常驻服务，虽然都不重，但同步做会压在冷启动路径上。
 * 扔进后台线程既满足「进程启动时就启动保活」，又不破坏第 4 节「onCreate 只做
 * StorageRepository 初始化 + 日志开关」的极简启动红线。
 *
 * <p>其余单例（StorageRepository、CapabilityGate、各 Controller）仍由使用方懒加载，
 * 不在这里预热——首屏用不到的就不该在启动路径上。
 *
 * <p>继承 {@link MultiDexApplication}：minSdk 19 的 Dalvik 需要它来装下多 dex，
 * 换成本类后 multidex 的安装逻辑照旧，不会退化。
 */
public class LauncherApp extends MultiDexApplication {

    private static final String TAG = "LauncherApp";

    /**
     *
     * <p><b>为什么要在 Application 上留一份</b>：{@code initCapabilityGate()} 已经把这份探测
     * 算好注入能力门了，但「车型设置」页要把「本机探到了什么」写给用户看，而
     * {@link CapabilityGate} 没有读出探针的接口（也不该有——能力门只回答能不能用）。
     * 与其让 UI 再 {@code create()} 一遍（那会重跑一遍反射与包查询，老车机上不轻），
     * 不如在注入时把同一个实例记在这里。只读、只增一个引用，零额外探测。
     */
    private static volatile IPlatformProbe platformProbe;

    private static volatile IAmbientSessionProvider ambientSessionProvider;

    /**
     *
     * <p><b>为什么不在这里判「进不进安全模式」</b>：崩溃路径上只做一件事——
     * 把计数加一（一次同步 {@code commit}）。判定放在下次进程启动时做，那时读盘
     * 早已稳定，也才有「本轮要不要拉服务」这个具体动作可拦。
     *
     * <p><b>绝不抛</b>：崩溃路径上再抛异常会盖掉原现场；{@code CrashHandler}
     * 那侧虽然兜了，这里也不主动制造风险。
     */
    private final CrashHandler.Observer crashObserver = new CrashHandler.Observer() {
        @Override
        public void onCrash(Thread thread, Throwable error) {
            try {
                SafeMode.getInstance(LauncherApp.this)
                        .gate().onCrash(System.currentTimeMillis());
            } catch (RuntimeException ignored) {
                // 计数没记上只是下次判不出死循环，绝不因此再崩一次
            }
        }
    };

    /**
     * 本进程的平台探测结果（只读）。
     *
     * @return 探测结果；尚未注入（或注入失败）时返回 null，调用方须按「无结果」处理
     */
    public static IPlatformProbe platformProbe() {
        return platformProbe;
    }

    /**
     *
     * <p>首次访问时仅持 applicationContext 构造 provider 及其惰性执行资源；
     * 不在 {@link #onCreate()} 预热、不读偏好存储、不启动氛围灯后台 worker。
     *
     * @param context 任意 Context；null 时返回 null
     * @return 进程级 {@link IAmbientSessionProvider} 实例
     */
    public static IAmbientSessionProvider ambientSessionProvider(Context context) {
        IAmbientSessionProvider existing = ambientSessionProvider;
        if (existing != null) {
            return existing;
        }
        if (context == null) {
            return null;
        }
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }
        synchronized (LauncherApp.class) {
            if (ambientSessionProvider == null) {
                ambientSessionProvider =
                        AmbientSessionProviderFactory.createForApplication(appContext);
            }
            return ambientSessionProvider;
        }
    }

    /** 实例侧懒 getter，供持 Application 引用的调用方使用。 */
    public IAmbientSessionProvider getAmbientSessionProvider() {
        return ambientSessionProvider(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        AppLog.init(this, crashObserver);
        MotionGate.attach(this);
        initCapabilityGate();
        restoreThemePalette();
        installCarModelTier();
        wireClimateSignalSource();
        registerActivityLifecycleCallbacks(new ForegroundTracker());
        // 不初始化任何窗口、不读盘、不启服务——真正的加窗发生在用户开了开关之后。
        DockOverlayForeground.install(this);
        syncDockOverlayLater();
        syncFlyScreenLater();
        autoCheckUpdateLater();
        warmupLocalMusicLater();
        startKeepAliveUnlessSafe();
        finishFactoryResetLater();
    }

    /**
     *
     * <p><b>修的是什么</b>：扫描此前只在「打开曲库页」时才触发，于是用户点进曲库
     * 看到的是空列表——不是扫不出来（MediaStore 里明明有歌），是<b>还没扫</b>。
     *
     * <p><b>为什么这一行敢放在 {@code onCreate} 里</b>：它只排一个延迟任务
     * （{@code postDelayed} 1500ms），主线程上就是往消息队列塞一条，不扫盘、不建播放内核、
     * 不开线程。扫盘在延迟到期后由 {@code LocalMusicWarmup} 自己起的低优先级线程完成，
     * 那时首帧早已画完。冷启动红线（{@code docs/ARCHITECTURE.md} §4）照旧成立。
     *
     * <p><b>失败一律吞掉</b>：预热不成只是这次没提前扫，用户打开曲库页仍会自己扫一遍。
     */
    private void warmupLocalMusicLater() {
        try {
            com.lykeke.launcher.music.LocalMusicWarmup.schedule(this);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "曲库预热排期失败: " + e.getClass().getSimpleName());
        }
    }

    /**
     *
     * <p><b>为什么必须在启动路径上、且必须早于各单例读盘</b>：重置是「写标记 → 逐键删 → 清标记」
     * 三步，车机熄火即断电，中间断电就会留下一半新一半旧的状态。补完的时机只能在这里——
     * 各业务单例都是首屏用到时才读盘的，读到一个删了一半的配置就是「我的设置怎么乱了一半」。
     *
     * <p><b>为什么扔到消息队列头部而不是同步做</b>：正常情况下（没有未完成的重置）这一步
     * 只是一次布尔读取，但它仍然要碰一次盘，同步做会压在冷启动路径上。
     * {@code postAtFrontOfQueue} 保证它在首屏各页面读配置之前跑完，又不占 {@code onCreate}。
     *
     * <p><b>失败一律吞掉</b>：补不完只是「下次再补」，绝不能把进程启动拖垮。
     */
    private void finishFactoryResetLater() {
        new Handler(Looper.getMainLooper()).postAtFrontOfQueue(new Runnable() {
            @Override
            public void run() {
                try {
                    FactoryResetRunner.create(LauncherApp.this).finishPending();
                } catch (RuntimeException e) {
                    AppLog.w(TAG, "未完成的恢复出厂补清失败: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    /**
     *
     * <p><b>为什么必须在首帧之前</b>：色板决定强调色，而强调色是焦点框、进度、图标的颜色。
     * 如果等设置页或桌面去「顺便」读一次，首帧就会先亮成出厂绿再跳成用户选的色——
     * 在车机上这是每次上车都要看一眼的闪烁。
     *
     * <p><b>成本</b>：一次 {@code SharedPreferences} 整数读取 + 一次三色换算，
     * 不解析文件、不起线程，远轻于任何业务初始化。
     *
     * <p><b>失败一律吞掉</b>：读不到或算不出来就保持出厂档，绝不能让主题色把进程启动拖垮。
     */
    private void restoreThemePalette() {
        try {
            int index = ThemePaletteStore.create(this).load();
            // 否则每次上车都先亮成色板的色再跳成他挑的色——与色板索引同一个道理。
            // 只在「自定义颜色」开关开着时认那支色：开关关着时它只是上次的草稿，
            // 不代表用户现在要它（与 {@code AdvancedColorPage} 的显隐口径一致）。
            ColorPickerSettings picker = new ColorPickerSettings(SettingsStores.get(this));
            ThemeApplier.getInstance().restorePalette(index);
            ThemeApplier.getInstance().applyCustomColor(picker.isEnabled() ? picker.color() : 0);
        } catch (RuntimeException e) {
            AppLog.w("LauncherApp", "主题色板恢复失败，按出厂档继续");
        }
    }

    /**
     *
     * <p><b>为什么放在启动路径上</b>：用户装了桌面就很少主动去点「检查更新」，
     * 自动查一次是唯一能让他知道有新版本的机会。但必须**每天最多一次**，
     * 否则每次上车点火都是一次网络请求 + 一次「发现新版本」提示。
     *
     * <p><b>为什么扔到消息队列尾部</b>：这一步要读一次落盘时间戳、然后起一个网络线程，
     * 同步做会压在冷启动路径上（违 {@code docs/ARCHITECTURE.md} 第 4 节）。
     * post 出去之后它在首屏布局之后才跑，那时本来也看不见任何提示。
     *
     * <p><b>失败一律吞掉</b>：更新检查失败只是没有新版本信息，绝不能把进程启动拖垮；
     * 更不会写时间戳（下次启动重试由 {@link UpdateManager#autoCheck()} 自己保证）。
     */
    private void autoCheckUpdateLater() {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    UpdateManager.getInstance(LauncherApp.this).autoCheck();
                } catch (RuntimeException e) {
                    AppLog.w(TAG, "自动检查更新失败: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    /**
     *
     * <p><b>为什么要在进程启动时同步一次</b>：用户上次留着开关打开，冷启动后桌面先在前台
     * （此时不挂窗），等他打开导航这类别的应用、本应用退到后台，那条 Dock 应该立刻出现；
     * 若等到「某个页面被创建」才拉服务，这一条路径上就永远不会有 Dock。
     *
     * <p><b>为什么扔到消息队列尾部</b>：这一步要读一次落盘开关（首次读会碰盘），
     * 同步做会压在冷启动路径上；{@code post} 出去之后它在首屏布局之后才跑，
     * 而那时本来也看不见 Dock（本应用在前台）。关着（默认）时这一步只是一次布尔读取。
     */
    private void syncDockOverlayLater() {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    // 这一步必须无条件做——用户关掉 Dock 之后服务根本不会再起，
                    // 只有进程启动这条路还兜得住「导航栏被我们写过但没还」。
                    NavImmersiveWiring.restoreOnProcessStart(LauncherApp.this);
                    if (DockOverlayService.isEnabled(LauncherApp.this)) {
                        DockOverlayService.sync(LauncherApp.this);
                    }
                } catch (RuntimeException e) {
                    // 起不来只是没有那条 Dock，绝不能把进程启动拖垮
                    AppLog.w(TAG, "dock overlay sync failed: " + e.getClass().getSimpleName());
                }
                try {
                    // **必须自己一个 try**：上面那段一旦抛，这一句就永远走不到，
                    // 而它兜的正是「进程被杀 / 熄火断电时 onDestroy 不会来」这条路。
                    // 两条独立的账，一条出事不许让另一条被跳过。
                    StatusBarImmersiveWiring.sync(LauncherApp.this);
                } catch (RuntimeException e) {
                    AppLog.w(TAG, "status bar sync failed: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    /**
     *
     * <p>逻辑与 {@link #syncDockOverlayLater()} 完全对称：用户关着（默认）时只是一次布尔读，
     * 不拉服务；用户打开后进程重启时，冷启动即恢复副屏投影。
     */
    private void syncFlyScreenLater() {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (FlyScreenService.isEnabled(LauncherApp.this)) {
                        FlyScreenService.sync(LauncherApp.this);
                    }
                } catch (RuntimeException e) {
                    AppLog.w(TAG, "fly screen sync failed: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    /**
     * 新建本地探测并注入。探测全本地（Class.forName/ServiceManager/PackageManager），
     * 无网络/扫盘/蓝牙，符合极简启动红线。
     */
    private void initCapabilityGate() {
        try {
            // 取单例：getInstance 内部 lazily 用 create() 建出并缓存，首屏前过早显式化也不至于拖慢，
            // 之后全应用共用的都是这一个实例。
            CapabilityGate gate = CapabilityGate.getInstance();
            IPlatformProbe probe = PlatformProbeImpl.create(this);
            gate.bind(probe);
            platformProbe = probe;
        } catch (RuntimeException e) {
            // 探测失败不拖垮启动：gate 仍可用 v1 版本能力判定，平台能力按 probe 未注入置灰兜底。
            AppLog.w(TAG, "平台探测初始化失败: " + e.getClass().getSimpleName());
        }
    }

    /**
     *
     * <p>必须在 {@link #initCapabilityGate()} <b>之后</b>：收窄门要装饰的是那一个已注入探针的
     * 实测单例；先装档位的话被装饰者还没拿到探针，平台能力会一律判 false。
     *
     * <p><b>失败不拖垮启动</b>：读盘抛异常就退化成「自动识别」，与加本功能之前完全一致。
     * 出厂态（没存过键）走的就是这条退化路径，因此老用户升级后判定一个字都不变。
     *
     * <p><b>这里只读一次盘</b>：一次键值读取，不挂监听、不重算探针，对冷启动的影响可以忽略。
     */
    private void installCarModelTier() {
        try {
            EffectiveGate.install(CarModelSettings.create(this).load());
        } catch (RuntimeException e) {
            AppLog.w(TAG, "车型档读取失败: " + e.getClass().getSimpleName());
        }
    }

    /**
     * 首屏前接线 820A 空调只读信号源（架构文档 §4.1）：能力门开启车控时注入
     * {@link EcarxClimateSignalSource}，面板自动从演示态升 TIER_LIVE。
     * 非 820A 车机能力门为 false，不注入，ClimateModel 保持现有 Noop 演示态，行为不变。
     * 纯本地反射，无网络/无厂商 SDK 打包，符合极简启动红线。
     */
    private void wireClimateSignalSource() {
        try {
            if (!EffectiveGate.get().can(ICapabilityGate.FEATURE_CAR_CONTROL)) {
                return;
            }
            ClimateModel model = ClimateModel.getInstance(this);
            // ① ECARX SDK（{@code IHvacState}，820A 已验证）；
            // ② android.car 属性（{@code CarPropertyManager}，按属性号 + 区域号）。
            // 两条都不通时本源自报未就绪，{@code ClimateModel} 保持演示态，
            // 非 820A 车机与模拟器的行为一个字不变。
            model.setSignalSource(new CompositeClimateSignalSource(
                    new EcarxClimateSignalSource(this), new CarClimateBridge(this)));
        } catch (RuntimeException e) {
            // 注入失败只记日志，绝不拖垮启动：模型保持演示态，用户仍可正常进桌面
            AppLog.w(TAG, "车控信号源注入失败: " + e.getClass().getSimpleName());
        }
    }

    /**
     *
     * <p><b>为什么是静态方法而不是「让页面自己拉服务」</b>：非安全模式下的启动编排
     * （{@link #startKeepAliveAsync}，扔后台线程 + 失败只记日志）只有一份，
     * 放在这里；让提示条再造一条就等于两条路径迟早不一致。
     * 安全模式解除、计数清零、后台服务拉起三件事按这个顺序做，一步都不能省——
     * 顺序反了（先拉服务后清标志）会在服务起来的一瞬间又被判成安全模式。
     *
     * <p><b>安全</b>：任何一步抛异常都只记日志，按钮点下去不会崩桌面。
     *
     * @param app 宿主应用上下文；null 时什么都不做
     * @return true 表示这一轮真的解除了安全模式并跑了启动编排
     */
    public static boolean resumeAfterSafeMode(LauncherApp app) {
        if (app == null) {
            return false;
        }
        try {
            SafeMode.getInstance(app).gate().continueStart(System.currentTimeMillis(), null);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "安全模式解除失败: " + e.getClass().getSimpleName());
            return false;
        }
        app.startKeepAliveAsync();
        return true;
    }

    /** 后台线程启动保活编排；失败只记日志，绝不拖垮桌面进程启动。 */
    private void startKeepAliveAsync() {
        final Context appContext = getApplicationContext();
        try {
            Thread worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        KeepAliveController.getInstance(appContext).start();
                    } catch (RuntimeException e) {
                        AppLog.w(TAG, "保活启动失败: " + e.getClass().getSimpleName());
                    }
                }
            }, "keepalive-start");
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "保活线程创建失败: " + e.getClass().getSimpleName());
        }
    }

    /**
     *
     * <p><b>和上面那个方法的关系</b>：上面原封不动地留在原地，是「非安全模式」时跑的
     * 那一条路；本方法只决定<b>要不要调它</b>。安全模式不重写保活、不裁剪保活、
     * 也不改 {@code keepalive/} 任何一个字节——它只是让「拉起后台服务」这个动作这一轮不执行。
     *
     * <p><b>为什么放在启动路径上</b>：一次落盘的整数读取 + 一次布尔写入，远轻于任何业务初始化；
     * 而它的结论决定后面那一整条保活编排跑不跑，必须在编排之前得出。
     *
     * <p><b>失败一律按「非安全模式」处理</b>：读盘出错就把服务照常拉起来，
     * 宁可多起一轮，也不能因为一次读失败把用户锁在一个永远不启动的状态里。
     */
    private void startKeepAliveUnlessSafe() {
        boolean safe;
        try {
            safe = SafeMode.getInstance(this).onProcessStart(System.currentTimeMillis());
        } catch (RuntimeException e) {
            AppLog.w(TAG, "安全模式判定失败，按正常启动: " + e.getClass().getSimpleName());
            safe = false;
        }
        if (safe) {
            AppLog.w(TAG, "处于安全模式：本轮不自动拉起后台服务");
            return;
        }
        startKeepAliveAsync();
        try {
            SafeMode.getInstance(this).startStableWatch(System.currentTimeMillis());
        } catch (RuntimeException e) {
            AppLog.w(TAG, "稳定运行检查挂载失败: " + e.getClass().getSimpleName());
        }
    }
}
