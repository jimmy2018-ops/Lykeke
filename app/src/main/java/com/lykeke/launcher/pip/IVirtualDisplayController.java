package com.lykeke.launcher.pip;

/**
 *
 * <p><b>它做什么</b>：在本工程自己的视图树里块出一块屏，把那块屏的画面对着目标应用，
 * 于是用户看到的是<b>真的对方界面在卡片里跑</b>——不是「把卡片矩形交给系统、让对方的
 * 窗口压在卡片上」（那是 {@link IEmbedWindowController} 的活）。
 *
 * <p><b>两条路的差别</b>：
 * <table>
 *   <tr><th></th><th>{@link IEmbedWindowController}</th><th>本契约</th></tr>
 *   <tr><td>画面在哪</td><td>系统那一层（自由窗口）</td><td>我们的视图树里（Surface）</td></tr>
 *   <tr><td>要什么版本</td><td>26+（{@code setLaunchBounds}）+ freeform 特性</td>
 *       <td>21+ 建屏；26+ 才装得进他 App</td></tr>
 *   <tr><td>触摸</td><td>系统直送，我们不管</td><td><b>必须我们自己注入</b></td></tr>
 *   <tr><td>车机上常见吗</td><td>freeform 多数车型不声明，常年不可用</td>
 *       <td>虚拟屏是系统能力，车型裁掉它的少</td></tr>
 * </table>
 *
 * <p><b>为什么都要留着</b>：两者不是替代关系，是<b>两条不同的退路</b>。
 * 本契约在 21~25 上只能投本工程自己的内容（{@code setLaunchDisplayId} 是 26 才有的），
 * 那时内嵌他 App 仍然得靠自由窗口；反过来多数车上 freeform 根本不存在，
 * 只有虚拟屏这条路能走。所以 {@code pip/EmbedWindowController} 的判定一个字不删，
 * 本契约只做「优先尝试、失败回落」。
 *
 * <p><b>不许泄漏</b>：虚拟屏是系统级资源（一块 {@code SurfaceFlinger} 的合成目标），
 * 忘了 {@link #release()} 它不会自己消失，直到进程死。所以本契约把 release 写成
 * 幂等必调项，{@code pip/VirtualDisplayController} 里三处出口（正常收、建屏失败、
 * 视图被摘）全部落到同一个 {@code release()}。
 */
public interface IVirtualDisplayController {

    /** 建屏失败 / 目标应用起不来：本次内嵌没成，调用方应回落到自由窗口或全屏。 */
    String REASON_ATTACH_FAILED = "attach_failed";

    /** 这台车机建不了虚拟屏（19~20 整块不可用）。 */
    String REASON_NO_VIRTUAL_DISPLAY = "no_virtual_display";

    /** 建得出屏，但这个版本装不进别的应用（21~25）。 */
    String REASON_CANNOT_EMBED_APP = "cannot_embed_app";

    /** 没有配目标应用。 */
    String REASON_NO_TARGET = "no_target";

    /**
     * 此刻能不能把目标应用嵌进来（建屏 + 装他 App 两件事都成立）。
     *
     * @return true 表示 {@link #embed(int, int)} 有希望成功
     */
    boolean canEmbed();

    /**
     * 不能嵌的原因码，见本接口的 {@code REASON_*} 常量。
     *
     * @return 能嵌时返回空串
     */
    String reasonOf();

    /**
     * 建屏并把目标应用放上去。
     *
     * <p>失败时<b>必须已经把建了一半的屏释放掉</b>——调用方只会拿到 false，
     * 不会再回来收拾残局。
     *
     * @param width  虚拟屏宽（像素）
     * @param height 虚拟屏高（像素）
     * @return true 表示屏已建、目标应用已发出启动请求
     */
    boolean embed(int width, int height);

    /**
     * 把一次触摸注入到虚拟屏上。
     *
     * <p>坐标是<b>相对画面视图左上角</b>的像素；落在画面外或尺寸未知时不注入、返回 false。
     *
     * @param action 本层自己的动作常量（{@link #ACTION_DOWN} 等三档）
     * @param localX 画面内 x
     * @param localY 画面内 y
     * @return true 表示已把事件交给虚拟屏
     */
    boolean injectTouch(int action, float localX, float localY);

    /** 虚拟屏是否还在（已建且未释放）。 */
    boolean isActive();

    /** 释放虚拟屏。幂等；重复调用是安全空操作。 */
    void release();

    // ---- 本层自己的触摸动作常量（不复用平台 int，与 GlobalActionBridge 同一口径）----

    /** 按下。 */
    int ACTION_DOWN = 1;
    /** 移动。 */
    int ACTION_MOVE = 2;
    /** 抬起 / 取消（两者对注入方等价：都是收尾）。 */
    int ACTION_UP = 3;
}
