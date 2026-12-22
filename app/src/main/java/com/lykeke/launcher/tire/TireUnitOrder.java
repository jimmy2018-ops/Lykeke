package com.lykeke.launcher.tire;

import com.lykeke.launcher.desktop.CardStateMapper;

/**
 * 胎压单位的循环顺序（domain 层纯函数，零 android 依赖）。
 *
 * <p><b>为什么单独一个类</b>：单位循环是「按一下换一档」这条交互的全部规则，
 * 它必须能在 JVM 上被直接单测——而调用它的 {@code desktop/TireHost} 要持
 * {@code Context} 与 {@code Handler}，在纯 JVM 上建不出来。规则抽到本类之后，
 * 「按三下回到原处」这条不变式就有了可自动化的落点。
 *
 * <p><b>只认既有三档</b>：取值一律来自 {@link CardStateMapper#UNIT_BAR} 等三个常量，
 * 本类不定义新编号，也不新增单位——多一档就要多一套换算与标定，
 * 不是本轮该自己决定的事（差距表 #92 只要求 bar / psi / kPa）。
 *
 * <p><b>非法入参回退 bar</b>：与 {@code TireSettings#unit} 的「存坏了回退出厂档」
 * 同一条口径，不另立规矩。
 */
public final class TireUnitOrder {

    private TireUnitOrder() {
    }

    /**
     * 下一档单位。
     *
     * <p>顺序固定为 bar → psi → kPa → bar。三档循环，按三下必然回到原处，
     * 不存在「走丢」的状态；这也是为什么入口做成「下一个」而不是「选一个」——
     * 方向键只需要一个落点，不必再摊开一层选择。
     *
     * @param current 当前单位；非法值按 bar 处理
     * @return 下一档单位，永不为非法值
     */
    public static int nextUnit(int current) {
        switch (current) {
            case CardStateMapper.UNIT_BAR:
                return CardStateMapper.UNIT_PSI;
            case CardStateMapper.UNIT_PSI:
                return CardStateMapper.UNIT_KPA;
            case CardStateMapper.UNIT_KPA:
                return CardStateMapper.UNIT_BAR;
            default:
                return CardStateMapper.UNIT_BAR;
        }
    }
}
