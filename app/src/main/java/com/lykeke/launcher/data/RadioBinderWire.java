package com.lykeke.launcher.data;

import android.os.IBinder;
import android.os.Parcel;

import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.radio.RadioCall;
import com.lykeke.launcher.radio.RadioProtocol;
import com.lykeke.launcher.radio.RadioReply;
import com.lykeke.launcher.radio.RadioStation;
import com.lykeke.launcher.radio.RadioStations;
import com.lykeke.launcher.radio.RadioWire;

import java.util.List;

/**
 * 收音机服务的 Binder 线缆（data 层，唯一接触 {@code Parcel} 的地方）。
 *
 * <p><b>合规红线</b>：本工程<b>没有</b> {@code IRadioSvc.java} / {@code IRadioSvcCallback.java} /
 * {@code IFrequency.java} 之类的厂商文件，一个都没有；全部调用一律
 * {@code IBinder.transact(code, data, reply, 0)} 自己组 Parcel。
 * 协议常量在 {@link RadioProtocol}，注释里写明「序号取自对原生服务的观察，非厂商 SDK」。
 * 本类不 import 任何 {@code com.ecarx.*}。
 *
 * <p><b>包结构完全照观察到的顺序</b>（`docs/收音机协议取证.md` §4 / §9.3）：
 * 请求先 {@code writeInterfaceToken}，再按方法写 0 / 1 / 2 个 int（码 1 / 2 写一个回调 Binder）；
 * 回包先 {@code readException}，再按码分两种解——普通码 {@code readInt}，
 * 站点表码（14 / 15 / 16）走 {@code readTypedList}。这两步一次都不能省：
 * 漏了 {@code readException} 会把异常码当成返回值读出来，把「服务抛异常」显示成「播放成功」。
 *
 * <p><b>站点表为什么用 {@code readTypedList} 而不是手写 {@code readInt}</b>：
 * 线上形状是 AOSP {@code Parcel#writeTypedList} 写的（条目数 + 每格的 presence 标记 + 条目本体），
 * 手写这份格式等于把框架的序列化规则重抄一遍。而 {@code IFrequency} 的<b>条目内部</b>
 * 四字段顺序才是取证文档记的协议事实（§9.3），那一段由 {@link RadioStations} 按
 * {@link RadioStations.Reader} 解——它接的正是 {@code Parcel} 的 {@code readInt} /
 * {@code readString}，一行适配就够，且这段逻辑能在 JVM 上单测。
 *
 * <p><b>回调位写 null</b>：码 1 / 2 的回调参数写 {@code writeStrongBinder(null)}。观察到的
 * 服务实现里回调参数第一句就是 {@code if (cb != null) register(cb)}，因此 null 是被容忍的
 * 合法形态，我们既不需要实现厂商的回调接口，也不会出现「服务端回调一个没人应答的 Binder」。
 *
 * <p><b>绝不抛</b>：{@code RemoteException} / {@code DeadObjectException} /
 * {@code IllegalStateException}（Parcel 池耗尽）都是车机上的常态，一律吞掉返回 null。
 * 上层拿到 null 就是「这次没成」，不必自己 try。
 */
public final class RadioBinderWire implements RadioWire {

    private static final String TAG = "RadioWire";

    /** 顶位复用 {@code Bundle} 的 {@code setClassLoader}，让 Parcel 认出对方的类。 */
    private static final int PARCEL_FLAGS = 0;

    /** 绑上之后拿到的 Binder；服务断开时由 {@link #invalidate()} 置空。 */
    private volatile IBinder binder;

    /**
     * @param binder 已绑定的 Binder；null 表示还没绑上（此时所有调用一律返回 null）
     */
    public RadioBinderWire(IBinder binder) {
        this.binder = binder;
    }

    /** 服务断开：此后所有调用返回 null，不抛。 */
    public void invalidate() {
        binder = null;
    }

    /** 当前是否握着一个 Binder。 */
    public boolean alive() {
        IBinder current = binder;
        return current != null && current.isBinderAlive();
    }

    @Override
    public RadioReply transact(RadioCall call) {
        if (call == null) {
            return null;
        }
        if (RadioProtocol.isListCode(call.code)) {
            // 列表码的回包不是 int：走错这条路会把条目数当成返回值。
            // 这里不静默返回一个假 int，而是记一条日志并如实说「这次没成」。
            AppLog.w(TAG, "列表码不许走 transact code=" + call.code);
            return null;
        }
        return send(call, false);
    }

    @Override
    public RadioReply transactWithCallback(int code) {
        return send(RadioCall.of(code), true);
    }

    @Override
    public List<RadioStation> transactStations(RadioCall call) {
        if (call == null || !RadioProtocol.isListCode(call.code)) {
            AppLog.w(TAG, "非列表码不许走 transactStations");
            return null;
        }
        IBinder current = binder;
        if (current == null) {
            return null;
        }
        Parcel data = null;
        Parcel reply = null;
        try {
            data = Parcel.obtain();
            reply = Parcel.obtain();
            data.writeInterfaceToken(RadioProtocol.DESCRIPTOR);
            if (!current.transact(call.code, data, reply, PARCEL_FLAGS)) {
                return null;
            }
            reply.readException();
            return readStations(reply);
        } catch (Throwable t) {
            // 脱敏：只记码号与异常类型名，不记台名、不记频率
            AppLog.w(TAG, "读站点表失败 code=" + call.code + " / " + typeOf(t));
            return null;
        } finally {
            recycle(reply);
            recycle(data);
        }
    }

    @Override
    public boolean descriptorMatches() {
        IBinder current = binder;
        if (current == null) {
            return false;
        }
        Parcel data = null;
        Parcel reply = null;
        try {
            // INTERFACE_TRANSACTION 是个空参调用：AOSP 的 Stub 在 onTransact 里就这一句
            // reply.writeString(DESCRIPTOR)。因此 data 也必须留空——先 writeInterfaceToken
            // 再发它，会让对方按 enforceInterface 口径判我们发错了包。
            data = Parcel.obtain();
            reply = Parcel.obtain();
            if (!current.transact(RadioProtocol.TX_INTERFACE, data, reply, PARCEL_FLAGS)) {
                return false;
            }
            return RadioProtocol.DESCRIPTOR.equals(reply.readString());
        } catch (Throwable t) {
            AppLog.w(TAG, "描述符查询失败: " + typeOf(t));
            return false;
        } finally {
            recycle(reply);
            recycle(data);
        }
    }

    /**
     * 从回包里读站点表。
     *
     * <p>{@code readTypedList} 需要一个 {@code ClassLoader} 才能把每个 {@code IBinder} 换成
     * 对象；本工程<b>没有</b>对方的 {@code IFrequency} 类（红线），所以传 {@code null}
     * 让它先读回原始的 {@code IBinder}——但我们真正要的是字段，于是改成手写一层：
     * {@code readInt()} 读条目数，再按 {@link RadioStations} 的规则逐条读。
     *
     * <p><b>为什么这样做才不违反「不猜编解码」</b>：条目数 / presence 标记是 AOSP
     * {@code writeTypedList} 的公开序列化格式（框架源码级事实），而条目内部的四字段顺序
     * 才是这台车机的协议事实（取证文档 §9.3）。两者都不是猜的。
     *
     * @param reply 已过 {@code readException} 的回包
     * @return 站点表；形状不对时是空表
     */
    private static List<RadioStation> readStations(Parcel reply) {
        return RadioStations.decode(new ParcelReader(reply));
    }

    /**
     * 一次真实 transact。
     *
     * @param call         调用（码 + 形参；形参逐个写成 int）
     * @param withCallback 是否写一个空回调 Binder（码 1 / 2）
     * @return 回包；任一步失败返回 null
     */
    private RadioReply send(RadioCall call, boolean withCallback) {
        IBinder current = binder;
        if (current == null) {
            return null;
        }
        Parcel data = null;
        Parcel reply = null;
        try {
            data = Parcel.obtain();
            reply = Parcel.obtain();
            data.writeInterfaceToken(RadioProtocol.DESCRIPTOR);
            if (withCallback) {
                // 写 null 而不是 new Binder()：观察到的服务实现在注册前先判 if (cb != null)，
                // 传 null 就直接跳过注册——我们既不需要实现厂商的回调接口，也不会有一个
                // 会在服务端被回调、而本端不会应答（于是对方拿 RemoteException）的 Binder。
                data.writeStrongBinder(null);
            } else {
                for (int value : call.payload()) {
                    data.writeInt(value);
                }
            }
            if (!current.transact(call.code, data, reply, PARCEL_FLAGS)) {
                return null;
            }
            reply.readException();
            return RadioReply.of(reply.readInt());
        } catch (Throwable t) {
            // 脱敏：只记码号与异常类型名，不记频率、不记车机标识
            AppLog.w(TAG, "调用失败 code=" + call.code + " / " + typeOf(t));
            return null;
        } finally {
            recycle(reply);
            recycle(data);
        }
    }

    /** 回收 Parcel；回收失败（已被回收 / 池化异常）一律吞掉，不影响本次结果。 */
    private static void recycle(Parcel parcel) {
        if (parcel == null) {
            return;
        }
        try {
            parcel.recycle();
        } catch (Throwable ignored) {
            // 静默：回收失败不该改变「这次调用成没成」
        }
    }

    /** 异常类型名（不记消息体，避免把包名 / 路径带进日志）。 */
    private static String typeOf(Throwable t) {
        return t == null ? "unknown" : t.getClass().getSimpleName();
    }

    /**
     * {@code Parcel} → {@link RadioStations.Reader} 的唯一一处适配。
     *
     * <p>只有两行转发：条目怎么排布是 {@code RadioStations} 的事，这里只管读。
     * 单测拿一个回放器实现同一个接口，就能把条目内部格式逐条钉死，不必碰 {@code Parcel}。
     */
    private static final class ParcelReader implements RadioStations.Reader {
        private final Parcel parcel;

        ParcelReader(Parcel parcel) {
            this.parcel = parcel;
        }

        @Override
        public int readInt() throws RadioStations.Underflow {
            try {
                return parcel.readInt();
            } catch (Throwable t) {
                throw new RadioStations.Underflow("回包提前读完");
            }
        }

        @Override
        public String readString() throws RadioStations.Underflow {
            try {
                return parcel.readString();
            } catch (Throwable t) {
                throw new RadioStations.Underflow("回包提前读完");
            }
        }
    }
}
