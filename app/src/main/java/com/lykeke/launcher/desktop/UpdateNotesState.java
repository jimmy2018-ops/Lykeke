package com.lykeke.launcher.desktop;

import com.lykeke.launcher.update.UpdateInfo;
import com.lykeke.launcher.update.UpdateManager;

/**
 *
 * <p><b>为什么单独一个类</b>：这三种状态原先混在 {@code UpdatePageView#renderNotes}
 * 的一个 {@code if} 里，判据是「说明原文与上一次渲染的原文是否相同」。那个写法有两个坑：
 * <ol>
 *   <li><b>缓存键把「没查过」与「查到是空」当成同一件事</b>——两者的原文都是空串，
 *   <li>判据不可测：没有 Robolectric 就只能读源码断言，而「状态算得对不对」本身就是
 *       纯函数问题，读源码断言抓不住它。</li>
 * </ol>
 * 状态判定抽在这里，{@link #of(int, UpdateInfo)} 是纯函数（只读入参、不碰 View、
 * 不碰资源），JVM 单测可以直接穷举「状态 × 有没有版本描述 × 正文空不空」。
 *
 * <p><b>三档的含义</b>（与页面上的其它提示分工写清，避免重复同一句话）：
 * <ul>
 *   <li>{@link #PENDING} —— <b>还没查过</b>（或被用户重开页面后又点了一次「检查更新」
 *       正在查）。这时发布方有没有写说明<b>根本不知道</b>，所以这里一个字都不画：
 *       「点「检查更新」看看有没有新版本」（{@code update_state_idle}）与
 *       「从未检查过 · 版本来源：GitHub Releases」（{@code update_footer_never}）
 *       已经把这件事说清楚了，再说一遍只会让人以为多了一条结论。</li>
 *   <li>{@link #EMPTY} —— <b>查过了、已经有结论，但没有说明可显示</b>（发布方正文为空，
 *       或者这次查完压根没有新版本）。画占位文案 {@code update_notes_empty}。</li>
 *   <li>{@link #TEXT} —— 有说明原文，按行画。</li>
 * </ul>
 *
 * <p><b>为什么检查失败也算「查过了」</b>：失败也是一次查过（页面上那行
 * 「更新没有成功 + 发布源没有可用的版本信息」就是结论），此时确实没有任何说明可显示。
 * 反过来，只要还停在 {@code STATE_IDLE} / {@code STATE_CHECKING}，就还没有结论，
 * 不能拿占位文案去冒充「查过了」。
 *
 * <p><b>分层</b>：只 import {@code update} 包的值对象与状态常量，
 * 不 import {@code android.*}，不读存储、不碰网络。
 */
public final class UpdateNotesState {

    /** 还没查过（或正在查）：说明区一个字都不画，页面上已有别的提示。 */
    public static final int PENDING = 0;

    /** 查过了、有结论，但没有说明可显示：画占位文案。 */
    public static final int EMPTY = 1;

    /** 有说明原文：按行画。 */
    public static final int TEXT = 2;

    private UpdateNotesState() {
        // 纯静态判定：不允许实例化。
    }

    /**
     * 这一帧该画哪一种。
     *
     * @param state {@link UpdateManager} 的当前状态码（{@code STATE_*}）
     * @param info  发现了的新版本描述；还没有版本描述时为 null
     * @return {@link #PENDING} / {@link #EMPTY} / {@link #TEXT}
     */
    public static int of(int state, UpdateInfo info) {
        if (info != null && !info.releaseNotes.isEmpty()) {
            return TEXT;
        }
        return hasVerdict(state, info) ? EMPTY : PENDING;
    }

    /**
     * 这一次检查有没有落下结论。
     *
     * <p>拿到了版本描述当然算；没拿到时，看状态是否已经离开「还没开始问」的两档。
     * 判据只认状态机，不认「上次检查时间戳」——那个只有<b>成功</b>才写，
     * 于是「查了但失败」会被误判成「从未查过」（页脚也是这么显示的）。
     *
     * @param state 状态码
     * @param info  版本描述，可为 null
     * @return true 表示已经有结论（含失败）
     */
    private static boolean hasVerdict(int state, UpdateInfo info) {
        if (info != null) {
            return true;
        }
        return state != UpdateManager.STATE_IDLE && state != UpdateManager.STATE_CHECKING;
    }
}
