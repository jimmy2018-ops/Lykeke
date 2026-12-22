package com.lykeke.launcher.widget;

/**
 * 一条「已挂载的小部件实例」（业务层不可变值对象）。
 *
 * <p>与 {@link WidgetProvider} 的区别：Provider 是「这台车机上装了哪些小部件」，
 * 实例是「用户已经绑到我们桌面上的那一个」。实例多一个 {@link #widgetId()}——
 * 由系统分配的绑定号，桌面拿它建视图、解绑时拿它注销。
 *
 * <p><b>为什么要存类名</b>：同一个 App 可能带多个小部件，只存 widgetId 无法回答
 * 「这个实例现在该显示成什么名字」，重启后也没法判断提供方是否还在。包名 + 类名
 * 与 {@link WidgetProvider#key()} 同一口径，两边可以直接比。
 *
 * <p>纯 Java，零 android import。
 */
public final class WidgetInstance {

    private final int widgetId;
    private final String packageName;
    private final String className;

    /**
     * @param widgetId    系统分配的绑定号；负数视为非法（调用方应丢弃）
     * @param packageName 提供方包名；null 视为空串
     * @param className   提供方全限定类名；null 视为空串
     */
    public WidgetInstance(int widgetId, String packageName, String className) {
        this.widgetId = widgetId;
        this.packageName = packageName == null ? "" : packageName;
        this.className = className == null ? "" : className;
    }

    /** 系统分配的绑定号。 */
    public int widgetId() {
        return widgetId;
    }

    /** 提供方包名。 */
    public String packageName() {
        return packageName;
    }

    /** 提供方全限定类名。 */
    public String className() {
        return className;
    }

    /** 提供方身份，与 {@link WidgetProvider#key()} 同一口径。 */
    public String providerKey() {
        return packageName + "/" + className;
    }

    /** 这条实例是否可用：绑定号非负且提供方身份完整。 */
    public boolean isValid() {
        return widgetId >= 0 && !packageName.isEmpty() && !className.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WidgetInstance)) {
            return false;
        }
        WidgetInstance other = (WidgetInstance) o;
        return widgetId == other.widgetId && providerKey().equals(other.providerKey());
    }

    @Override
    public int hashCode() {
        return widgetId * 31 + providerKey().hashCode();
    }

    @Override
    public String toString() {
        return "WidgetInstance{" + widgetId + ", " + providerKey() + '}';
    }
}
