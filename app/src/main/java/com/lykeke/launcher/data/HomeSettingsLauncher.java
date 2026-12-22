package com.lykeke.launcher.data;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;

import com.lykeke.launcher.domain.DefaultHomeGrant;
import com.lykeke.launcher.domain.DefaultHomeState;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Method;
import java.util.List;

/**
 *
 * <p><b>判定口径只有一条</b>：{@code PackageManager.resolveActivity} 解析
 * {@code ACTION_MAIN + CATEGORY_HOME + MATCH_DEFAULT_ONLY}，拿到的包名与自己比。
 * 这一段与 {@code keepalive/AndroidKeepAlivePlatform#isBootAutostartAvailable} 用的是
 * <b>同一个判据</b>——本类不另发明第二套（那一处只把结论折成一个布尔用于日志，
 * 用户看不到；本类把三态原样交出来给界面用）。
 *
 * <p><b>三种结果都要区分</b>：
 * <ul>
 *   <li>解析到自己 → {@link DefaultHomeState#yes()}；</li>
 *   <li>解析到别人 → {@link DefaultHomeState#no()}；</li>
 *   <li>解析不到（返回 null / 没给 activityInfo）或抛异常 → {@link DefaultHomeState#unknown()}。</li>
 * </ul>
 * 第三种<b>不能</b>被当成第二种：车机固件把 HOME 解析裁掉时，用户其实可能已经设好了，
 * 冲着他喊「你还没设」是错的。
 *
 * <hr>
 * <p><b>跳转的三段降级</b>（派单硬要求「跳不过去时给文字指引，不许点了没反应」）：
 * <ol>
 *   <li>API 21+ 优先 {@code Settings.ACTION_HOME_SETTINGS}——这是系统专门给
 *       「选默认桌面」准备的那一页，用户点进去就是选；</li>
 *   <li>上一条在本机不存在（车机固件裁掉）时，退到<b>带 {@code CATEGORY_HOME} 的 chooser</b>：
 *       用 {@code Intent.createChooser} 把「HOME 意图」摊给用户选。这条路在 API 19 上也能走，
 *       而且它选中的结果系统会记住（勾「始终」后即是默认）。</li>
 *   <li>两条都不成（连 chooser 都起不来）→ <b>什么都不起，返回 null</b>，
 *       由界面把「请到 设置 → 默认应用 → 主屏幕 选择本应用」这段文字摊出来。
 *       这是最后一段，也是唯一保证有效的一段——它不依赖任何系统页面存在。</li>
 * </ol>
 *
 * <p><b>本类不弹 UI</b>：它只负责「起一个 Activity」与「告诉调用方起没起来」，
 * 文字指引归界面那一层。
 *
 * <hr>
 *
 * {@code SET_PREFERRED_APPLICATIONS}（{@code signature|installer|verifier} 级）时
 * 可以自己把 HOME 指向自己。做法是反射 {@code PackageManager#addPreferredActivity}：
 * 它是公开 API，但从 API 15 起就被 {@code @deprecated}，而 Android 8 起平台内部
 * 改走 {@code replacePreferredActivity}（隐藏方法）。两条都试，能用的那条留下。
 *
 * <p><b>只做加法，不做减法——这是本类最要紧的一句</b>：
 * <ul>
 *   <li><b>绝不</b> {@code setComponentEnabledSetting(COMPONENT_ENABLED_STATE_DISABLED)}
 *       禁用别的桌面。禁用是全局持久的；一旦我们这次没设上，用户就落到「一个桌面都没有」，
 *       车机上等于按 HOME 没反应。这是最坏的结果，不许出现。</li>
 *   <li><b>绝不</b> {@code clearPackagePreferredActivities} 清用户原来的选择。
 *       那是先砸掉再补，同一个不可逆类。</li>
 * </ul>
 * 所以本类只调 {@code addPreferredActivity} 这一条加法，并且<b>调用后必须复核</b>
 * （再解析一次 HOME 意图，解析到自己才算成）。复核不过就退回引导页——原有那条
 * 三段降级一点没动。
 */
public final class HomeSettingsLauncher {

    private static final String TAG = "HomeSettings";

    /** 跳转结果：起来了系统那个「默认桌面」页。 */
    public static final int OPENED_HOME_SETTINGS = 0;

    /** 跳转结果：退到 HOME chooser 起来了。 */
    public static final int OPENED_CHOOSER = 1;

    /** 跳转结果：两条都起不来，界面必须给文字指引。 */
    public static final int OPENED_NOTHING = 2;

    /**
     * HOME 意图匹配用的类别优先级。
     *
     * <p>取 {@code IntentFilter.MATCH_CATEGORY_EMPTY | MATCH_ADJUSTMENT_NORMAL}，
     * 与 AOSP {@code PreferredActivity} 里的 {@code SET_PREFERRED_APPLICATIONS} 用法一致
     * （见 {@code frameworks/base/services/core/java/com/android/server/pm/PreferredActivity.java}）。
     * 写常量名而不是字面量，是为了让「这是平台约定的组合」一眼看得出来；
     * 两个常量自 API 1 起就有，API 19 安全。
     */
    private static final int MATCH =
            IntentFilter.MATCH_CATEGORY_EMPTY + IntentFilter.MATCH_ADJUSTMENT_NORMAL;

    private HomeSettingsLauncher() {
    }

    /**
     * 判一次当前是不是默认桌面。
     *
     * @param context 任意 Context；null 时返回 {@link DefaultHomeState#unknown()}
     * @return 三态之一，永不为 null
     */
    public static DefaultHomeState resolve(Context context) {
        if (context == null) {
            return DefaultHomeState.unknown();
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return DefaultHomeState.unknown();
            }
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            String resolved = info == null || info.activityInfo == null
                    ? null : info.activityInfo.packageName;
            return DefaultHomeState.of(context.getPackageName(), resolved);
        } catch (RuntimeException e) {
            // 固件裁掉 HOME 解析 / 权限异常：查不到，不是「不是」
            AppLog.w(TAG, "resolve home failed: " + e.getClass().getSimpleName());
            return DefaultHomeState.unknown();
        }
    }

    /**
     * 打开系统的「默认桌面」设置，按三段降级。
     *
     * @param activity 宿主页；为 null 时直接返回 {@link #OPENED_NOTHING}
     * @return 取值见本类三个 {@code OPENED_*} 常量
     */
    public static int openHomeSettings(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return OPENED_NOTHING;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // API 21+ 有专页；低版本这个常量对应的方法不存在（不是「有但被裁」），不必试
            int result = startHomeSettingsPage(activity);
            if (result == OPENED_HOME_SETTINGS) {
                return result;
            }
        }
        return startHomeChooser(activity);
    }


    /**
     * 尝试把自己设成默认桌面。
     *
     * <p><b>没有平台签名时一步系统调用都不发</b>：直接返回
     * {@link DefaultHomeGrant#OUTCOME_NO_PRIVILEGE}，由界面走原有的引导页。
     *
     * <p><b>有签名也可能失败</b>：{@code addPreferredActivity} 返回 void，系统不告诉你
     * 成没成；别的桌面可能有 persistent preferred，或被 verifier 拦下。所以本方法的
     * 成功判据只有一个——<b>调用之后再解析一次 HOME 意图，解析到自己</b>。
     * 复核不过按 {@link DefaultHomeGrant#OUTCOME_REFUSED} 退回引导页。
     *
     * <p><b>不做减法</b>：见类注释「只做加法，不做减法」。
     *
     * @param context 任意 Context；null 时返回 {@link DefaultHomeGrant#OUTCOME_NO_PRIVILEGE}
     * @return {@link DefaultHomeGrant#OUTCOME_*}
     */
    public static int setAsDefaultHome(Context context) {
        if (context == null) {
            return DefaultHomeGrant.OUTCOME_NO_PRIVILEGE;
        }
        boolean hasPrivilege = hasDefaultHomePrivilege();
        if (!hasPrivilege) {
            // 没有钥匙就别伸手：一次都不试，界面直接走引导页
            return DefaultHomeGrant.OUTCOME_NO_PRIVILEGE;
        }
        boolean invoked = addPreferredHome(context);
        // 复核只认「解析到自己」这一条事实，不看调用有没有抛
        boolean resolvedSelf = resolve(context).isYes();
        return DefaultHomeGrant.outcomeOf(hasPrivilege, invoked, resolvedSelf);
    }

    /**
     * 问能力门：本应用有没有 {@code SET_PREFERRED_APPLICATIONS}。
     *
     * <p>判据只有 {@code IPlatformProbe} 一处；本类不自己查权限，
     * 否则会出现「探测页说没授权、这里却在用」的分叉。能力门拿不到时按「没有」处理。
     */
    private static boolean hasDefaultHomePrivilege() {
        try {
            return EffectiveGate.get().can(ICapabilityGate.FEATURE_DEFAULT_HOME);
        } catch (RuntimeException broken) {
            AppLog.w(TAG, "能力门不可用，按没有平台签名处理: " + broken.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 发那一次「把自己加成首选」的系统调用。
     *
     * <p>两条候选，按可用性挑：
     * <ol>
     *   <li>{@code replacePreferredActivity(IntentFilter, int, ComponentName[], ComponentName)}
     *       —— Android 8 起平台内部用它，是<b>隐藏方法</b>，只能反射。它要求「原有的候选集」
     *       参数，本类传一个<b>只含自己</b>的数组：语义是「在 HOME 意图上，把首选换成自己」。
     *       这个调用<b>不会</b>禁用任何别的桌面，也不清任何东西。</li>
     *   <li>它不在（老 ROM）时退 {@code addPreferredActivity(...)}——公开 API，
     *       从 API 1 起就有，API 15 起不推荐但仍是平台实现的一部分。</li>
     * </ol>
     * <p><b>参数对不上就放弃</b>：{@code NoSuchMethodException} / 反射调用抛错，
     * 一律返回 false，由调用方按 {@link DefaultHomeGrant#OUTCOME_UNSUPPORTED} 退回引导页。
     *
     * @return true 表示这一次调用真的发出去了且没有抛异常；<b>不代表设置生效</b>
     */
    private static boolean addPreferredHome(Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            ComponentName self = homeComponentOf(context);
            if (self == null) {
                return false;
            }
            IntentFilter filter = homeFilter();
            if (filter == null) {
                return false;
            }
            ComponentName[] candidates = {self};
            Method replace = findMethod(pm.getClass(), "replacePreferredActivity");
            if (replace != null) {
                replace.invoke(pm, filter, Integer.valueOf(MATCH), candidates, self);
                return true;
            }
            Method add = findMethod(pm.getClass(), "addPreferredActivity");
            if (add == null) {
                AppLog.w(TAG, "本机包管理器没有可用的首选设置入口");
                return false;
            }
            add.invoke(pm, filter, Integer.valueOf(MATCH), candidates, self);
            return true;
        } catch (Throwable broken) {
            // NoSuchMethodException（本机没有那个入口）/ InvocationTargetException
            // （里面可能是 SecurityException）/ 有的 ROM 直接抛 RuntimeException：
            // 一律按「这次没成」处理，绝不上抛。区分「没有」与「被拒」由调用方的复核决定，
            // 本方法只回答「这次调用发出去没有」。
            AppLog.w(TAG, "代设默认桌面失败: " + broken.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 找 {@code PackageManager} 上那个方法——用<b>参数类型逐条比对</b>，不信方法名。
     *
     * <p>为什么不用 {@code getMethod(name, 参数...) }：那个方法在参数对不上时抛
     * {@code NoSuchMethodException}，而我们要区分「根本没有」与「签名变了」。
     * 逐条比对还能顺带挡住「同名但参数完全不同」的厂商私自改写。
     */
    private static Method findMethod(Class<?> type, String name) {
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(name)) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 4
                    && IntentFilter.class.isAssignableFrom(params[0])
                    && (params[1] == int.class || params[1] == Integer.class)
                    && params[2].isArray()
                    && ComponentName.class.isAssignableFrom(params[2].getComponentType())
                    && ComponentName.class.isAssignableFrom(params[3])) {
                return method;
            }
        }
        return null;
    }

    /**
     * HOME 意图的过滤器（{@code ACTION_MAIN} + {@code CATEGORY_HOME} + {@code CATEGORY_DEFAULT}）。
     *
     * <p>{@code CATEGORY_DEFAULT} 必须带上：{@code resolveActivity} 与系统的首选设定
     * 都以它为准；漏了它，设进去的首选不会在解析时被采纳——表现为「调用没报错，
     * 但按 HOME 还是进原来的桌面」，是最难查的一种失败。
     */
    private static IntentFilter homeFilter() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_HOME);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        return filter;
    }

    /**
     * 本应用的 HOME 组件（{@code LauncherActivity}）——{@code AndroidManifest} 里
     * 唯一声明了 {@code MAIN + HOME + DEFAULT} 的那个 Activity。
     *
     * <p>命名以字符串登记而不是类字面量：本类在 data 层，不该 import ui / desktop 包
     * （与 {@code GlobalActionBridge.SERVICE_CLASS} 同一范式）。类名与清单一一对应。
     *
     * @return 组件；null 表示清单里没有这个类（装配错误，按失败处理）
     */
    private static ComponentName homeComponentOf(Context context) {
        try {
            return new ComponentName(context.getPackageName(), HOME_ACTIVITY);
        } catch (RuntimeException broken) {
            return null;
        }
    }

    /**
     * 本应用声明为 HOME 的那个 Activity 全限定类名。
     *
     * <p>与 {@code AndroidManifest.xml} 里 {@code .desktop.LauncherActivity} 的
     * {@code MAIN + HOME + DEFAULT} intent-filter 一一对应；改名必须两处一起改。
     */
    static final String HOME_ACTIVITY = "com.lykeke.launcher.desktop.LauncherActivity";

    /** 第一段：系统「默认桌面」设置页。 */
    private static int startHomeSettingsPage(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_HOME_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (intent.resolveActivity(activity.getPackageManager()) == null) {
                return OPENED_NOTHING;
            }
            activity.startActivity(intent);
            return OPENED_HOME_SETTINGS;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "home settings page unavailable: " + e.getClass().getSimpleName());
            return OPENED_NOTHING;
        }
    }

    /**
     * 第二段：带 {@code CATEGORY_HOME} 的 chooser。
     *
     * <p>{@code Intent.createChooser} 对 HOME 意图的用法是标准做法：它把「谁当桌面」摊给用户，
     * 选完之后系统把结果记成默认（用户在系统弹的那一栏里选「始终」）。
     * 这里<b>先确认本机至少有本应用自己一个候选</b>——连自己都解析不到说明这个固件
     * 根本不支持 HOME 意图切换，那就不要再起一个空 chooser。
     *
     * <p><b>内层意图不设 component</b>：设了就把候选收窄成自己一个，
     * chooser 会退化成一个「点一下直接进桌面」的假选择框，用户以为自己在选、其实没得选。
     */
    private static int startHomeChooser(Activity activity) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> candidates = activity.getPackageManager()
                    .queryIntentActivities(home, 0);
            if (candidates == null || candidates.isEmpty()) {
                return OPENED_NOTHING;
            }
            Intent chooser = Intent.createChooser(home, activity.getTitle());
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(chooser);
            return OPENED_CHOOSER;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "home chooser unavailable: " + e.getClass().getSimpleName());
            return OPENED_NOTHING;
        }
    }
}
