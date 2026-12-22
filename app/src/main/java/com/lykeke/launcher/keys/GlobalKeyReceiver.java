package com.lykeke.launcher.keys;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;

/**
 * 全局方控的媒体键广播通道（data 层，manifest 注册）。
 *
 * <p><b>只做转发</b>：本类不做任何规则判定——{@link Intent} → {@link GlobalKeyRouter}，
 * 决定消费与否的是 {@link GlobalKeyPolicy}。这样两条通道（本类与
 * {@code ui/KeyCaptureService}）不可能各有一套规则。
 *
 * <p><b>为什么不申请权限</b>：{@code ACTION_MEDIA_BUTTON} 是系统 / 播放器都能发的普通广播，
 * 没有可申请的权限位；风险面靠 {@link GlobalKeyPolicy} 的三条铁律压住
 * （只接管被改派给本应用的键 / 受保护键永不消费 / 默认关）。
 *
 * <p><b>冷启动</b>：本接收器在每次按键时才被实例化，构造与 {@code onReceive} 都<b>不</b>初始化
 * 任何单例：开关走 {@link GlobalKeySettings#isEnabledFast(Context)}（一次
 * {@code SharedPreferences.getBoolean}），动作执行只在一个真正要消费的键上才走到
 * {@code CustomKeyManager}。因此它对冷启动零贡献（派单硬约束 §3.7）。
 *
 * <p><b>abortBroadcast</b>：只有决策为 CONSUME 时才 abort，其余一律原样放行给音乐 App。
 *
 * <hr>
 *
 * <p><b>先记两条已核实的事实</b>（依据：本机 SDK 的 {@code android-34} 源码，见
 *
 * <ol>
 *   <li>manifest 里那行 {@code android:priority="1000"} 的数值<b>就是</b>
 *       {@code IntentFilter.SYSTEM_HIGH_PRIORITY}（AOSP 定义即 1000）。
 *       所以「把优先级设成 {@code SYSTEM_HIGH_PRIORITY}」这件事<b>早就做到了</b>，
 *       本轮不需要（也不该）改那个数——改成更大的值只会更离谱。</li>
 *   <li>同一个常量的 Javadoc 原文写着：<b>“Applications should never use filters with
 *       this or higher priorities.”</b> 也就是说 <b>1000 是系统应用档位，不是给第三方
 *       应用排在别人前面用的</b>。本工程默认安装（数据分区、无平台签名对齐）时
 *       {@code ApplicationInfo.flags} 不带 {@code FLAG_SYSTEM}，属于「普通应用」——
 *       那一刻声明这个值属于<b>越界声明</b>，系统是否仍按 1000 排序<b>不作承诺</b>。</li>
 * </ol>
 *
 * <p><b>不许为了「看起来实现了」而宣称一个无效的优先级</b>。所以本类给界面一个
 * <b>可核实的答案</b>而非一句口号：{@link #isPrivileged(Context)} 在运行期问一次
 * {@code ApplicationInfo.flags}，{@link #priorityEffective(Context)} 只在真的被当系统应用装
 * 的时候才返回 true。按键映射页的「全局方控」段据此写「优先级已生效」或
 * <b>「本机不生效」</b>——后者才是普通安装下的真相。
 *
 * <p><b>「无法判定」的地方不编</b>：AOSP 具体在哪一层、按什么条件给非系统应用的优先级
 * 打折扣，属系统内部实现，本机只有公开 SDK 源码，看不到；所以本工程<b>不断言</b>
 * 「普通应用设了必然被改写」。可断言的只有三件：①这个值等于系统档位；
 * ②官方文档劝第三方不要用；③本应用普通安装时不是系统应用。结论因此是
 * 「不能承诺优先级生效」，而不是「优先级一定无效」。
 *
 * <p>还要注意：这里判断的是<b>优先级这一档是否可信</b>，不是「媒体键通道能不能用」。
 * 通道还受另一条平台限制（API 19 上系统优先把媒体键直送已注册的
 * {@code RemoteControlClient}，没有播放器占用时才广播出来，见差距表 §7.10 的设备实测）。
 * 两条限制叠加，任意一条成立都收不到键。
 */
public class GlobalKeyReceiver extends BroadcastReceiver {

    /** 本应用在「有没有可能拿到系统级优先级」这一项上的判定结果缓存：进程内只问一次。 */
    private static volatile Boolean privileged;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!GlobalKeyRouter.onMediaKeyBroadcast(context, intent)) {
            return;
        }
        try {
            abortBroadcast();
        } catch (RuntimeException ordered) {
            // 非有序广播上 abortBroadcast 会抛，此时动作已经执行，静默即可
        }
    }

    /**
     * 本应用此刻是不是「系统应用」——即 {@code ApplicationInfo} 带 {@code FLAG_SYSTEM}。
     *
     * <p>这是判断「声明 1000 这一档有没有底气」唯一可核实的本地事实：标志位由系统在
     * 安装时按分区置上（装在 {@code /system} / {@code /product} 等系统分区才有），
     * 通过 ADB / U 盘 / 应用商店装到数据分区的包恒为 0。
     *
     * <p><b>读不到就按「不是」</b>：查询抛异常时说 false 只会让提示更保守；
     * 说 true 则会让用户按了没反应还以为是自己配置错了。
     *
     * <p><b>缓存</b>：这个值在一个进程的生命周期里不会变（换分区要重装），
     * 缓存一位可避免每次按键都问一次包管理器。{@code null} 表示还没问过。
     *
     * @param context 任意 Context；null 返回 false
     * @return true 表示本机这个包是被系统当作系统应用装的
     */
    public static boolean isPrivileged(Context context) {
        if (context == null) {
            return false;
        }
        Boolean cached = privileged;
        if (cached != null) {
            return cached;
        }
        boolean value;
        try {
            ApplicationInfo info = context.getPackageManager()
                    .getApplicationInfo(context.getPackageName(), 0);
            value = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Exception unreadable) {
            // 查不到自己的包（改包名 / 固件裁过查询接口）：按「不是系统应用」处理，
            // 这是保守的那一侧——影响只是提示写得更弱，不会让用户以为某些键一定收得到。
            value = false;
        }
        privileged = value;
        return value;
    }

    /**
     * manifest 里声明的 {@code SYSTEM_HIGH_PRIORITY} 这一档，在本机是不是可信。
     *
     * <p>返回 false 时界面必须写「本机不生效」而不是「已置顶」——
     *
     * @param context 任意 Context
     * @return true 表示本应用是系统应用，这一档才有依据
     */
    public static boolean priorityEffective(Context context) {
        return isPrivileged(context);
    }

    /** 清掉身份缓存（仅单测用：同一 JVM 里换替身 Context 时）。 */
    static void resetPrivilegeCacheForTest() {
        privileged = null;
    }
}
