package com.lykeke.launcher.navi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;

import com.lykeke.launcher.amap.AmapBridge;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 从高德车机版广播取红绿灯灯态的信号源（data 层实现）。
 *
 * <p><b>数据从哪来</b>：{@code AUTONAVI_STANDARD_BROADCAST_SEND} 里
 * {@code KEY_TYPE = 60073}（{@code 0xEAA9}）的那一帧。字段与码值的依据写在
 * {@link AmapTrafficLightParser} 的类注释里（实测报文 + 反编译常量互相印证），
 * 本类只手把手地做三件事：<b>注册接收器 → 把 {@code Bundle} 拍平成 {@code Map} →
 * 把解包结果留着并通知监听者</b>。
 *
 * <p><b>为什么不去改 {@code amap/} 的既有分发</b>：{@code AmapBridge} 的
 * {@code GuideListener} / {@code TmcListener} 两张表都没有「信号灯」这一路，
 * 往既有接口加方法是改既有广播契约（三处无关消费方要跟着改）。这里改为在
 * {@code navi/} 内<b>新增一个同 action 的接收器</b>：广播是 1 对多，多一个只读的
 * 收听者对高德那条链没有任何影响，{@code amap/} 一行未动。
 *
 * <p><b>「无信号不占位」怎么落地</b>：没有收到可画的灯态帧时 {@link #isReady()} 为 false、
 * {@link #current()} 为 null；收到 {@code clearLights} / {@code EXTRA_CLEAR_LIGHTS}
 * 或读秒归零时，灯态被清成 null 并通知一次，界面随即整块 {@code GONE}。
 *
 * <p><b>生命周期</b>：接收器按「有没有人听」起停，不常驻——第一个监听者登记时注册，
 * 最后一个注销时摘掉。桌面卡片会随模式切换反复 inflate，靠这条计数既不漏注册也不空转。
 */
public final class AmapTrafficLightSource implements TrafficLightSource {

    /** 接收器起停的锁与引用（系统 registerReceiver 必须在 Looper 线程成对调用）。 */
    private static final Object LOCK = new Object();
    private static AmapTrafficLightSource shared;

    private final Context context;
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private BroadcastReceiver receiver;
    private TrafficLight current;

    private AmapTrafficLightSource(Context context) {
        this.context = context;
    }

    /**
     * 取进程内的共享实例。
     *
     * @param context 任意 Context（内部取 application context）；null 时返回
     *                {@link TrafficLightSource#UNAVAILABLE}
     * @return 信号源，永不为 null
     */
    public static TrafficLightSource get(Context context) {
        if (context == null) {
            return TrafficLightSource.UNAVAILABLE;
        }
        synchronized (LOCK) {
            if (shared == null) {
                Context app = context.getApplicationContext();
                shared = new AmapTrafficLightSource(app != null ? app : context);
            }
            return shared;
        }
    }

    @Override
    public boolean isReady() {
        TrafficLight light = current;
        return light != null && light.isDrawable();
    }

    @Override
    public TrafficLight current() {
        return isReady() ? current : null;
    }

    @Override
    public void addListener(Listener listener) {
        if (listener == null) {
            return;
        }
        listeners.add(listener);
        startReceiving();
        // 登记即回一次当前态：晚挂上来的视图不必等下一帧广播
        listener.onTrafficLightChanged(current());
    }

    @Override
    public void removeListener(Listener listener) {
        if (listener == null) {
            return;
        }
        listeners.remove(listener);
        if (listeners.isEmpty()) {
            stopReceiving();
        }
    }

    private void startReceiving() {
        synchronized (LOCK) {
            if (receiver != null) {
                return;
            }
            receiver = new Receiver();
            try {
                context.registerReceiver(receiver, new IntentFilter(AmapBridge.ACTION_AMAP_SEND));
            } catch (Exception e) {
                // 注册失败（进程正要退出 / 载体被回收）就地退化成「本机无此信号」，
                // 不往上抛：灯态是可选增强，不该把桌面带崩。
                receiver = null;
            }
        }
    }

    private void stopReceiving() {
        synchronized (LOCK) {
            if (receiver == null) {
                return;
            }
            try {
                context.unregisterReceiver(receiver);
            } catch (Exception ignored) {
                // 已经摘过（系统重建接收器时会出现），不必二次处理
            }
            receiver = null;
            current = null;
        }
    }

    /** 广播 → Map → 纯函数解包 → 留档并通知。 */
    void onAmapFrame(Bundle extras) {
        if (extras == null) {
            return;
        }
        Map<String, Object> values = flatten(extras);
        if (!AmapTrafficLightParser.isTrafficLightFrame(values)) {
            return;
        }
        apply(AmapTrafficLightParser.parse(values));
    }

    /**
     * 换一版灯态并通知。
     *
     * <p>同一份灯态重复到达时不再通知：高德会连发多帧相同读数，
     * 每次都刷一遍数字只会让读秒看起来在抖。
     */
    void apply(TrafficLight light) {
        TrafficLight next = (light != null && light.isDrawable()) ? light : null;
        if (sameAsCurrent(next)) {
            return;
        }
        current = next;
        for (Listener listener : listeners) {
            listener.onTrafficLightChanged(next);
        }
    }

    private boolean sameAsCurrent(TrafficLight next) {
        TrafficLight now = current;
        if (next == null || now == null) {
            return next == now;
        }
        return next.lamp() == now.lamp()
                && next.remainingSeconds() == now.remainingSeconds()
                && next.totalSeconds() == now.totalSeconds();
    }

    /**
     * {@code Bundle} → {@code Map}（只取本协议用到的 key）。
     *
     * <p>{@code Bundle.get(String)} 保留原类型（{@code Integer} / {@code Boolean} / {@code String}），
     * 因此下游纯函数不必关心 extra 是哪一档装箱类型。{@code Bundle} 在 JVM 单测里是空桩，
     * 所以本方法不承担任何解析语义——解析全在 {@link AmapTrafficLightParser}。
     */
    static Map<String, Object> flatten(Bundle extras) {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        copy(extras, values, AmapTrafficLightParser.KEY_KEY_TYPE);
        copy(extras, values, AmapTrafficLightParser.KEY_STATUS);
        copy(extras, values, AmapTrafficLightParser.KEY_RED_COUNTDOWN);
        copy(extras, values, AmapTrafficLightParser.KEY_GREEN_LAST_SECOND);
        copy(extras, values, AmapTrafficLightParser.KEY_CLEAR);
        copy(extras, values, AmapTrafficLightParser.KEY_CLEAR_ALT);
        return values;
    }

    private static void copy(Bundle extras, Map<String, Object> values, String key) {
        if (!extras.containsKey(key)) {
            return;
        }
        Object value = extras.get(key);
        if (value != null) {
            values.put(key, value);
        }
    }

    /** 信号灯接收器：只把 extras 交给宿主，自己不留状态。 */
    private final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (intent == null || !AmapBridge.ACTION_AMAP_SEND.equals(intent.getAction())) {
                return;
            }
            onAmapFrame(intent.getExtras());
        }
    }
}
