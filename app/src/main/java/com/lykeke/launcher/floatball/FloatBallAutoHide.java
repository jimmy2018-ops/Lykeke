package com.lykeke.launcher.floatball;

import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <hr>
 * <p><b>先说清楚做到了什么、没做到什么——这是本条最重要的一段</b>
 *
 * <p>派单要求「全屏应用（如导航）盖上来时自动显示，回到桌面时自动隐藏」。
 * <ul>
 *   <li>权限面：清单里 17 条 uses-permission 没有 {@code GET_TASKS} /
 *       {@code PACKAGE_USAGE_STATS}；{@code targetSdk 28} 下 {@code getRunningTasks}
 *       自 API 21 起只返回调用方自己的任务；系统的「应用使用统计」接口（Usage Stats）
 *       必须用户在系统设置里手动授予「使用情况访问权」。全工程代码零命中
 *       （连 {@code ActivityManager} 都没 import）。</li>
 *   <li>无障碍面：两个 {@code AccessibilityService} 的 XML 都是
 *       {@code canRetrieveWindowContent="false"}，{@code onAccessibilityEvent} 是空实现。
 *       要读前台包名就得新增授权 + 改能力面 + 写事件回调——同时踩派单两条禁令。</li>
 *   <li>既有机制：{@code DockOverlayForeground} / {@code ForegroundTracker} 数的都是
 *       <b>本应用自己</b>的 Activity 起停。它们能回答「我还在前台吗」，不能回答「盖住我的是谁」，
 *       也不区分「按 HOME 退到后台」与「被第三方盖住」——两者结果都是 false。</li>
 *   <li>启动历史（{@code RecentAppHistory}）只记「从桌面打开过」，没有任何「离开」事件；
 *       用户按 HOME / 方控 / 车机 Launcher / 语音离开都不经过它，最后一条会永久为真。</li>
 * </ul>
 * 所以<b>「只有全屏应用可见时才显示」这一条不做</b>，也不做一个看起来像做了的假实现。
 *
 * <p><b>那这条功能改成什么</b>：用唯一能拿到的零权限信号——「本应用自己还在不在前台」——
 * 做一条<b>语义诚实</b>的智能显隐：
 * <ul>
 *   <li><b>本应用在前台</b>（桌面 / 工具箱在最前）→ 球<b>收起</b>。桌面自己就有返回手势、
 *       返回钮与 Dock 主页键，球盖在桌面上纯属多余，还挡触摸；</li>
 *   <li><b>本应用退到后台</b> → 球<b>显示</b>。此时界面被<b>某个</b>别的东西占着
 *       （可能是导航，也可能是设置页），用户最需要一个「一键回桌面」的出口。</li>
 * </ul>
 * 这正好是 {@code DockOverlayState#canShow()}（{@code enabled && !selfForeground}）那条
 * 已经在本工程跑了几十轮的既有范式，不新开第二条判断通道。
 *
 * <p><b>诚实的边界</b>：本方案<b>无法区分</b>「导航全屏盖着桌面」与「用户进了系统设置」，
 * 两种情况都会显示球。这不是实现偷懒，是零权限下拿不到更多信息；
 * 界面上因此把这档开关写作「只在离开桌面时显示」，不写「只在全屏应用时显示」。
 *
 * <hr>
 * <p><b>隐藏时为什么不吃触摸</b>：球是 {@code WindowManager} 窗口，根布局
 * {@code clickable=true}。只把 alpha 调 0 或 {@code setVisibility(GONE)} 会留下一个
 * 仍然接触摸的窗口（{@code View.GONE} 的子视图不绘不等于窗口不吃触摸）。
 * 因此隐藏必须同时做两件事：<b>加 {@code FLAG_NOT_TOUCHABLE}</b> 并
 * {@code updateViewLayout} 让标志位生效。这条写在 {@link #touchableWhen(boolean)} 里，
 * 单测直接验。
 */
public final class FloatBallAutoHide {

    /** 落盘 key：智能显隐开关。 */
    public static final String KEY_SMART_HIDE = "float_ball_smart_hide";

    /**
     * 默认关。
     *
     * <p>理由：这一档会改变「球什么时候出现」这件用户已经习惯了的事。
     * 一个默认就改变既有行为的开关，会让升级后的第一反应变成「我的球不见了」。
     * 默认关 + 设置页一句人话说明，比默认开更尊重既有用户。
     */
    public static final boolean DEFAULT_SMART_HIDE = false;

    /** 淡入淡出时长（毫秒）：足够看出「渐显」而不是「硬闪」，又不至于让球慢半拍。 */
    public static final long FADE_MS = 160L;

    /** 显示态的不透明度。 */
    public static final float ALPHA_SHOWN = 1f;

    /** 隐藏态的不透明度：与窗口一起降到 0，配合 NOT_TOUCHABLE 才真正不吃触摸。 */
    public static final float ALPHA_HIDDEN = 0f;

    /**
     *
     * <p><b>这张表是本轮「是不是全屏」唯一能真判的那一格</b>：探测器只给包名，
     * 给不出窗口尺寸 / 沉浸标志，所以「任意应用是不是全屏」做不到；
     * 但「前台是不是系统设置这类确定不是全屏的页面」是可以查表的——那不是猜。
     *
     * <p>只收各家车机与 AOSP 上稳定的系统设置 / 系统 UI 包名。
     * <b>宁缺毋滥</b>：拿不准的包名一律不收（漏收的后果只是多显示一个球，
     * 多收的后果是把用户的导航应用藏掉球的入口，后者严重得多）。
     */
    private static final String[] NON_FULLSCREEN_PACKAGES = {
            "com.android.settings",
            "com.android.systemui",
            "com.android.car.settings",
            "com.android.car.settings.lite",
            "com.geely.settings",
            "com.ecarx.settings",
    };

    private FloatBallAutoHide() {
    }

    /**
     * 球的可见性判定——本类<b>唯一</b>的业务规则。
     *
     * @param userEnabled  用户是否开着球（{@code float_ball_enabled}）
     * @param smartHide    用户是否开着智能显隐
     * @param selfForeground 本应用此刻是否有 Activity 在前台
     * @return true 表示球该显示
     */
    public static boolean shouldShow(boolean userEnabled, boolean smartHide, boolean selfForeground) {
        if (!userEnabled) {
            return false;                 // 用户关掉就是关掉，智能显隐不能把球重新变出来
        }
        if (!smartHide) {
            return true;                  // 老口径：开着就一直显示
        }
        return !selfForeground;           // 只有离开桌面时才显示（理由见类注释）
    }

    /**
     *
     * <hr>
     * <p><b>先说清楚判得出来什么、判不出来什么——这是本条最重要的一段</b>
     *
     * <p>派单要求「前台是全屏应用（导航、视频）时显示，前台是设置这类非全屏页面时不显示」。
     * 但 {@code UsageStatsManager} 与 {@code getRunningTasks} <b>只给包名</b>，
     * <b>不给「那个应用是不是全屏」</b>：{@code RunningTaskInfo} 里没有尺寸字段
     * （只有 {@code topActivity} / {@code baseActivity}），
     * {@code WindowManager} 也读不到前台窗口的属性。
     * <b>所以「是不是全屏」本轮判不出来，也不假装判出来了。</b>
     *
     * <p><b>能做到的最近似行为，只有一条，而且是可证的</b>：系统设置这类页面
     * <b>有确定的包名</b>（{@link #NON_FULLSCREEN_PACKAGES}）。包名是探测器真正给得出的东西，
     * 于是「前台是系统设置」这一档可以<b>真判</b>——那不是猜，是查表。
     * 除此之外的第三方应用一律按「可能是全屏」处理（显示球）。
     *
     * <p>四档结论：
     * <ul>
     *   <li>本应用在前台 → <b>收起</b>（桌面自己有返回手段）；</li>
     *   <li>判出前台是设置类页面 → <b>收起</b>（它不是全屏应用，球盖上去只是挡触摸）；</li>
     *   <li>判出前台是别的第三方应用 → <b>显示</b>（宁可多给一个出口）；</li>
     *   <li>判不出来（API 21 空档 / 没授权 / 这次查询失败）→ <b>显示</b>，
     *       也不因为判不出而让球永久消失。</li>
     * </ul>
     *
     * <p><b>诚实的边界</b>：导航与视频应用只要不是已知的设置类包名，都会走第三档——
     * 它们显示了球，<b>但那是因为「判不出全屏」而一律显示，不是因为认出了它们全屏</b>。
     * 用户若看到球出现在某个不该出现的页面上，只能说本机不支持更细的判定，
     * 不能指望一份能「识别全屏」的实现——它不存在。
     *
     * @param userEnabled    用户是否开着球
     * @param smartHide      用户是否开着智能显隐
     * @param selfForeground 本应用此刻是否有 Activity 在前台
     * @return true 表示球该显示
     */
    public static boolean shouldShowOnForeground(boolean userEnabled, boolean smartHide,
                                                 boolean selfForeground, ForegroundApp probe) {
        if (!userEnabled) {
            return false;                 // 用户关掉就是关掉，什么都不许把它变出来
        }
        if (!smartHide) {
            // 智能显隐关着时走老口径「一直在」：这一档不许被全屏判定改写，
            // 否则用户关掉开关反而多出一种「球不见了」的情形
            return true;
        }
        if (selfForeground) {
            return false;                 // 自家在前台：桌面自己有返回手段
        }
        if (probe == null || !probe.isKnown()) {
            return true;
        }
        return !isNonFullscreenPage(probe.packageName());
    }

    /**
     * 这个包名是不是「已知的非全屏页面」。
     *
     * <p>只认确定的事实：系统设置与系统 UI 的包名在各家车机上都落在这几个之内。
     * 别的一律返回 false（＝按可能是全屏处理），<b>不做任何启发式猜测</b>——
     * 靠「包名里带 settings 字样」去猜，会把 `com.android.settings` 之外的
     * 导航应用的某个 `SettingsActivity` 也误藏掉。
     *
     * @param packageName 探测器给的包名；null / 空白返回 false
     * @return true 表示确定不是全屏应用
     */
    public static boolean isNonFullscreenPage(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return false;
        }
        String pkg = packageName.trim();
        for (String known : NON_FULLSCREEN_PACKAGES) {
            if (known.equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 显示态该不该接受触摸。
     *
     * <p>与 {@link #shouldShow} 是同一件事的两面：不该显示就绝不吃触摸。
     * 分开成方法是为了让窗口参数那边有一句话可调用，而不是到处写
     * {@code if (shown) flags &= ~NOT_TOUCHABLE;}。
     *
     * @param shown 是否处于显示态
     * @return true 表示窗口可接触摸
     */
    public static boolean touchableWhen(boolean shown) {
        return shown;
    }

    /**
     * 淡入淡出是否该播。
     *
     * <p>系统的「动画时长缩放 = 0」（用户在开发者选项里关掉动画，或某些车机固件直接锁 0）
     * 时必须直接落终态——那不是「变快」，是「别动」。判据由调用方从
     * {@code MotionGate} 取（本类不 import motion 层，保持纯逻辑）。
     *
     * @param canAnimate {@code MotionGate.canAnimate()} 的结果
     * @return true 表示该播过渡
     */
    public static boolean shouldAnimate(boolean canAnimate) {
        return canAnimate;
    }

    /**
     * 切形态时窗口属性要改哪几项。
     *
     * <p>把「要加还是撤 NOT_TOUCHABLE」算成返回布尔，是为了让窗口那一侧只写一次
     * {@code if (change.touchable) flags &= ~FLAG; else flags |= FLAG;}——
     * 两处各写一遍判断迟早有一处写反，表现为「球藏起来了但点桌面没反应」。
     *
     * @param shown 目标是否显示
     * @return 目标窗口属性
     */
    public static WindowState windowStateOf(boolean shown) {
        return new WindowState(shown, touchableWhen(shown));
    }

    /** 目标窗口属性（不可变值对象）。 */
    public static final class WindowState {

        /** 是否显示（不透明度用）。 */
        public final boolean shown;

        /** 是否接触摸（决定 {@code FLAG_NOT_TOUCHABLE} 的去留）。 */
        public final boolean touchable;

        WindowState(boolean shown, boolean touchable) {
            this.shown = shown;
            this.touchable = touchable;
        }

        /** 该显示时的目标 alpha。 */
        public float targetAlpha() {
            return shown ? ALPHA_SHOWN : ALPHA_HIDDEN;
        }
    }

    /**
     * 开关的读写契约；抽接口是为了让「翻转 / 落盘往返」能在 JVM 单测里验完。
     */
    public interface Store {

        /** 智能显隐是否打开。 */
        boolean isSmartHide();

        /**
         * 写智能显隐开关并同步落盘。
         *
         * @param on 目标状态
         * @return 是否写入成功
         */
        boolean setSmartHide(boolean on);
    }

    /**
     * 落盘实现。
     *
     * @param storage 存储出口；null 时读返回默认值、写恒失败
     * @return 永不为 null
     */
    public static Store real(final ISettingsStore storage) {
        return new Store() {
            @Override
            public boolean isSmartHide() {
                return storage != null && storage.getBoolean(KEY_SMART_HIDE, DEFAULT_SMART_HIDE);
            }

            @Override
            public boolean setSmartHide(boolean on) {
                return storage != null && storage.putBoolean(KEY_SMART_HIDE, on);
            }
        };
    }
}
