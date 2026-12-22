package com.lykeke.launcher.pip;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/**
 *
 * <hr>
 * <p><b>为什么单独一个类</b>：这段代码原来只是 {@code pip/EmbedCardHost} 里的一个私有内部类，
 * 于是出现了第二个调用点——再写一份就是「同样的逻辑写在两处」，
 * 下一轮要改启动参数（比如补 {@code FLAG_ACTIVITY_MULTIPLE_TASK}）时必然会漏一处。
 * 抽到这里之后全工程只有这一份 {@code setLaunchDisplayId}。
 *
 * <p><b>为什么整类标注 {@code @TargetApi(26)}</b>：{@code ActivityOptions#makeBasic}
 * 是 API 21、{@code setLaunchDisplayId} 是 <b>API 26</b>（
 * {@code platforms/android-34/data/api-versions.xml} 的 {@code since="26"}）。
 * 本类只在 {@code VirtualDisplayTier.canEmbedForeignApp} 放行（＝26+）之后才被装载，
 * 所以这个标注是「事实的登记」，不是「用来消警报的膏药」——调用点两处
 * （{@code pip/EmbedCardHost} 与 {@code floatball/LiveScreenPresenter}）
 * 都在建屏前先过了那道档位判定。
 *
 * <p><b>失败一律 false，不抛</b>：拿不到启动入口、系统拒绝、ROM 裁过接口，
 * 三种都只是「这次没起来」，界面据此显示「这个应用打不开」并保留「选应用」，
 * 绝不把 {@code RuntimeException} 抛到服务里去。
 */
@android.annotation.TargetApi(26)
public final class DisplayAppLauncher implements AndroidVirtualDisplayHost.AppLauncher {

    /** 启动他 App 的出口；null 时 {@link #launch} 恒 false（不崩）。 */
    private final Context context;

    /**
     * @param context 任意 Context；为 null 时本类恒判启动失败
     */
    public DisplayAppLauncher(Context context) {
        this.context = context == null ? null : context.getApplicationContext();
    }

    @Override
    public boolean launch(String packageName, int displayId) {
        if (context == null || packageName == null || packageName.isEmpty()) {
            return false;
        }
        Intent intent = launchIntentOf(packageName);
        if (intent == null) {
            return false;
        }
        // FLAG_ACTIVITY_NEW_TASK 是必须的：从非 Activity 的 Context 起窗口要新建任务，
        // 否则系统会在调用方自己的任务栈里叠一层，窗口边界被父任务改写。
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ActivityOptions options = ActivityOptions.makeBasic();
            options.setLaunchDisplayId(displayId);
            context.startActivity(intent, options.toBundle());
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 目标应用的启动 Intent；包名空 / 未安装 / 没有启动入口时返回 null。 */
    private Intent launchIntentOf(String packageName) {
        PackageManager pm = context.getPackageManager();
        if (pm == null) {
            return null;
        }
        try {
            return pm.getLaunchIntentForPackage(packageName);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
