package com.lykeke.launcher.vehicle;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.lykeke.launcher.desktop.VehicleCardView;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 车辆信号绑定器：把 {@link Probe} 的探测结果接到车辆卡片（domain 层）。
 *
 * <p>数据只来自 Probe 的四条本地公开途径（系统属性 / Build 序列号 / binder 车辆服务 /
 * 导航意图广播），不依赖任何厂商开放平台的云端鉴权密钥。
 * 探测结果只用于回答「有没有」和「身份是什么」，卡片上的挡位/续航等数值没有数据源时
 * 一律保持占位符 —— 本类不编造任何车辆数据。
 *
 * <p>分层：本类属于 domain 层，不 import 任何 View 类型以外的 ui 资源，也不读视图内部状态；
 * {@link VehicleCardView} 只负责把传进来的文本画出来。
 *
 * <p>老车机约束：Probe 会扫包、读 binder 服务，耗时不可控，因此一律放后台线程，
 * 探测结果缓存在内存中，同一进程内只探一次；视图用完即弃，用弱引用持有，不拖住 Activity。
 */
public final class VehicleSignalBinder implements IVehicleSignalBinder {

    private static final String TAG = "VehicleSignalBinder";

    /** 身份脱敏后保留的尾部字符数。 */
    private static final int MASK_KEEP = 4;

    private static volatile VehicleSignalBinder instance;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean probing = new AtomicBoolean(false);

    /** 探测报告；null 表示还没探过或探测失败。 */
    private volatile Probe.Report report;

    /** 最近一次绑定请求的卡片；卡片销毁后弱引用自动失效。 */
    private volatile WeakReference<VehicleCardView> boundView = new WeakReference<VehicleCardView>(null);

    private VehicleSignalBinder(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** 进程内单例：探测开销大且结果与实例无关，没必要每次进车辆模式都重探。 */
    public static VehicleSignalBinder getInstance(Context context) {
        if (instance == null) {
            synchronized (VehicleSignalBinder.class) {
                if (instance == null) {
                    instance = new VehicleSignalBinder(context);
                }
            }
        }
        return instance;
    }

    // ---------------- 契约实现 ----------------

    @Override
    public void bind(VehicleCardView view) {
        if (view == null) {
            return;
        }
        boundView = new WeakReference<VehicleCardView>(view);
        Probe.Report snapshot = report;
        if (snapshot != null) {
            render(view, snapshot);
            return;
        }
        view.showProbing();
        startProbe();
    }

    @Override
    public boolean hasIdentity() {
        Probe.Report snapshot = report;
        return snapshot != null && snapshot.gotIdentity;
    }

    @Override
    public boolean hasSignal() {
        Probe.Report snapshot = report;
        return snapshot != null && snapshot.gotSignal;
    }

    // ---------------- 探测调度 ----------------

    /** 后台探测一次；已在进行中则直接返回，避免重复扫包拖慢首屏。 */
    private void startProbe() {
        if (!probing.compareAndSet(false, true)) {
            return;
        }
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                Probe.Report result = null;
                try {
                    result = Probe.run(appContext);
                } catch (RuntimeException e) {
                    // 探测失败不编造数据：卡片停在「本固件未开放车辆信号」
                    Log.w(TAG, "车辆信号探测失败", e);
                }
                report = result;
                probing.set(false);
                postRender(result);
            }
        }, "vehicle-signal-probe");
        worker.start();
    }

    private void postRender(final Probe.Report result) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                VehicleCardView view = boundView.get();
                if (view != null) {
                    render(view, result);
                }
            }
        });
    }

    // ---------------- 渲染映射 ----------------

    private static void render(VehicleCardView view, Probe.Report report) {
        view.setIdentityText(maskedIdentity(report));
        if (report != null && report.gotSignal) {
            view.showSignalAvailable(signalText(report));
        } else {
            view.showSignalUnavailable();
        }
    }

    /**
     * 取车辆身份并脱敏。VIN 优先于序列号；都没有时返回 null，由卡片显示「身份不可读」。
     *
     * <p>只保留尾部 {@link #MASK_KEEP} 位：车机上屏和日志一样按敏感信息处理，
     * 露出全部 VIN 没有收益。
     */
    static String maskedIdentity(Probe.Report report) {
        String vin = valueOf(report, "属性 ro.boot.vin");
        if (vin == null) {
            vin = valueOf(report, "属性 ro.vin");
        }
        if (vin != null) {
            return "VIN " + mask(vin);
        }
        String serial = valueOf(report, "Build.getSerial()");
        return serial == null ? null : "序列号 " + mask(serial);
    }

    /** 信号来源文案：按 Probe 的两条信号途径如实描述，两条都通就都写。 */
    static String signalText(Probe.Report report) {
        boolean service = isOk(report, "binder 车辆服务");
        boolean navi = isOk(report, "导航意图接口");
        if (service && navi) {
            return "信号服务、导航广播可用";
        }
        if (service) {
            return "车辆信号服务可用";
        }
        if (navi) {
            return "导航广播接口可用";
        }
        return "车辆信号可用";
    }

    /** 掩码：保留尾部若干位，其余用 * 覆盖；过短的值整体隐去。 */
    static String mask(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= MASK_KEEP) {
            return "****";
        }
        return "****" + trimmed.substring(trimmed.length() - MASK_KEEP);
    }

    private static String valueOf(Probe.Report report, String findingName) {
        if (report == null) {
            return null;
        }
        for (Probe.Finding finding : report.findings) {
            if (finding.ok && findingName.equals(finding.name)) {
                return finding.detail;
            }
        }
        return null;
    }

    private static boolean isOk(Probe.Report report, String findingName) {
        if (report == null) {
            return false;
        }
        for (Probe.Finding finding : report.findings) {
            if (finding.ok && findingName.equals(finding.name)) {
                return true;
            }
        }
        return false;
    }
}
