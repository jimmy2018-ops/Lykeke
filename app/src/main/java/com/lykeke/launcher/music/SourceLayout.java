package com.lykeke.launcher.music;

import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudPlaySource;

/**
 * 音乐页「按来源改版式」的唯一出口（UI 表现层）。
 *
 * <p><b>为什么单独一个类</b>：三种来源在 {@code page_music_full.xml} 上要动三处——
 * 歌词区显隐、封面段的权重、黑胶封面显隐。这些改动全都只跟"当前是哪个来源"有关，
 * 与播放控制、歌词滚动没有交集；留在 {@link MusicPageView} 里会把页面顶出
 * {@code 项目约定.md} §2 的 500 行门槛，也会让"改版式"和"刷数据"两件事缠在一起。
 *
 * <p><b>为什么云盘态要收版式</b>：本页是竖向 LinearLayout，封面段占 {@code weight=1}，
 * 其余各段固定高。640×384dp 档（1280×768 @320dpi，本项目四类车机里最小的一档）下
 * 歌词区固定 96dp+、控制键 46dp、来源片 40dp，留给云盘目录的只剩约 70dp，
 * 连「返回上一级 + 计数行」都放不下，条目行被压成 0 高——<b>云盘态一条歌都看不见</b>。
 * 封面段收成自然高度，把高度真的让给目录列表。
 *
 * <p>本地 / 蓝牙态一律恢复原版式：那两个来源的歌词与封面是主视觉。
 */
final class SourceLayout {

    private final LinearLayout page;

    /**
     * 「本地曲库为空」那一块由内容态决定显隐（{@link EmptyLibraryHint} 的判据）。
     *
     * <p>本类在云盘态要压住它，切回本地态时<b>不能自己猜</b>「该不该显示」——
     * 曲库可能已经不空了。因此切换前把当时的显隐记下来，切回本地态时原样还回去，
     * 内容态仍由 {@code EmptyLibraryHint} 这一个地方判。
     */
    private int emptyBlockVisibilityWhenHidden = View.GONE;
    /** 是否正在被本类压住（防止把「本来就没显示」记成「应该显示」）。 */
    private boolean emptyBlockSuppressed;

    /**
     * @param page 音乐页根视图（{@code page_music_full.xml} 的根 LinearLayout）
     */
    SourceLayout(LinearLayout page) {
        this.page = page;
    }

    /**
     * 按来源切换版式。可重复调用；找不到某个子视图时只跳过他，不抛异常。
     *
     * 因此与云盘态同一档——收歌词、收黑胶、封面段改成自然高度，
     * 把三维读数（波段 / 频率 / 状态）与来源片留在首屏。
     * 用 {@link #compact} 一处表达「这一档要不要占满页面的主视觉」，
     * 而不是在下面四行里各写一次三选一。
     *
     * {@code LinearLayout}，各段全是不带 weight 的固定高度。云盘态同时亮着
     * 「本地曲库为空」「还没配置云盘地址」「歌词区」「波形」「控制键」五段时，
     * 实测合计 1290px 而可用高度只有 740px——于是最后两段（控制键与来源片）
     * 被直接排出屏外，用户看到的正是「版面错位、来源片没了」。
     * 修法有两条，都在本类里：
     * <ol>
     *   <li><b>云盘态收起「本地曲库为空」那一块</b>——它说的是「插 U 盘」，
     *       与用户此刻要做的「填云盘地址」是两件事，不该跟出口抢同一屏；</li>
     *   <li><b>云盘态把波形与歌词一起收起</b>——云盘目录还没加载出来，
     *       波形与「歌词为空」都是空信息，留着只会把来源片顶出屏。</li>
     * </ol>
     * 于是云盘态首屏只剩「提示 + 出口 + 目录列表 + 控制键 + 来源片」，
     * 高度一下子回到可用范围内，不再有溢出。
     *
     * @param source 当前来源
     */
    void apply(CloudPlaySource source) {
        boolean compact = !source.playsInternally() || source == CloudPlaySource.CLOUD;
        boolean cloud = source == CloudPlaySource.CLOUD;
        setVisibility(R.id.ll_music_page_lyrics, !compact);
        setVisibility(R.id.iv_music_page_art, !compact);
        // 波形：云盘态没有可起伏的进度，收起。其它态照旧
        setVisibility(R.id.wave_music_page, !cloud);
        applyEmptyBlock(cloud);
        applyBody(compact);
    }

    /**
     *
     * <p><b>为什么紧凑档要把整块收掉</b>：云盘态要整页给目录列表，
     * 收音机态要整页给读数面板——两块都跟左右两栏抢同���份高度。
     * 旧版是「封面段收成自然高度、歌词区收起」，其余段落仍占着；
     * 改成左右分栏之后那一套不再成立（两栏是并排的，收一块不等于让出高度），
     * 于是改成**整块收起**：内容层里云盘目录列表与收音机整块与它**同级**，
     * 本块 {@code GONE} 时它们就吃掉整页高度。
     */
    private void applyBody(boolean compact) {
        View body = page.findViewById(R.id.ll_music_page_body);
        if (body != null) {
            body.setVisibility(compact ? View.GONE : View.VISIBLE);
        }
    }

    /**
     * 「本地曲库为空」那一块：云盘态压住，切回其它态时还原上一次的内容态显隐。
     *
     * <p>只在<b>状态翻转时</b>动它，反复调用同一个来源不重复写（避免每次重排都触发一轮布局）。
     */
    private void applyEmptyBlock(boolean cloud) {
        View block = page.findViewById(R.id.ll_music_page_empty);
        if (block == null) {
            return;
        }
        if (cloud && !emptyBlockSuppressed) {
            emptyBlockVisibilityWhenHidden = block.getVisibility();
            emptyBlockSuppressed = true;
            block.setVisibility(View.GONE);
            return;
        }
        if (!cloud && emptyBlockSuppressed) {
            emptyBlockSuppressed = false;
            block.setVisibility(emptyBlockVisibilityWhenHidden);
        }
    }

    /**
     * 左栏「正在播放」那一块的显隐由 {@link EmptyLibraryHint} 判（那一处是唯一的真相）。
     *
     * 而「本地曲库空不空」只有 {@link EmptyLibraryHint} 知道（它按曲目数判）。
     * 两处各判一次就会出现「空提示与封面同时在屏上」。
     */

    private void setVisibility(int viewId, boolean visible) {
        View target = page.findViewById(viewId);
        if (target != null) {
            target.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }
}
