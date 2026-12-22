package com.lykeke.launcher.keys;

import android.content.Context;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformProbes;

import java.util.ArrayList;
import java.util.List;

/**
 * 方控动作目录（业务领域层，零 View 依赖）。
 *
 * <p><b>为什么要有这个类</b>：{@link ICustomKeyManager} 里 {@code 0..10} 十一个动作号
 * 是<b>契约</b>（8 号已退役，故实际十一个号里只有十个活动作），
 * 但「界面上能选哪些」是另一件事——它取决于<b>本机这一刻真能不能执行</b>。
 * 设置页若把执行不了的动作列出来，用户点了就是「没反应」——这正是被明令禁止的假可用。
 *
 * {@code private static final boolean[] WIRED}，把「哪个动作能执行」写死在编译期，
 * 而且驾驶模式那一条与事实相反（它只写本机设置，不碰任何厂商接口）。
 * 现在改为：<b>有外部前置条件的动作，一律问 {@link IPlatformProbe}</b>
 * （启动时算一次并缓存，与 {@code CapabilityGate} 同一范式）；没有外部条件的四个动作
 * 恒可用。本类不再持有任何「能不能用」的常量。
 *
 * <p>所以本类做三件事，且只做这三件：
 * <ol>
 *   <li>动作 ID → 文案资源（<b>不硬编码中文</b>，全部来自 {@code strings.xml}）；</li>
 *   <li>动作 ID → 现在能不能真执行（<b>由探测结果裁决</b>，问不出就置灰）；</li>
 *   <li>动作 ID → 不可执行时的<b>具体原因</b>文案资源。</li>
 * </ol>
 *
 * <p><b>不 import 任何 View / 不读存储 / 不落盘</b>，所以可在 JVM 单测里注入假
 * {@link IPlatformProbe} 直验任意组合。动作常量区一个字都不改（那是项目经理维护的契约）。
 */
public final class KeyActionCatalog {

    /** 「这个动作号没有文案」的占位值，与资源 id 不可能相撞（0 不是合法资源 id）。 */
    private static final int NO_LABEL = 0;

    /** 空位 / 越界时回落到的通用文案，避免界面里露出一个裸动作号。 */
    private static final int FALLBACK_LABEL_RES = R.string.key_map_action_unknown;

    /**
     * 动作 ID → 文案资源，<b>下标即动作号</b>（与契约常量一一对应）。
     *
     * <p>顺序必须与 {@link ICustomKeyManager} 的常量顺序一致；{@link #labelResOf(int)}
     * 靠下标取值，插错一个位置会让所有动作名整体错位。
     *
     * 数组必须<b>原地留空</b>而不是整体前移——前移一格会让 9 落到下标 8，
     * 于是所有配成 9（导航投屏）的键都会显示成别的名字。空位放 {@link #NO_LABEL}，
     * 由 {@link #labelResOf(int)} 统一兜成通用文案，页面不会露出数字。
     */
    private static final int[] LABEL_RES = {
            R.string.key_map_action_none,
            R.string.key_map_action_mute,
            R.string.key_map_action_next,
            R.string.key_map_action_prev,
            R.string.key_map_action_camera360,
            R.string.key_map_action_home,
            R.string.key_map_action_voice,
            R.string.key_map_action_drive_mode,
            NO_LABEL,                                   // 8：已退役（原「熄屏」），编号烧掉
            R.string.key_map_action_navi_cast,
            R.string.key_map_action_floatball_menu,     // 10：开 / 关悬浮球菜单（早期迭代）
    };

    /** 动作号是否为退役编号（编号烧掉、语义永久失效，没有文案也不需要文案）。 */
    static boolean isRetiredAction(int actionId) {
        for (int retired : ICustomKeyManager.RETIRED_ACTIONS) {
            if (actionId == retired) {
                return true;
            }
        }
        return false;
    }

    /**
     * 动作 ID → 不可用原因的资源，下标即动作号。
     *
     * <p>只有「有外部前置条件」的动作需要理由（0 表示「本动作没有外部条件，恒可用」）。
     * 文案全部在 {@code strings.xml}，且每句都写明<b>查了什么</b>——
     *
     * <p>下标 8 同样空着：退役动作既不在可选清单里、也不在置灰清单里，
     * 它根本不是一个动作了，自然没有「为什么不可用」。
     */
    private static final int[] UNAVAILABLE_REASON_RES = {
            0,                                          // ACTION_NONE，恒可用
            0,                                          // ACTION_MUTE，恒可用
            0,                                          // ACTION_NEXT_TRACK，恒可用
            0,                                          // ACTION_PREV_TRACK，恒可用
            R.string.key_map_reason_camera360,          // 探测：环视包 / 拉起广播
            0,                                          // ACTION_HOME，恒可用
            R.string.key_map_reason_voice,              // 探测：ACTION_VOICE_COMMAND 接收方
            R.string.key_map_reason_drive_mode,         // 探测：本机设置存储
            0,                                          // 8：已退役（原「熄屏」），编号烧掉
            R.string.key_map_reason_navi_cast_none,     // 探测：投屏出口等级
            0,                                          // 10 悬浮球菜单：只调本应用自己的服务，恒可用
    };

    private KeyActionCatalog() {
    }

    /** 目录覆盖的动作个数（{@code ACTION_NONE} 到 {@code ACTION_MAX}，含两端）。 */
    public static int size() {
        return ICustomKeyManager.ACTION_MAX + 1;
    }

    /**
     * 动作 ID → 文案资源 id。
     *
     * <p>三种情况都回落到 {@link #FALLBACK_LABEL_RES}，<b>永不返回 0</b>：
     * 下标越界、落在退役空位上、拿到空资源。因此调用方不需要再写一层「没有文案怎么办」。
     *
     * @param actionId 动作 ID
     * @return 一定可用的资源 id
     */
    public static int labelResOf(int actionId) {
        if (actionId < 0 || actionId >= LABEL_RES.length) {
            return FALLBACK_LABEL_RES;
        }
        int resId = LABEL_RES[actionId];
        return resId == NO_LABEL ? FALLBACK_LABEL_RES : resId;
    }

    /**
     * 文案表在指定下标上的<b>原始</b>值（不兜底、不回落）；越界返回 -1。
     *
     * <p>只给单测用：它要能验证「数组没有整体前移」，也就是验证下标与动作号严格对齐——
     * 那件事看 {@link #labelResOf} 是看不出来的（它对空位也返回一个可用资源）。
     *
     * @param actionId 动作 ID
     * @return 该下标的原始资源 id；空位为 0；越界为 -1
     */
    static int rawLabelResAt(int actionId) {
        if (actionId < 0 || actionId >= LABEL_RES.length) {
            return -1;
        }
        return LABEL_RES[actionId];
    }

    /** 文案表长度 = 动作号上界 + 1，供单测断言数组没有被压短。 */
    static int labelTableLength() {
        return LABEL_RES.length;
    }

    /**
     * 该动作此刻能不能真的执行——<b>唯一判据是探测结果</b>。
     *
     * <p>五个无外部条件的动作恒 {@code true}；其余四个一律问 {@code probe}，
     * probe 为 null（未注入 / 探测失败）时返回 {@code false}：宁可置灰也不误放行。
     *
     * {@code FloatBallService}，不存在「这台车机没有」这种外部前置条件。球被用户关掉时
     * 那一下是<b>安全的空操作</b>（不抛、不崩、不偷偷把球打开），
     * 与 {@link ICustomKeyManager#ACTION_HOME} 在没有 HOME 应用时静默失败同一处置。
     * 若把它挂上探测，用户一关球这个动作就会从可选清单里消失——
     * 那正好是「想配它的时候配不了」，比空操作更糟。
     *
     * <p><b>退役编号一律 {@code false}</b>，且它既不进可选清单也不进置灰清单
     * （见 {@link #unavailable}）——它已经不是动作了，没有「为什么不可用」可讲。
     *
     * @param actionId 动作 ID
     * @param probe    平台探测结果；null 表示本机情况未知
     * @return 越界与退役号一律 {@code false}
     */
    public static boolean isAvailable(int actionId, IPlatformProbe probe) {
        if (actionId < 0 || actionId >= LABEL_RES.length || isRetiredAction(actionId)) {
            return false;
        }
        if (needsProbe(actionId)) {
            return probe != null && probeSaysAvailable(actionId, probe);
        }
        return true;
    }

    /** 该动作是否需要外部条件（即是否需要探测）。 */
    static boolean needsProbe(int actionId) {
        return actionId >= 0 && actionId < UNAVAILABLE_REASON_RES.length
                && UNAVAILABLE_REASON_RES[actionId] != 0;
    }

    /**
     * 把动作号翻成一次探测调用。
     *
     * <p>写成 switch 而不是四张并行的表：四张表要同步维护，漏改一处就是「清单列了但点不动」。
     * 四个分支之间没有嵌套，圈复杂度 5（switch 按一个算），离门槛还有一半。
     */
    private static boolean probeSaysAvailable(int actionId, IPlatformProbe probe) {
        switch (actionId) {
            case ICustomKeyManager.ACTION_TOGGLE_360:
                return probe.canToggle360Camera();
            case ICustomKeyManager.ACTION_VOICE:
                return probe.canVoiceCommand();
            case ICustomKeyManager.ACTION_DRIVE_MODE:
                return probe.canDriveMode();
            case ICustomKeyManager.ACTION_NAVI_CAST:
                return probe.naviCastOutlet() == IPlatformProbe.NAVI_CAST_SWITCHABLE;
            default:
                // 走到这里说明 needsProbe 与 probeSaysAvailable 两张表对不上，按不可用处理
                return false;
        }
    }

    /**
     * 不可用原因的资源 id，供设置页在置灰行上写一句人话。
     *
     * @param actionId 动作 ID
     * @return 资源 id；该动作恒可用、已退役或越界时返回 {@code 0}
     */
    public static int unavailableReasonResOf(int actionId) {
        if (actionId < 0 || actionId >= UNAVAILABLE_REASON_RES.length) {
            return 0;
        }
        return UNAVAILABLE_REASON_RES[actionId];
    }

    /**
     * 设置页可选的动作清单（升序，含 {@code ACTION_NONE}）。
     *
     * <p>只有「此刻真能执行」的动作才进清单——判据只有 {@link #isAvailable(int, IPlatformProbe)}
     * 一处，页面不另判一遍（两处各判一次迟早对不上）。
     *
     * @param probe 启动时算好的平台探测结果；null 时只留下五个无外部条件的动作
     * @return 可选动作 ID，永不为 null
     */
    public static List<Integer> configurable(IPlatformProbe probe) {
        List<Integer> options = new ArrayList<Integer>();
        for (int actionId = ICustomKeyManager.ACTION_NONE;
             actionId <= ICustomKeyManager.ACTION_MAX; actionId++) {
            if (isAvailable(actionId, probe)) {
                options.add(Integer.valueOf(actionId));
            }
        }
        return options;
    }

    /**
     * 因探测不通过而不进清单的动作，升序。
     *
     * <p>「不列进可选清单」不等于「不显示」：这些动作要以<b>置灰 + 原因</b>的形式可见，
     * 否则用户只会觉得功能缺了一块。本方法返回的清单恒等于「需要探测但探测不通过」，
     * 不另存一份硬编码列表。
     *
     * 而是「这个功能不存在了」。置灰区是给「本该能用、这台机器不行」的动作摆理由的地方，
     * 把一个已经删掉的功能摆在上面，用户只会一直在等它变可用。
     *
     * @param probe 启动时算好的平台探测结果
     * @return 不可用的动作 ID，升序，永不为 null
     */
    public static List<Integer> unavailable(IPlatformProbe probe) {
        List<Integer> ids = new ArrayList<Integer>();
        for (int actionId = ICustomKeyManager.ACTION_NONE;
             actionId <= ICustomKeyManager.ACTION_MAX; actionId++) {
            if (needsProbe(actionId) && !isAvailable(actionId, probe)) {
                ids.add(Integer.valueOf(actionId));
            }
        }
        return ids;
    }

    /**
     * 生产入口：取<b>启动时算好并缓存</b>的那份探测结果（不重新探测）。
     *
     * <p>为什么不在这里现探测：探测要查 {@code PackageManager} 与系统服务，属启动期动作，
     * 由 {@code LauncherApp} 在首屏前算一次注入能力门，之后全进程只读缓存。
     * 设置页每次打开都重探一遍只会拖慢打开速度——这正是派单明令禁止的那件事。
     *
     * @param context 任意 Context；null 时得到「五个动作全不可用」的探测
     */
    public static List<Integer> configurableFromCache(Context context) {
        return configurable(PlatformProbes.create(context));
    }
}
