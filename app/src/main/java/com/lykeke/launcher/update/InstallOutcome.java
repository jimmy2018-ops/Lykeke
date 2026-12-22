package com.lykeke.launcher.update;

import com.lykeke.launcher.R;

/**
 * 一次安装尝试的结果判定（domain 层，纯 Java，零 android / 存储依赖）。
 *
 * <p><b>补的是差距表 #133「更新安装状态接收」</b>。原来 {@link UpdateManager} 把安装包
 * 交给系统安装器之后，状态就停在 {@code STATE_INSTALLING} 再也不动了：装成了、用户取消了、
 * 被 ROM 拦下了，界面上一模一样都是「等待安装器确认」。这段空白在车机上代价很高——
 * 车主下次上车看到还是那句话，只会以为更新坏了。
 *
 * <hr>
 * <b>为什么不用广播收结果</b>
 *
 * <p>Android 没有公开的「安装成功 / 失败」回调广播：
 * <ul>
 *   <li>{@code ACTION_PACKAGE_REPLACED} / {@code ACTION_PACKAGE_ADDED} 确实存在，但
 *       <b>本包被替换时进程会被系统杀掉</b>，动态注册的接收器收不到自己的替换事件；</li>
 *   <li>{@code PackageInstaller} 的会话回调是 API 21+ 的，本工程下限是 19，
 *       而且它只覆盖「用 PackageInstaller 发起」的安装，不覆盖交给系统安装器的这条路。</li>
 * </ul>
 * 所以「装成了没有」只能靠<b>可复现的本地事实</b>判定：安装前记一笔本包的
 * {@code lastUpdateTime}，下次用 {@link #evaluate} 比一次——
 * 变大了就是装上了（真的换了包），没变就是没装成（被拦下或在安装器里取消）。
 *
 * <p><b>为什么带一个时间窗</b>：用户可能刚把安装器抛到后台、还没确认就切回来了，
 * 那一刻「包没变」是正常的等待态，不能立刻判成失败。窗口内算
 * {@link #WAITING}，出窗才算 {@link #NOT_COMPLETED}。
 *
 * <p><b>不编造原因</b>：没装成时本类只能确定「包没换」，确定不了是被 ROM 拦下、
 * 还是用户自己点了取消。所以结论文案按「两种都可能」写，把下一步动作交给调用方
 * （{@link #suggestionRes}），而不是替用户下一个他没法验证的判断。
 */
public final class InstallOutcome {

    /** 没有可判定的安装尝试（从未安装过，或结果已被消费并清掉）。 */
    public static final int NONE = 0;

    /** 已交给系统安装器，还在等用户在安装器里确认。 */
    public static final int WAITING = 1;

    /** 装成了：本包的 {@code lastUpdateTime} 变大了。 */
    public static final int SUCCEEDED = 2;

    /** 没装成：时间窗已经过去，包还是原来那个。 */
    public static final int NOT_COMPLETED = 3;

    /** 交给安装器时就已经失败（没有安装器 / 没放行未知来源），不必再等。 */
    public static final int REJECTED = 4;

    /**
     * 判定一次安装尝试的结果。
     *
     * <p>判据只有两条，顺序不能反：
     * <ol>
     *   <li>{@code nowUpdateTime > beforeUpdateTime} → {@link #SUCCEEDED}（包真换了，
     *       这是唯一能证明「装上了」的事实，优先级高于一切时间推断）；</li>
     *   <li>否则看时间：窗口内 {@link #WAITING}，出窗 {@link #NOT_COMPLETED}。</li>
     * </ol>
     *
     * <p><b>退化一律按「没装成」</b>：时间戳为 0（从未读出过）、时钟回拨
     * （{@code elapsed < 0}）、窗口值非法（{@code <= 0}）都不许判成功——
     * 宁可让用户看到一句「还没装成、点这里重试」，也不能告诉他一个假的成功。
     *
     * @param beforeUpdateTimeMs 安装前本包的 {@code lastUpdateTime}（毫秒）
     * @param nowUpdateTimeMs    现在读到的 {@code lastUpdateTime}（毫秒）
     * @param elapsedMs          距发起安装过去了多久（毫秒）
     * @param windowMs           等待窗口（毫秒），出窗即判「没装成」
     * @return {@link #SUCCEEDED} / {@link #WAITING} / {@link #NOT_COMPLETED}
     */
    public static int evaluate(long beforeUpdateTimeMs, long nowUpdateTimeMs,
                               long elapsedMs, long windowMs) {
        if (nowUpdateTimeMs > beforeUpdateTimeMs && beforeUpdateTimeMs > 0L) {
            return SUCCEEDED;
        }
        if (elapsedMs < 0L || windowMs <= 0L) {
            return NOT_COMPLETED;
        }
        return elapsedMs < windowMs ? WAITING : NOT_COMPLETED;
    }

    /** 该结果是否已经定型（不必再等、也不必再轮询）。 */
    public static boolean isFinal(int outcome) {
        return outcome == SUCCEEDED || outcome == NOT_COMPLETED || outcome == REJECTED;
    }

    /**
     * 结果的一句话标题（界面直接用它，不再另写一套文案）。
     *
     * @param outcome {@link #evaluate} 等的返回值
     * @return 文案资源；未知结果按 {@link #NONE} 处理
     */
    public static int titleRes(int outcome) {
        switch (outcome) {
            case SUCCEEDED:
                return R.string.update_outcome_succeeded;
            case WAITING:
                return R.string.update_outcome_waiting;
            case NOT_COMPLETED:
                return R.string.update_outcome_not_completed;
            case REJECTED:
                return R.string.update_outcome_rejected;
            default:
                return R.string.update_outcome_none;
        }
    }

    /**
     * 结果的下一步建议（派单硬要求：失败要给下一步，不是只说「失败」）。
     *
     * <p>每一条都必须是一个<b>用户现在就能做</b>的动作；「请联系客服」这类
     * 在这台车上没有出路的话不写。
     *
     * @param outcome 结果码
     * @return 建议文案资源；没有失败时返回 0（调用方据此隐藏该行）
     */
    public static int suggestionRes(int outcome) {
        switch (outcome) {
            case NOT_COMPLETED:
                return R.string.update_outcome_not_completed_hint;
            case REJECTED:
                return R.string.update_outcome_rejected_hint;
            default:
                return 0;
        }
    }
}
