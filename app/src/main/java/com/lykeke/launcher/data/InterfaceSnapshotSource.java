package com.lykeke.launcher.data;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;

import com.lykeke.launcher.domain.DiagnosticPackage;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.InterfaceReadings;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.music.BluetoothMusic;
import com.lykeke.launcher.music.PlayingListener;
import com.lykeke.launcher.vehicle.Probe;

import java.util.List;

/**
 * 接口探测读数装配方（data 层）。
 *
 * <p>调用各接口探测器，把结果装进 {@link InterfaceReadings} 值对象。
 * 由 {@code DiagnosticExporter} 在打包时调用（后台线程，不在主线程上）。
 *
 * <p><b>红线（与 {@code SelfCheckSource} 同口径）</b>：
 * <ul>
 *   <li>每项单独 try-catch，一项失败不影响其余；</li>
 *   <li>不做外联、不写任何状态、不持有 Context 长期引用；</li>
 *   <li>车辆信号摘要经 {@link DiagnosticPackage#scrub} 脱敏，不输出 VIN；</li>
 *   <li>不申请新权限——所有调用都是 Class.forName / 能力门查询 / SDK 版本比较，
 *       不调用需要额外授权的 API。</li>
 * </ul>
 *
 * {@link #fillMediaLiveData} 抓当前活跃的 MediaSession 列表（包名/曲目/播放态）、
 * 蓝牙音乐三态与应用包名。复用 {@code MediaSessionPicker} 已有的权限路径（通知使用权），
 * 不申请新权限；曲目经 {@link DiagnosticPackage#scrub} 脱敏。
 */
public final class InterfaceSnapshotSource {

    private static final String TAG = "IfaceSnap";

    /**
     * 装配接口探测读数。
     *
     * <p>在后台线程调用；{@code context} 只在本次调用期间使用，不持有。
     *
     * @param context ApplicationContext
     * @return 读数值对象；任何情况下不为 null（失败退化成 {@link InterfaceReadings#empty()}）
     */
    public static InterfaceReadings assemble(Context context) {
        try {
            return doAssemble(context);
        } catch (Throwable t) {
            AppLog.w(TAG, "接口探测整体失败，退化成空读数 err=" + t.getClass().getSimpleName());
            return InterfaceReadings.empty();
        }
    }

    private static InterfaceReadings doAssemble(Context context) {
        InterfaceReadings.Builder b = new InterfaceReadings.Builder();
        fillThirdParty(b);
        fillAdaptapi(b);
        fillVehicleSignal(b, context);
        fillCapabilityGates(b);
        fillMediaLiveData(b, context);
        return b.build();
    }

    /** 第三方软件接口：键位厂商通道 + 媒体会话 API。 */
    private static void fillThirdParty(InterfaceReadings.Builder b) {
        try {
            Class.forName(EcarxKeyCaptureSource.CLS_INPUT);
            b.keyCaptureAvailable(InterfaceReadings.PRESENT);
        } catch (ClassNotFoundException e) {
            b.keyCaptureAvailable(InterfaceReadings.ABSENT);
        } catch (Throwable t) {
            b.keyCaptureAvailable(InterfaceReadings.UNKNOWN + "(" + t.getClass().getSimpleName() + ")");
        }
        try {
            int sdkInt = Build.VERSION.SDK_INT;
            boolean avail = MediaSessionPicker.available(sdkInt);
            b.mediaSessionAvailable(avail ? "可用（SDK " + sdkInt + "）"
                    : "不可用（SDK " + sdkInt + "，需>=21）");
        } catch (Throwable t) {
            b.mediaSessionAvailable(InterfaceReadings.UNKNOWN);
        }
    }

    /** 系统接口：adaptapi 三核心类 Class.forName 探测。 */
    private static void fillAdaptapi(InterfaceReadings.Builder b) {
        try {
            CarCapabilityProbe.Finding[] findings = CarCapabilityProbe.probeAll();
            for (CarCapabilityProbe.Finding f : findings) {
                String val = f.present
                        ? InterfaceReadings.PRESENT + "，" + f.methodCount + " 个公开方法"
                        : InterfaceReadings.ABSENT;
                String cls = f.className;
                if (cls.endsWith("TBox")) {
                    b.adaptTBox(val);
                } else if (cls.endsWith("ICarInfo")) {
                    b.adaptCarInfo(val);
                } else if (cls.endsWith("Car")) {
                    b.adaptCar(val);
                }
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "adaptapi 探测失败 err=" + t.getClass().getSimpleName());
            String fallback = InterfaceReadings.UNKNOWN;
            b.adaptTBox(fallback).adaptCarInfo(fallback).adaptCar(fallback);
        }
    }

    /** 系统接口：车辆信号绑定器探测（可能耗时 1-2 s）；结果经脱敏处理。 */
    private static void fillVehicleSignal(InterfaceReadings.Builder b, Context context) {
        try {
            Probe.Report report = Probe.run(context);
            b.vehicleSignalSummary(DiagnosticPackage.scrub(formatReport(report)));
        } catch (Throwable t) {
            AppLog.w(TAG, "车辆信号探测失败 err=" + t.getClass().getSimpleName());
            b.vehicleSignalSummary(InterfaceReadings.UNKNOWN);
        }
    }

    /** 把 Probe.Report 格式化成摘要文本（脱敏在外层调用）。 */
    private static String formatReport(Probe.Report report) {
        StringBuilder sb = new StringBuilder();
        sb.append("探测项 ").append(report.findings.size()).append(" 条，成功 ")
                .append(report.okCount()).append(" 条\n");
        for (Probe.Finding f : report.findings) {
            sb.append(f.ok ? "OK" : "--").append("  ").append(f.name);
            if (!f.ok && f.detail != null && !f.detail.isEmpty()) {
                sb.append("（").append(f.detail).append(")");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** 系统接口：车控能力门 + 导航广播能力门。 */
    private static void fillCapabilityGates(InterfaceReadings.Builder b) {
        try {
            boolean carControl = EffectiveGate.get().can(ICapabilityGate.FEATURE_CAR_CONTROL);
            b.vehicleWriteCapable(carControl ? "开放" : "未开放");
        } catch (Throwable t) {
            b.vehicleWriteCapable(InterfaceReadings.UNKNOWN);
        }
        try {
            boolean naviBinder = EffectiveGate.get().can(ICapabilityGate.FEATURE_NAVI_BINDER);
            b.naviBroadcastAvailable(naviBinder ? "可用" : "不可用");
        } catch (Throwable t) {
            b.naviBroadcastAvailable(InterfaceReadings.UNKNOWN);
        }
    }

    /**
     *
     * <p><b>权限</b>：复用 {@link MediaSessionPicker} 已有的通知使用权路径（{@link PlayingListener}）。
     * 没授权时拿到 SecurityException，归一为「无法读取」，不新申请权限，整块失败不连坐其余项。
     *
     * <p><b>脱敏</b>：曲目（title / artist）经 {@link DiagnosticPackage#scrub} 过滤后写入，
     * 不记设备名、MAC 地址、账号。包名本身是公开标识，不脱敏。
     *
     * <p><b>蓝牙音乐</b>：直接读 {@link BluetoothMusic#BT_PHONE_PACKAGE} 常量作为包名，
     * 不追加设备名；安装状态由 PackageManager 探测，连接态不读（不持有蓝牙权限上下文）。
     */
    private static void fillMediaLiveData(InterfaceReadings.Builder b, Context context) {
        // 1. 活跃 MediaSession 列表
        try {
            if (context == null || Build.VERSION.SDK_INT < MediaSessionPicker.MIN_SDK) {
                b.mediaSessionList("SDK 版本不支持（需 >= 21）");
            } else {
                Context app = context.getApplicationContext();
                MediaSessionManager manager = (MediaSessionManager)
                        app.getSystemService(Context.MEDIA_SESSION_SERVICE);
                if (manager == null) {
                    b.mediaSessionList("MediaSessionManager 不可用");
                } else {
                    android.content.ComponentName listener =
                            new android.content.ComponentName(app, PlayingListener.class);
                    List<MediaController> controllers = null;
                    try {
                        controllers = manager.getActiveSessions(listener);
                    } catch (SecurityException denied) {
                        // 没有通知使用权：记录原因，不抛出
                        b.mediaSessionList("无通知使用权，无法读取活跃会话");
                        controllers = null;
                    }
                    if (controllers != null) {
                        b.mediaSessionList(formatSessionList(controllers, app.getPackageName()));
                    }
                }
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "活跃 MediaSession 列表读取失败 err=" + t.getClass().getSimpleName());
            b.mediaSessionList(InterfaceReadings.UNKNOWN);
        }

        // 2. 蓝牙音乐三态
        try {
            if (context == null) {
                b.bluetoothMusicState(InterfaceReadings.UNKNOWN);
                b.bluetoothMusicPackage(InterfaceReadings.UNKNOWN);
            } else {
                Context app = context.getApplicationContext();
                boolean installed = isBtPhoneInstalled(app);
                // 诊断时不读实时 A2DP 连接态（需要蓝牙权限上下文），
                // 只报「已安装/未安装」和包名，连接态由 BluetoothMusicSource.availability() 负责。
                int availability = BluetoothMusic.availability(
                        false, installed, Build.VERSION.SDK_INT);
                b.bluetoothMusicState(BluetoothMusic.describe(availability)
                        + (installed ? "（已安装）" : "（未安装）"));
                b.bluetoothMusicPackage(installed
                        ? BluetoothMusic.BT_PHONE_PACKAGE : "未安装");
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "蓝牙音乐状态读取失败 err=" + t.getClass().getSimpleName());
            b.bluetoothMusicState(InterfaceReadings.UNKNOWN);
            b.bluetoothMusicPackage(InterfaceReadings.UNKNOWN);
        }
    }

    /**
     * 把会话列表格式化成多行文本（每行一条会话）。
     *
     * <p>格式：{@code 包名  播放态  曲目}，本应用会话跳过。
     * 曲目经 {@link DiagnosticPackage#scrub} 脱敏。
     *
     * @param controllers 活跃会话列表
     * @param selfPkg     本应用包名（跳过）
     * @return 多行文本；无外部会话时返回「无活跃外部会话」
     */
    private static String formatSessionList(List<MediaController> controllers, String selfPkg) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return "无活跃外部会话";
        }
        if (controllers == null || controllers.isEmpty()) {
            return "无活跃会话";
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (MediaController ctrl : controllers) {
            if (ctrl == null) {
                continue;
            }
            String pkg = "";
            try {
                pkg = ctrl.getPackageName();
            } catch (RuntimeException ignored) {
            }
            if (selfPkg != null && selfPkg.equals(pkg)) {
                continue; // 跳过本应用
            }
            count++;
            String stateStr = playbackStateLabel(ctrl);
            String title = extractTitle(ctrl);
            sb.append(pkg).append("  ").append(stateStr).append("  ")
              .append(DiagnosticPackage.scrub(title)).append('\n');
        }
        if (count == 0) {
            return "无活跃外部会话";
        }
        return sb.toString();
    }

    /** 播放态简写标签。 */
    private static String playbackStateLabel(MediaController ctrl) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return "NONE";
        }
        try {
            PlaybackState state = ctrl.getPlaybackState();
            if (state == null) {
                return "NONE";
            }
            switch (state.getState()) {
                case PlaybackState.STATE_PLAYING:    return "PLAYING";
                case PlaybackState.STATE_PAUSED:     return "PAUSED";
                case PlaybackState.STATE_STOPPED:    return "STOPPED";
                case PlaybackState.STATE_BUFFERING:  return "BUFFERING";
                case PlaybackState.STATE_ERROR:      return "ERROR";
                default:                             return "STATE_" + state.getState();
            }
        } catch (RuntimeException e) {
            return "NONE";
        }
    }

    /**
     * 从 MediaController 取曲目标题（artist — title）；取不到返回空串。
     *
     * <p>不记艺术家账号、专辑封面 URI、时长等字段——只取人眼可辨认的两段。
     */
    private static String extractTitle(MediaController ctrl) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return "";
        }
        try {
            MediaMetadata meta = ctrl.getMetadata();
            if (meta == null) {
                return "";
            }
            String title = meta.getString(MediaMetadata.METADATA_KEY_TITLE);
            String artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (title == null) {
                title = "";
            }
            if (artist == null) {
                artist = "";
            }
            if (artist.isEmpty()) {
                return title;
            }
            if (title.isEmpty()) {
                return artist;
            }
            return artist + " — " + title;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 蓝牙音乐应用是否已安装（只查包存在，不查权限）。 */
    private static boolean isBtPhoneInstalled(Context context) {
        try {
            if (context == null) {
                return false;
            }
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            pm.getPackageInfo(BluetoothMusic.BT_PHONE_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private InterfaceSnapshotSource() {
    }
}
