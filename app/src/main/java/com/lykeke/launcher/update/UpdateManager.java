package com.lykeke.launcher.update;

import android.content.Context;
import android.content.Intent;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;

import java.io.File;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 应用自更新编排（domain 层）：检查 → 下载 → 引导安装，外加断电安全的状态落盘。
 *
 * <p>三条硬性行为：
 * <ul>
 *   <li><b>只提示不自动更新</b>：检查是自动可触发的，下载必须由用户点，装也必须由用户在
 *       系统安装器里确认（车机流量宝贵，且静默安装需要系统签名）。</li>
 *   <li><b>不重复提示</b>：用户点过「忽略此版本」的版本号即时落盘（{@code commit()} 同步写），
 *       熄火断电也不丢；下一个更新版本不受影响。</li>
 *   <li><b>失败不崩</b>：网络失败、下载失败、没有安装器都收敛成
 *       {@link #STATE_ERROR} + {@link #lastError()} 人话说明，不抛异常到界面。</li>
 * </ul>
 *
 * <p>线程：{@link #check()} 依赖检查器的异步回调（主线程），{@link #download()} 在自己的
 * 单线程池里跑，两者都在切换状态后回调 {@link Listener}。监听回调可能发生在下载线程，
 * 界面侧要切回主线程再改控件（见 {@code desktop.UpdatePageView}）。
 *
 * <p>进程内单例：下载要跨页面存活，且同一时刻只允许一份下载状态。单测用公开构造注入假替身。
 */
public final class UpdateManager {

    private static final String TAG = "LykekeUpdate";

    /** 还没检查过。 */
    public static final int STATE_IDLE = 0;

    /** 正在检查。 */
    public static final int STATE_CHECKING = 1;

    /** 已是最新。 */
    public static final int STATE_UP_TO_DATE = 2;

    /** 有新版本，等用户决定是否下载。 */
    public static final int STATE_UPDATE_AVAILABLE = 3;

    /** 正在下载安装包。 */
    public static final int STATE_DOWNLOADING = 4;

    /** 安装包已就绪，可以交给系统安装器。 */
    public static final int STATE_READY_TO_INSTALL = 5;

    /** 已把安装包交给系统安装器，等用户在安装器里确认。 */
    public static final int STATE_INSTALLING = 6;

    /** 出错了，原因见 {@link #lastError()}。 */
    public static final int STATE_ERROR = 7;

    /**
     *
     * <p><b>为什么不复用 {@link #STATE_INSTALLING}</b>：那一条的文案是
     * 「已打开系统安装器，请在安装器里确认安装」。静默提交时根本没有安装器可看，
     * 让车主去找一个不存在的界面，是这一档最容易犯的错。
     * 两个状态在界面上是两句话，状态号也必须分开。
     */
    public static final int STATE_INSTALLING_SILENT = 8;

    /** 状态不对就调下载/安装时的返回码。 */
    public static final int ERR_NOT_READY = -1;

    /**
     * 装前三道校验没过（包名 / 签名 / versionCode），<b>没有调用安装器</b>。
     *
     * 那几个是「交给系统安装器»这一步的结果，这个是我们自己在递交之前就拦下的结论。
     * 区分开是为了让界面能给出完全不同的下一步（换签名包要卸载重装，
     * 而「没有安装器」要换 U 盘装）。
     */
    public static final int ERR_INTEGRITY_GUARD = -2;

    /** 落盘键：用户忽略掉的版本号。 */
    private static final String KEY_DISMISSED_VERSION = "update.dismissed_version";

    /** 落盘键：上次检查时间（毫秒）。 */
    private static final String KEY_LAST_CHECK_MS = "update.last_check_ms";

    /**
     *
     * <p>与 {@link #KEY_LAST_CHECK_MS} 分开落：那个是「最近一次检查是什么时候」（含手动），
     * 用来给界面显示「刚查过」；这个只记自动检查，用来做每日节流。
     * 用一个键兼两用会让「用户手动查了三次」也算成「今天自动查过了」。
     */
    private static final String KEY_LAST_AUTO_CHECK_MS = "update.last_auto_check_ms";

    /** 下载器：抽成接口便于单测注入假下载器，不去真联网。 */
    public interface Downloader {
        /** @return 下载成功返回落盘文件，失败返回 null */
        File download(UpdateInfo info);
    }

    /** 引导安装器：抽成接口便于单测注入假安装器，不真弹系统安装器。 */
    public interface Installer {
        /** @return {@link ApkInstaller#OK} 表示已交给系统安装器，其余见 ApkInstaller 的错误码 */
        int install(File apk);

        /**
         * 需要用户先放行的版本返回「安装未知应用」系统设置页，否则返回 null。
         *
         * <p>放在这个接口里是为了让界面只跟 {@link UpdateManager} 打交道，
         * 不用自己 new 一个安装器去问权限。
         */
        Intent unknownSourcesIntent();
    }

    /** 状态监听；新注册者立刻收到一次当前状态。回调线程见类注释。 */
    public interface Listener {
        void onStateChanged(int state, UpdateInfo info);
    }

    private static volatile UpdateManager instance;

    private final IUpdateChecker checker;
    private final Downloader downloader;
    private final Installer installer;
    private final StorageRepository storage;
    private final Executor io;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /**
     *
     * <p><b>可注入为 null</b>：为 null 时跳过校验（只给不关心装前校验的既有单测用）。
     * 生产路径由 {@link #create} 传入真实实现，校验一定在。
     */
    private final ApkInstallGuard installGuard;

    /**
     *
     * <p>交给系统安装器之后本应用拿不到任何回调（理由见 {@link InstallOutcome} 的类注释），
     * 所以「装成了没有」只能靠「装前记一笔本包 {@code lastUpdateTime}、之后比一次」判定。
     * 这份账归本类持有：安装入口在本类，判定的时机（页面刷新 / 回到前台）也在本类暴露。
     *
     * <p><b>可注入为 null</b>：不想追踪的场景（部分单测）传 null，那时
     * {@link #installOutcome()} 恒返回 {@link InstallOutcome#NONE}，行为与加本功能之前一致。
     */
    private final InstallResultTracker installTracker;

    private volatile int state = STATE_IDLE;
    private volatile UpdateInfo pending;
    private volatile File apkFile;
    private volatile String lastError = "";

    /**
     * 生产构造用的四参重载：不追踪安装结果（{@link #installOutcome()} 恒为
     * {@link InstallOutcome#NONE}），供只关心「检查 / 下载」的调用方与既有单测用。
     *
     * @param checker    版本检查器
     * @param downloader 安装包下载器
     * @param installer  引导安装器
     * @param storage    即时落盘源；传 null 表示不落盘
     * @param io         下载线程池；传 null 时下载直接判失败
     */
    public UpdateManager(IUpdateChecker checker, Downloader downloader, Installer installer,
                         StorageRepository storage, Executor io) {
        this(checker, downloader, installer, storage, io, null, null);
    }

    /**
     * 可注入构造：单测与替换发布源用。
     *
     * @param checker        版本检查器
     * @param downloader     安装包下载器
     * @param installer      引导安装器
     * @param storage        即时落盘源；传 null 表示不落盘（仅单测用）
     * @param io             下载线程池；传 null 时下载直接判失败，不静默走主线程
     * @param installTracker 安装结果追踪；null 表示不追踪（见 {@link #installTracker} 注释）
     */
    public UpdateManager(IUpdateChecker checker, Downloader downloader, Installer installer,
                         StorageRepository storage, Executor io,
                         InstallResultTracker installTracker) {
        this(checker, downloader, installer, storage, io, installTracker, null);
    }

    /**
     * 全参构造：多一个装前校验。
     *
     * @param installGuard 装前三道校验；null 表示跳过（仅单测用）
     */
    public UpdateManager(IUpdateChecker checker, Downloader downloader, Installer installer,
                         StorageRepository storage, Executor io,
                         InstallResultTracker installTracker, ApkInstallGuard installGuard) {
        this.checker = checker;
        this.downloader = downloader;
        this.installer = installer;
        this.storage = storage;
        this.io = io;
        this.installTracker = installTracker;
        this.installGuard = installGuard;
    }

    /** 生产单例：依赖在 Application 生命周期内固定，页面进出不重建。 */
    public static UpdateManager getInstance(Context context) {
        if (instance == null) {
            synchronized (UpdateManager.class) {
                if (instance == null) {
                    instance = create(context);
                }
            }
        }
        return instance;
    }

    private static UpdateManager create(Context context) {
        Context app = context.getApplicationContext();
        Context base = app != null ? app : context;
        ICapabilityGate gate = CapabilityGate.getInstance();
        return new UpdateManager(
                new UpdateChecker(UpdateChecker.currentVersionName(base)),
                new ApkDownloader(base.getCacheDir()),
                new ApkInstaller(base, gate),
                StorageRepository.getInstance(base),
                Executors.newSingleThreadExecutor(new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "lykeke-update-download");
                        t.setPriority(Thread.MIN_PRIORITY + 2);
                        return t;
                    }
                }),
                new InstallResultTracker(new InstalledAppProbe(base), null,
                        InstallResultTracker.DEFAULT_WINDOW_MS),
                new ApkInstallGuard(base));
    }

    // ---------------- 查询 ----------------

    public int state() {
        return state;
    }

    /** 发现的新版本；没有则为 null。 */
    public UpdateInfo pending() {
        return pending;
    }

    /** 已下好的安装包路径；只有本包内（安装流程与测试）用，UI 不拿它去自己开文件。 */
    File apkFile() {
        return apkFile;
    }

    /** 最近一次失败的人话说明；没有失败时为空串。 */
    public String lastError() {
        return lastError;
    }

    /** 是否正在检查或下载（界面据此禁用按钮，避免重复触发）。 */
    public boolean isBusy() {
        return state == STATE_CHECKING || state == STATE_DOWNLOADING;
    }

    /** 注册状态监听；立刻收到一次当前状态，界面不用自己先取一遍。 */
    public void addListener(Listener listener) {
        if (listener == null) {
            return;
        }
        listeners.addIfAbsent(listener);
        listener.onStateChanged(state, pending);
    }

    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    // ---------------- 编排 ----------------

    /**
     * 检查新版本。检查中或下载中重复调用会被忽略，避免并发请求互相覆盖状态。
     *
     * <p><b>这是手动路径</b>：不受每日自动检查节流的限制，用户随时能查。
     * 它<b>不会</b>写 {@link #KEY_LAST_AUTO_CHECK_MS}——把「用户点了一次检查」
     * 记成「今天自动查过了」，会让第二天启动时不查，用户以为自动检查坏了。
     */
    public void check() {
        checkInternal(false);
    }

    /**
     *
     * <p>判定的四条边界（同日 / 跨天 / 时钟回拨 / 从没查过）全在
     * {@link AutoCheckClock} 里，本方法只负责「问一句 → 查 → 记一笔」。
     *
     * <p><b>降级</b>：这个能力只依赖本机时钟与落盘，<b>不依赖网络能力、不依赖系统版本</b>，
     * 因此不进能力门——API 19 上网络走 {@code net/Tls12} 照样能查（同 {@code FEATURE_APP_UPDATE}
     * 落在 {@code FEATURE_BASE} 的口径）。查失败不写时间戳，下次启动会再试。
     *
     * @return true 表示本次真的发起了检查；false 表示今天已经查过 / 正在忙 / 时钟不可信
     */
    public boolean autoCheck() {
        if (isBusy()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (!AutoCheckClock.shouldCheck(lastAutoCheckMs(), now)) {
            return false;
        }
        checkInternal(true);
        return true;
    }

    /**
     * 两条检查路径的公共实现。
     *
     * @param auto true 表示这次来自 {@link #autoCheck()}，成功后要记自动检查时间戳
     */
    private void checkInternal(final boolean auto) {
        if (checker == null || isBusy()) {
            return;
        }
        lastError = "";
        // 新一轮检查开始：上一轮的安装结论已经与「现在这个版本」无关了
        if (installTracker != null) {
            installTracker.clear();
        }
        setState(STATE_CHECKING);
        checker.check(new IUpdateChecker.Callback() {
            @Override
            public void onUpdateAvailable(UpdateInfo info) {
                pending = info;
                apkFile = null;
                markChecked(auto);
                setState(STATE_UPDATE_AVAILABLE);
            }

            @Override
            public void onUpToDate() {
                pending = null;
                apkFile = null;
                markChecked(auto);
                setState(STATE_UP_TO_DATE);
            }

            @Override
            public void onError(String reason) {
                lastError = reason == null || reason.isEmpty() ? "检查更新失败" : reason;
                setState(STATE_ERROR);
            }
        });
    }

    /**
     * 用户点了「下载安装包」才开始下。
     *
     * @return true 表示已受理；状态不对、版本没带安装包或没有下载线程时为 false
     */
    public boolean download() {
        final UpdateInfo info = pending;
        if (state != STATE_UPDATE_AVAILABLE || info == null || !info.hasDownload()
                || downloader == null || io == null) {
            return false;
        }
        lastError = "";
        setState(STATE_DOWNLOADING);
        io.execute(new Runnable() {
            @Override
            public void run() {
                File file = downloader.download(info);
                if (file == null || !file.isFile()) {
                    lastError = "安装包下载失败，请检查网络后重试";
                    setState(STATE_ERROR);
                    return;
                }
                // 由 ApkIntegrity 判失败——「没写摘要」不等于「包没问题」。
                if (!ApkIntegrity.verify(file, info.digest, info.sizeBytes)) {
                    lastError = verifyFailureText(info);
                    setState(STATE_ERROR);
                    return;
                }
                apkFile = file;
                setState(STATE_READY_TO_INSTALL);
            }
        });
        return true;
    }

    /**
     * 把已下好的安装包交给系统安装器。
     *
     * <p>同步返回：{@link ApkInstaller#OK} 只表示「安装器已打开」，装没装成由用户在
     * 安装器里确认，本应用拿不到结果。因此成功后状态停在 {@link #STATE_INSTALLING}，
     * 用户可以再次调用本方法重新拉起安装器（例如上次在安装器里取消了）。
     *
     * 任一不过就返回 {@link #ERR_INTEGRITY_GUARD} 并<b>不调用</b>{@link Installer#install}。
     * 顺序是先校验后记账——校验没过就不是一次「安装尝试」，不该写进安装结果账本。
     *
     * @return {@link ApkInstaller#OK} 等结果码；状态不是「已就绪/安装中」时返回
     *         {@link #ERR_NOT_READY}；装前校验没过时返回 {@link #ERR_INTEGRITY_GUARD}
     */
    public int install() {
        File file = apkFile;
        if (state != STATE_READY_TO_INSTALL && state != STATE_INSTALLING
                && state != STATE_INSTALLING_SILENT) {
            return ERR_NOT_READY;
        }
        if (file == null || !file.isFile() || installer == null) {
            return ERR_NOT_READY;
        }
        int guarded = installGuard == null ? ApkInstallGuard.OK : installGuard.check(file);
        if (guarded != ApkInstallGuard.OK) {
            // 状态留在「已就绪」：包还在，用户按提示处理后可以原地点重试，
            // 不用重新下载。这与「安装未知应用未放行」的处理口径一致。
            lastError = guardErrorText(guarded);
            setState(STATE_READY_TO_INSTALL);
            if (installTracker != null) {
                installTracker.markRejected();
            }
            return ERR_INTEGRITY_GUARD;
        }
        setState(STATE_INSTALLING);
        // 新的一次安装尝试不再展示上一次的拦截原因
        lastError = "";
        // 记账要在 installer.install 之前：那一句之后系统随时可能开始装包，
        // 记晚了基线就已经被新安装覆盖，结论会永远算成「没装成」
        if (installTracker != null) {
            installTracker.begin();
        }
        int result = installer.install(file);
        if (result == ApkInstaller.OK || result == ApkInstaller.OK_SILENT) {
            // 界面才能如实说清「装完会自动生效」还是「请去安装器里点确认」
            if (result == ApkInstaller.OK_SILENT) {
                setState(STATE_INSTALLING_SILENT);
            }
            return result;
        }
        lastError = installErrorText(result);
        // 交给安装器这一步就失败了，不必再等：直接记成「被拦下」，界面立刻给下一步建议
        if (installTracker != null) {
            installTracker.markRejected();
        }
        // 只有「未放行安装未知应用」不算失败：安装包还在，用户去设置里放行后
        // 回来可以原地点「重新安装」，所以状态留在已就绪而不是错误。
        setState(result == ApkInstaller.ERR_NO_PERMISSION
                ? STATE_READY_TO_INSTALL : STATE_ERROR);
        return result;
    }

    /**
     *
     * <p>三种情况要分开说，因为车主的下一步动作完全不同：
     * <ul>
     *   <li><b>清单没给摘要</b> —— 不是车主的错，是发布方漏了字段，重新下载也没用；</li>
     *   <li><b>摘要格式不认识</b> —— 同上，发布方用了本版本不支持的算法；</li>
     *   <li><b>摘要不符</b> —— 包坏了或被换过，重新下载有意义。</li>
     * </ul>
     *
     * @param info 本次下载的版本描述
     * @return 人话说明
     */
    static String verifyFailureText(UpdateInfo info) {
        String digest = info == null ? "" : info.digest;
        if (digest == null || digest.trim().isEmpty()) {
            return "发布清单未提供校验摘要，安装包已拦下";
        }
        if (!info.hasUsableDigest()) {
            return "发布清单的校验摘要格式不支持，安装包已拦下";
        }
        return "安装包校验失败，请重新下载";
    }

    /**
     *
     * @param code {@link ApkInstallGuard} 的错误码
     * @return 人话说明；界面直接用，不再另写一套文案
     */
    public static String guardErrorText(int code) {
        switch (code) {
            case ApkInstallGuard.ERR_PACKAGE_MISMATCH:
                return "安装包不是本应用的版本，已拦下";
            case ApkInstallGuard.ERR_SIGNATURE_MISMATCH:
                return "新版本签名与当前安装不一致，需卸载重装（会丢失配置）";
            case ApkInstallGuard.ERR_NOT_UPGRADE:
                return "新版本版本号未递增，已拒绝降级安装";
            case ApkInstallGuard.ERR_ARCHIVE_UNREADABLE:
                return "安装包无法解析或签名读不到，已拦下";
            default:
                return "安装包未通过装前校验，已拦下";
        }
    }


    /**
     * 重新判一次这次安装到底成没成。
     *
     * <p>界面在刷新、或用户从系统安装器切回来时调；判据与文案全部由
     * {@link InstallOutcome} 一处给出，本方法只做转发。
     *
     * @return 取值见 {@link InstallOutcome}；未追踪安装结果时恒为
     *         {@link InstallOutcome#NONE}（也就不会多出任何提示）
     */
    public int refreshInstallOutcome() {
        return installTracker == null ? InstallOutcome.NONE : installTracker.refresh();
    }

    /** 当前安装结论，不重新判。见 {@link #refreshInstallOutcome()}。 */
    public int installOutcome() {
        return installTracker == null ? InstallOutcome.NONE : installTracker.outcome();
    }

    /** 还有一次没定型的安装尝试（界面据此决定要不要再问一次）。 */
    public boolean isInstallPending() {
        return installTracker != null && installTracker.isPending();
    }

    /** 记录「忽略此版本」并即时落盘，下次不再主动提示该版本（更新的版本照常提示）。 */
    public void dismissCurrent() {
        UpdateInfo info = pending;
        if (info == null) {
            return;
        }
        save(KEY_DISMISSED_VERSION, info.versionName);
    }

    /** 已被用户忽略的版本号；没有则为空串。 */
    public String dismissedVersion() {
        return storage == null ? "" : storage.getString(KEY_DISMISSED_VERSION, "");
    }

    /** 该版本是否被用户忽略过。 */
    public boolean isDismissed(String version) {
        return version != null && !version.isEmpty() && version.equals(dismissedVersion());
    }

    /** 上次检查完成的时间戳（毫秒）；从未检查过为 0。 */
    public long lastCheckMs() {
        return storage == null ? 0L : storage.getLong(KEY_LAST_CHECK_MS, 0L);
    }

    /**
     *
     * <p>手动检查不写这个值，所以用户连点十次「检查」也不会把今天标成「已自动查过」。
     */
    public long lastAutoCheckMs() {
        return storage == null ? 0L : storage.getLong(KEY_LAST_AUTO_CHECK_MS, 0L);
    }

    /**
     * 今天是否还能自动检查（只看判定，不发起请求）。
     *
     * <p>给设置页显示「今天已自动检查过」用；判定本身在 {@link AutoCheckClock}。
     */
    public boolean canAutoCheckToday() {
        return !isBusy() && AutoCheckClock.shouldCheck(
                lastAutoCheckMs(), System.currentTimeMillis());
    }

    /**
     * 「安装未知应用」系统设置页；不需要放行或没有安装器时返回 null。
     *
     * <p>用户点了安装却被系统拦下时，界面用这个 Intent 把用户送到设置页。
     */
    public Intent unknownSourcesIntent() {
        return installer == null ? null : installer.unknownSourcesIntent();
    }

    /** 安装结果码对应的人话说明（界面直接用，不再另写一套文案）。 */
    public static String installErrorText(int result) {
        switch (result) {
            case ApkInstaller.OK_SILENT:
                return "已用平台签名静默安装，装完自动生效";
            case ApkInstaller.ERR_FILE:
                return "安装包已不存在，请重新下载";
            case ApkInstaller.ERR_NO_PERMISSION:
                return "需要先允许本应用安装新版本";
            case ApkInstaller.ERR_NO_INSTALLER:
                return "本车机没有可用的安装器，请用 U 盘安装";
            case ApkInstaller.ERR_URI:
                return "安装包共享失败，请重新下载";
            case ERR_NOT_READY:
                return "安装包还没准备好";
            default:
                return "安装失败";
        }
    }

    /**
     * 记一笔检查时间。
     *
     * <p>两条键的语义不同（见 {@link #KEY_LAST_AUTO_CHECK_MS}）：
     * {@link #KEY_LAST_CHECK_MS} 任何一次检查都写，用来显示「最近一次检查」；
     * {@link #KEY_LAST_AUTO_CHECK_MS} 只有自动检查才写，用来做每日节流。
     *
     * <p><b>失败不记</b>：{@code onError} 分支不调本方法，所以一次断网不会把今天标成
     * 「已自动查过」——下次启动会重试。
     *
     * @param auto 本次是否来自自动检查
     */
    private void markChecked(boolean auto) {
        long now = System.currentTimeMillis();
        save(KEY_LAST_CHECK_MS, now);
        if (auto) {
            save(KEY_LAST_AUTO_CHECK_MS, now);
        }
    }

    private void save(String key, String value) {
        if (storage != null) {
            storage.putString(key, value);
        }
    }

    private void save(String key, long value) {
        if (storage != null) {
            storage.putLong(key, value);
        }
    }

    private void setState(int newState) {
        state = newState;
        for (Listener listener : listeners) {
            listener.onStateChanged(newState, pending);
        }
    }
}
