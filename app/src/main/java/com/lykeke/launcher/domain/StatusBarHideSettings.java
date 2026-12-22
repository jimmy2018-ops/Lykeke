package com.lykeke.launcher.domain;

/**
 * {@link ISettingsStore}）。
 *
 * <hr>
 * <p><b>与 Dock 隐藏的关系</b>：两者用的是<b>同一个系统键</b>
 * （{@code Settings.Global.policy_control}），但写的是<b>两条不同的条目</b>——
 * {@code immersive.navigation=*} 与 {@code immersive.status=*}。所以：
 *
 * <table border="1">
 *   <caption>两半的分工</caption>
 *   <tr><td>落盘配置</td><td>{@code dockoverlay/DockHideSettings}</td><td>本类</td></tr>
 *   <tr><td>策略条目</td><td>{@link NavImmersivePolicy#KEY_NAVIGATION}</td>
 *       <td>{@link NavImmersivePolicy#KEY_STATUS}</td></tr>
 *   <tr><td>作用范围</td><td>只在这些应用里藏 Dock</td><td>只在这些应用里藏状态栏</td></tr>
 *   <tr><td>降级档</td><td>回退到前台探测节拍（有已知缺陷）</td>
 *       <td><b>没有降级档</b>：写不进去就是「本机不支持」，开关置灰</td></tr>
 * </table>
 *
 * <p><b>为什么状态栏没有降级档</b>：Dock 那半能退回探测，是因为「Dock 在不在这儿」
 * 可以靠我们自己的窗口动一下来近似；状态栏是<b>系统画的</b>，我们没有第二种办法让它消失。
 * 硬造一个「看起来藏了其实没藏」的降级档，等于让用户以为功能好了。
 *
 * <hr>
 * <p><b>三档落盘值</b>（与 {@code DockHideSettings#MODE_*} 同一套话术，但<b>不复用那三个常量</b>）：
 * <ul>
 *   <li>{@link #MODE_UNKNOWN} —— 还没试过。首次装机 / 开关还没开过；
 *       此时设置页<b>不许</b>出现任何断言；</li>
 *   <li>{@link #MODE_APPLIED} —— 上一次真实的写入尝试成功且回读一致；</li>
 *   <li>{@link #MODE_UNAVAILABLE} —— 上一次真实的写入尝试没成（没有
 *       {@code WRITE_SECURE_SETTINGS}，或系统不吃这个键）。设置页据此置灰并写明原因。</li>
 * </ul>
 *
 * <p><b>为什么不复用 {@code DockHideSettings} 的常量</b>：那两个类各自落盘到自己的键，
 * 共用常量会让「Dock 降级到探测」与「状态栏不可用」的语义在代码里长得一样，
 * 将来有人把一处改判另一处跟着变。
 *
 * <p><b>写一律同步落盘</b>：底层是 {@code commit()}，车机熄火即断电，不攒。
 */
public final class StatusBarHideSettings {

    /** 落盘键：隐藏状态栏的总开关。 */
    public static final String KEY_ENABLED = "status_hide_enabled";

    /**
     * 落盘键：上一轮真实的写入结局（{@link #MODE_APPLIED} / {@link #MODE_UNAVAILABLE}）。
     *
     * <p><b>为什么落盘而不是只留内存</b>：设置页要能如实写出「本机不支持隐藏状态栏」，
     * 而这句话在用户下次打开设置页时仍然成立。放内存里，重启后页面就只能写猜的话。
     */
    public static final String KEY_MODE = "status_hide_mode";

    /** 还没试过写系统设置（首次安装 / 开关还没开过）。 */
    public static final int MODE_UNKNOWN = 0;

    /** 上一次真实的写入尝试成功且回读一致。 */
    public static final int MODE_APPLIED = 1;

    /** 上一次真实的写入尝试没成：没有写权限，或系统不吃这个键。 */
    public static final int MODE_UNAVAILABLE = 2;

    /**
     * 出厂档：默认关。
     *
     * <p>理由与 {@code DockHideSettings#DEFAULT_ENABLED} 一致——这是会改变<b>整块系统区域</b>
     * 的东西，用户没开过就不该自己生效。更要紧的是：状态栏藏掉以后系统弹窗的位置会变，
     * 那是一个必须用户主动同意才做的改变。
     */
    public static final boolean DEFAULT_ENABLED = false;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；为 null 时读返回出厂默认、写返回 false（单测 / 无 Context 场景）
     */
    public StatusBarHideSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 用户是否开着「隐藏状态栏」。 */
    public boolean isEnabled() {
        return storage != null && storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下开关并同步落盘。
     *
     * @param enabled true 表示以后要隐藏状态栏
     * @return 是否写入成功；写失败时调用方不得改动界面上的内存态
     */
    public boolean setEnabled(boolean enabled) {
        return storage != null && storage.putBoolean(KEY_ENABLED, enabled);
    }

    /** 上一轮真实生效的结局，取值见 {@link #MODE_UNKNOWN} 等。 */
    public int mode() {
        if (storage == null) {
            return MODE_UNKNOWN;
        }
        return storage.getInt(KEY_MODE, MODE_UNKNOWN);
    }

    /**
     * 记下这次真实的写入结局并同步落盘。
     *
     * <p>{@link #MODE_UNKNOWN} 不收：它是「还没试过」，不该由一次「记录」写出来。
     * 同值不写，省一次闪存写入（老车机的闪存写入寿命有限）。
     *
     * @param mode {@link #MODE_APPLIED} / {@link #MODE_UNAVAILABLE}
     * @return 是否写入成功
     */
    public boolean setMode(int mode) {
        if (storage == null || mode == MODE_UNKNOWN) {
            return false;
        }
        if (mode() == mode) {
            return true;
        }
        return storage.putInt(KEY_MODE, mode);
    }

    /**
     * 状态栏隐藏此刻是否在生效。
     *
     * <p>判据是<b>上一轮真实的写入结局</b>而不是权限查询：权限声明了而系统没授予，
     * 只有真写一次才知道（见 {@link PolicyControlJournal#apply()}）。
     */
    public boolean isApplied() {
        return mode() == MODE_APPLIED;
    }

    /**
     * 本机是不是已经确认「隐藏状态栏用不了」。
     *
     * <p><b>这一档必须在设置页说出来</b>，否则用户会以为功能坏了。
     * 与 {@link #MODE_UNKNOWN} 的区别是要紧的：首次装机还没试过，
     * 此时任何断言都是猜的，页面不许出现「不可用」字样。
     */
    public boolean isUnavailable() {
        return mode() == MODE_UNAVAILABLE;
    }

    /**
     * 这条功能该不该真的去写系统设置。
     *
     * <p>等于「开关开着」——本轮<b>不做</b>按包名白名单：状态栏藏不藏是全局的，
     * 按包名藏会让「切到某个应用时顶上一闪」比不做更难看。
     * 这一句写在这里，是为了让调用方不必自己拼这个判断（两处拼迟早不一致）。
     */
    public boolean shouldHide() {
        return isEnabled();
    }
}
