package com.lykeke.launcher.lan;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.IBinder;
import android.util.Log;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 局域网传输前台服务（平台层）：托管 {@link LanTransferServer} 的生命周期。
 *
 * <p>为什么用 Service 而不是直接在界面里起线程：切到别的页面、屏幕关闭时
 * 传输不能断；用 Service 托管，界面关掉也照收文件。
 *
 * <p>前台与否按能力门判定（{@link ICapabilityGate#FEATURE_FOREGROUND_SERVICE}）：
 * 支持的车机走前台服务通知保活；不支持的低档车机降级为普通 Service，
 * 功能不受影响，只是没有常驻通知。
 *
 * <p>开关默认关闭，状态即时落盘在 {@link LanTransferSettings}；服务只负责启停，
 * 不自己决定要不要开——由界面显式调用 {@link #start(Context)}。
 *
 * 在每次 {@code start()} 里现生成，本类只把 {@link LanTransferServer#listenUrl()}
 * 原样转发给界面与通知。<b>本类不生成、不缓存、不落盘、不打印口令</b>——
 * 多一处持有就多一处泄漏面，而它唯一该出现的地方是车机屏幕上那个二维码。
 *
 * 旧 {@code lynkco-tool/lan} 会一次性搬过来），取不到外部存储时逐级降级到
 * 应用外部私有目录、应用内部目录，保证一定能收文件。
 */
public class LanTransferService extends Service implements ILanTransferServer.Listener {

    private static final String TAG = "LanTransfer";

    /**
     *
     * <p>用户要求把软件自己的名字统一成 {@code Lykeke}（包名就是
     * {@code com.lykeke.launcher}），{@code lynkco-tool} 是早期项目名。
     */
    static final String DIR_NAME = "Lykeke/lan";

    /** 旧收件目录名：只在 {@link #resolveStorageDir} 里做一次性迁移，不再往里写。 */
    static final String LEGACY_DIR_NAME = "lynkco-tool/lan";

    /** 首选端口被占时依次尝试的候选个数。 */
    private static final int PORT_CANDIDATES = 8;

    private static volatile LanTransferService instance;

    private LanTransferSettings settings;
    private LanTransferServer server;
    private volatile boolean running;
    private volatile String url = "";
    private volatile String lastError = "";

    /** 启动服务。重复调用无副作用。 */
    public static void start(Context ctx) {
        ctx.startService(new Intent(ctx, LanTransferService.class));
    }

    /** 停止服务。 */
    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, LanTransferService.class));
    }

    /** 当前运行中的实例，未运行时为 null。 */
    public static LanTransferService running() {
        return instance;
    }

    public boolean isRunning() {
        return running;
    }

    /** 手机可访问的地址（带一次性口令前缀，以斜杠结尾）；未启动时为空串。 */
    public String listenUrl() {
        return url;
    }

    /** 最近一次错误的人话原因；无错误时为空串。 */
    public String lastError() {
        return lastError;
    }

    public int receivedCount() {
        LanTransferServer s = server;
        return s == null ? 0 : s.receivedCount();
    }

    /** 已收文件清单；未启动时返回空清单。 */
    public List<ReceivedFile> receivedFiles() {
        LanTransferServer s = server;
        return s == null ? new ArrayList<ReceivedFile>() : s.receivedFiles();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        settings = LanTransferSettings.getInstance(this);
        server = new LanTransferServer(resolveStorageDir(this));
        if (startServer()) {
            running = true;
            url = server.listenUrl();
            enterForegroundIfSupported();
        } else {
            running = false;
            url = "";
            // 存储不可写等错误已由 onError 报上来了，不要用端口文案盖掉
            if (lastError.isEmpty()) {
                lastError = "端口都被占用，请关闭其他服务后再试";
            }
        }
    }

    /**
     * 逐个尝试候选端口，首个能监听成功的即用，并把实际端口落盘。
     * 这样「18080 被别的应用占了」不会直接变成用户无法开启功能。
     *
     * @return 是否成功监听
     */
    private boolean startServer() {
        int base = settings.getPort();
        for (int i = 0; i < PORT_CANDIDATES; i++) {
            int candidate = LanTransferSettings.clampPort(base + i);
            try {
                server.start(candidate, this);
                if (candidate != base) {
                    settings.setPort(candidate);
                }
                return true;
            } catch (IOException e) {
                Log.w(TAG, "端口 " + candidate + " 不可用: " + e.getClass().getSimpleName());
            }
        }
        return false;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 不自动重启：开关由用户控制，熄火后不应偷偷恢复监听
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        url = "";
        if (server != null) {
            server.stop();
        }
        stopForeground(true);
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- ILanTransferServer.Listener ----------------

    @Override
    public void onStarted(String startedUrl) {
        running = true;
        url = startedUrl == null ? "" : startedUrl;
        lastError = "";
    }

    @Override
    public void onFileReceived(String name, long size) {
        Log.i(TAG, "已收文件 " + size + " 字节");
    }

    @Override
    public void onError(String reason) {
        lastError = reason == null ? "" : reason;
        Log.w(TAG, "局域网服务错误: " + lastError);
    }

    @Override
    public void onStopped() {
        running = false;
        url = "";
    }

    // ---------------- 内部 ----------------

    /** 按能力门决定是否进前台；低档车机保持普通 Service 运行。 */
    private void enterForegroundIfSupported() {
        if (!CapabilityGate.getInstance().can(ICapabilityGate.FEATURE_FOREGROUND_SERVICE)) {
            return;
        }
        try {
            LanTransferNotification.enter(this, url);
        } catch (Throwable t) {
            // 通知失败不影响收文件，降级为普通 Service
            Log.w(TAG, "前台通知失败: " + t.getClass().getSimpleName());
        }
    }

    /**
     * 收件目录：SD 卡优先，逐级降级到应用外部私有目录、应用内部目录。
     * 与日志器的路径策略一致，保证任何一台车机上都能落盘。
     *
     * <p><b>为什么是 public</b>：诊断包（{@code data/DiagnosticExporter}）要落在同一个目录，
     * 车主开局域网下载页就能在手机浏览器里直接点下载。降级策略必须只有这一份——
     * 诊断包自己再拼一遍候选路径，迟早与网页读到的那份不是同一个目录。
     *
     * @param ctx 任意 Context
     * @return 收件目录；任何一级都建不出来时返回应用内部目录（可能尚不存在，由调用方按需创建）
     */
    public static File resolveStorageDir(Context ctx) {
        File root = Environment.getExternalStorageDirectory();
        if (root != null) {
            File sd = new File(root, DIR_NAME);
            // 搬不动就把旧目录留着（不删、不覆盖），文件还在原处。
            File legacy = new File(root, LEGACY_DIR_NAME);
            File legacyParent = legacy.getParentFile();
            File newParent = sd.getParentFile();
            if (legacy.isDirectory() && legacyParent != null && newParent != null
                    && !legacyParent.equals(newParent)) {
                // 两代的父目录名不同（lynkco-tool/ vs Lykeke/），逐项搬子目录
                migrateChildren(legacy, sd);
            }
            if (sd.isDirectory() || sd.mkdirs()) {
                return sd;
            }
        }
        File external = ctx.getExternalFilesDir(null);
        if (external != null) {
            File dir = new File(external, DIR_NAME);
            if (dir.isDirectory() || dir.mkdirs()) {
                return dir;
            }
        }
        return new File(ctx.getFilesDir(), DIR_NAME);
    }

    /**
     * 把旧目录里的条目逐个搬到新目录（新目录里同名的跳过，不覆盖）。
     *
     * <p>为什么逐项而不是整目录 rename：旧的是 {@code lynkco-tool/lan}、新的是
     * {@code Lykeke/lan}，两者的<b>父目录不同</b>，整目录改名只能改最后一级。
     */
    private static void migrateChildren(File legacy, File target) {
        String[] names = legacy.list();
        if (names == null || names.length == 0) {
            return;
        }
        if (!target.isDirectory() && !target.mkdirs()) {
            return;
        }
        for (String name : names) {
            File source = new File(legacy, name);
            File dest = new File(target, name);
            if (dest.exists()) {
                continue;          // 新目录已有同名：留着，不覆盖
            }
            source.renameTo(dest);  // 失败就留在旧目录，不算故障
        }
    }
}
