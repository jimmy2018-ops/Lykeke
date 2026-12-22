package com.lykeke.launcher.task;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.util.Log;

/**
 * 「打开网址」任务的平台实现（data/平台层）：把一条网址交给系统浏览器。
 *
 * <p>与 {@link IHotspotSwitch} / {@link PlatformHotspotSwitch} 同一分工：执行器只关心
 * 「网址合不合法、有没有浏览器、系统认不认」，具体怎么发 Intent 在这里。
 * 抽成接口是为了让 {@link OpenUrlExecutor} 能在纯 JVM 单测里跑完
 * 「有浏览器 / 没浏览器 / 系统拒绝」三条分支，不必上真机。
 *
 * <p><b>三个具体做法</b>：
 * <ol>
 *   <li><b>先问有没有浏览器</b>：{@code resolveActivity} 返回 null 就直接说「没有」，
 *       不去 {@code startActivity} 撞一次 {@code ActivityNotFoundException}——
 *       到点广播里抛异常就是一次用户可见的崩溃；</li>
 *   <li><b>不带 Category</b>：只要 {@code ACTION_VIEW} + 唯一 data。加了
 *       {@code CATEGORY_BROWSABLE} 会挡掉车机自带的精简浏览器（有些 ROM 的
 *       内置浏览器不声明该类别，但确实能看网页）；</li>
 *   <li><b>强制 NEW_TASK</b>：到点执行时手里只有 BroadcastReceiver 的 Context，
 *       没有 Activity 栈，缺这个 flag 会直接被系统拒绝。</li>
 * </ol>
 *
 * <p>日志脱敏：只记主机名与结果，路径与查询串可能带一次性令牌，不落日志。
 */
public final class PlatformUrlOpener implements IUrlOpener {

    private static final String TAG = "UrlOpener";

    private final Context appContext;

    /**
     * @param context 任意 Context；内部只留应用上下文（不持有 Activity）
     */
    public PlatformUrlOpener(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.appContext = app != null ? app : context;
    }

    @Override
    public boolean hasBrowser(String url) {
        Intent intent = viewIntent(url);
        if (intent == null) {
            return false;
        }
        try {
            PackageManager pm = appContext.getPackageManager();
            if (pm == null) {
                return false;
            }
            ResolveInfo info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean open(String url) {
        Intent intent = viewIntent(url);
        if (intent == null) {
            Log.w(TAG, "网址不可用，未发起跳转");
            return false;
        }
        if (!hasBrowser(url)) {
            Log.w(TAG, "本机没有能打开网页的应用 主机=" + safeHost(url));
            return false;
        }
        try {
            appContext.startActivity(intent);
            Log.w(TAG, "已打开 主机=" + safeHost(url));
            return true;
        } catch (RuntimeException e) {
            // ActivityNotFoundException / SecurityException：ROM 明确拒绝
            Log.w(TAG, "跳转被系统拒绝 主机=" + safeHost(url));
            return false;
        }
    }

    /** 造一个只认协议的 ACTION_VIEW；网址非法时返回 null（不把脏 data 交出去）。 */
    private Intent viewIntent(String url) {
        if (appContext == null || !UrlRules.isAllowed(url)) {
            return null;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(UrlRules.normalize(url)));
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return intent;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String safeHost(String url) {
        String host = UrlRules.hostOf(url);
        return host.isEmpty() ? "-" : host;
    }
}
