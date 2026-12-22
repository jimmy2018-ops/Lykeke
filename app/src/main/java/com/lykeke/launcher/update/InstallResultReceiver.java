package com.lykeke.launcher.update;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.os.Build;

import androidx.annotation.RequiresApi;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>为什么必须有它</b>：{@code PackageInstaller.Session#commit(IntentSender)} 要一个
 * {@link IntentSender}，系统在装成 / 装败时往里塞 {@code status} 与 {@code message}。
 * 不给它一个真能收的接收器，提交这一步就无法完成。
 *
 * <p><b>它不判「装成了没有」，只记一笔</b>：真正的成功证据是
 * {@code ACTION_MY_PACKAGE_REPLACED}——系统在新版本首次拉起时下发，由
 * {@link com.lykeke.launcher.keepalive.PackageReplacedReceiver} 记账。
 * 那次广播到得比这里的回调晚，而且在<b>新进程</b>里；本类只在本进程里
 * 把「系统说了什么」写进日志，供排查用。两处各司其职，不互相顶替。
 *
 * <p><b>API 19/20 安全加载</b>：外层类不声明 {@code @RequiresApi}，清单注册不会被
 * lint 判 NewApi。{@link PackageInstaller} 只在 API 21+ 才存在，所有引用隔离在
 * {@link Api21Impl} 里；{@link #onReceive} 通过 SDK 守卫才进入 Api21Impl，API 19/20
 * 上接收器静默空转，行为与 {@code SilentInstaller} 对 19/20 的早退保持一致。
 *
 * <p><b>日志脱敏</b>：只记状态码与系统给的短说明，不记包路径、不记账号。
 */
public class InstallResultReceiver extends BroadcastReceiver {

    private static final String TAG = "LykekeUpdate";

    /** 回调的 action；{@code PendingIntent} 与清单里的接收器共用这一个常量。 */
    public static final String ACTION_INSTALL_STATUS =
            "com.lykeke.launcher.action.SILENT_INSTALL_STATUS";

    /**
     * 造一个指向本接收器的 {@link IntentSender}。
     *
     * <p><b>用 {@code getBroadcast} 而不是 {@code getActivity}</b>：静默安装的前提就是
     * 不弹界面，挂一个 Activity 等于把「静默」这件事又变回「弹窗确认」。
     *
     * <p>{@code FLAG_UPDATE_CURRENT} 是必要的：同一 action 的 PendingIntent 会被系统复用，
     * 不带这个标志时旧的那份 extra 会粘在新的一次提交上。
     *
     * @param context 任意 Context；null 时返回 null（调用方据此判「提交不了」）
     * @return 可交给 {@code Session#commit} 的发送器；造不出来返回 null
     */
    static IntentSender intentSenderOf(Context context) {
        if (context == null) {
            return null;
        }
        try {
            Intent intent = new Intent(context, InstallResultReceiver.class)
                    .setAction(ACTION_INSTALL_STATUS);
            PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | immutableFlag());
            return pending == null ? null : pending.getIntentSender();
        } catch (RuntimeException e) {
            // 个别 ROM 在后台起 PendingIntent 时抛（受限广播 / 权限被裁）
            AppLog.w(TAG, "造安装结果回调失败: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * {@code FLAG_IMMUTABLE} 的取值（API 23 起才有这个字段）。
     *
     * <p><b>为什么写数值而不是引用常量</b>：API 31 起不指定可变性在部分调用路径上会抛
     * {@code IllegalArgumentException}，所以 23+ 必须带上它；而 API 19~22 上
     * {@code PendingIntent.FLAG_IMMUTABLE} 这个<b>字段不存在</b>，直接引用会在
     * 类校验期抛 {@code NoSuchFieldError}——它是 {@link Error}，外面那些
     * {@code catch (RuntimeException)} 一个都接不住。用"就地判版本 + 字面量"避开这个坑，
     * 常量值由 {@code android.R.attr} 之外的平台 jar 提供，不随 ROM 变。
     *
     * <p>注意这里的版本判断是<b>就地的</b>：本方法在同一行里先问系统版本再用那个值，
     * 不存在"版本不够却被调用"的窗口。这也是 {@code 项目约定.md} §4 允许的两处
     * 直读 {@code SDK_INT} 之一（平台适配层分重载）。
     */
    private static int immutableFlag() {
        int flagImmutable = 0x04000000;      // PendingIntent.FLAG_IMMUTABLE，API 23 起
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? flagImmutable : 0;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            // API 19/20：PackageInstaller 不存在，接收器静默空转
            // （SilentInstaller.install() 在 19/20 上走反射分支，不会创建会话，
            //  PendingIntent 也不会被触发；这里只是防御性早退）
            return;
        }
        Api21Impl.handle(context, intent);
    }

    /**
     * API 21+ 的回调处理，隔离在 SDK 守卫之后。
     *
     * <p>隔离原因：{@link PackageInstaller} 及其内部类仅在 API 21+ 存在，
     * 把它们收进 {@code @RequiresApi(21)} 嵌套类可让外层在 API 19/20 安全加载，
     * 同时让 lint 知道「类体内所有 PackageInstaller 引用都已受版本保护」。
     */
    @RequiresApi(Build.VERSION_CODES.LOLLIPOP)
    private static final class Api21Impl {

        static void handle(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                    PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_SUCCESS) {
                // AppLog 只有 w/e 两档（它把 w 以上都写进同一份滚动日志），成功也记一行 w 会让
                // 日志里出现一条永远被当成「有问题」的内容。所以成功不写日志——
                // 真正的成功证据是 MY_PACKAGE_REPLACED 那条广播（在新进程里记账）。
                return;
            }
            String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            // 只记状态码与系统说明，不记包路径
            AppLog.w(TAG, "静默安装失败：状态 " + status
                    + (message == null ? "" : "，说明 " + shortText(message)));
        }

        /** 系统说明可能很长；截到 120 字，避免一行日志刷满。 */
        private static String shortText(String text) {
            return text.length() <= 120 ? text : text.substring(0, 120) + "…";
        }
    }
}
