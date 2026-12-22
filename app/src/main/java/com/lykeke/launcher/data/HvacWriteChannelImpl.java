package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Method;

/**
 *
 * <p><b>三件事，一件也不多做</b>：
 * <ol>
 *   <li>{@link #isOpen()} —— 直接问 {@link VendorWriteProbe}，不自己攒一份判定；</li>
 *   <li>{@link #send} —— 字段编号 → 候选写方法名 → 反射调一次；</li>
 *   <li>失败给<b>具体到哪一步</b>的中文原因，让调用方能回滚本地状态、让用户看得懂。</li>
 * </ol>
 *
 * <p><b>为什么反射只在这里</b>：{@code climate/HvacController} 只认接口，一行反射都不写
 * （分层红线，见 {@code docs/ARCHITECTURE.md} §1.2）。本类是 {@code data/} 的类，
 * 碰系统是它的本职。
 *
 * <p><b>为什么不自己开权限</b>：通路开不开由 {@link VendorWriteProbe} 的四步探测说了算，
 * 本类<b>只读</b>它的结论。这是「调用方拿不到自己给自己开权限的口子」那个安全红线的落点
 * ——{@link IHvacWriteChannel} 上本来就没有「打开」方法，本类也不提供。
 *
 * <p><b>失败原因分档</b>（调用方与诊断页都按这一档措辞，不另造词）：
 * <ul>
 *   <li>通路没开 → 说「写通路未开启」，并带上探测停在哪一步；</li>
 *   <li>通路开了但这次找不到方法 → 说「找不到方法 X」（字段可能变了）；</li>
 *   <li>反射抛 {@code SecurityException} → 说「权限不足」；</li>
 *   <li>别的异常 → 说调用失败 + 异常类名。</li>
 * </ul>
 *
 * <p><b>线程</b>：{@link #send} 是 {@code synchronized} 的——厂商 SDK 的 setter 未必线程安全，
 * 而空调面板的旋钮回调与 Dock 浮层可能在不同线程上写同一个字段。
 *
 * <p><b>日志脱敏</b>：只写字段名、值档位与结论，不写车辆标识、不写坐标（项目约定 §3.2）。
 */
public final class HvacWriteChannelImpl implements IHvacWriteChannel {

    /** 日志 tag。 */
    private static final String TAG = "HvacWriteChannel";

    /** 探测时用的字段：空调总开关是唯一「写同一值也不改变体感」的开关量。 */
    private static final int PROBE_FIELD = HvacWrite.FIELD_POWER;

    /** 上下文；null 时视作「这里没有车控」，一律拒写。 */
    private final Context context;

    /** 取 SDK 实例的方式；生产走读通路，单测可换。 */
    private final InstanceResolver resolver;

    /**
     * 候选类名（顺序即优先级）。
     *
     * <p>只有单测会传入自造的类名；生产构造一律用 {@link VendorApiCandidates} 那张表。
     * 做成字段而不是在 {@link #findMethod} 里直接读静态表，是为了让「候选表逐条试」
     * 这条逻辑本身能测——否则开发机上四条真候选必然全不通，那条路径永远走不到。
     */
    private final String[] classNames;

    /**
     * 生产构造。
     *
     * @param context 任意 Context；函数内部只留 application context，不留 Activity
     */
    public HvacWriteChannelImpl(Context context) {
        this(context, null, VendorApiCandidates.vehicleApiClassNames());
    }

    /**
     * 可注入依赖的构造（单测用；生产侧不传后两个参数）。
     *
     * @param context     任意 Context
     * @param resolver    取实例的方式；null 时复用 {@link VendorApiResolver}
     * @param classNames  候选类名；null 时用生产候选表
     */
    HvacWriteChannelImpl(Context context, InstanceResolver resolver, String[] classNames) {
        this.context = context == null ? null : context.getApplicationContext();
        this.resolver = resolver != null ? resolver : new VendorResolver();
        this.classNames = classNames != null ? classNames.clone()
                : VendorApiCandidates.vehicleApiClassNames();
    }

    @Override
    public boolean isOpen() {
        return VendorWriteProbe.isOpen();
    }

    /**
     *
     * <p>只查<b>方法存在性</b>，不看写通路开没开：通路是「用户主动跑过探测才开」的会话状态，
     * 而「这台车有没有这一档」是硬件事实，两者不是一回事。把两者混在一起，
     * 用户没跑探测时三个档位会一起显示「不支持」——那是在撒谎。
     *
     * @param field {@code FIELD_*} 之一
     * @return true 表示找得到可用的写方法
     */
    @Override
    public boolean hasMethod(int field) {
        if (field < HvacWrite.FIELD_MIN || field > HvacWrite.FIELD_MAX) {
            return false;
        }
        return findMethod(field) != null;
    }

    /**
     * 下发一次写。返回值语义见 {@link IHvacWriteChannel#send}：null = 成功。
     *
     * <p>顺序不可换：先判通路（没开就一句也不碰 SDK），再找方法，最后真调。
     */
    @Override
    public synchronized String send(HvacWrite write) {
        if (write == null) {
            return "写请求为空";
        }
        if (!write.isKnownField()) {
            return "字段编号不认识：" + write.field();
        }
        if (!isOpen()) {
            return notOpenReason();
        }
        Method method = findMethod(write.field());
        if (method == null) {
            return "找不到方法：" + write.fieldName();
        }
        return invoke(method, write);
    }

    // ---------------- 内部 ----------------

    /** 真调一次，把异常翻成人话。 */
    private String invoke(Method method, HvacWrite write) {
        Object api = resolver == null ? null : resolver.vehicleApi();
        if (api == null) {
            return "取不到车控实例";
        }
        try {
            method.invoke(api, VendorWriteMethod.argumentFor(method, write));
            return null;
        } catch (SecurityException e) {
            AppLog.w(TAG, "写被拒 字段=" + write.fieldName() + " 原因=权限");
            return "权限不足：厂商接口拒绝了这次写入";
        } catch (Throwable t) {
            // 反射把被调方法抛的一切都包进 InvocationTargetException：不剥壳的话
            // 权限被拒会被当成「调用失败：InvocationTargetException」报出去。
            Throwable cause = VendorWriteMethod.unwrap(t);
            if (cause instanceof SecurityException) {
                AppLog.w(TAG, "写被拒 字段=" + write.fieldName() + " 原因=权限");
                return "权限不足：厂商接口拒绝了这次写入";
            }
            AppLog.w(TAG, "写失败 字段=" + write.fieldName()
                    + " 异常=" + cause.getClass().getSimpleName());
            return "调用失败：" + cause.getClass().getSimpleName();
        }
    }

    /**
     * 按当前字段找写方法：类名候选 × 方法名候选，双表逐个试，命中即停。
     *
     * <p>不复用探测阶段缓存的 {@code Method}：探测那次用的字段可能与本次不同
     * （探测固定用总开关），拿它去写温度就是写错字段。
     */
    private Method findMethod(int field) {
        for (int i = 0; i < classNames.length; i++) {
            Method found = VendorWriteMethod.find(classNames[i], field);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** 通路没开时的那句话：带上探测结论，让用户知道卡在哪一步。 */
    private static String notOpenReason() {
        String reason = VendorWriteProbe.reason();
        return reason == null || reason.isEmpty() ? "写通路未开启" : "写通路未开启：" + reason;
    }

    /** 取车控实例的契约：生产走读通路，单测给假 SDK。 */
    interface InstanceResolver {
        /**
         * @return SDK 实例；拿不到返回 null
         */
        Object vehicleApi();
    }

    /** 生产实现：与六个读信号源同一个实例。 */
    private final class VendorResolver implements InstanceResolver {

        @Override
        public Object vehicleApi() {
            return VendorApiResolver.resolveVehicleApi(context);
        }
    }

    /** 探测用字段（诊断页与单测共用一处，别在别处再写一个 4）。 */
    public static int probeField() {
        return PROBE_FIELD;
    }
}
