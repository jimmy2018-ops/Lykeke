package com.lykeke.launcher.floatball;

import android.content.Context;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <hr>
 * 根因是 {@link FloatBallService#onCreate()} 判到没有「显示在其他应用上层」就
 * {@code stopSelf()}，只留一条日志——球与桌宠共用一个服务，于是两样一起消失，
 * 用户看不到原因、也没有路走。
 *
 * <p><b>为什么这一段必须由服务侧说一次</b>：球可能是被<b>别的应用</b>通过开放服务
 * （{@code action.SHOW_FLOATBALL}）拉起的，那时桌面不一定在前台。服务侧不说，
 * 就真的没有任何人会告诉用户。这里用 {@link Toast}——它是唯一不依赖悬浮窗权限
 * 的可见通道（悬浮窗正是我们缺的那件事，拿它做提示是逻辑倒挂）。
 *
 * <p><b>常驻的那条路由桌面 / 工具箱给</b>：完整的一句话 + 一个「去授权」按钮长在
 * {@code ui/HintBar} 里（宿主是桌面根容器与工具箱页），因为只有 Activity 有视图树，
 * 也只有它能在用户从系统设置回来之后重判一次。本类只负责「当下立刻说一句」。
 *
 * <p><b>只打开系统页面，不改任何设置</b>：授权动作在
 * {@link OverlayPermission#openSettings(Context)}，与查询侧共用同一个版本门。
 *
 * <p><b>日志脱敏</b>：只记「提示过一次」，不写设备标识、不写包名清单。
 */
public final class FloatBallPermissionPrompt {

    private static final String TAG = "FloatBallPermission";

    private FloatBallPermissionPrompt() {
    }

    /**
     * 无授权时的当场提示：说清「球和桌宠都需要这个权限」并给出下一步。
     *
     * <p>弹完立刻执行 {@code after}（服务侧传的是 {@code stopSelf}）——
     * 提示与退出是两件事，提示失败了服务也必须退，否则留下一个什么都不会做的空服务。
     *
     * @param context 任意 Context（服务 / 页面都可）；null 时只记日志
     * @param after   提示之后的收尾动作；可为 null
     */
    static void offer(Context context, Runnable after) {
        if (context == null) {
            return;
        }
        try {
            Toast.makeText(context.getApplicationContext(), R.string.float_ball_permission_hint,
                    Toast.LENGTH_LONG).show();
            AppLog.w(TAG, "已提示用户开启悬浮窗权限");
        } catch (RuntimeException e) {
            // Toast 也可能因为窗口令牌失效抛异常，绝不能因此把桌面带崩
            AppLog.w(TAG, "弹授权提示失败: " + e.getClass().getSimpleName());
        }
        if (after != null) {
            after.run();
        }
    }

    /**
     * 打开系统授权页（界面两侧共用的唯一出口）。
     *
     * @param context 任意 Context；null 或本机没有这一页时返回 false
     * @return true 表示真的把系统页起来了
     */
    public static boolean openGrantPage(Context context) {
        return OverlayPermission.openSettings(context);
    }
}
