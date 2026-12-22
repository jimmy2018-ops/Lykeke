package com.lykeke.launcher.pip;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;

import com.lykeke.launcher.designer.EmbedTargetStore;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 *
 * <p><b>它做什么</b>：把桌面卡片那块矩形交给系统的公开接口
 * {@link ActivityOptions#setLaunchBounds(Rect)}，再把目标应用起成<b>自由窗口</b>，
 * 于是对方的窗口正好压在卡片上。用户看到的是真 App 在卡片里跑、能直接点。
 *
 * <p><b>为什么不走另外三条路</b>（逐条给理由，不是偏好）：
 * <ul>
 *   <li>{@code enterPictureInPictureMode}：API 24+，且要求 manifest 上写
 *       {@code supportsPictureInPicture}——manifest 是本项目零改动的红线文件；</li>
 *   <li>{@code ActivityView}：不在公开 SDK（{@code android.jar} 里条目数为 0），
 *       属私有 API；要把触摸注入进对方窗口还需 {@code INJECT_EVENTS}（signature 级权限，
 *       非原厂拿不到）；</li>
 *   <li>{@code VirtualDisplay} / {@code Presentation}：只镜像显示，输入进不去。</li>
 * </ul>
 *
 * {@code MIN_SDK = 26} 并与 {@code Build.VERSION.SDK_INT} 直接比——那正是
 * 「能力门 5（{@code FEATURE_APP_WIDGET}，语义就是『把别的 App 放进卡片』）
 * 零生产消费」的成因。现在判定收口到
 * {@code gate.can(ICapabilityGate.FEATURE_APP_WIDGET)}：门槛只有一处，
 * 门改了这里跟着变，不会再出现「门说不行、卡片照旧能点」。
 *
 * <p><b>API 26 的证据</b>{@code ActivityOptions.setLaunchBounds} 在
 * {@code android-34/android.jar} 里存在且 {@code @since 26}；低于 26 的车上这个方法
 * 不存在，调了直接 {@code NoSuchMethodError}，所以必须先把版本判死。
 * 这个 26 现在只写在能力门里（{@code MIN_API_26}），本类不再复述。
 */
public final class EmbedWindowController implements IEmbedWindowController {

    /** 自由窗口的系统特性名（{@code PackageManager.hasSystemFeature} 的公开常量值）。 */
    public static final String FEATURE_FREEFORM = "android.software.freeform_window_management";

    private final Context context;
    private final EmbedTargetStore targetStore;
    /** 能力门：本项目「能不能把别的 App 放进卡片」的唯一判据（门 5）。 */
    private final ICapabilityGate gate;

    /** 目标应用包名，构造时从落盘读一次；换应用后由 {@link #setTarget(String)} 更新。 */
    private String targetPackage;

    /**
     * @param context     任意 Context；内部只留应用上下文
     * @param targetStore 目标包名落盘；可为 null（此时读不到目标，只影响启动不影响判定）
     * @param gate        能力门；null 时按「能力门未注入」处理——一律判不能嵌，
     *                    与 {@code FeatureAccess.canOpen} 同一口径（宁可置灰也不误放行）
     */
    public EmbedWindowController(Context context, EmbedTargetStore targetStore,
                                 ICapabilityGate gate) {
        this.context = context == null ? null : context.getApplicationContext();
        this.targetStore = targetStore;
        this.targetPackage = targetStore == null ? "" : targetStore.packageName();
        this.gate = gate;
    }

    /**
     * 生产入口：目标包名从 domain 层的落盘读取，能力门取当前生效的那一扇。
     *
     * <p>用 {@code EffectiveGate.get()} 而不是 {@code CapabilityGate.getInstance()}：
     * 用户在车型设置里选了档，卡片的小窗判定必须跟着收窄，与工具箱磁贴置灰同一口径。
     *
     * @param context 任意 Context；为 null 时本控制器恒判为不能嵌
     */
    public static EmbedWindowController attach(Context context) {
        EmbedTargetStore store = context == null ? null
                : new EmbedTargetStore(com.lykeke.launcher.domain.SettingsStores.get(context));
        return new EmbedWindowController(context, store,
                com.lykeke.launcher.domain.EffectiveGate.get());
    }

    // ---------------- IEmbedWindowController ----------------

    /**
     * 能不能嵌：业务功能点 1003 放行<b>且</b>本车机开放了多窗口。
     *
     * {@code FeatureFlags.FEATURE_FLOAT_WINDOW}（1003「悬浮小窗承载第三方应用」）
     * 就是本类这件事的业务登记号，它映射到系统能力 5（{@code FEATURE_APP_WIDGET}）。
     * 直接问能力 5 会让 1003 变成一条「台账里写着、代码里没人问」的死登记；
     * 而经业务功能点转一道，台账仍然是唯一入口：将来某平台版本够但不给用，
     * 改映射即可，不必回来找本类。
     *
     * <p>两道缺一不可：业务功能点回答「这套公开接口在这个平台起可用吗」，
     * freeform 特性回答「这台车有没有真的开放多窗口」。只问前者会在一堆关掉多窗口的
     * 车型上放行，只问特性会在 API 19 上调不存在的 {@code setLaunchBounds}
     * （{@code NoSuchMethodError}）。
     */
    @Override
    public boolean canEmbed() {
        return canEmbed(gate != null
                        && FeatureAccess.canOpen(FeatureFlags.FEATURE_FLOAT_WINDOW, gate),
                freeformSupported());
    }

    @Override
    public String reasonOf() {
        return reasonOf(gate != null
                        && FeatureAccess.canOpen(FeatureFlags.FEATURE_FLOAT_WINDOW, gate),
                freeformSupported());
    }

    @Override
    public boolean launchInCard(Rect bounds) {
        if (!canEmbed() || context == null || bounds == null
                || bounds.width() <= 0 || bounds.height() <= 0) {
            return false;
        }
        Intent intent = launchIntentOf(targetPackage);
        if (intent == null) {
            return false;
        }
        Bundle options = LaunchOptions.inCard(bounds);
        if (options == null) {
            return false;
        }
        // FLAG_ACTIVITY_NEW_TASK 是必须的：从非 Activity 的 Context 起窗口要新建任务，
        // 否则系统会在我们自己的任务栈里叠一层，窗口边界被父任务改写。
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent, options);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 自由窗口那一档的启动参数，关进一个只在 API 26+ 才加载的独立类。
     *
     * {@code setLaunchBounds} 直接写在本类里，API 19 的 Dalvik 校验期就去解析它们，开机打印
     * {@code Could not find method android.app.ActivityOptions.makeBasic, referenced from
     * method ...EmbedWindowController.launchInCard}。那一行虽然是警告，但方法是
     * <b>API 21 / 24</b> 才有的——真被调到就是 {@code NoSuchMethodError}，
     * 而 {@code NoSuchMethodError} 是 {@code Error}，外层 {@code catch (RuntimeException)}
     * 接不住。关进嵌套类后 19 上这个类连装载都不会发生。
     *
     * <p><b>双重保险</b>：调用点已经先过 {@link #canEmbed()}（能力门 5 的门槛是 26），
     * 本类再判一次 {@code SDK_INT >= 26}——两层判据都指向同一件事，任一层失效都不会崩。
     */
    @android.annotation.TargetApi(android.os.Build.VERSION_CODES.O)
    private static final class LaunchOptions {

        private LaunchOptions() {
        }

        /**
         * 造一份「起在指定矩形里」的启动参数。
         *
         * @param bounds 卡片在屏幕上的矩形
         * @return 交给 {@code startActivity} 的 Bundle；低于 26 时返回 null
         */
        static Bundle inCard(Rect bounds) {
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) {
                return null;
            }
            ActivityOptions options = ActivityOptions.makeBasic();
            options.setLaunchBounds(new Rect(bounds));
            return options.toBundle();
        }
    }

    @Override
    public boolean launchFullScreen() {
        Intent intent = launchIntentOf(targetPackage);
        if (intent == null || context == null) {
            return false;
        }
        // FLAG_ACTIVITY_NEW_TASK：卡片宿主可能不是 Activity，且这里是「另开一个界面」，
        // 不该叠进桌面自己的任务栈（叠进去会让桌面被顶到后台，用户按返回回不来）。
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------------- 目标应用 ----------------

    /** 当前目标应用包名；没有配置时为空串。 */
    public String targetPackage() {
        return targetPackage;
    }

    /**
     * 换目标应用并立刻落盘（熄火即断电）。
     *
     * @param packageName 目标包名；空白表示清空
     */
    public void setTarget(String packageName) {
        targetPackage = packageName == null ? "" : packageName.trim();
        if (targetStore != null) {
            targetStore.commit(targetPackage);
        }
    }

    // ---------------- 纯函数判定（可 JVM 单测） ----------------

    /**
     * 能不能把别的 App 放进卡片：能力门放行<b>且</b>本车机开放了多窗口。
     *
     * <p><b>为什么门槛是 freeform 而不是系统画中画</b>：
     * 系统画中画（{@code enterPictureInPictureMode}）只能让<b>本应用自己的</b> Activity
     * 进小窗，无法让别的 App 进来；而且它需要在 {@code AndroidManifest.xml} 声明
     * {@code supportsPictureInPicture}，而 manifest 是本项目红线文件。
     * 所以唯一能「把别的 App 放进卡片」的公开接口是 {@code ActivityOptions.setLaunchBounds}。
     *
     * <p><b>这个门槛的代价（已实测，写在这里防后人踩）</b>：
     * {@code android.software.freeform_window_management} 只有桌面模式设备（如平板、
     * Chromebook）才会声明，<b>普通手机与绝大多数车机都不声明</b>——
     * API 35 的 Play Store 镜像实测为 {@code false}，尽管窗口管理器本身支持 freeform。
     * 因此本能力在多数车机上判定为「不能嵌」，这是<b>如实反映</b>而非功能缺失：
     * 不能嵌时卡片走 {@link #launchFullScreen()} 全屏打开目标应用，仍然可用。
     *
     * @param gateAllows        能力门 5（{@code FEATURE_APP_WIDGET}）是否放行
     * @param freeformSupported 系统是否报了 {@link #FEATURE_FREEFORM}
     * @return true 表示两个条件同时成立
     */
    public static boolean canEmbed(boolean gateAllows, boolean freeformSupported) {
        return gateAllows && freeformSupported;
    }

    /**
     * 不能嵌时的理由码（见 {@link IEmbedWindowController} 的三个常量）。
     *
     * @param gateAllows        能力门 5 是否放行
     * @param freeformSupported 系统是否报了自由窗口特性
     * @return 能嵌时返回空串；否则 {@link #REASON_LOW_SDK} 或 {@link #REASON_NO_FREEFORM}
     */
    public static String reasonOf(boolean gateAllows, boolean freeformSupported) {
        if (!gateAllows) {
            return REASON_LOW_SDK;
        }
        if (!freeformSupported) {
            return REASON_NO_FREEFORM;
        }
        return "";
    }

    // ---------------- 平台读取 ----------------

    /** 系统是否开放了自由窗口（多窗口）；包管理器异常一律按「没有」处理，不崩。 */
    private boolean freeformSupported() {
        if (context == null) {
            return false;
        }
        PackageManager pm = context.getPackageManager();
        if (pm == null) {
            return false;
        }
        try {
            return pm.hasSystemFeature(FEATURE_FREEFORM);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 目标应用的启动 Intent；包名空 / 未安装 / 没有启动入口时返回 null。 */
    private Intent launchIntentOf(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return null;
        }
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

    // ---------------- 卡片矩形换算 ----------------

    /**
     * 取卡片在<b>屏幕</b>上的矩形（自由窗口的 bounds 是屏幕坐标，不是父容器坐标）。
     *
     * <p>用 {@code getLocationOnScreen} 而不是 {@code getLeft/getTop}：
     * 卡片挂在卡片带、卡片带挂在模式页、模式页又要扣掉内边距，
     * 只有屏幕坐标与系统摆窗口用的是同一个坐标系。
     *
     * @param card 卡片视图；为 null 或未布局时返回空 Rect
     * @return 屏幕矩形（px），永不为 null
     */
    public static Rect screenRectOf(View card) {
        Rect rect = new Rect();
        if (card == null) {
            return rect;
        }
        int[] location = new int[2];
        card.getLocationOnScreen(location);
        rect.set(location[0], location[1],
                location[0] + card.getWidth(), location[1] + card.getHeight());
        return rect;
    }

    /**
     * 把卡片矩形夹进屏幕可用区，避免自由窗口被系统顶出屏幕。
     *
     * <p>算术本体在 {@link #clamp(int[], int, int)}：那里是纯 {@code int[]}，
     * JVM 单测能直验；{@link android.graphics.Rect} 只在真机上包一层壳。
     *
     * @param card 卡片矩形
     * @param screenWidth  屏幕宽（px）
     * @param screenHeight 屏幕高（px）
     * @return 夹好的新矩形；入参非法时原样返回
     */
    public static Rect clampToScreen(Rect card, int screenWidth, int screenHeight) {
        if (card == null) {
            return null;
        }
        int[] clamped = clamp(new int[]{card.left, card.top, card.right, card.bottom},
                screenWidth, screenHeight);
        return new Rect(clamped[0], clamped[1], clamped[2], clamped[3]);
    }

    /**
     * 夹矩形的纯算术（{@code [left, top, right, bottom]}）。
     *
     * <p>三条规则：宽高不超过屏幕、左/上边不小于 0、右/下边不出屏幕。
     * 宽高非正或屏幕尺寸非正时原样返回——那是调用方的错误输入，
     * 本方法不替它编一个矩形出来。
     *
     * @param rect         {@code [left, top, right, bottom]}
     * @param screenWidth  屏宽
     * @param screenHeight 屏高
     * @return 新的四元组，永不为 null
     */
    static int[] clamp(int[] rect, int screenWidth, int screenHeight) {
        if (rect == null || rect.length < 4) {
            return new int[]{0, 0, 0, 0};
        }
        int width = rect[2] - rect[0];
        int height = rect[3] - rect[1];
        if (width <= 0 || height <= 0 || screenWidth <= 0 || screenHeight <= 0) {
            return rect.clone();
        }
        int fitWidth = Math.min(width, screenWidth);
        int fitHeight = Math.min(height, screenHeight);
        int left = Math.max(0, Math.min(rect[0], screenWidth - fitWidth));
        int top = Math.max(0, Math.min(rect[1], screenHeight - fitHeight));
        return new int[]{left, top, left + fitWidth, top + fitHeight};
    }
}
