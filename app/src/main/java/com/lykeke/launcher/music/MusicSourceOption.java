package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudPlaySource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 桌面卡片与全屏页共同的「播放来源」条目与循环顺序（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * 人家要听音乐他们自己会打开音乐软件」。原来那一档的实质是把播放<b>交给别人的 App</b>
 * （本工程只负责拉起 + 发媒体键），它既不由本工程出声，也不是「一种音乐来源」，
 * 与另外两档不是同一类东西，放在同一个循环里会让人以为三者等价。
 *
 * 车机预装的收音机服务出声，本工程通过 Binder 发「切波段 / 调频 / 播放 / 暂停」
 * 四条指令（协议见 {@code docs/收音机协议取证.md}）。它不是「拉起别人」，
 * 而是一条<b>本工程能控制的</b>音源；区别只在于解码与出声在车机侧，
 * 因此本类用 {@link CloudPlaySource#playsInternally()} 把「谁出声」这件事写成了方法。
 *
 * <p>现在三条来源都是本工程能控的：本机文件 / 云盘 / 收音机。
 *
 * <p><b>为什么是「循环切」而不是弹选择层</b>：卡片高度 160dp，封面行 48 + 歌词行 24+6 +
 * 三键行 48+6 已经把可用高度用尽（{@code view_music_card.xml} 的垂直预算注释），
 * 一排 40dp 的来源 chip 塞不进去；而要弹一层就得往桌面根容器再挂一个覆盖层，
 * 那是本轮明确不许动的接线。循环只需要一个 24dp 的小片，高度一分不涨。
 *
 * <p><b>纯函数</b>：不读 Context、不查 PackageManager、不碰 View，
 * 因此「循环顺序 / 只有一个候选时原地不动」都能在 JVM 上钉死。
 */
public final class MusicSourceOption {

    /** 来源种类。 */
    public enum Kind {
        /** 本机文件（含 U 盘，由全屏页的播放内核出声）。 */
        LOCAL,
        /** 云盘（WebDAV，由全屏页的播放内核出声）。 */
        CLOUD,
        /**
         *
         * <p><b>它不是「由本工程出声」的一档</b>——所以 {@link MusicSourceOption} 类注释里
         * 那条「清单里每一项都由本工程出声」的不变式，本轮改成
         * {@link CloudPlaySource#playsInternally()} 显式表达：本地与云盘 true，收音机 false。
         * 把这条区别写成方法而不是继续靠口头约定，界面才能据此收起进度条 / 波形 / 歌词
         * （收音机没有播放位置，给一个假的进度条比不给更糟）。
         */
        RADIO
    }

    /** 种类。 */
    public final Kind kind;

    private MusicSourceOption(Kind kind) {
        this.kind = kind;
    }

    /** 本机文件。 */
    public static MusicSourceOption local() {
        return new MusicSourceOption(Kind.LOCAL);
    }

    /** 云盘。 */
    public static MusicSourceOption cloud() {
        return new MusicSourceOption(Kind.CLOUD);
    }

    public static MusicSourceOption radio() {
        return new MusicSourceOption(Kind.RADIO);
    }

    /**
     * 翻成全屏页那套播放内核枚举（播放内核据此分发）。
     *
     * @return 对应的 {@link CloudPlaySource}
     */
    public CloudPlaySource playSource() {
        if (kind == Kind.CLOUD) {
            return CloudPlaySource.CLOUD;
        }
        return kind == Kind.RADIO ? CloudPlaySource.RADIO : CloudPlaySource.LOCAL;
    }

    /**
     * 拼一条完整的循环清单。
     *
     * 某一档是否<b>可用</b>由界面置灰决定，不在清单里剔除——否则「云盘没配」「本机没收音机」
     * 时用户连按都按不到它，也就看不到那句解释为什么不可用的提示。
     *
     * @return 不可变清单，恒含三项
     */
    public static List<MusicSourceOption> build() {
        List<MusicSourceOption> out = new ArrayList<MusicSourceOption>();
        out.add(local());
        out.add(cloud());
        out.add(radio());
        return Collections.unmodifiableList(out);
    }

    /**
     * 循环到下一项。
     *
     * <p>{@code current} 不在清单里（比如反序列化出一个不认识的值）时回到第一项，
     * 而不是留在清单外——否则界面会一直显示一个不存在的来源。
     *
     * @param options 清单，null / 空时返回 null
     * @param current 当前项，null 视为第一项
     * @return 下一项；清单为空返回 null
     */
    public static MusicSourceOption next(List<MusicSourceOption> options,
                                         MusicSourceOption current) {
        if (options == null || options.isEmpty()) {
            return null;
        }
        int index = indexOf(options, current);
        if (index < 0) {
            return options.get(0);
        }
        return options.get((index + 1) % options.size());
    }

    /**
     * 在清单里定位某一项。
     *
     * @param options 清单
     * @param target  目标项，null 返回 -1
     * @return 下标；找不到返回 -1
     */
    public static int indexOf(List<MusicSourceOption> options, MusicSourceOption target) {
        if (options == null || target == null) {
            return -1;
        }
        for (int i = 0; i < options.size(); i++) {
            if (target.sameAs(options.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 按正在播放的包名反推当前来源。
     *
     * <p>本工程自出的两种来源（本地 / 云盘）都不带包名，所以这里<b>只能</b>返回本地档：
     * 系统通知报来的包名若不等于本应用，说明声音是<b>别人</b>放的，那不是本清单里的
     * 任何一种来源，不该被误认成「云盘」或「收音机」。
     *
     * <p><b>收音机态特意不在这里反推</b>：收音机的声音同样由车机自己的模块发出、
     * 包名也不是本应用。若按包名认成收音机态，用户听别人的音乐时来源片会跳到「收音机」。
     * 收音机态只由用户主动切换产生（{@link CardSourceCycle}），不靠包名猜。
     *
     * @param pkg 正在播放的包名，可空；保留该参数只为调用方签名稳定，不参与判定
     * @return 恒定返回 {@link #local()}
     */
    public static MusicSourceOption fromPackage(String pkg) {
        return local();
    }

    /** 两项是否指向同一个来源。 */
    public boolean sameAs(MusicSourceOption other) {
        return other != null && other.kind == kind;
    }

    @Override
    public String toString() {
        return kind.name();
    }
}