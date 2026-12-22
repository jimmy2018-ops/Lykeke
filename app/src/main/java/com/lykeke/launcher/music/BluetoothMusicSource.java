package com.lykeke.launcher.music;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * 蓝牙音乐源的平台接线（平台适配层，允许 {@code android.*}）。
 *
 * <p><b>只做三件事</b>：记 A2DP 连接态、查蓝牙音乐应用在不在、把它拉起来。
 * 判定规则全部在 {@link BluetoothMusic}（纯函数），本类不做任何判断，只喂事实——
 * 这样「连上 / 没连上 / 没装 / 版本太低」四种情形都能在 JVM 单测里跑完，不必等真车。
 *
 * <p><b>为什么只注册两个广播</b>：{@code a2dp-sink} 的连接态回答「蓝牙音频通不通」，
 * {@code adapter} 的状态变化回答「蓝牙有没有被关掉」。headsetclient 那条是**电话**，
 * 与音乐无关，注册了只会多一条噪声。
 *
 * <p><b>为什么用静态字段</b>：宿主是 Activity 与 Service 两类，生命周期不齐；\n * 这个状态是「系统的状态」，不是「某个界面的状态」，跟 {@link PlayingListener} 的静态回调表\n * 同一个理由（见 项目约定.md 的「通知监听 static 桥接豁免」条目）。字段全部 {@code volatile}，\n * 接收器只写不读，界面只在主线程读，够用且不会撕裂。
 *
 * <p><b>降级</b>：API 19 以下、没有蓝牙适配器、注册被系统拒绝——一律回落成
 * {@link BluetoothMusic#UNAVAILABLE}，界面行为与没做蓝牙之前完全一致，不弹错、不空转。
 */
public final class BluetoothMusicSource {

    /** A2DP 连接态广播（API 11 起）。 */
    private static final String ACTION_A2DP_STATE =
            "android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED";

    /**
     * A2DP 连接态广播的额外字段 key（{@code BluetoothProfile.EXTRA_STATE} 的值，常量本身 API 11 才有）。
     */
    private static final String EXTRA_A2DP_STATE = "android.bluetooth.profile.extra.STATE";

    /**
     * 连接态取值 {@code BluetoothProfile.STATE_CONNECTED}（2）。
     *
     * <p><b>为什么写数值而不引用平台常量</b>：lint 的 {@code WrongConstant} 只认
     * {@code getProfileConnectionState} 的注解（要求 {@code BluetoothAdapter.STATE_*}），
     * 而广播里那个字段与它同值、语义也是「已连接」。引用 {@code BluetoothProfile}
     * 常量会报错，引用 {@code BluetoothAdapter.STATE_CONNECTED} 就是同一值——
     * 两处判定因此统一用 adapter 那套常量，既不改变行为也不靠抑制注释。
     */
    private static final int STATE_CONNECTED = BluetoothAdapter.STATE_CONNECTED;

    /** A2DP 是否已连接；unknown 一律按未连接处理。 */
    private static volatile boolean a2dpConnected;

    /** 车机是否装了蓝牙音乐应用。 */
    private static volatile boolean btPhoneInstalled;

    /** 已注册的接收器；null 表示没在监听。 */
    private static BroadcastReceiver receiver;

    private BluetoothMusicSource() {
    }

    /**
     * 开始监听蓝牙状态。重复调用无副作用；Context 为 null 或注册失败时静默降级。
     *
     * @param context 任意 Context（内部只留 application context，不持有 Activity）
     */
    public static void start(Context context) {
        if (context == null || receiver != null) {
            return;
        }
        final Context app;
        try {
            app = context.getApplicationContext();
        } catch (RuntimeException e) {
            return;
        }
        if (app == null) {
            return;
        }
        btPhoneInstalled = isInstalled(app, BluetoothMusic.BT_PHONE_PACKAGE);
        a2dpConnected = isA2dpConnectedNow(app);
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                apply(intent);
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_A2DP_STATE);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        try {
            app.registerReceiver(receiver, filter);
        } catch (RuntimeException e) {
            receiver = null;
        }
    }

    /** 停止监听；未在监听时无副作用。 */
    public static void stop(Context context) {
        BroadcastReceiver current = receiver;
        receiver = null;
        if (current == null || context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext();
            if (app != null) {
                app.unregisterReceiver(current);
            }
        } catch (RuntimeException ignored) {
            // 已注销 / 进程正在退：无需处理，静默即可
        }
    }

    /**
     * 当前可用性。未 {@link #start} 过时按 {@link BluetoothMusic#UNAVAILABLE} 返回。
     *
     * @return {@link BluetoothMusic#READY} / {@link BluetoothMusic#NEEDS_BT_PHONE} / {@link BluetoothMusic#UNAVAILABLE}
     */
    public static int availability() {
        return BluetoothMusic.availability(a2dpConnected, btPhoneInstalled, Build.VERSION.SDK_INT);
    }

    /** 蓝牙音乐是否该排在「外部音乐」白名单最前面。 */
    public static boolean takesPriority() {
        return BluetoothMusic.takesPriority(availability());
    }

    /** 蓝牙音乐应用是否有可拉起的启动页（界面据此决定要不要给这个入口）。 */
    public static boolean launchable(Context context) {
        return context != null && isLaunchable(context, BluetoothMusic.BT_PHONE_PACKAGE);
    }

    /**
     * 拉起蓝牙音乐应用。
     *
     * @return true 表示系统接受了启动 Intent；未安装 / 无启动页 / 被 ROM 拒绝一律 false
     */
    public static boolean launch(Context context) {
        if (context == null) {
            return false;
        }
        try {
            Intent intent = context.getPackageManager()
                    .getLaunchIntentForPackage(BluetoothMusic.BT_PHONE_PACKAGE);
            if (intent == null) {
                return false;
            }
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 供测试重置静态状态（包内可见，不进生产路径）。 */
    static void resetForTest(boolean connected, boolean installed) {
        a2dpConnected = connected;
        btPhoneInstalled = installed;
    }

    /** 解析一条广播并更新状态；未知 Intent 直接忽略。 */
    private static void apply(Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (ACTION_A2DP_STATE.equals(action)) {
            a2dpConnected = intent.getIntExtra(EXTRA_A2DP_STATE, -1) == STATE_CONNECTED;
        } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                a2dpConnected = false;
            }
        }
    }

    /** 系统里是否有这个包（不看启动页）。 */
    private static boolean isInstalled(Context context, String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 系统里是否有这个包、且有启动页。 */
    private static boolean isLaunchable(Context context, String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            return pm != null && pm.getLaunchIntentForPackage(pkg) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 冷启动时先问一次系统当前状态（广播只在变化时才来）。 */
    private static boolean isA2dpConnectedNow(Context context) {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                return false;
            }
            return adapter.getProfileConnectionState(BluetoothProfile.A2DP) == STATE_CONNECTED;
        } catch (SecurityException ignored) {
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
