package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.ILauncherManager.AppCallback;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>验证三条核心保证：
 * <ol>
 *   <li>旧调用端（只覆写 onLoaded）不实现 onError 仍可编译并安全运行——默认实现是空操作。</li>
 *   <li>{@link LauncherManager#dispatchLoadResult} 把失败分发给 onError、成功（含空列表）分发给 onLoaded；
 *       callback 为 null 时不抛异常。</li>
 *   <li>连续失败不阻塞重试（loading 标志在失败路径上正确复位）。</li>
 * </ol>
 */
public class AppContainerLoadFailureTest {

    // ----------------------------------------------------------------
    // 1. AppCallback 默认接口兼容性
    // ----------------------------------------------------------------

    /**
     * 旧调用端——只覆写 onLoaded，不覆写 onError——应该可以直接调用 onError 而不抛异常。
     * 这验证了 default void onError 的向后兼容性。
     */
    @Test
    public void oldCallbackWithoutOnErrorIsSafeToCallOnError() {
        AppCallback legacyCallback = new AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) {}
        };
        // default 实现为空操作，不应抛异常
        legacyCallback.onError(new RuntimeException("模拟 PM 失败"));
        legacyCallback.onError(null);
    }

    /**
     * 新调用端覆写 onError 时能收到异常原因。
     */
    @Test
    public void newCallbackReceivesExceptionCause() {
        final Exception[] received = {null};
        AppCallback cb = new AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) {}
            @Override
            public void onError(Exception cause) { received[0] = cause; }
        };
        RuntimeException ex = new RuntimeException("queryIntentActivities failed");
        cb.onError(ex);
        assertEquals("onError 应把原始异常原样传入", ex, received[0]);
    }

    // ----------------------------------------------------------------
    // 2. LauncherManager.dispatchLoadResult（纯函数，可直接测）
    // ----------------------------------------------------------------

    @Test
    public void dispatchFailureCallsOnError() {
        final List<String> log = new ArrayList<>();
        AppCallback cb = new AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) { log.add("loaded"); }
            @Override
            public void onError(Exception cause) { log.add("error:" + cause.getMessage()); }
        };
        LauncherManager.dispatchLoadResult(cb, null, new RuntimeException("pm_crash"));
        assertEquals(Arrays.asList("error:pm_crash"), log);
    }

    @Test
    public void dispatchSuccessWithNonEmptyListCallsOnLoaded() {
        final List<String> log = new ArrayList<>();
        final List<AppItem>[] got = new List[1];
        AppCallback cb = new AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) { log.add("loaded"); got[0] = apps; }
            @Override
            public void onError(Exception cause) { log.add("error"); }
        };
        List<AppItem> apps = new ArrayList<>();
        apps.add(new AppItem("com.a", null, "A"));
        LauncherManager.dispatchLoadResult(cb, apps, null);
        assertEquals(Arrays.asList("loaded"), log);
        assertEquals(apps, got[0]);
    }

    /**
     * 空列表是空态（没装应用），不是错误态；必须走 onLoaded，不能走 onError。
     */
    @Test
    public void dispatchSuccessWithEmptyListCallsOnLoadedNotOnError() {
        final List<String> log = new ArrayList<>();
        AppCallback cb = new AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) { log.add("loaded:" + apps.size()); }
            @Override
            public void onError(Exception cause) { log.add("error"); }
        };
        LauncherManager.dispatchLoadResult(cb, new ArrayList<>(), null);
        assertEquals("空列表必须走 onLoaded，不走 onError", Arrays.asList("loaded:0"), log);
    }

    @Test
    public void dispatchWithNullCallbackDoesNotThrow() {
        // 不应抛任何异常
        LauncherManager.dispatchLoadResult(null, new ArrayList<>(), null);
        LauncherManager.dispatchLoadResult(null, null, new RuntimeException("x"));
    }

    // ----------------------------------------------------------------
    // 3. 失败路径：loading 标志复位后可重试（协议镜像验证）
    // ----------------------------------------------------------------

    /**
     * 模拟 AppContainerHost.loadApps 的 loading 状态机：
     * onError 路径上必须复位 loading 标志，否则点「重试」永远进不去。
     *
     * <p>这里直接对逻辑建模而不是对私有类测试，因为 AppContainerHost 是 final 且构造器不可见。
     * 但通过 dispatchLoadResult 已间接覆盖了分发逻辑；这里补充状态机契约。
     */
    @Test
    public void loadingFlagResetOnErrorEnablesRetry() {
        final boolean[] loading = {false};
        final List<String> wiringCalls = new ArrayList<>();

        // 模拟 AppContainerHost.loadApps + onError 分支（逻辑镜像）
        Runnable loadApps = () -> {
            if (loading[0]) return;
            loading[0] = true;
            wiringCalls.add("showLoading");
            // 模拟 launcherManager.loadInstalledApps → onError 被同步触发
            AppCallback cb = new AppCallback() {
                @Override
                public void onLoaded(List<AppItem> apps) {
                    loading[0] = false;
                    wiringCalls.add("setApps:" + apps.size());
                }
                @Override
                public void onError(Exception cause) {
                    loading[0] = false;             // 失败时必须复位
                    wiringCalls.add("showError");
                }
            };
            LauncherManager.dispatchLoadResult(cb, null, new RuntimeException("fail"));
        };

        loadApps.run();
        assertFalse("失败后 loading 必须复位", loading[0]);
        assertEquals("失败调用序列", Arrays.asList("showLoading", "showError"), wiringCalls);

        // 重试：loading 已复位，可再次触发
        wiringCalls.clear();
        loadApps.run();
        assertFalse("重试后 loading 也必须复位", loading[0]);
        assertEquals("重试调用序列一致", Arrays.asList("showLoading", "showError"), wiringCalls);
    }

    @Test
    public void loadingFlagResetOnSuccessForEmptyList() {
        final boolean[] loading = {false};
        final List<String> wiringCalls = new ArrayList<>();

        Runnable loadApps = () -> {
            if (loading[0]) return;
            loading[0] = true;
            wiringCalls.add("showLoading");
            AppCallback cb = new AppCallback() {
                @Override
                public void onLoaded(List<AppItem> apps) {
                    loading[0] = false;
                    wiringCalls.add("setApps:" + apps.size());
                }
                @Override
                public void onError(Exception cause) {
                    loading[0] = false;
                    wiringCalls.add("showError");
                }
            };
            LauncherManager.dispatchLoadResult(cb, new ArrayList<>(), null);
        };

        loadApps.run();
        assertFalse("成功（空列表）后 loading 必须复位", loading[0]);
        assertEquals("空列表走 setApps:0，不走 showError",
                Arrays.asList("showLoading", "setApps:0"), wiringCalls);
    }

    // ----------------------------------------------------------------
    // 4. PackageChangeWatcher 模式互斥
    // ----------------------------------------------------------------

    @Test
    public void packageWatcherConcernsByPackageName() {
        String[] watched = {"com.monitored.app"};
        assertTrue("名单内包触发",
                PackageChangeWatcher.concerns("android.intent.action.PACKAGE_ADDED",
                        "com.monitored.app", watched));
        assertFalse("名单外包不触发",
                PackageChangeWatcher.concerns("android.intent.action.PACKAGE_ADDED",
                        "com.other.app", watched));
    }

    @Test
    public void packageWatcherIsWatchedActionCoversExactlyThree() {
        assertTrue(PackageChangeWatcher.isWatchedAction("android.intent.action.PACKAGE_ADDED"));
        assertTrue(PackageChangeWatcher.isWatchedAction("android.intent.action.PACKAGE_REMOVED"));
        assertTrue(PackageChangeWatcher.isWatchedAction("android.intent.action.PACKAGE_REPLACED"));
        assertFalse(PackageChangeWatcher.isWatchedAction("android.intent.action.TIME_CHANGED"));
        assertFalse(PackageChangeWatcher.isWatchedAction(null));
    }

    /**
     * start 与 startAllPackages 语义互斥性：start 模式下过滤包名；
     * 通过 concerns 静态方法行为侧验证（watchAll 字段不可见）。
     */
    @Test
    public void startModeFiltersPackagesIndependentlyOfStartAllPackagesMode() {
        // concerns 静态方法表示 start（过滤包名）模式
        String[] watched = {"com.target"};
        assertFalse("start 模式：名单外的包不触发",
                PackageChangeWatcher.concerns("android.intent.action.PACKAGE_ADDED",
                        "com.unrelated", watched));
        assertTrue("start 模式：名单内的包触发",
                PackageChangeWatcher.concerns("android.intent.action.PACKAGE_ADDED",
                        "com.target", watched));

        // isWatchedAction 单独为 true + 任意包名 → startAllPackages 模式（watchAll=true 路径）
        // 这条路在生产代码里由 concerns(Intent) 实例方法走，这里只验证
        // isWatchedAction 覆盖范围，确保 startAllPackages 路径不遗漏动作
        assertTrue("startAllPackages 模式：ADDED 触发",
                PackageChangeWatcher.isWatchedAction("android.intent.action.PACKAGE_ADDED"));
        assertTrue("startAllPackages 模式：REMOVED 触发",
                PackageChangeWatcher.isWatchedAction("android.intent.action.PACKAGE_REMOVED"));
        assertTrue("startAllPackages 模式：REPLACED 触发",
                PackageChangeWatcher.isWatchedAction("android.intent.action.PACKAGE_REPLACED"));
    }
}
