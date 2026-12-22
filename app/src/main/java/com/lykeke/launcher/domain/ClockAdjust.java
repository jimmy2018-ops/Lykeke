package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>为什么要有这一格</b>：车机跑了几个月、电瓶换过一次、或者干脆断电过夜之后，
 * 系统时间可能偏几分钟到几小时。偏了之后所有「按时间判断」的东西都跟着错——
 * 日夜模式在正午切夜间、定时任务在凌晨跑、日志时间戳对不上现场。
 * 车机又常常没有网络的 NTP，所以只能让用户手动对一次。
 *
 * <p><b>本类只回答三件事</b>，一行系统调用都没有：
 * <ol>
 *   <li>{@link #modeOf} —— 这一次该走哪条路（有钥匙直改 / 没钥匙只能看与跳系统页面）；</li>
 *   <li>{@link #isValidRequest} —— 用户输入的时分秒是不是一个合法时刻；</li>
 *   <li>{@link #outcomeOf} —— 改完回读到的时钟与目标差多少，落成五档结局。</li>
 * </ol>
 *
 * <p><b>为什么结局要看「差多少」而不是「相等」</b>：{@code AlarmManager#setTime}
 * 落到系统里的时刻与用户敲的那一秒不可能毫秒级相等——写入本身要几毫秒，
 * 而且部分 ROM 会把秒向上取整。要求严格相等只会永远报「没改成」。
 * 容差 {@link #APPLIED_TOLERANCE_MS} 是「一次时钟更新本身可能带来的偏差」的上限，
 * 不是「允许改错这么多」：超过它一律算没成。
 *
 * <p><b>「回读读不到」单列一档</b>（{@link #OUTCOME_UNCONFIRMED}）：读不出系统时钟时
 * 既不能说成了也不能说没成。这与 {@link SystemSwitch#OUTCOME_UNCONFIRMED} 同一处置，
 * 理由也同一句——不许「写了就当成功」。
 *
 * <p><b>不做什么</b>：
 * <ul>
 *   <li>不联网对时。本工程没有任何时间服务外联，也<b>不打算加</b>（离线优先）；</li>
 *   <li>不自动改时间。开机、熄屏、连上 WiFi 都不触发——这一改会动整台车的时间基准，
 *       必须是人明确按下去的一次；</li>
 *   <li>不改「自动确定时间」那个开关（{@code AUTO_TIME}）。那个开关是系统在管的，
 *       我们只调一次 {@code setTime}；系统若把值又拽回去，如实报 {@link #OUTCOME_REVERTED}。</li>
 * </ul>
 */
public final class ClockAdjust {

    /** 结局：改了，且回读确认落到了容差内。 */
    public static final int OUTCOME_APPLIED = 0;

    /** 结局：没写成——系统直接拒绝了这次调用（多半是权限没到手）。 */
    public static final int OUTCOME_REFUSED = 1;

    /** 结局：调进去了，但回读到的时钟又回到原处（被上层策略改回去了）。 */
    public static final int OUTCOME_REVERTED = 2;

    /** 结局：调用说成了，可回读读不出时钟——<b>确认不了</b>，不许当成功。 */
    public static final int OUTCOME_UNCONFIRMED = 3;

    /** 结局：连调带读都抛了（系统服务异常 / ROM 裁掉了这个接口）。 */
    public static final int OUTCOME_FAILED = 4;

    /** 走法：直接改系统时钟。 */
    public static final int MODE_WRITE = 0;

    /** 走法：只能显示当前时间并指向系统设置页，由用户自己改。 */
    public static final int MODE_VIEW_ONLY = 1;

    /**
     * 「算成了」的容差：一次时钟更新本身可能带来的偏差上限。
     *
     * <p>取值理由：{@code setTime} 一次落地通常是几毫秒，个别 ROM 会把秒向上取整
     * （最多 999 ms）。门槛给到 2 s，覆盖「取整 + 写入延迟 + 一次回读的调度延迟」，
     * 又远小于用户能感知的最小误差（1 分钟）——真改错了一定会超过它。
     */
    public static final long APPLIED_TOLERANCE_MS = 2000L;

    private ClockAdjust() {
    }

    /**
     * 这一次该走哪条路。
     *
     * <p><b>两个条件都要成立</b>：① 本机放行 {@code SET_TIME}（改时刻）或
     * {@code SET_TIME_ZONE}（改时区）任意一条 ② 用户确实按了「应用」。
     * 任一不成立就走只读 + 指路，<b>免得让人对着一个按下去没反应的按钮猜</b>。
     *
     * <p>为什么是「任意一条」而不是「两条都要」：有些 ROM 只放行其中一条。
     * 能改时间不能改时区时，时刻那一格该亮、时区那一格该灰——由
     * {@link #canWriteTime(boolean)} / {@link #canWriteZone(boolean)} 分别回答，
     * 本方法只回答「这一页整体是不是只能看」。
     *
     * @param hasTimeKey 能力门 {@code FEATURE_OFFLINE_CLOCK_TIME} 的结论
     * @param hasZoneKey 能力门 {@code FEATURE_OFFLINE_CLOCK_ZONE} 的结论
     * @return {@link #MODE_WRITE} 或 {@link #MODE_VIEW_ONLY}
     */
    public static int modeOf(boolean hasTimeKey, boolean hasZoneKey) {
        return (hasTimeKey || hasZoneKey) ? MODE_WRITE : MODE_VIEW_ONLY;
    }

    /** 时刻那一格能不能改（只看有没有 {@code SET_TIME}）。 */
    public static boolean canWriteTime(boolean hasTimeKey) {
        return hasTimeKey;
    }

    /** 时区那一格能不能改（只看有没有 {@code SET_TIME_ZONE}）。 */
    public static boolean canWriteZone(boolean hasZoneKey) {
        return hasZoneKey;
    }

    /**
     * 用户敲的时分秒是不是一个合法时刻。
     *
     * <p><b>为什么要这个判定</b>：无触摸屏车机靠方向键调数，很容易停在 25 时 / 61 分上。
     * 与其把这个值塞给系统换来一个异常，不如在这里当场说清哪一格不对。
     *
     * @param hour   0~23
     * @param minute 0~59
     * @param second 0~59
     * @return true 表示三格都在合法范围内
     */
    public static boolean isValidRequest(int hour, int minute, int second) {
        return hour >= 0 && hour <= 23
                && minute >= 0 && minute <= 59
                && second >= 0 && second <= 59;
    }

    /**
     * 把「目标时刻 / 调用返回值 / 回读到的时刻」折成一个结局。
     *
     * <p>判定顺序是硬的，自上而下先命中者胜：
     * <ol>
     *   <li>回读与目标差在 {@link #APPLIED_TOLERANCE_MS} 内 → {@link #OUTCOME_APPLIED}；</li>
     *   <li>调用返回 false → {@link #OUTCOME_REFUSED}（系统当场拒绝，多半是没权限）；</li>
     *   <li>调用说成了但回读读不出 → {@link #OUTCOME_UNCONFIRMED}；</li>
     *   <li>调用说成了但回读与目标差太多 → {@link #OUTCOME_REVERTED}。</li>
     * </ol>
     *
     * <p><b>为什么「容差内」排在最前</b>：部分固件上 {@code setTime} 会因为内部的
     * 时钟同步逻辑返回 false，但值其实已经落地了。那种情况下用户要的结果已经达成，
     * 报「系统拒绝了」是假话。这条口径与 {@link SystemSwitch#outcomeOf} 逐条同构。
     *
     * @param targetMs  目标时刻（epoch 毫秒）
     * @param accepted  系统调用返回没返回成功
     * @param readBackMs 回读到的时刻；null 表示读不出（读不出就是不知道）
     * @param threw     整个过程有没有抛异常
     * @return {@link #OUTCOME_APPLIED} 等五档之一
     */
    public static int outcomeOf(long targetMs, boolean accepted, Long readBackMs, boolean threw) {
        if (threw) {
            return OUTCOME_FAILED;
        }
        if (readBackMs != null
                && Math.abs(readBackMs.longValue() - targetMs) <= APPLIED_TOLERANCE_MS) {
            return OUTCOME_APPLIED;
        }
        if (!accepted) {
            return OUTCOME_REFUSED;
        }
        return readBackMs == null ? OUTCOME_UNCONFIRMED : OUTCOME_REVERTED;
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
     * <p>除了「真的改成了」，其余四档都要给——与 {@link SystemSwitch#needsManualPath}
     * 同一口径：改失败必须说原因 + 给路，不许静默。
     *
     * @param outcome {@link #OUTCOME_APPLIED} 等五档之一
     * @return true 表示界面必须把「系统设置 → 日期与时间」那条路显示出来
     */
    public static boolean needsManualPath(int outcome) {
        return !isApplied(outcome);
    }

    /**
     * 把「年月日 + 时分秒」拼成 epoch 毫秒。
     *
     * <p><b>本方法要单测，所以放在 domain 而不是 data</b>：拼错一格（比如月份从 0 起）
     * 会让用户改完时间差一个月，而那种错在界面上完全看不出来。
     * Java 的 {@code Calendar} 月份从 0 起、{@code LocalDateTime} 不能用于 API 19，
     * 所以这里显式用 {@link java.util.Calendar} 并把「月份 -1」这件事写在代码里，
     * 由单测逐格钉住。
     *
     * <p><b>秒一律归零重设</b>：用户改的是「现在几点」，秒位上要的是「这一分钟的开头」。
     * 让他不小心把秒留成 59 会得到一次「改了但看着像没对准」的结果。
     *
     * @param year   四位年份
     * @param month  1~12（<b>不是</b> Calendar 的 0~11）
     * @param day    1~31
     * @param hour   0~23
     * @param minute 0~59
     * @param second 0~59
     * @return epoch 毫秒；参数非法时返回 {@code -1}
     */
    public static long epochMillisOf(int year, int month, int day, int hour, int minute, int second) {
        if (year < 1970 || month < 1 || month > 12 || day < 1 || day > 31
                || !isValidRequest(hour, minute, second)) {
            return -1L;
        }
        java.util.Calendar calendar = java.util.Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month - 1, day, hour, minute, second);
        return calendar.getTimeInMillis();
    }
}
