package com.lykeke.launcher.music;

import android.content.Context;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 外部音乐应用的白名单（domain 层，纯映射 + 一次包管理器查询）。
 *
 * <p>本工程<b>不内置任何音乐 App、不接任何厂商音乐 SDK</b>。音乐页底部的「外部音乐」片
 * 只做一件事：按下面的固定顺序找<b>第一个已安装且能拉起</b>的音乐 App，把它的启动页拉起来；
 * 之后控制键交给媒体键广播。{@link Source} 里的三个在线源仍然保留，但那只服务于
 * <b>歌词检索</b>（{@link Music} / {@link OnlineLyricProvider}），与这个入口无关。
 *
 * <p>顺序与 {@code desktop.QuickActions.MUSIC_PACKAGES}、{@link PlayingListener} 的监听
 * 白名单同口径：先主流流媒体，再车机自带播放器。
 *
 * <p><b>可单测</b>：选包逻辑抽成只依赖 {@link InstalledQuery} 的纯函数
 * {@link #firstInstalled(InstalledQuery)}，JVM 上喂桩即可覆盖顺序 / 无安装 / 空值三种情形，
 * 不必上真机；{@link #installedMusicApp(Context)} 只是把 {@code PackageManager} 包成
 * {@link InstalledQuery} 的生产入口。
 */
public final class MusicApps {

    /** 外部音乐应用白名单，顺序即优先级。 */
    private static final String[] EXTERNAL_PACKAGES = {
            "com.tencent.qqmusic",
            "com.netease.cloudmusic",
            "com.kugou.android",
            "com.ecarx.media",
            "com.android.music"
    };

    private MusicApps() {
    }

    /** 「这个包能不能拉起」的最小依赖面：生产实现查 {@link PackageManager}，单测喂桩。 */
    public interface InstalledQuery {
        /**
         * @param packageName 白名单里的包名，调用方保证非空
         * @return 该包是否有可拉起的启动页
         */
        boolean canLaunch(String packageName);
    }

    /** 白名单副本（只读），供界面与单测按同一份顺序核对。 */
    public static List<String> externalPackages() {
        List<String> list = new ArrayList<String>();
        Collections.addAll(list, EXTERNAL_PACKAGES);
        return Collections.unmodifiableList(list);
    }

    /**
     * 纯逻辑：按白名单顺序返回第一个能拉起的包名。
     *
     * @param query 查询实现，null 视为一个都没装
     * @return 包名；一个都没装返回 null
     */
    public static String firstInstalled(InstalledQuery query) {
        return firstInstalled(query, false);
    }

    /**
     * 纯逻辑：按白名单顺序返回第一个能拉起的包名，蓝牙音乐可插队。
     *
     * {@link BluetoothMusic#READY} 时插到最前面——蓝牙音频连着、那个应用也装着。
     * 其余两态一律走原顺序，保证「没做蓝牙之前点外部音乐会发生什么，现在就还是发生什么」。
     *
     * @param query         查询实现，null 视为一个都没装
     * @param bluetoothFirst 蓝牙音乐是否可插队（由 {@link BluetoothMusic#takesPriority(int)} 决定）
     * @return 包名；一个都没装返回 null
     */
    public static String firstInstalled(InstalledQuery query, boolean bluetoothFirst) {
        if (query == null) {
            return null;
        }
        if (bluetoothFirst && query.canLaunch(BluetoothMusic.BT_PHONE_PACKAGE)) {
            return BluetoothMusic.BT_PHONE_PACKAGE;
        }
        for (String pkg : EXTERNAL_PACKAGES) {
            if (query.canLaunch(pkg)) {
                return pkg;
            }
        }
        return null;
    }

    /**
     * 可拉起的音乐 App 清单（白名单顺序，只含真正装了的）。
     *
     * <p><b>为什么需要整份清单</b>：全屏页只要「第一台」（{@link #installedMusicApp}），
     * 但桌面音乐卡片的来源循环要列出全部可选项——只给第一台，用户就换不到第二台。
     *
     * @param context 任意 Context；null 时返回空表
     * @return 包名清单，永不返回 null
     */
    public static List<String> installedMusicApps(Context context) {
        return installedFrom(queryOf(context));
    }

    /**
     * 纯逻辑：按白名单顺序筛出所有可拉起的包名。
     *
     * @param query 查询实现，null 视为一个都没装
     * @return 包名清单，永不返回 null
     */
    public static List<String> installedFrom(InstalledQuery query) {
        List<String> out = new ArrayList<String>();
        if (query == null) {
            return out;
        }
        for (String pkg : EXTERNAL_PACKAGES) {
            if (query.canLaunch(pkg)) {
                out.add(pkg);
            }
        }
        return out;
    }

    /**
     * 按白名单顺序找第一个已安装、且真有启动页的音乐 App。
     *
     * @param context 任意 Context；null 时返回 null
     * @return 包名；一个都没装返回 null（界面据此提示「没找到已安装的音乐 App」，不弹空白页）
     */
    public static String installedMusicApp(Context context) {
        return installedMusicApp(context, false);
    }

    /**
     * 同 {@link #installedMusicApp(Context)}，但允许蓝牙音乐插队。
     *
     * @param context        任意 Context；null 时返回 null
     * @param bluetoothFirst 蓝牙音乐是否可插队
     * @return 包名；一个都没装返回 null
     */
    public static String installedMusicApp(Context context, boolean bluetoothFirst) {
        return firstInstalled(queryOf(context), bluetoothFirst);
    }

    /**
     * 已安装音乐 App 的显示名（用于「正在用 %1$s」这类提示）。
     *
     * @param context 任意 Context
     * @param pkg     包名，空白时返回 null
     * @return 应用名；查不到或包名为空返回 null，调用方回落包名
     */
    public static String displayName(Context context, String pkg) {
        if (context == null || isBlank(pkg)) {
            return null;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return null;
            }
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return label == null ? null : label.toString();
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 生产查询实现；Context / 包管理器不可用时返回 null（{@link #firstInstalled} 会按「一个都没装」收口）。 */
    static InstalledQuery queryOf(final Context context) {
        if (context == null) {
            return null;
        }
        final PackageManager pm;
        try {
            pm = context.getPackageManager();
        } catch (RuntimeException e) {
            return null;
        }
        if (pm == null) {
            return null;
        }
        return new InstalledQuery() {
            @Override
            public boolean canLaunch(String packageName) {
                try {
                    return pm.getLaunchIntentForPackage(packageName) != null;
                } catch (RuntimeException e) {
                    return false;
                }
            }
        };
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
