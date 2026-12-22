package com.lykeke.launcher.pip;

import android.graphics.Rect;

/**
 *
 * <p><b>为什么不是系统画中画</b>：本工程追过三条路，只有一条站得住。
 * <ol>
 *   <li>{@code enterPictureInPictureMode}：需 API 24+，且<b>必须</b>在
 *       {@code AndroidManifest.xml} 的对应 Activity 上写 {@code supportsPictureInPicture}。
 *       那个 manifest 是本项目的红线文件（零改动），此路不通；</li>
 *   <li>{@code ActivityView}（把别的 App 画面真嵌进我们的视图树）：<b>不在公开 SDK</b>，
 *       {@code android.jar} 里条目数为 0，属私有 API；即使拿到，把触摸注入进对方窗口还需
 *       {@code INJECT_EVENTS}——那是 signature 级权限，非原厂拿不到；</li>
 *   <li>{@code VirtualDisplay} / {@code Presentation}：拿到的是显示镜像，
 *       既拦不住输入，也要额外的显示设备配合。</li>
 * </ol>
 *
 * <p><b>因此本契约用的是公开接口</b>：{@code ActivityOptions.setLaunchBounds(Rect)}
 * 把目标 App 起成<b>自由窗口</b>，让它的窗口正好落在桌面卡片那块矩形上。
 * 用户看到的是真 App 在卡片里跑、能直接点——这是「软件程序的展示」，
 * 而不是把对方的画面像素搬进我们的视图树。
 *
 * <p><b>分档</b>：能不能这么做由 {@link #canEmbed()} 一次判死，判不行的车机
 * 由 {@link #reasonOf()} 给一句人话（版本太低 / 本车机未开放多窗口）。
 * 本工程不给用户一个「点了没反应」的灰格子。
 */
public interface IEmbedWindowController {

    /** 卡片里还没有目标应用：只提示「按确认键去挑一个」。 */
    String REASON_NO_TARGET = "no_target";

    /** 安卓版本太低（{@code SDK_INT < 26}）：自由窗口的公开接口是 API 26 才有的。 */
    String REASON_LOW_SDK = "low_sdk";

    /** 版本够但本车机没有开放多窗口（没有 freeform 特性）。 */
    String REASON_NO_FREEFORM = "no_freeform";

    /**
     * 本车机能不能把别的 App 放进卡片。
     *
     * <p>判定只看两件公开事实：版本 {@code SDK_INT >= 26}（{@code setLaunchBounds}
     * 的公开入口从 API 26 起）且 {@code PackageManager} 报了
     * {@code android.software.freeform_window_management} 特性。
     * 两条任一不满足即 false，此时 {@link #launchInCard(Rect)} 不生效。
     */
    boolean canEmbed();

    /**
     * 不能嵌的具体理由（已本地化的人话，指向用户的处境而不是 API 名字）。
     *
     * @return 能嵌时返回空串；不能嵌时返回 {@link #REASON_LOW_SDK} /
     *         {@link #REASON_NO_FREEFORM} 之一，卡片层据此选文案
     */
    String reasonOf();

    /**
     * 把目标应用起成自由窗口，窗口左上角与宽高取 {@code bounds}。
     *
     * <p>目标应用来自本控制器的目标包名（见 {@code designer/EmbedTargetStore}），
     * 调用方只负责给卡片当前的屏幕矩形。
     *
     * @param bounds 卡片在屏幕上的矩形（px）；宽高非正时不动
     * @return true 表示已经发出启动请求；不能嵌 / 没有目标应用 / 起不来时 false
     */
    boolean launchInCard(Rect bounds);

    /**
     * 全屏打开目标应用（卡片位置不可用时）的兜底。
     *
     * <p><b>为什么必须有这一条</b>：本车机不开放多窗口时，卡片<b>不该变成死卡</b>。
     * 用户选了一个应用放进卡片，最低要求是「点它能打开这个应用」。
     * 没有这一条，安卓 4.4 / 5.1 以及绝大多数安卓 9 车机上，这张卡点了只会弹一句
     * 「放不进别的应用画面」，应用本身一个都打不开——那是功能缺失，不是降级。
     *
     * @return true 表示已成功拉起目标应用的全屏界面
     */
    boolean launchFullScreen();
}
