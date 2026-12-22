package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>默认什么都不强制停止</b>：{@link #onSteeringKey(int)} 恒返回
 * {@link Decision#LAUNCH_NAVIGATION}。不看键码、不看开关——「杀不杀」这件事
 * 在默认档上根本没有代码路径可以走到 {@link ISteeringKeyPolicy.ForceStop}。
 *
 * <p><b>为什么连「按开关决定」都不写在这里</b>：如果这里留一句
 * {@code if (forceStopEnabled) return FORCE_STOP_THEN_LAUNCH}，那「用户有没有开」
 * 就成了一个必须被记得处理的隐式状态；忘一次就是悄悄杀用户的应用。
 * 需要杀的那一档由另一个类 {@code data/SteeringKeyForcePolicy} 承担，
 * 装配时才替换——默认实现里结构上就没有那个分支。
 *
 * <p><b>它的价值不只是「安全」</b>：它也回答了「这个键到底归谁」。
 * 转向盘键默认被本工程认领成「拉起导航」，用户按一下导航就起来，
 * 而不是既没反应、又不知道去哪配。
 *
 * <p>零 Android import，可在 JVM 单测里直接断言。
 */
public final class NoForceStopPolicy implements ISteeringKeyPolicy {

    /** 只拉起导航这一档的人话说明（界面开关旁要写的那句）。 */
    public static final String SUMMARY =
            "只拉起本工程导航，不关闭任何其他应用";

    /** 强制停止那一档的风险说明（开关旁必须逐字显示）。 */
    public static final String FORCE_STOP_RISK =
            "会强行关闭别的应用，可能丢数据：正在播的歌、未保存的导航路线都会中断";

    @Override
    public Decision onSteeringKey(int keyCode) {
        // 键码不参与判定：默认档对任何一个键都只做同一件事
        return Decision.LAUNCH_NAVIGATION;
    }

    /** 本策略是否可能强制停止别的应用；恒为 false。 */
    public boolean mayForceStop() {
        return false;
    }
}
