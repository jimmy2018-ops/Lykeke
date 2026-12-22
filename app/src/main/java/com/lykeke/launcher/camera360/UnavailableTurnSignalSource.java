package com.lykeke.launcher.camera360;

/**
 *
 * <p><b>它不是占位空壳，而是当前唯一诚实的答案</b>：
 * {@link #isAvailable()} 恒 false、{@link #read()} 恒 {@link #SIDE_NONE}、
 * {@link #reason()} 给一句能贴到界面上的原因。界面靠这三样把「转向灯触发」置灰，
 * 而不是给一个永远返回「没打灯」的假源——后者会让用户以为配了就会生效，
 * 真到车上拨灯没反应，又变成一桩「说支持其实不支持」的账。
 *
 * <p><b>将来怎么换掉它</b>：写一个新的 {@link TurnSignalSource} 实现
 * （广播解析 / 厂商属性 / Binder 回调都行），调
 * {@link Camera360Controller#setTurnSignalSource(TurnSignalSource)} 装上即可，
 * 界面与配置键一个字都不用改。这也是本类存在的意义：把「没有信号」这件事
 * 收成一个可替换的零件，而不是散在界面里的 if 判断。
 *
 * <p>线程安全：无状态常量，可被任意线程共享。
 */
public final class UnavailableTurnSignalSource implements TurnSignalSource {

    /** 界面上那一句原因：说清楚「不是没做，是本机读不到」。 */
    public static final String REASON = "本机没有转向灯信号源（无公开广播、厂商 SDK 枚举里也没有转向灯）";

    /** 进程内共享实例：本类无状态，重复构造没有意义。 */
    private static final UnavailableTurnSignalSource INSTANCE = new UnavailableTurnSignalSource();

    private UnavailableTurnSignalSource() {
    }

    /**
     * 取共享实例。
     *
     * @return 恒为同一个无状态实例
     */
    public static TurnSignalSource get() {
        return INSTANCE;
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public int read() {
        return SIDE_NONE;
    }

    @Override
    public String reason() {
        return REASON;
    }
}
