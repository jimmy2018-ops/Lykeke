package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>为什么先有接口、再谈实现</b>：转向盘键这件事天然有三件：「监听转向盘键 →
 * 停掉正在播的影音 / CarPlay 包 → 拉起自家导航」。
 * 第三件（拉起自家导航）是正当的；前两件在车里<b>会丢用户数据</b>——
 * 强制停止一个正在播歌 / 正在导航投屏的应用，用户那一通操作就没了。
 * 所以本工程的默认实现<b>只做「拉起自家导航」这一件</b>，
 * 「强制停止别的应用」做成<b>可选策略且默认关闭</b>，开关旁写明风险。
 *
 * <p><b>默认实现不许悄悄杀</b>：{@link NoForceStopPolicy} 的
 * {@link #onSteeringKey(int)} 恒返回 {@link Decision#LAUNCH_NAVIGATION}，
 * 一次 {@code killBackgroundProcesses} 都不会发。要杀必须同时满足两件事：
 * 用户显式打开那个开关 <b>且</b> 装了带执行能力的实现（见 {@link SteeringKeyPolicy.ForceStop}）。
 *
 * <p><b>动作号为什么是枚举而不是 int</b>：动作只有两种，写成 int 会诱使人再加一个 3 号
 * 而忘了在默认实现里处置它。枚举强制每个消费点在 {@code switch} 里把所有分支写全。
 *
 * <p>零 Android import，可在 JVM 单测里直接论断「默认实现一次都没杀」。
 */
public interface ISteeringKeyPolicy {

    /**
     * 收到一个转向盘键之后要做什么。
     *
     * <p><b>只有两档</b>：
     * <ul>
     *   <li>{@link #LAUNCH_NAVIGATION}——拉起本工程导航（默认，安全）；</li>
     *   <li>{@link #FORCE_STOP_THEN_LAUNCH}——先强制停止配置的包，再拉起导航
     *       （可选，默认关闭，界面必须写明风险）。</li>
     * </ul>
     * 刻意<b>不</b>给「什么都不做」与「只杀不拉」两档：前者等于这个键失效，
     * 后者等于用户按一下什么都没被拉起来却丢了正在听的歌。
     */
    enum Decision {

        /** 只拉起本工程导航（默认档）。 */
        LAUNCH_NAVIGATION,

        /** 先强制停止配置的包，再拉起导航（可选档，默认关闭）。 */
        FORCE_STOP_THEN_LAUNCH
    }

    /**
     * 判断这个转向盘键该做什么。
     *
     * @param keyCode 转向盘键码（{@code KeyEvent} 的键码整数）
     * @return 决策，绝不返回 null
     */
    Decision onSteeringKey(int keyCode);

    /**
     * 强制停止一个包（可选档的实际执行口）。
     *
     * <p><b>独立成接口而不是塞进 {@link ISteeringKeyPolicy}</b>：默认实现不该具备这个能力。
     * 把它放在单独的接口上，{@link NoForceStopPolicy} 就<b>结构上不可能</b>调到它——
     * 这比「在方法里写一句 if (enabled)」牢得多。
     */
    interface ForceStop {

        /**
         * 强制停止指定包。
         *
         * <p>实现必须用公开 API（{@code ActivityManager.killBackgroundProcesses}），
         * 需要 {@code KILL_BACKGROUND_PROCESSES} 权限；本工程<b>未声明</b>该权限，
         * 所以默认实现如实返回 false。
         *
         * @param packageName 目标包名；null / 空白返回 false
         * @return true 表示已发出停止请求
         */
        boolean forceStop(String packageName);
    }
}
