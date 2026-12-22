package com.lykeke.launcher.pip;

/**
 *
 * <p><b>为什么要有这一层接口</b>：{@code DisplayManager} / {@code Surface} /
 * {@code InputManager} 在 JVM 单测里全是桩（{@code returnDefaultValues = true} 会返回
 * null / 0），拿它们写不出任何有意义的断言。把「建屏 / 装 App / 注触摸 / 释放」
 * 四件事收在这个接口后面，{@code pip/VirtualDisplayController} 就能用假宿主在
 * JVM 上验完整生命周期——包括「建屏失败必须回落到浮窗」这种真机上极难复现的路径。
 *
 * <p><b>为什么接口上没有任何 Android 类型</b>：一旦出现 {@code Display} / {@code Surface}，
 * 假实现就得构造它们（JVM 上做不到）。所以这里全部用整数与字符串表达：
 * 屏用<b>一个整数 id</b> 指代，画面尺寸用两个像素数表达，触摸用三个整数表达。
 * 真正的平台对象活在 {@code pip/AndroidVirtualDisplayHost} 里，只有它 import
 * {@code android.hardware.display}。
 */
public interface IVirtualDisplayHost {

    /**
     * 建一块虚拟屏。
     *
     * <p><b>失败不许留半成品</b>：返回 false 时实现方必须已经把自己建了一半的
     * 系统资源全部释放（屏 / Surface / 显示），调用方不会再回来收拾。
     *
     * @param name   屏的名字（只用于系统 dumpsys 里辨认，不含任何用户信息）
     * @param width  宽（像素）
     * @param height 高（像素）
     * @return true 表示屏已建、画面可以往上画
     */
    boolean create(String name, int width, int height);

    /**
     * 把目标应用起在这块屏上。
     *
     * @param packageName 目标包名
     * @return true 表示已发出启动请求（对方自己崩掉不算这里失败）
     */
    boolean launchAppOnDisplay(String packageName);

    /**
     * 把一次触摸注入虚拟屏。
     *
     * @param action {@link IVirtualDisplayController#ACTION_DOWN} 等三档
     * @param x      虚拟屏坐标 x
     * @param y      虚拟屏坐标 y
     * @return true 表示系统接受了这次注入
     */
    boolean inject(int action, int x, int y);

    /**
     * 释放屏与全部关联资源。幂等，重复调用是安全空操作。
     */
    void release();

    /**
     * 屏是否还在。
     *
     * @return true 表示已建且未释放
     */
    boolean isActive();

    /**
     * 这次建屏失败的<b>人话</b>原因；成功时为 null。
     *
     * <p>之所以由平台层给：失败的具体原因（权限、系统把虚拟屏裁掉了、
     * {@code createVirtualDisplay} 返回 null）只有它知道。控制器与界面只负责展示，
     * 不替它编一句解释。
     *
     * @return 失败原因；没失败时为 null
     */
    String lastFailureReason();
}
