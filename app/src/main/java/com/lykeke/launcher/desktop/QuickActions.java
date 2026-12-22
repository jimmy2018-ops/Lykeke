package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import com.lykeke.launcher.MainActivity;
import com.lykeke.launcher.R;
import com.lykeke.launcher.camera360.Camera360Controller;

/**
 * 桌面快捷动作（回桌面 / 音乐 / 360 环视 / 设置 / 工具箱）。
 *
 * <p>快捷菜单与悬浮球共用同一份路由逻辑，只写一处；
 * 本身不做任何界面渲染，也不读写存储。</p>
 */
public final class QuickActions {

    /** 悬浮球“音乐”兜底：拉起内置音乐全屏页。 */
    public static final String EXTRA_OPEN_MUSIC = "com.lykeke.launcher.extra.OPEN_MUSIC";

    /** 开放服务 A5：桌面拉起后打开应用抽屉。 */
    public static final String EXTRA_OPEN_APP_DRAWER = "com.lykeke.launcher.extra.OPEN_APP_DRAWER";

    /** 开放服务 A6：桌面拉起后切到指定模式（{@link LauncherMode} 的 0 / 1 / 2）。 */
    public static final String EXTRA_LAUNCHER_MODE = "com.lykeke.launcher.extra.LAUNCHER_MODE";

    private static final String[] MUSIC_PACKAGES = {
            "com.tencent.qqmusic",
            "com.netease.cloudmusic",
            "com.kugou.android",
            "com.ecarx.media",
            "com.android.music"
    };

    private QuickActions() {
    }

    /** 回桌面：显式拉起桌面，带回 HOME 分类，行为与按实体 HOME 键一致（回壁纸模式）。 */
    public static void goHome(Context context) {
        if (context == null) {
            return;
        }
        Intent intent = launcherIntent(context);
        intent.addCategory(Intent.CATEGORY_HOME);
        start(context, intent);
    }

    /**
     * 音乐：先试常见车载音乐包名；一个都没有时回内置音乐全屏页，不静默失败。
     */
    public static void launchMusic(Context context) {
        if (context == null) {
            return;
        }
        for (String pkg : MUSIC_PACKAGES) {
            if (LauncherManager.getInstance(context).launchApp(context, pkg, null)) {
                return;
            }
        }
        openInternalMusicPage(context);
    }

    /** 360 环视：交给领域层按包名 / 广播拉起，缺应用时不弹窗只走广播兜底。 */
    public static void launchCamera360(Context context) {
        if (context == null) {
            return;
        }
        Camera360Controller.getInstance(context).launchAvmCamera(context);
    }

    /**
     *
     * <p><b>与 {@link #launchMusic} 的区别</b>：那个是「优先开第三方音乐 App」，
     * 一个都没装才回落到内置页——它是悬浮球「音乐」那一项的语义。
     * 而「点 Dock 媒体宽格 / 收到 A7 广播」要的是<b>我们自己的音乐页</b>：
     * Dock 上那格显示的就是内置播放器的曲目，点它却跳到第三方 App，是答非所问。
     *
     * <p>不判「有没有歌」：空曲库时音乐页自己会显示「重新扫描曲库」那块空状态
     * （{@code EmptyLibraryHint}），这比在这里弹一句 Toast 更有出路。
     *
     * @param context 任意 Context；null 时空操作
     */
    public static void launchMusicPage(Context context) {
        if (context == null) {
            return;
        }
        openInternalMusicPage(context);
    }

    /**
     * 系统设置（二级入口）：标准公开 Action，失败回落设置包名。
     *
     * <p>只给「工具箱」里的二级入口与悬浮球用。桌面快捷菜单的「设置」开的是本应用工具箱，
     * 因为车机固件常把系统设置裁掉，直接跳系统设置点了没反应。
     */
    public static void launchSystemSettings(Context context) {
        if (context == null) {
            return;
        }
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            if (!LauncherManager.getInstance(context).launchApp(context, "com.android.settings", null)) {
                Toast.makeText(context, R.string.app_action_unavailable, Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** 车机工具箱主页。 */
    public static void launchToolbox(Context context) {
        if (context == null) {
            return;
        }
        try {
            Intent intent = new Intent(context, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(context, "未能启动车机工具箱", Toast.LENGTH_SHORT).show();
        }
    }

    /** 桌面自身入口：带 EXTRA_OPEN_MUSIC 时由桌面打开内置音乐页。 */
    private static void openInternalMusicPage(Context context) {
        Intent intent = launcherIntent(context);
        intent.addCategory(Intent.CATEGORY_HOME);
        intent.putExtra(EXTRA_OPEN_MUSIC, true);
        start(context, intent);
    }

    /**
     * 开放服务 A5：拉起桌面并打开应用抽屉。
     *
     * <p>抽屉是桌面的实例成员（{@link AppDrawerHost}），Receiver 拿不到也不该拿，
     * 所以只带 extra 拉起桌面，由 {@code LauncherActivity} 在 onCreate / onNewIntent 消费，
     * 与 {@link #EXTRA_OPEN_MUSIC} 同一条路。
     */
    public static void openAppDrawer(Context context) {
        if (context == null) {
            return;
        }
        Intent intent = launcherIntent(context);
        intent.addCategory(Intent.CATEGORY_HOME);
        intent.putExtra(EXTRA_OPEN_APP_DRAWER, true);
        start(context, intent);
    }

    /**
     * 开放服务 A6：拉起桌面并切到指定模式。
     *
     * <p>落盘仍只有一处——桌面 {@code requestModeSwitch} 调
     * {@code LauncherManager.setLauncherMode}（同步 commit），与手势 / 方向键切模式同路；
     * 本方法不写存储。
     */
    public static void switchLauncherMode(Context context, int mode) {
        if (context == null) {
            return;
        }
        Intent intent = launcherIntent(context);
        intent.putExtra(EXTRA_LAUNCHER_MODE, LauncherMode.clamp(mode));
        start(context, intent);
    }

    /**
     * 读 {@link #EXTRA_LAUNCHER_MODE}；缺 extra 或类型不符返回 null（调用方据此整条忽略）。
     *
     * <p>不用 {@code getIntExtra}：它把类型不符吞成默认值 0，等于「传错类型就切回壁纸模式」，
     * 与协议「缺 extra / 类型不符即忽略」不符。开放服务与桌面消费点共用这一处。
     */
    static Integer readLauncherModeExtra(Intent intent) {
        Bundle extras = intent != null ? intent.getExtras() : null;
        Object raw = extras != null ? extras.get(EXTRA_LAUNCHER_MODE) : null;
        return raw instanceof Integer ? (Integer) raw : null;
    }

    private static Intent launcherIntent(Context context) {
        Intent intent = new Intent(context, LauncherActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    private static void start(Context context, Intent intent) {
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(context, "未能打开页面", Toast.LENGTH_SHORT).show();
        }
    }
}
