package com.lykeke.launcher.desktop;

import java.util.Objects;

/**
 * 桌面应用条目实体模型。
 *
 * <p><b>为什么不是 {@code Serializable}</b>：全工程没有一处 {@code ObjectOutputStream} /
 * {@code ObjectInputStream}，落盘走的是 {@code desktop/AppItems} 的 JSON 口径。
 * 留着一个从未真正用上的序列化契约，只会让「能不能绕过构造器造对象」这类疑问
 */
public class AppItem {

    private String packageName;
    private String activityName;
    private String label;
    private boolean isDock;
    private int order;

    public AppItem(String packageName, String activityName, String label) {
        this.packageName = packageName;
        this.activityName = activityName;
        this.label = label;
        this.isDock = false;
        this.order = 0;
    }

    public String getPackageName() {
        return packageName;
    }

    public String getActivityName() {
        return activityName;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public boolean isDock() {
        return isDock;
    }

    public void setDock(boolean dock) {
        isDock = dock;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AppItem appItem = (AppItem) o;
        return Objects.equals(packageName, appItem.packageName) &&
                Objects.equals(activityName, appItem.activityName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(packageName, activityName);
    }

    @Override
    public String toString() {
        return "AppItem{" +
                "packageName='" + packageName + '\'' +
                ", label='" + label + '\'' +
                '}';
    }
}
