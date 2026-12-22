package com.lykeke.launcher.floatball;

/**
 *
 * <p><b>为什么要有这一层</b>：一台车上同时挂多个 {@code WindowManager} 窗口，
 * 「点哪个哪个到前」这件事<b>不能靠</b> {@code updateViewLayout}——那个方法只改位置尺寸，
 * 不改变同一窗口类型下多个窗口的叠放顺序。真正的顺序由<b>加窗顺序</b>决定，
 * 所以要提前就得 {@code removeView} + {@code addView} 重挂一次。
 * 那是一串真平台调用，JVM 单测撞上的都是桩，没法验；把四个动作
 * （加 / 删 / 挪 / 重挂）收在这个接口后面，
 * {@code floatball/OverlayWindowController} 就能用假宿主跑完整个「开 → 置顶 → 关」。
 *
 * <p><b>接口上为什么不出现 {@code View} / {@code WindowManager.LayoutParams}</b>：
 * 假实现构造不出它们。窗口用<b>一个字符串 id</b> 指代，尺寸用四个整数表达。
 * 真对象活在 {@code floatball/AndroidOverlayWindowHost} 里。
 */
public interface IOverlayWindowHost {

    /**
     * 加一个窗口。
     *
     * <p>失败时实现方必须保证没有残留的窗口注册（不留半个空壳）。
     *
     * @param id     稳定标识（重挂时靠它认回同一个窗口）
     * @param title  显示名
     * @param bounds {@code [x, y, width, height]}（屏幕像素）
     * @param layer  加窗序号（越大越靠前，见 {@link OverlayLayer#layerFor(int)}）
     * @return true 表示窗口已挂上
     */
    boolean add(String id, String title, int[] bounds, int layer);

    /**
     * 摘掉一个窗口。幂等。
     *
     * @param id 稳定标识
     */
    void remove(String id);

    /**
     * 挪动 / 改尺寸（不改层序）。
     *
     * @param id     稳定标识
     * @param bounds {@code [x, y, width, height]}
     */
    void update(String id, int[] bounds);

    /**
     * 把窗口重挂到最前（先摘再加）。这是唯一能真正改变叠放顺序的动作。
     *
     * @param id     稳定标识
     * @param bounds 当前矩形
     * @param layer  新的加窗序号
     * @return true 表示重挂成功
     */
    boolean restack(String id, int[] bounds, int layer);

    /**
     * 这个窗口此刻是否已经挂在窗口管理器上。
     *
     * @param id 稳定标识
     * @return true 表示已挂
     */
    boolean isAttached(String id);
}
