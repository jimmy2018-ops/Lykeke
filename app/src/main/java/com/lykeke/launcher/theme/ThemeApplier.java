package com.lykeke.launcher.theme;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 主题色应用器（domain 层）。
 *
 * <p>把「当前该用哪套色」收敛成一次纯计算：<b>日夜档 + 色板索引两个维度</b>。
 * 日间取 {@link ThemeColors#dayColors()}（浅底深字），夜间取
 * {@link ThemeColors#nightColors()}（深底浅字）；日夜档由 daynight 模块经
 * {@link #onDayNightChanged(int)} 通知，未收到通知前按日间处理，避免启动瞬间一片黑。
 *
 * <b>强调色</b>（见 {@link ThemePalette#apply}），背景 / 卡片底 / 主次文字一律不动——
 * 那是可读性的地基，换掉会把正文推到读不清。日间与夜间各用同一支色板的
 * 深浅两个版本，因此「我选了翡翠」这件事在日夜两档下都成立。
 *
 * <p><b>重算去重</b>：{@link #apply()} 每次都重算，但只有整套色真的变了才回调
 * {@link Listener#onThemeChanged(ThemeColors)}——日夜到点重复通知、色板没换的
 * 重设都不会白刷界面。
 *
 * <p><b>不落盘</b>：色板索引的持久化在 {@link ThemePaletteStore}，本类只收一个整数。
 * 应用器自己碰存储会让单测必须造一个 {@code SharedPreferences}。
 *
 * <p><b>分层</b>：本类不 import 任何 {@code android.view} / {@code android.widget} /
 * {@code android.os.Build} / {@code android.content.Context} 类型，可在 JVM 单测里直接跑。
 * 分档只问 {@link ICapabilityGate}，不判 SDK_INT。
 *
 * <p><b>能力门</b>：主题色属 {@link ICapabilityGate#FEATURE_BASE}，API 19 起全档通用；
 * 能力门缺失时 {@link #supported()} 为 false，取色照常（界面保留），不抛异常。
 *
 * <p>回调同步派发在调用线程：生产调用方（Activity / daynight 控制器）都在主线程，
 * 界面可直接改视图。
 */
public final class ThemeApplier implements IThemeApplier {

    private static volatile ThemeApplier instance;

    /** 基础能力是否可用，构造时算一次。 */
    private final boolean supported;

    /** 主题色变化回调；界面注册后立刻收到一次当前色。 */
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /** 当前日夜档；未收到通知前按日间处理。 */
    private volatile int dayNightMode = DayNightHelper.MODE_DAY;

    private volatile int paletteIndex = ThemePalette.DEFAULT_INDEX;

    /**
     *
     * <p><b>为什么单独一个字段而不是塞进色板索引</b>：色板索引是「十支挑一支」的枚举，
     * 自定义色是连续空间里的一个点。把后者编码进前者只能靠「超过 9 就当自定义」这种
     * 约定，读的人无从判断，配置被手改坏时也没有兜底。两个维度分开存：
     * 索引管预设，这个字段管覆盖，优先级写在 {@link #apply()} 一处。
     */
    private volatile int customAccent = 0;

    /** 当前生效色；构造时算一次，永不为 null。 */
    private ThemeColors colors;

    /**
     * @param gate 能力门，为 null 视为不可用
     */
    public ThemeApplier(ICapabilityGate gate) {
        this.supported = gate != null && gate.can(ICapabilityGate.FEATURE_BASE);
        apply();
    }

    /** 进程内单例：桌面取色只有一个来源，界面之间不会各拿一份不一致的状态。 */
    public static ThemeApplier getInstance() {
        if (instance == null) {
            synchronized (ThemeApplier.class) {
                if (instance == null) {
                    instance = new ThemeApplier(CapabilityGate.getInstance());
                }
            }
        }
        return instance;
    }

    // ---------------- IThemeApplier ----------------

    @Override
    public synchronized void apply() {
        boolean night = DayNightHelper.isNightMode(dayNightMode);
        ThemeColors next = ThemePalette.apply(
                night ? ThemeColors.nightColors() : ThemeColors.dayColors(), paletteIndex, night);
        next = withCustomAccent(next);
        boolean changed = !next.equals(colors);
        colors = next;
        if (changed) {
            notifyChanged(next);
        }
    }

    @Override
    public synchronized ThemeColors currentColors() {
        return colors;
    }

    @Override
    public synchronized void onDayNightChanged(int mode) {
        int resolved = DayNightHelper.resolveMode(mode);
        if (resolved == dayNightMode) {
            return;
        }
        dayNightMode = resolved;
        apply();
    }

    /** 本模块在当前车机上是否可用（能力门判定，构造时算一次）。 */
    public boolean supported() {
        return supported;
    }


    /** 当前色板索引；恒在 0 ~ {@link ThemePalette#size()}-1。 */
    @Override
    public int paletteIndex() {
        return paletteIndex;
    }

    /**
     * 换一支色板并立刻重算。
     *
     * <p>越界索引按默认档处理（不抛异常）；本来就是这一档时整条重算链一次都不走，
     * 因此方向键按住连按同一档不会白刷整屏。
     *
     * @param index 色板索引
     * @return true 表示这一套色确实变了（调用方据此决定要不要写盘）
     */
    public synchronized boolean setPalette(int index) {
        int next = ThemePalette.normalize(index);
        if (next == paletteIndex) {
            return false;
        }
        paletteIndex = next;
        ThemeColors before = colors;
        apply();
        return colors == null || !colors.equals(before);
    }

    /**
     * 启动时把落盘索引灌进来（不参与去重判定的「换色」语义）。
     *
     * <p>与 {@link #setPalette(int)} 分开：启动装配时界面还没注册监听，
     * 这时不需要「值有没有变」的语义，只要把状态定下来并算一次色。
     *
     * @param index 落盘索引
     */
    public synchronized void restorePalette(int index) {
        paletteIndex = ThemePalette.normalize(index);
        apply();
    }


    /**
     * 用户自己取的那支强调色。
     *
     * @return ARGB；{@code 0} 表示没自定义，当前用的是色板那支
     */
    public int customAccent() {
        return customAccent;
    }

    /**
     *
     * <p><b>只换强调色与主色两个口子</b>：底色、卡片底、主次文字是可读性的地基，
     * 参与对比度闸门的核心配对全靠它们；强调色是可安全替换的那一层
     * （与 {@link ThemePalette#apply} 同一条理由）。
     *
     * <p><b>传 0 表示取消自定义</b>：回到当前色板那一支，配置层面也清干净，
     * 用户不会遇到「点过自定义又改回预设，结果颜色还是旧的」。
     *
     * <p><b>本方法不落盘</b>：取色弹层拖动时每次变化都会调它，一拖几十次；
     * 每次都 {@code commit()} 会在闪存上磨出一串写。持久化由调用方在「确定」时做一次。
     *
     * @param argb 自定义强调色；{@code 0} 表示取消
     * @return true 表示这一套色确实变了（调用方据此决定要不要重绘）
     */
    public synchronized boolean applyCustomColor(int argb) {
        int next = argb == 0 ? 0 : (argb | 0xFF000000);
        if (next == customAccent) {
            return false;
        }
        customAccent = next;
        ThemeColors before = colors;
        apply();
        return colors == null || !colors.equals(before);
    }

    /**
     * 在色板算出来的那套色上压一支自定义强调色。
     *
     * <p><b>为什么 customAccent 优先于色板</b>：用户点过「自定义」之后，
     * 色板索引只是他最后一次点的预设，不该盖掉他亲手调的那支。取消自定义
     * （{@link #setCustomAccent(int)} 传 0）就自动回到色板。
     *
     * @param base 色板算出来的那套；为 null 时原样返回
     * @return 换了强调色的新一套，或原样
     */
    private ThemeColors withCustomAccent(ThemeColors base) {
        int accent = customAccent;
        if (base == null || accent == 0) {
            return base;
        }
        return new ThemeColors(accent, base.background(), base.surface(),
                accent, base.textPrimary(), base.textSecondary());
    }

    /**
     * 当前是不是夜间档。
     *
     * 色板一换，当前那套色就不再等于任何一个常量，用相等判断会一律判成日间档——
     * 用户在夜里选了个暮紫，全站页面立刻跳到浅色底。档位的真相只有一个：
     * 应用器里记着的那个 {@code dayNightMode}。
     *
     * @return true 表示夜间档
     */
    @Override
    public boolean isNight() {
        return DayNightHelper.isNightMode(dayNightMode);
    }

    /** 当前日夜档的原始值（{@code DayNightHelper.MODE_DAY} / {@code MODE_NIGHT}）。 */
    public int dayNightMode() {
        return dayNightMode;
    }

    // ---------------- 监听 ----------------

    /**
     * 注册界面回调；新注册者立刻拿到当前色（与 daynight 模块「新注册者立刻拿到当前值」一致）。
     *
     * @param l 界面回调，可为 null；重复注册同一实例不会重复回调
     */
    @Override
    public synchronized void addListener(Listener l) {
        if (l == null || listeners.contains(l)) {
            return;
        }
        listeners.add(l);
        l.onThemeChanged(colors);
    }

    /** 摘掉界面回调；页面销毁时必须调，否则回调会指向已释放的视图。 */
    @Override
    public synchronized void removeListener(Listener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    private void notifyChanged(ThemeColors next) {
        for (Listener l : listeners) {
            l.onThemeChanged(next);
        }
    }
}
