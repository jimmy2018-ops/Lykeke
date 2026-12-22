package com.lykeke.launcher.widget;

import java.util.List;

/**
 *
 * <p><b>它解决什么问题</b>：我们的桌面要能挂载<b>别的 App 提供的</b>标准
 * {@code android.appwidget} 小部件。系统给这件事配了一套三段式范式：一个稳定的宿主号
 * （{@code AppWidgetHost}）、一串绑定号（{@code appWidgetId}）、以及「监听 / 停止监听」
 * 的显式开关。本接口把这套范式收成一份不碰 View 的契约。
 *
 * <p><b>分层</b>：实现方 {@link AppWidgetHostController} 只管分配宿主号、绑定 / 解绑、
 * 落盘与查询可挂清单，<b>零 {@code android.view.View} 操作</b>；真正把视图嵌进桌面
 * 磁贴网格的是 UI 层 {@code desktop/WidgetTileView}，创建 {@code AppWidgetHostView}
 * 也在那一层。业务层只吐出 {@link WidgetInstance}，界面层拿它去建视图。
 *
 * <p><b>生命周期</b>：{@link #startListening()} / {@link #stopListening()} 由桌面
 * 在 {@code onResume} / {@code onPause} 成对调用，<b>不许常驻监听</b>——
 * 老车机熄火即断电，长期挂着系统监听只是白耗电，本工程不做常驻。
 *
 * <p><b>宿主号必须落盘</b>：{@code AppWidgetHost} 的 hostId 一变，系统里所有已绑定的
 * 实例就全归不上号（用户重挂一遍）。因此宿主号在首次分配时立即同步写盘
 * （{@code StorageRepository} 的 {@code commit()}），此后每次读到的都是同一个号。
 *
 * <p><b>跨层约束</b>：本接口不 import 任何 {@code android.view.*} / {@code android.widget.*}，
 * 也不认识 {@code View}。UI 层要显示小部件时，先向本接口要 {@link WidgetInstance}，
 * 再由自己那一层的平台适配器建视图。
 */
public interface IAppWidgetHostController {

    /**
     * 稳定宿主号。
     *
     * <p>首次调用时分配一个并<b>立即同步落盘</b>，之后恒定返回同一个值。
     * 分配策略与系统不冲突即可（本工程用固定区间的随机值），不做跨进程协调。
     *
     * @return 宿主号，永不为负
     */
    int hostId();

    /** 开始监听系统的绑定变化；可重复调用，已经听着时不做任何事。 */
    void startListening();

    /** 停止监听；没在听时不做任何事。桌面 {@code onPause} 必须调。 */
    void stopListening();

    /** 当前是否在监听（宿主与单测核对生命周期用）。 */
    boolean isListening();

    /**
     * 本机所有可挂载的小部件提供方。
     *
     * <p>这台车机上一个第三方小部件都没有时返回空表——<b>这是预期情况</b>，
     * 界面据此显示空状态，不是错误。
     *
     * @return 清单快照，永不为 null，调用方不得修改
     */
    List<WidgetProvider> availableProviders();

    /**
     * 已挂载的实例，顺序即挂载顺序。
     *
     * @return 清单快照，永不为 null，调用方不得修改
     */
    List<WidgetInstance> boundInstances();

    /**
     * 把某个提供方绑到我们的桌面上。
     *
     * <p>返回码含义见 {@link WidgetBindCode}：成功时实例已落盘，{@link #boundInstances()}
     * 立即可见；需要授权时界面该拉起系统授权页，拿到结果后再调 {@link #confirmBind(int)}。
     *
     * @param provider 提供方，不得为 null
     * @return {@link WidgetBindCode} 里的常量；提供方为 null 时返回
     *         {@link WidgetBindCode#INVALID}
     */
    int bind(WidgetProvider provider);

    /**
     * 系统授权页回来之后确认绑定（把待确认的绑定号真正落到本宿主上）。
     *
     * <p>只在 {@link #bind(WidgetProvider)} 返回过 {@link WidgetBindCode#NEEDS_APPROVAL}
     * 之后有意义；没有待确认的绑定号时返回 {@link WidgetBindCode#INVALID}，不抛异常。
     *
     * @param approved 用户在授权页里是否点了允许
     * @return {@link WidgetBindCode} 里的常量
     */
    int confirmBind(boolean approved);

    /**
     * 待授权的绑定号：{@link #bind(WidgetProvider)} 判出 {@link WidgetBindCode#NEEDS_APPROVAL}
     * 时由实现方记下，UI 层拿它拼系统授权页的 Intent。
     *
     * @return 绑定号；没有待办时返回 -1
     */
    int pendingWidgetId();

    /** 待授权的提供方；没有待办时返回 null。 */
    WidgetProvider pendingProvider();

    /**
     * 解绑一个实例：注销系统绑定并落盘。
     *
     * @param widgetId 绑定号；找不到时静默返回 false，不抛异常
     * @return true 表示确实移除了一个实例
     */
    boolean unbind(int widgetId);

    /** 清空全部实例（换桌面 / 用户主动重置），逐个解绑后落盘。 */
    void unbindAll();

    /**
     * 某个提供方是否已经挂着。
     *
     * @param provider 提供方，可为 null（返回 false）
     * @return 已挂着返回 true
     */
    boolean isBound(WidgetProvider provider);
}
