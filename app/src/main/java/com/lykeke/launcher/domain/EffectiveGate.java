package com.lykeke.launcher.domain;

/**
 * 生效能力门（domain 层）：全工程问「这个功能能不能开」的唯一入口。
 *
 * 但 {@link CapabilityGate} 是实测单例（版本 + 探针），不该认识一次人工选择；
 * 而判定调用点遍布 UI（磁贴置灰、入口置灰、信号源选路）。若在每个调用点各写一次
 * 「先问档位再问能力门」，迟早会漏掉一处，出现「磁贴灰着、进页面却能用」。
 * 所以把「当前生效的是哪一扇门」收在这一个静态槽里，调用点只调 {@link #get()}。
 *
 * <p><b>为什么是同一个实例、只换档位</b>：调用方（如 {@code ui/PageOverlay}）会把
 * {@link #get()} 的返回值缓存成 final 字段。若每次装档位都换一个新对象，
 * 已经缓存的那份就停在旧档上，界面与判定立刻不一致。因此这里始终返回<b>同一个</b>
 * {@link CarModelGate}，装档位只调它的 {@link CarModelGate#retier}——
 * 任何时刻拿到它的调用方，读到的都是当前档位。
 *
 * <p><b>出厂态等价于原样</b>：{@link CarModelTier#AUTO} 档下
 * {@link CarModelGate#can(int)} 恒等于被装饰者的结论（平台能力一律放行，其余原样转发），
 * 所以「没选过机型」的用户与加本功能之前的判定<b>逐项一致</b>，不存在行为漂移。
 *
 * <p><b>为什么允许静态字段</b>：这是纯静态工具层（与 {@code motion/MotionGate} 同一性质），
 * 不持有 {@code Activity} / {@code View} / {@code Context}，只持有一个无状态判定委托与一个枚举；
 * 「本进程此刻生效的档」全进程只有一个真值，改成实例注入反而会出现两份各说各话。
 * 写入只经 {@link #install(CarModelTier)}。
 */
public final class EffectiveGate {

    /**
     * 全进程唯一的收窄门；档位默认 {@link CarModelTier#AUTO}（＝不干预）。
     *
     * <p>类初始化时就建出来，之后永不替换——理由见类注释「为什么是同一个实例」。
     * 构造只包一层引用，不读盘、不探测，放进类初始化不会拖慢首屏。
     */
    private static final CarModelGate GATE =
            new CarModelGate(CapabilityGate.getInstance(), CarModelTier.AUTO);

    private EffectiveGate() {
    }

    /**
     * 装一档车型档；此后所有 {@link #get()} 的判定立刻按新档答。
     *
     * @param tier 目标档位；null 按 {@link CarModelTier#AUTO}（＝回到纯实测判定）
     */
    public static void install(CarModelTier tier) {
        GATE.retier(tier);
    }

    /**
     * 当前生效的能力门。
     *
     * @return 收窄门，永不为 null；{@link CarModelTier#AUTO} 档时其结论与实测单例逐项相同
     */
    public static ICapabilityGate get() {
        return GATE;
    }

    /**
     * 当前生效的档位（供页面显示用，不参与判定）。
     *
     * @return 档位，永不为 null
     */
    public static CarModelTier tier() {
        return GATE.tier();
    }
}
