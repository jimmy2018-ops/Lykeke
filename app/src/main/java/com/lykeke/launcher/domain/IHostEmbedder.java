package com.lykeke.launcher.domain;

/**
 * 「把第三方应用的界面嵌进本应用显示」的契约（domain 层，零 Android import）。
 *
 * <hr>
 * <p><b>它和既有三个类似的东西不是一回事，别接错</b>：
 * <table>
 *   <tr><th>契约</th><th>画面在哪</th><th>能不能点</th></tr>
 *   <tr><td>{@code pip/IEmbedWindowController}</td><td>系统那一层（自由窗口压在卡片上）</td>
 *       <td>能（窗口是对方自己的）</td></tr>
 *   <tr><td>{@code pip/IVirtualDisplayController}</td><td>本应用视图树里的虚拟屏</td>
 *       <td>要注入触摸</td></tr>
 *   <tr><td>本契约</td><td>同上，但走<b>特权</b>那条：拿 {@code MANAGE_ACTIVITY_STACKS}
 *       把对方 Activity 摆到本应用的显示上</td><td>由平台决定，拿不到就当只能看</td></tr>
 * </table>
 * 前两个不需要任何签名就能跑（能跑成什么样另说）；本契约<b>整条路都架在平台签名上</b>，
 * 拿不到就是拿不到——所以它有三个状态而不是一个布尔，见 {@link HostEmbedCapability}。
 *
 * <hr>
 * <p><b>为什么容器用 {@code Object} 而不是 {@code ViewGroup} / {@code Surface}</b>：
 * domain 层一旦 import {@code android.view.*} 就不能在 JVM 单测里跑，而这条路上
 * 「什么时候失败、失败后要不要回滚」正是最该被测的部分。容器是 data 层自己认的东西
 * （它知道拿的是 {@code SurfaceView} 还是别的东西），domain 只负责把它原样递过去。
 *
 * <p><b>所有方法都不许抛异常</b>：嵌别人的界面这件事失败率天然高（对方没有启动入口、
 * 系统裁掉了显示栈、权限被拒、目标应用自己崩了），任何一步都可能失败。失败一律
 * 「返回 false + 写一行日志」，由 {@link #lastFailureReason()} 给人话。
 * 抛到上层就意味着桌面崩掉——这条路线最常见的翻车方式就是这里。
 */
public interface IHostEmbedder {

    /**
     * 本机现在能不能真内嵌。
     *
     * @return 三态判定，永不为 null；{@link HostEmbedCapability#isAvailable()}
     *         为 false 时 {@link #embed} 一定失败，界面应据此置灰并显示原因
     */
    HostEmbedCapability capability();

    /**
     * 把一个包名的界面嵌到给定容器里。
     *
     * <p><b>失败不是异常，是一个结论</b>：调用方据此回落到「整屏打开」那条路，
     * 用户看到的仍然是那个应用，只是不在一张卡片里。
     *
     * @param packageName 目标应用包名；空白视为调用方写错，直接返回 false
     * @param container   由 data 层认的容器（生产环境是承载画面的 {@code SurfaceView}）；
     *                    传 null 表示由实现自己决定怎么显示
     * @return true 表示画面真的挂上了；false 时读 {@link #lastFailureReason()} 取原因
     */
    boolean embed(String packageName, Object container);

    /**
     * 当前是不是真内嵌（供界面决定要不要显示「已内嵌」标记）。
     *
     * <p>刻意与 {@link #capability()} 分开：那个回答「能不能」，这个回答「此刻有没有」。
     * 合成一个布尔就会出现「上次嵌成功了，界面一直显示已内嵌」。
     *
     * @return true 表示此刻确实有一块对方的界面挂在本应用里
     */
    boolean isEmbedded();

    /**
     * 收起并释放。
     *
     * <p><b>幂等</b>：没嵌过时调用是安全空操作。虚拟屏是系统级资源，忘了放它不会自己消失，
     * 直到进程死——所以收起的调用点会不止一处（卡片销毁、桌面切页、Activity 退出）。
     */
    void release();

    /**
     * 上一次 {@link #embed} 失败的人话原因。
     *
     * @return 失败原因；从未失败或已成功时为 null
     */
    String lastFailureReason();
}
