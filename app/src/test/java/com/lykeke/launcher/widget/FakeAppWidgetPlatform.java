package com.lykeke.launcher.widget;

import android.appwidget.AppWidgetHostView;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link IAppWidgetPlatform} 的测试替身（JVM 单测用，不进 APK）。
 *
 * <p>可调三件事：系统版本号、系统是否当场允许绑定、本机有没有授权页。
 * 另外记下「分配了几个号、删了几个号、开始 / 停止监听各几次」，
 * 让控制器的时间顺序与资源回收都能被断言。
 */
final class FakeAppWidgetPlatform implements IAppWidgetPlatform {

    private final int sdkInt;
    private final List<WidgetProvider> installed = new ArrayList<WidgetProvider>();

    /** 系统是否当场允许绑定；false 模拟白名单未放行。 */
    private boolean allowBind;

    /** 授权页是否可用。 */
    private boolean approvalAvailable;

    /** 系统侧「这个号已经绑好了」的集合（模拟授权页替我们完成绑定）。 */
    private final java.util.Set<Integer> boundInSystem = new java.util.HashSet<Integer>();

    /** 下一个分配出去的绑定号。 */
    private int nextId = 1;

    int allocateCount;
    int deleteCount;
    int startCount;
    int stopCount;
    int preparedHostId = -1;

    FakeAppWidgetPlatform(int sdkInt) {
        this.sdkInt = sdkInt;
        this.allowBind = sdkInt < 21;       // 默认：19 上直绑成功，21+ 需要授权
        this.approvalAvailable = true;
    }

    FakeAppWidgetPlatform allowBind(boolean allowed) {
        this.allowBind = allowed;
        return this;
    }

    FakeAppWidgetPlatform denyApprovalPage() {
        this.approvalAvailable = false;
        return this;
    }

    FakeAppWidgetPlatform withProvider(String packageName, String className, String label) {
        installed.add(new WidgetProvider(packageName, className, label));
        return this;
    }

    @Override
    public void prepareHost(int hostId) {
        preparedHostId = hostId;
    }

    @Override
    public int sdkInt() {
        return sdkInt;
    }

    @Override
    public int allocateAppWidgetId() {
        allocateCount++;
        return nextId++;
    }

    @Override
    public void deleteAppWidgetId(int widgetId) {
        deleteCount++;
    }

    @Override
    public boolean bindIfAllowed(int widgetId, String packageName, String className) {
        // 系统当场允许时，系统侧也算绑好了
        if (allowBind) {
            boundInSystem.add(widgetId);
        }
        return allowBind;
    }

    /** 模拟用户在系统授权页里点了「允许」：系统设置替我们完成绑定。 */
    FakeAppWidgetPlatform approveInSystem(int widgetId) {
        boundInSystem.add(widgetId);
        return this;
    }

    @Override
    public boolean isBoundInSystem(int widgetId) {
        return boundInSystem.contains(widgetId);
    }

    @Override
    public boolean approvalPageAvailable() {
        return approvalAvailable;
    }

    @Override
    public List<WidgetProvider> installedProviders() {
        return new ArrayList<WidgetProvider>(installed);
    }

    @Override
    public void startListening(Runnable onProviderChanged) {
        startCount++;
    }

    @Override
    public void stopListening() {
        stopCount++;
    }

    @Override
    public AppWidgetHostView createView(int widgetId, String packageName, String className) {
        return null;                        // 单测不建视图（控制器本来也不调它）
    }
}
