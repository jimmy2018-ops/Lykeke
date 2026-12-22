package com.lykeke.launcher.widget;

import android.appwidget.AppWidgetHostView;

import java.util.List;

/**
 * {@code android.appwidget} 的平台端口（平台层，业务层不解释其内容）。
 *
 * <p><b>为什么要抽这一层</b>：把「系统怎么分配绑定号 / 能不能绑 / 本机有哪些提供方」
 * 收成一个可替换的小接口，业务层的 {@link AppWidgetHostController} 就能在 JVM 单测里
 * 用假实现跑通全部编排逻辑，不必上真机；真机上换成一个 {@link AppWidgetPlatform} 即可，
 * 业务层一行不改。
 *
 * <p><b>唯一带 View 的方法</b>是 {@link #createView(int, String, String)}：系统只肯把
 * 已绑定实例渲染成 {@link AppWidgetHostView}，绕不开。它由 UI 层的
 * {@code desktop/WidgetTileView} 调用，<b>业务层（控制器）一次都不调</b>，
 * 因此「控制器零 View 操作」这条约束仍然成立。
 */
public interface IAppWidgetPlatform {

    /**
     * 告诉平台层宿主号（必须与落盘值一致）。
     *
     * <p>宿主号一变，系统里已绑定的实例就全归不上号，因此实现方只在宿主还没建出来时
     * 才接受新值。
     *
     * @param hostId 业务层定下来的稳定宿主号
     */
    void prepareHost(int hostId);

    /** 系统版本号；绑定策略分支要用（API 19 与 21+ 的授权模型不同）。 */
    int sdkInt();

    /**
     * 向系统申请一个绑定号。
     *
     * @return 绑定号；系统拒绝时返回负数
     */
    int allocateAppWidgetId();

    /**
     * 注销一个绑定号。
     *
     * @param widgetId 绑定号；非法值由实现方静默忽略
     */
    void deleteAppWidgetId(int widgetId);

    /**
     * 把绑定号绑到指定提供方。
     *
     * @param widgetId    已申请的绑定号
     * @param packageName 提供方包名
     * @param className   提供方全限定类名
     * @return 系统是否当场允许绑定
     */
    boolean bindIfAllowed(int widgetId, String packageName, String className);

    /** 本机是否存在可用的「允许绑定小部件」授权页（API 16+ 的系统设置提供）。 */
    boolean approvalPageAvailable();

    /**
     * 本机所有已安装的小部件提供方。
     *
     * @return 清单快照；一个都没有时返回空表（车机常态，不是错误）
     */
    List<WidgetProvider> installedProviders();

    /**
     * 系统侧是否已经认为这个绑定号绑好了。
     *
     * <p><b>为什么需要它</b>：用户在系统授权页里点「允许」之后，<b>是系统设置替我们完成绑定的</b>。
     * 那一刻再调 {@link #bindIfAllowed} 往往仍然返回 false（本应用没有 BIND_APPWIDGET 特权，
     * 等于把用户刚批准的那次绑定毁掉。因此授权回来后改为「问系统绑上没有」。
     *
     * @param widgetId 绑定号
     * @return 系统认为已绑定返回 true
     */
    boolean isBoundInSystem(int widgetId);

    /**
     * 开始监听绑定变化。
     *
     * @param onProviderChanged 变化回调，主线程
     */
    void startListening(Runnable onProviderChanged);

    /** 停止监听；没在听时静默忽略。 */
    void stopListening();

    /**
     * 为已绑定实例建视图（<b>只给 UI 层调</b>）。
     *
     * @param widgetId    绑定号
     * @param packageName 提供方包名
     * @param className   提供方全限定类名
     * @return 已挂好广播与点击处理的小部件视图；提供方已失效或系统拒绝时返回 null
     */
    AppWidgetHostView createView(int widgetId, String packageName, String className);
}
