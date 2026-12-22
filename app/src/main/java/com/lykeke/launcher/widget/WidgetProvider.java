package com.lykeke.launcher.widget;

/**
 * 一个可挂载的桌面小部件提供方（业务层不可变值对象）。
 *
 * <p>只装「它是谁」三件事：包名、全限定类名、显示名。系统侧的
 * {@code AppWidgetProviderInfo} 里有二十多个字段，本工程只用到这三样，
 * 因此不把框架对象带进业务层——控制器、选择器、落盘全都只认本对象。
 *
 * <p><b>身份是包名 + 类名</b>（{@link #key()}）：同一个 App 可以带多个小部件，
 * 只按包名去重会把它们误判成一个。落盘、查重、「已挂载」标记一律用 key 比，
 * 不用对象引用比。
 *
 * <p>纯 Java，零 android import，可在 JVM 单测里直接构造。
 */
public final class WidgetProvider {

    /** key 的分隔符：包名与类名都不含 {@code /}，拼起来不会撞。 */
    private static final String KEY_SEP = "/";

    private final String packageName;
    private final String className;
    private final String label;

    /**
     * @param packageName 提供方包名；null 视为空串
     * @param className   提供方全限定类名；null 视为空串
     * @param label       显示名（取 {@code loadLabel} 的结果）；null 视为空串
     */
    public WidgetProvider(String packageName, String className, String label) {
        this.packageName = packageName == null ? "" : packageName;
        this.className = className == null ? "" : className;
        this.label = label == null ? "" : label;
    }

    /** 提供方包名。 */
    public String packageName() {
        return packageName;
    }

    /** 提供方全限定类名。 */
    public String className() {
        return className;
    }

    /** 显示名；系统给不出名字时为空串，界面回落包名。 */
    public String label() {
        return label;
    }

    /** 唯一身份：{@code 包名/类名}。 */
    public String key() {
        return packageName + KEY_SEP + className;
    }

    /** 界面该显示的名字：没有显示名时回落包名，绝不给空行。 */
    public String displayName() {
        return label.isEmpty() ? packageName : label;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WidgetProvider)) {
            return false;
        }
        WidgetProvider other = (WidgetProvider) o;
        return key().equals(other.key());
    }

    @Override
    public int hashCode() {
        return key().hashCode();
    }

    @Override
    public String toString() {
        return "WidgetProvider{" + key() + ", " + label + '}';
    }
}
