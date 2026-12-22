package com.lykeke.launcher;

import android.content.Context;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.data.HvacWriteChannelImpl;
import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.data.ParkingState;
import com.lykeke.launcher.data.VendorWriteProbe;
import com.lykeke.launcher.ui.IHvacWritePort;

/**
 *
 * <p><b>它为什么在这里</b>：{@code ui/ProbeWriteAction} 不许 import {@code data/}
 * （{@code ARCHITECTURE.md} §1.2）。本类与 {@link VendorProbeEntry} 同包，
 * 天然可以同时认识 {@code ui} 的契约与 {@code data} 的实现，是构造注入的装配点。
 *
 * <p><b>它做的四件事，一件也不多做</b>：
 * <ol>
 *   <li>{@link #probeField()} —— 转问 {@link HvacWriteChannelImpl#probeField()}，字段编号不在这里重写一遍；</li>
 *   <li>{@link #currentPowerValue()} —— <b>只认车辆信号源当下的回报</b>；</li>
 *   <li>{@link #staticReady()} —— 静态三步（类 / 方法 / 权限），只读；</li>
 *   <li>{@link #writeBack(int)} —— 第 ④ 步，值由调用方给。</li>
 * </ol>
 *
 * <p><b>当前值为什么必须问信号源</b>：缺陷 1 的根因就是这里原先拿了个常数 0。
 * {@code ClimateModel} 里缓存的那份 {@code power} 也不行——它是「上次读到的 / 演示态默认值」，
 * 用户可能根本没点过。所以判据只有一条：车辆信号源<b>这一秒</b>回报的状态。
 * 演示态（没注入信号源）或这一秒读不到，一律返回 {@code null}；页面据此
 * <b>只做静态三步、不做第 ④ 步</b>，绝不猜一个值去改车。
 *
 * <p><b>零多余外联零落盘</b>：只读信号源与 {@link ParkingState} 的内存字段，不写盘、不联网。
 */
final class ProbeWriteBridge implements IHvacWritePort {

    /** 任意 Context；内部只留 application context。 */
    private final Context context;

    /**
     * @param context 宿主 Context，可为 null（此时读不到当前值，按钮因静态三步不过而置灰）
     */
    ProbeWriteBridge(Context context) {
        this.context = context == null ? null : context.getApplicationContext();
    }

    @Override
    public int probeField() {
        return HvacWriteChannelImpl.probeField();
    }

    /**
     * 空调总开关的真实当前值。
     *
     * <p>直问 {@link ClimateModel} 的<b>信号源</b>，不读模型里缓存的快照：缓存那份是
     * 「上次读到的，或者是演示态默认值」，而演示态的默认值恰好是「开」——
     * 车上其实关着的时候把它写回去，等于替用户把空调打开。
     *
     * @return 1 / 0；演示态、信号源未就绪、这一秒读不到，一律 {@code null}
     */
    @Override
    public Integer currentPowerValue() {
        ClimateState live = readLiveState();
        if (live == null) {
            return null;
        }
        return Integer.valueOf(live.power ? 1 : 0);
    }

    @Override
    public boolean staticReady() {
        if (context == null) {
            return false;
        }
        return VendorWriteProbe.probe(context,
                new IHvacWriteChannel.HvacWrite(HvacWriteChannelImpl.probeField(), 0), false)
                .stage == VendorWriteProbe.Stage.STATIC_ONLY;
    }

    @Override
    public boolean parked() {
        return ParkingState.isParkedConfirmed();
    }

    /**
     * 第 ④ 步：把调用方给的当前值写回一次。
     *
     * <p>走 {@link VendorWriteProbe#probe} 而不是自己反射调一次：这一步要验的正是
     * 「四步探测能不能走完」，而写通路的开关也由它说了算。绕过它自己调成功，
     * 结论是「另一次调用成功了」，不是「写通路可用」。
     *
     * @param power 要写回的值，必须是 {@link #currentPowerValue()} 给出的那个数
     * @return {@code null} 表示写成了；非 null 是探测给出的人话原因，原样交给页面，不另造措辞
     */
    @Override
    public String writeBack(int power) {
        if (context == null) {
            return "没有上下文";
        }
        VendorWriteProbe.Verdict verdict = VendorWriteProbe.probe(context,
                new IHvacWriteChannel.HvacWrite(probeField(), power), true);
        return verdict.stage == VendorWriteProbe.Stage.PASSED ? null : verdict.reason;
    }

    /**
     * 读一次车辆信号源的实时快照。
     *
     * <p>为什么走 {@code getSignalSource().readState()} 而不是 {@code HvacController.getState()}：
     * 后者是模型缓存值（演示态下是出厂默认值），前者才是「这一秒车上是什么」。
     * 演示态下模型持的是 {@code NO_SIGNAL_SOURCE}，它返回 null，本方法随之返回 null。
     *
     * @return 实时快照；演示态或读不到时为 null
     */
    private ClimateState readLiveState() {
        if (context == null) {
            return null;
        }
        try {
            ClimateModel model = ClimateModel.getInstance(context);
            ClimateModel.ClimateSignalSource source = model == null ? null : model.getSignalSource();
            return source == null ? null : source.readState();
        } catch (RuntimeException e) {
            // 信号源是反射实现的，坏掉不能拖垮诊断页：读不到就等于「没有当前值」
            return null;
        }
    }
}
