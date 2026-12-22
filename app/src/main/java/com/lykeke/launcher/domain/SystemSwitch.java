package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * 系统设置页起来，余下的勾选他自己完成。本类要补的那一半
 * （{@code cycleAdbOn} / {@code applyAdbEnabled} / {@code setAdbBootAutoEnabled}）
 * 真正在做的是<b>直接改系统开关</b>，走的是 {@code Settings.Global} / {@code Settings.Secure}
 * 的写通道，而那条通道要 {@code WRITE_SECURE_SETTINGS}。
 *
 * <p>那份权限在本工程能拿到的车机上是 {@code signature|privileged|development|installer|role}
 * 级（真机 {@code dumpsys package permissions} 实测，见 {@code docs/平台签名权限取证.md}），
 * 平台签名即可命中 signature 分支。所以这一半<b>不是「做不到」，而是「有钥匙才能做」</b>——
 * 本类就是那把钥匙的判据。
 *
 * <hr>
 * <p><b>本类只回答三件事</b>，一行系统调用都没有：
 * <ol>
 *   <li>{@link #capabilityOf} —— 这一项属于「能直接改」还是「只能跳页面」；</li>
 *   <li>{@link #modeOf} —— 这次按下按钮该走哪条路（有钥匙走直改，没钥匙走跳转）；</li>
 *   <li>{@link #outcomeOf} —— 改完回读到的值与目标值一不一致，落成四档结局。</li>
 * </ol>
 *
 * <p><b>为什么「回读」是独立一档而不是布尔</b>：{@code Settings.Global.putInt} 返回的是
 * 「这次写有没有被系统接受」，而那些固件里存在「写返回 true、值被上层策略立刻改回去」的情形
 * （ADB 开关尤其常见：开发者选项里关掉后 {@code adb_enabled} 会被重启回 0）。
 * 只凭写入返回值报「已开启」，用户切到设置页一看还是关的——那正是派单禁止的「写了就当成功」。
 * 所以 {@link #outcomeOf} 只认<b>回读值</b>，写返回值仅用于区分「根本没写进去」与「写了又被改回」。
 *
 * <p><b>哪几项不做，写在这里，别在实现里偷偷补</b>：
 * <ul>
 *   <li><b>未知来源安装（API 26+）</b>：那一档系统按<b>包</b>授权，落在
 *       {@code AppOpsManager} 的 {@code android:request_install_packages} 里，
 *       {@code Settings.Secure} 上<b>没有可写的键</b>（{@code INSTALL_UNKNOWN_APP_SOURCES}
 *       这个常量在 AOSP 里根本不存在，本轮已核 {@code android-34} 的
 *       {@code Settings.java} / {@code AppOpsManager.java} / {@code PackageManager.java}，
 *       零命中）。所以这一档<b>只能跳页面</b>，不写半套；</li>
 *   <li><b>无障碍开关</b>：{@code Settings.Secure.ACCESSIBILITY_ENABLED} 与
 *       {@code ENABLED_ACCESSIBILITY_SERVICES} 是「由无障碍管理器维护的派生值」，
 *       直接写它们会绕过服务绑定，值看着变了、服务并没连上，而且下次系统回收时会被覆盖。
 *       没有权威结论可依，<b>不做</b>，保持跳页面；</li>
 *   <li><b>默认桌面 / 通知使用权 / 存储</b>：与 {@code WRITE_SECURE_SETTINGS} 无关，
 *       本来就不是「改一个键」能完成的事。</li>
 * </ul>
 * 于是能直改的只有一项：<b>ADB 开关</b>（{@code Settings.Global.ADB_ENABLED}）。
 * 这一项是真机权限表里明确拿得到、而且 AOSP 里就是「一个 0/1 键」的那一项。
 */
public final class SystemSwitch {

    /** 结局：改了，且回读确认真的变了。 */
    public static final int OUTCOME_APPLIED = 0;

    /** 结局：没写成——系统直接拒绝了这次写入（多半是权限没到手）。 */
    public static final int OUTCOME_REFUSED = 1;

    /** 结局：写进去了，但回读到的还是旧值（被上层策略改回去了）。 */
    public static final int OUTCOME_REVERTED = 2;

    /** 结局：写调用说成了，可回读没读到值——<b>确认不了</b>，不许当成功。 */
    public static final int OUTCOME_UNCONFIRMED = 3;

    /** 结局：连写带读都抛了（键空间不认识 / 系统服务异常）。 */
    public static final int OUTCOME_FAILED = 4;

    /** 走法：直接改系统开关。 */
    public static final int MODE_WRITE = 0;

    public static final int MODE_OPEN_PAGE = 1;

    private SystemSwitch() {
    }

    /**
     * 这一项属于哪一档。
     *
     * <p><b>判据不看权限，只看「AOSP 里有没有一个可写的 0/1 键」</b>：这是外部事实，
     * 与本机有没有钥匙无关。有钥匙但没这个键，照样只能跳页面；
     * 有键但没钥匙，走 {@link #modeOf} 的跳页面分支。
     *
     * @param dest 五项目的地之一；null 返回 {@code false}
     * @return true 表示这一项在 AOSP 里有一个能直接写的开关
     */
    public static boolean isWritable(SettingsDestination dest) {
        return dest == SettingsDestination.ADB;
    }

    /**
     * 这次按下该走哪条路。
     *
     * <p>两个条件缺一不可：① 这一项在 AOSP 里有可写的键 ② 本应用真拿到了
     * 那句话写在这里的意义是：它保证「没钥匙时行为一字不变」，而不是靠调用方记得判。
     *
     * @param dest     目标设置项；null 走跳转
     * @param hasWriteKey 能力门 {@code FEATURE_SECURE_SETTINGS} 的结论
     * @return {@link #MODE_WRITE} 或 {@link #MODE_OPEN_PAGE}
     */
    public static int modeOf(SettingsDestination dest, boolean hasWriteKey) {
        return isWritable(dest) && hasWriteKey ? MODE_WRITE : MODE_OPEN_PAGE;
    }

    /**
     * 把「目标值 / 写入返回值 / 回读值」折成一个结局。
     *
     * <p>判定顺序是硬的，自上而下先命中者胜：
     * <ol>
     *   <li>回读 == 目标 → {@link #OUTCOME_APPLIED}（<b>唯一算成的条件</b>）；</li>
     *   <li>写入返回 false → {@link #OUTCOME_REFUSED}（系统当场拒绝，多半是没权限）；</li>
     *   <li>写入返回 true 但回读读不出（null）→ {@link #OUTCOME_UNCONFIRMED}
     *       （写调用说成了，可确认不了——按「不许写了就当成功」判不成）；</li>
     *   <li>写入返回 true 但回读不是目标 → {@link #OUTCOME_REVERTED}（被改回去了）；</li>
     *   <li>抛异常 → {@link #OUTCOME_FAILED}，由调用方单独传进 {@code threw}。</li>
     * </ol>
     *
     * <p><b>为什么回读失败要单列一档</b>：把它并进 REVERTED 或 REFUSED 都是在编事实——
     * 前者说「系统又改回去了」，后者说「系统拒绝了」，而这一档的真实情况是<b>不知道</b>。
     * 三句话给用户看的下一步也不同：被改回去要去看是不是有策略在管，
     * 拒绝要看权限，不知道就先按手动路径走一次试试。
     *
     * <p><b>为什么「回读 == 目标」排在「写入返回 false」前面</b>：某些固件上
     * {@code putInt} 会因为内部迁移逻辑返回 false，但值其实已经落地了（
     * {@code MOVED_TO_SECURE} / {@code MOVED_TO_GLOBAL} 那两张迁移表就干这个）。
     * 那种情况下用户要的结果已经达成，报「系统拒绝了这个改动」是假话。
     *
     * @param target    目标值（true 表示开启）
     * @param wrote     写入调用有没有返回成功
     * @param readBack  回读到的值；null 表示回读本身失败（读不出就是不知道）
     * @param threw     整个过程有没有抛异常
     * @return {@link #OUTCOME_APPLIED} 等五档之一
     */
    public static int outcomeOf(boolean target, boolean wrote, Boolean readBack, boolean threw) {
        if (threw) {
            return OUTCOME_FAILED;
        }
        if (readBack != null && readBack.booleanValue() == target) {
            return OUTCOME_APPLIED;
        }
        if (!wrote) {
            return OUTCOME_REFUSED;
        }
        return readBack == null ? OUTCOME_UNCONFIRMED : OUTCOME_REVERTED;
    }

    /**
     * 这一档结局算不算「真的改成了」。
     *
     * @param outcome {@link #OUTCOME_APPLIED} 等五档之一
     * @return true 仅当回读确认过
     */
    public static boolean isApplied(int outcome) {
        return outcome == OUTCOME_APPLIED;
    }

    /**
     * 这一档结局要不要给用户补一条手动路径。
     *
     * <p>除了「真的改成了」，其余四档都要给——按派单硬要求「改失败要说明失败原因
     * 加手动路径，不许静默」。
     *
     * @param outcome {@link #OUTCOME_APPLIED} 等五档之一
     * @return true 表示界面必须把手动路径显示出来
     */
    public static boolean needsManualPath(int outcome) {
        return !isApplied(outcome);
    }

    /**
     * 把一个可能为 null 的读值归一成布尔。
     *
     * <p>存在的理由只有一个：「键不存在」在 Android 上读出来是 {@code null}，
     * 而 {@code ADB_ENABLED} 在没开过 ADB 的机器上可能真的不存在。
     * 写通道对不存在的键就是「新建并写入」，所以按 0（关）处理才对，
     * 「目标值 = 反过来」也算得出来。
     *
     * @param raw 回读到的值；null 表示键不存在或读不出
     * @return 归一后的布尔
     */
    public static boolean normalize(Boolean raw) {
        return raw != null && raw.booleanValue();
    }
}
