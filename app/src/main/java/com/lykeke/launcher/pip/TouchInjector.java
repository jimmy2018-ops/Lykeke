package com.lykeke.launcher.pip;

/**
 *
 * <p><b>为什么单独一个接口，而不是塞进 {@link IVirtualDisplayHost}</b>：
 * 建屏与注触摸的<b>可得性完全不同</b>。建屏只要 {@code createVirtualDisplay}（API 21 起公开）；
 * 而把触摸送进「别人应用在虚拟屏上的窗口」需要 {@code InputManager#injectInputEvent}——
 * 那个方法是 <b>@hide</b>，并且要 {@code INJECT_EVENTS}（{@code signature|privileged} 级）。
 * 两件事一条能成一条可能成不了，混在一个接口里就会让调用方以为「建屏成功 = 能点」。
 *
 * <p><b>成不了的时候要如实说</b>：{@link #unavailableReason()} 给一句能贴到界面上的话，
 * 而不是静默返回 false 让用户以为「点了没反应」。本工程对降级只有一条规矩：
 * 能力不足可以说，但不能装作有能力。
 */
public interface TouchInjector {

    /**
     * 把一次触摸注入指定显示。
     *
     * @param action    {@link IVirtualDisplayController#ACTION_DOWN} 等三档
     * @param x         该显示坐标系下的 x（像素）
     * @param y         该显示坐标系下的 y（像素）
     * @param displayId 目标显示的 id
     * @return true 表示这条注入路径可用且系统接受了事件
     */
    boolean inject(int action, int x, int y, int displayId);

    /**
     * 本机此刻能不能注入。
     *
     * @return true 表示注入路径已就绪
     */
    boolean isAvailable();

    /**
     * 注入不可用时的人话原因（能注入时返回空串）。
     *
     * @return 非 null 字符串；可用时为空串
     */
    String unavailableReason();
}
