package com.lykeke.launcher.data;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;

import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.radio.IRadioLink;
import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioProtocol;
import com.lykeke.launcher.radio.RadioSession;
import com.lykeke.launcher.radio.RadioSnapshot;
import com.lykeke.launcher.radio.RadioWire;

/**
 * 车机收音机的连接与生命周期（data 层，唯一接触 {@code bindService} 的地方）。
 *
 * <p><b>做成能力门而不是「试了再说」</b>：本类先问 {@code PackageManager} 这个包在不在，
 * 不在就整档判 {@link RadioAvailability#LEVEL_UNSUPPORTED}，<b>一次 bindService 都不发</b>——
 * 车上没有一个服务的话，反复 bind 只会留下系统日志里的失败记录与无谓的进程唤醒。
 *
 * <p><b>绑定不带权限</b>：观察到的服务 {@code onBind} 直接返回 Stub，没有
 * {@code getCallingUid} / {@code enforcePermission} 一类校验，因此本工程<b>不需要</b>
 * 任何新权限（{@code AndroidManifest.xml} 本轮零 diff）。反过来也说明：客户端的
 * 权限声明对这条通道没有任何作用，加权限只会无谓地抬高安装门槛。
 *
 * <p><b>绑定后的两件事</b>：①查一次接口描述符，认不出就判
 * {@link RadioAvailability#LEVEL_MISMATCH} 并且不碰任何写接口（防止拿垃圾读数当真相）；
 * ②在绑定回调里补一次「打开」（码 1），因为该服务的调频接口都要求内部播放态已建立
 * （观察到的实现里 {@code setFrequency} 首句就判 {@code started()}）。这一步失败不算致命：
 * 有些固件进来就是开着的，此时码 1 返回 false 但读写都正常，因此不改判可用性。
 *
 * <p><b>线程</b>：所有回调由系统在主线程投递；本类只做赋值与状态推进，
 * 不开线程、不做 IO、不落盘。上层要轮询读数请自己在主线程定时读
 * （{@link #readSnapshot()} 是同步 transact，Binder 单次往返在车机上是个位数毫秒）。
 */
public final class RadioServiceClient implements IRadioLink {

    private static final String TAG = "RadioClient";

    /** 当前线缆；null 表示没绑上。 */
    private volatile RadioBinderWire wire;
    /** 当前可用性等级。 */
    private volatile int level = RadioAvailability.LEVEL_IDLE;
    /** 包在不在（构造时问一次，之后不重复问）。 */
    private final boolean installed;
    private LevelListener listener;
    /** 已经发起过一次绑定（避免重复 bind 触发系统的重复回调）。 */
    private boolean bindRequested;

    private final Context app;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RadioBinderWire fresh = new RadioBinderWire(service);
            wire = fresh;
            boolean descriptorOk = fresh.descriptorMatches();
            setLevel(RadioAvailability.levelOf(true, true, descriptorOk));
            if (!descriptorOk) {
                AppLog.w(TAG, "收音机接口描述符不匹配，已停用该来源");
                return;
            }
            openRadioQuietly();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            RadioBinderWire old = wire;
            wire = null;
            if (old != null) {
                old.invalidate();
            }
            // 进程还在但连接断了：系统会在资源恢复后自己重连，等级退回「连接中」
            setLevel(RadioAvailability.levelOf(installed, false, false));
        }
    };

    /**
     * @param context 任意 Context；内部只留应用上下文
     */
    public RadioServiceClient(Context context) {
        Context appContext = context == null ? null : context.getApplicationContext();
        this.app = appContext != null ? appContext : context;
        this.installed = packageInstalled(this.app);
        this.level = RadioAvailability.levelOf(installed, false, false);
    }

    /** 挂连接状态回调；传 null 表示不关心。 */
    @Override
    public void setListener(LevelListener l) {
        this.listener = l;
        if (l != null) {
            l.onLevelChanged(level);
        }
    }

    /** 当前可用性等级。 */
    @Override
    public int level() {
        return level;
    }

    /** 当前能不能调（等级为 READY）。 */
    @Override
    public boolean canControl() {
        return RadioAvailability.canControl(level);
    }

    /** 这个包在不在本车机上。 */
    @Override
    public boolean installed() {
        return installed;
    }

    /**
     * 发起绑定（幂等）。不在的车机上直接返回，一次 bindService 都不发。
     *
     * <p><b>返回 true 只代表「请求已发出」</b>：真正能不能调要等
     * {@code onServiceConnected} 把等级推到 {@link RadioAvailability#LEVEL_READY}。
     * 调用方要判定「切过去成没成」，只能看等级变化（{@link #setListener}）或超时，
     * 「第一次点收音机必失败」正是把这两件事当成了一件事。
     *
     * @return true 表示绑定请求已发出；false 表示发不出去（本机没有这个服务 / 系统拒绝）
     */
    @Override
    public boolean connect() {
        if (!installed || app == null) {
            return false;
        }
        if (bindRequested && wire != null) {
            return true;
        }
        bindRequested = true;
        try {
            Intent intent = new Intent(RadioProtocol.ACTION);
            intent.addCategory(RadioProtocol.CATEGORY);
            intent.setClassName(RadioProtocol.PKG, RadioProtocol.SERVICE);
            boolean bound = app.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!bound) {
                // 绑不上不改判「没有这个服务」：包在、只是这一刻绑不动（系统资源紧张）
                AppLog.w(TAG, "收音机绑定未成功");
                setLevel(RadioAvailability.levelOf(installed, false, false));
            }
            return bound;
        } catch (Throwable t) {
            AppLog.w(TAG, "收音机绑定异常: " + typeOf(t));
            setLevel(RadioAvailability.levelOf(installed, false, false));
            return false;
        }
    }

    /** 断开绑定；可重复调用。 */
    @Override
    public void disconnect() {
        RadioBinderWire old = wire;
        wire = null;
        bindRequested = false;
        if (old != null) {
            old.invalidate();
        }
        if (app != null) {
            try {
                app.unbindService(connection);
            } catch (Throwable ignored) {
                // 没绑上时 unbind 会抛 IllegalArgumentException，属正常路径
            }
        }
        setLevel(RadioAvailability.levelOf(installed, false, false));
    }

    /**
     * 一条可用的会话：线缆没绑上时返回一个 {@code connected()==false} 的会话
     * （内部每个方法都会返回「未连接」，不会崩）。
     */
    @Override
    public RadioSession session() {
        return new RadioSession(wirePresent());
    }

    /** 读一次快照（同步）。未连接时返回不可用快照。 */
    @Override
    public RadioSnapshot readSnapshot() {
        return session().readSnapshot();
    }

    /**
     * 释放：断开绑定并摘掉回调。桌面销毁时调。
     */
    @Override
    public void release() {
        listener = null;
        disconnect();
    }

    // ---------------- 内部 ----------------

    /** 取一条线缆：真绑上了给真的，没绑上给 null（{@link RadioSession} 认 null）。 */
    private RadioWire wirePresent() {
        return wire;
    }

    /**
     * 绑定成功后补一次打开（码 1）。
     *
     * <p>失败<b>不</b>改判可用性：观察到的服务实现里 {@code openRadioAsync} 在
     * 「已经开着」的分支会返回 true，而老固件可能压根没有这条路径；
     * 拿它的成败当可用性判据会出现「明明是能用的车机被判成不可用」。
     * 真正的判据是接下来的读接口能不能读到值——那由 {@link #readSnapshot()} 体现。
     */
    private void openRadioQuietly() {
        RadioSession session = session();
        boolean opened = session.openRadio().ok;
        AppLog.w(TAG, "收音机打开请求 " + (opened ? "已受理" : "未被受理") + "，以读接口为准");
    }

    private void setLevel(int next) {
        if (level == next) {
            return;
        }
        level = next;
        LevelListener current = listener;
        if (current != null) {
            current.onLevelChanged(next);
        }
    }

    /** 包是否已安装；Context 为空或无包管理器时返回 false。 */
    private static boolean packageInstalled(Context context) {
        if (context == null) {
            return false;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            pm.getPackageInfo(RadioProtocol.PKG, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 异常类型名（不记消息体，避免把包名 / 路径带进日志）。 */
    private static String typeOf(Throwable t) {
        return t == null ? "unknown" : t.getClass().getSimpleName();
    }
}
