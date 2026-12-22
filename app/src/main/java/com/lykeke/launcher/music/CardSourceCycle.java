package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudPlaySource;

import java.util.List;

/**
 * 桌面音乐卡片的「点一下循环切源」（UI 表现层）。
 *
 * <p><b>为什么单独一个类</b>：{@code MusicCardView} 已经有封面 / 歌词 / 三键 / 日夜上色
 * 四块职责，纯代码 352 行；把「清单怎么来、下一个是谁、切过去成不成」再塞进去，
 * 它就是本轮第一个撞线的类。这一小块自己成环：清单、当前项、动作出口，三样都在这。
 *
 * <p><b>只管顺序与调用，不管怎么播</b>：真正换源的是 {@link MusicSourceHost}
 * （实现为 {@link MusicPageController}），本类一句播放器的话都不说——与
 * {@code MusicSourceBar} 的「只管摆，不管动作」同一条分工。
 *
 * <p><b>卡片用循环，不用 chip 条也不用选择弹层</b>：
 * <ul>
 *   <li>chip 条放不下：卡片高 160dp，封面行 48 + 歌词行 24+6 + 三键行 48+6 已把可用高度
 *       用尽，一排 40dp 的 chip 塞进去只能靠压歌词或压三键；</li>
 *   <li>弹选择层要多挂一层覆盖层，而桌面根容器与 Dock 的接线本轮明确不许动
 *       （`ui/ToolboxWiring` 与桌面装配已满）；</li>
 *   <li>循环只需要一个 24dp 的小片，高度一分不涨，方向键一格就到。</li>
 * </ul>
 *
 * <p><b>切源必须真的影响播放</b>：本类在切之前先记下目标来源，切完回读
 * {@link MusicSourceHost#source()}——只有两者一致才算切成功，界面才换片上文字。
 * 云盘没配这类情况来源<b>保持原样</b>，本类如实返回失败原因，
 * 绝不做「界面已换、声音没换」的假成功。
 *
 * 由本工程发 Binder 指令控制，不是「拉起别人」）。
 */
public final class CardSourceCycle {

    /** 一次切换的结果，界面据此决定提示什么。 */
    public static final class Result {
        /** 是否真的切过去了（与 {@link MusicSourceOption} 目标一致）。 */
        public final boolean switched;
        /** 切换后的目标条目；失败时为 null。 */
        public final MusicSourceOption option;
        /** 失败时的人话原因；成功为空串。 */
        public final String reason;
        /**
         *
         * <p>与 {@link #switched}=false 分开：{@code pending} 时界面该说「正在连接…」，
         * 不是「切换失败」——绑定是异步的，此刻既没成功也没失败。
         */
        public final boolean pending;

        Result(boolean switched, MusicSourceOption option, String reason) {
            this(switched, option, reason, false);
        }

        Result(boolean switched, MusicSourceOption option, String reason, boolean pending) {
            this.switched = switched;
            this.option = option;
            this.reason = reason == null ? "" : reason;
            this.pending = pending;
        }
    }

    /** 动作出口。 */
    private final MusicSourceHost host;
    /** 当前项；对不上清单时按第一项算。 */
    private MusicSourceOption current;

    public CardSourceCycle(MusicSourceHost host) {
        this.host = host;
        this.current = MusicSourceOption.local();
    }

    /** 当前循环清单（本地 → 云盘 → 收音机）。 */
    public List<MusicSourceOption> options() {
        return MusicSourceOption.build();
    }

    /** 当前项。 */
    public MusicSourceOption current() {
        return current;
    }

    /**
     * 用系统报来的正在播放包名校准当前项（卡片首次拿到播放态时调一次）。
     *
     * @param playingPackage {@code NowPlaying.pkg}，可空
     */
    public void syncFromPlaying(String playingPackage) {
        current = MusicSourceOption.fromPackage(playingPackage);
    }

    /**
     * 切到下一项并让播放真的跟着变。
     *
     * @return 结果；清单只有一项时返回「未切换」且原因说明只有一个来源
     */
    public Result cycle() {
        List<MusicSourceOption> options = options();
        MusicSourceOption target = MusicSourceOption.next(options, current);
        if (target == null) {
            return new Result(false, null, "当前只有一个播放来源");
        }
        if (target.sameAs(current)) {
            return new Result(false, target, "当前只有一个播放来源");
        }
        return apply(target);
    }

    /**
     * 把播放切到 {@code target}，回读来源确认真成了。
     *
     * <p>三档各自一个出口，<b>收音机不许落到 else 分支</b>：早先这里是
     * 「云盘 / 其它」，加第三档后若不显式分支，点收音机会被悄悄当成「切回本地」——
     * 界面显示本地、声音还是收音机。因此三档一一显式。
     *
     * 原来那一档，此刻回读 {@code source()} 必然对不上；把这种对不上当成「切换失败」
     * pending 时片上文字不动、提示「正在连接…」，真正的结论由后续
     * {@code onSourceChanged} / {@code onRadioFailed} 给。
     */
    private Result apply(MusicSourceOption target) {
        String reason = "";
        if (target.kind == MusicSourceOption.Kind.CLOUD) {
            reason = cloudReason(host.useCloudSource());
        } else if (target.kind == MusicSourceOption.Kind.RADIO) {
            return applyRadio(host.useRadioSource(), target);
        } else {
            host.useLocalSource();
        }
        if (!reason.isEmpty()) {
            return new Result(false, null, reason);
        }
        CloudPlaySource now = host.source();
        if (now != target.playSource()) {
            // 走到这里说明播放侧没真换：如实报失败，界面保持原片，不让用户以为切了
            return new Result(false, null, "播放来源没能切换");
        }
        current = target;
        return new Result(true, target, "");
    }

    /**
     * 收音机这一档的三种结局：已切好 / 等结果 / 换不过去。
     *
     * <p>{@code current} 只在真的切好时改——pending 期间片上仍显示原来那一档，
     * 与「声音还在原来那一档」保持一致。
     */
    private Result applyRadio(int result, MusicSourceOption target) {
        if (result == MusicSourceHost.RADIO_CONNECTING) {
            return new Result(false, target, "", true);
        }
        if (result == MusicSourceHost.RADIO_OK && host.source() == target.playSource()) {
            current = target;
            return new Result(true, target, "");
        }
        return new Result(false, null, CloudPlaySource.radioUnavailableHint());
    }

    /** 云盘结果码 → 人话；成功返回空串。 */
    private static String cloudReason(int result) {
        if (result == MusicPageController.CLOUD_OK) {
            return "";
        }
        return CloudPlaySource.unavailableHint(result == MusicPageController.CLOUD_UNAVAILABLE);
    }
}
