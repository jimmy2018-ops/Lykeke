package com.lykeke.launcher.radio;

import java.util.List;

/**
 * Binder 调用的最窄缝（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>为什么要这道缝</b>：{@code android.os.Parcel} 与 {@code IBinder} 都是 native 对象，
 * JVM 单测里既构造不出来也调不动。而验收要求「单测覆盖协议打包 / 解包（假 Binder）」——
 * 唯一的做法是把「真正 transact 的那个动作」抽成一个接口，生产实现走
 * {@link android.os.IBinder#transact}，单测实现记录「收到了哪条 {@link RadioCall}、
 * 回了什么」。
 *
 * <p><b>接口只有三句</b>：参数与返回值都用本包的纯 Java 类型，因此本接口与它的所有
 * 实现都能在 JVM 上跑；协议的形状（写几个 int、回包怎么解）全部落在
 * {@link RadioCall} / {@link RadioReply} / {@link RadioStations} 里，不在实现里。
 *
 * <p><b>实现必须不抛</b>：调用点全部按「返回 null 表示这次没成」处理。
 * transact 抛 {@code RemoteException} / {@code DeadObjectException} 是常态
 * （服务被系统回收、车机休眠），把它漏出来就是一次崩溃。
 */
public interface RadioWire {

    /**
     * 发一次调用并取回包。
     *
     * @param call 调用（码 + 形参）
     * @return 回包；服务不在、transact 失败、对方不认描述符时返回 null
     */
    RadioReply transact(RadioCall call);

    /**
     * 对方回的接口描述符是否与 {@link RadioProtocol#DESCRIPTOR} 一致。
     *
     * <p>用于识别「绑上了但不是我们要的那个服务」。查询本身也是失败即 false，
     * 不抛异常。
     *
     * @return 一致返回 true
     */
    boolean descriptorMatches();

    /**
     * 发一条「带回调位」的调用（码 1 / 2 专属）。
     *
     * <p><b>为什么单独一句而不是给 {@link RadioCall} 加枚举参数</b>：回调位的实际写入
     * 依赖 {@code android.os.Binder}，只有生产实现做得到；把它整段放进实现，
     * {@link RadioCall} 就仍然是纯数据，单测能对着「哪条码走了带回调那条路」逐条钉死。
     *
     * @param code 调用序号（只应是 {@link RadioProtocol#TX_OPEN_RADIO}
     *             或 {@link RadioProtocol#TX_CLOSE_RADIO}）
     * @return 回包；失败返回 null
     */
    RadioReply transactWithCallback(int code);

    /**
     * 发一条「回包是站点列表」的调用（码 14 / 15 / 16 专属）。
     *
     * <p><b>为什么不能塞进 {@link #transact}</b>：那三个码的回包不是 1 个 int，
     * 而是 {@code writeTypedList} 的条目序列。让 {@link #transact} 返回一个 int 再猜
     * 「这个 int 是不是列表长度」必然出错——同一个位置在码 14 上是条目数、在码 17 上是成败。
     * 分流做在接口上，调用点就不可能走错。
     *
     * @param call 调用（只应是那三个读列表的码）
     * @return 站点表（可能是空表）；服务不在或读取失败返回 <b>null</b>
     */
    List<RadioStation> transactStations(RadioCall call);
}
