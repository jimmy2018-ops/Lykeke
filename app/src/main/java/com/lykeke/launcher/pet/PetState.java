package com.lykeke.launcher.pet;

/**
 * 桌宠的四种状态（纯枚举，零 Android 依赖）。
 *
 * <p>四态不是「四套皮肤」，而是<b>同一个自绘形象的四种表现</b>：形状、亮度、位移三样组合
 * 出来就够了，不需要四套图像资源。状态怎么进、什么时候出全在 {@link PetStateMachine}。
 *
 * <p><b>为什么把呼吸周期挂在枚举上</b>：动画进度是「当前状态的进度」，周期与状态一一对应。
 * 放进这里之后，皮肤只认 {@link #cycleMs()} 一个数，不必各自写死 4000 / 600 / 8000 / 900。
 */
public enum PetState {

    /** 待机：眼睛半睁，光晕整体缓慢呼吸。默认态。 */
    IDLE(4000L),

    /** 活动：正在播音乐，眼睛睁大，光晕按节拍脉动。 */
    ACTIVE(600L),

    /** 休眠：长时间无操作，眼睛闭成两条弧，光晕压暗，旁边飘两个小点。 */
    SLEEPING(8000L),

    /** 提醒：有事件（连接中 / 新通知），眼睛看向用户，外圈闪一下扩散环。 */
    ALERT(900L);

    private final long cycleMs;

    PetState(long cycleMs) {
        this.cycleMs = cycleMs;
    }

    /** 本状态的动画周期（毫秒）。同一个数既给「进度」用，也给「节拍」用。 */
    public long cycleMs() {
        return cycleMs;
    }
}
