package com.lykeke.launcher.floatball;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import com.lykeke.launcher.R;

/**
 *
 * <hr>
 * <p><b>为什么单独成类</b>：它要碰 {@code startActivity}、两级回落与 Toast，
 * 塞回 {@code FloatBallService} 会把那个已贴 500 行门槛的服务再顶出去。
 * 而它本身是一件事——「把车主送到能开开关的那一页」——独立读起来更清楚。
 *
 * <p><b>补的是用户被困住的问题</b>：过去点悬浮球的「返回」只弹一句
 * 「需在 系统设置 → 无障碍 里开启」，<b>它不跳转</b>。没有触摸屏的车主要自己
 * 摸到系统设置、再在一长串服务里找到本应用。
 *
 * <p><b>两级回落，绝不静默</b>：无障碍设置页 → 设置首页 → 一句写清手动路径的话。
 * 固件裁掉前者是常见事（本工程 {@code data/SettingsDestinationLauncher} 同一口径）。
 *
 * <p><b>不新增权限、不改任何系统设置</b>：只打开页面，开关由用户自己按。
 */
final class AccessibilitySettingsOpener {

    private static final String TAG = "AccessibilityOpener";

    private AccessibilitySettingsOpener() {
    }

    /**
     * 「这一项现在做不了」的完整处置：先说清两条路，再把人送到设置页。
     *
     * <p><b>顺序不能反</b>：直接跳设置页会盖住 Toast，车主不知道为什么突然换页了。
     *
     * @param context    任意 Context；null 时什么都不做
     * @param hint       要说的那句话（由 {@link ExitFallbackPolicy#blockedHint} 生成）；
     *                   空串时回落成「需在…里开启」那一句
     * @param actionName 那个动作的名字（回落文案用）
     */
    static void announceAndOpen(Context context, CharSequence hint, CharSequence actionName) {
        if (context == null) {
            return;
        }
        CharSequence text = hint == null || hint.length() == 0
                ? context.getString(R.string.float_ball_need_accessibility, actionName) : hint;
        Toast.makeText(context, text, Toast.LENGTH_LONG).show();
        open(context);
    }

    /**
     * 打开系统无障碍设置页。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    static void open(Context context) {
        if (context == null) {
            return;
        }
        if (start(context, Settings.ACTION_ACCESSIBILITY_SETTINGS)) {
            return;
        }
        // 固件裁掉了无障碍页：退回设置首页，至少让用户能自己找
        if (start(context, Settings.ACTION_SETTINGS)) {
            return;
        }
        Toast.makeText(context, R.string.float_ball_accessibility_no_page,
                Toast.LENGTH_LONG).show();
    }

    /** 起一页系统设置；解析不到 / 抛异常一律返回 false，由调用方回落。 */
    private static boolean start(Context context, String action) {
        Intent intent = new Intent(action);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            // 日志只记动作与异常类型，不记任何界面内容或账号
            Log.w(TAG, "open " + action + " failed: " + e.getClass().getSimpleName());
            return false;
        }
    }
}
