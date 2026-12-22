package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 曲库搜索页的**候选条计算**（纯函数，零 {@code android.*}）。
 *
 * <p><b>补的是什么</b>：车机<b>没有软键盘</b>。搜索页里放一个 {@code EditText} 等于放一个
 * 按下没反应的死控件（用户实报过同一类问题：「点了搜索，屏幕没有任何能输入的地方」）。
 * 所以输入必须能用方向键走完——本类算的就是那张「候选条」上有什么。
 *
 * <p><b>键盘方案（三条，本类负责前两条的纯计算）</b>：
 * <ol>
 *   <li><b>首字母候选条</b>：用户左右键在「A～Z / #」里挑一个，回车把它**追加**到查询串
 *       （{@link #appendLetter(String, char)}）。英文歌手名一两个字母就能定位；</li>
 *   <li><b>候选歌名</b>：每敲一个字母，就用 {@link MusicSearchIndex#search} 在曲库里筛一遍，
 *       把曲名去重后当候选（{@link #suggestions(List, String, int)}）。
 *       用户可以直接上下键从候选里选一首播——**这一条让「只想听某首」根本不用打字**；</li>
 *   <li><b>清空 / 退格</b>：{@link #backspace(String)} 与 {@code ""} 覆盖「敲错了」的情形。</li>
 * </ol>
 * 三条都能只用方向键 + 确认键完成，因此全流程不依赖软键盘。
 *
 * <p><b>为什么只追加字母、不追加数字</b>：拼音首字母是字母，英文曲名是字母，
 * 数字在中文歌名里极少出现在词首；多一排数字会把候选条撑成两行、挤掉候选歌名。
 * 需要数字时按 {@code #} 走「其它」桶——它对曲名里含数字的歌一样能命中（子串匹配）。
 *
 * <p><b>为什么「清空」是一个独立动作而不是退格到底</b>：退格要一格一格按，
 * 敲错一个字就要连按十几下；清空一次到位。
 *
 * <p><b>分层</b>：本类只 import {@code java.util.*}，可在 JVM 单测里直接跑
 * （见 {@code music/MusicSearchInputTest}）。
 */
public final class MusicSearchInput {

    /** 候选条上的字母（A–Z 之后跟一个 {@code #}）。 */
    public static final String PALETTE = MusicAzIndex.LETTERS + MusicAzIndex.OTHER_CHAR;

    /** 候选歌名最多给几条（再多一屏放不下，也没有意义）。 */
    public static final int MAX_SUGGESTIONS = 6;

    private MusicSearchInput() {
    }

    /**
     * 把候选条上第 {@code index} 格的字**追加**到查询串末尾。
     *
     * <p>{@code #} 追加的是空串：它是「其它」分类的占位，不是可搜索的字符——
     * 把 {@code '#'} 塞进查询串会让搜索一条都命不中（曲名里没有井号）。
     * 按它的效果是「不改变查询」而不是「搜不到任何东西」，用户按错了也不会看到空屏。
     *
     * @param query 当前查询串；{@code null} 当空串
     * @param index 候选条下标；越界时原样返回
     * @return 追加后的查询串；永不为 {@code null}
     */
    public static String appendAt(String query, int index) {
        if (index < 0 || index >= PALETTE.length()) {
            return safe(query);
        }
        return appendLetter(query, PALETTE.charAt(index));
    }

    /**
     * 把一个字追加到查询串末尾。
     *
     * @param query 当前查询串；{@code null} 当空串
     * @param letter 要追加的字；{@link MusicAzIndex#OTHER_CHAR} 原样返回（见 {@link #appendAt}）
     * @return 追加后的查询串
     */
    public static String appendLetter(String query, char letter) {
        String base = safe(query);
        if (letter == MusicAzIndex.OTHER_CHAR) {
            return base;
        }
        return base + Character.toUpperCase(letter);
    }

    /**
     * 退格：去掉查询串末尾一个字符。
     *
     * @param query 当前查询串；{@code null} / 空串返回空串
     * @return 退格后的查询串
     */
    public static String backspace(String query) {
        String base = safe(query);
        if (base.isEmpty()) {
            return base;
        }
        return base.substring(0, base.length() - 1);
    }

    /**
     * 候选歌名：拿当前查询串在曲库里筛，再按曲名去重取前 {@link #MAX_SUGGESTIONS} 条。
     *
     * <p><b>为什么按曲名去重而不是按路径</b>：候选条是给人点着播的，
     * 同一首歌在两块盘各一份时显示两行一样的字没有意义（曲目本身不同，但用户看到的字一样）。
     *
     * <p><b>查询串为空时返回空表</b>：空查询等于「全部曲目」，
     * 把整个曲库塞进 6 格候选里，用户按一下 DOWN 就跳到随机一首——那不是搜索。
     *
     * @param songs 曲库快照；{@code null} 返回空表
     * @param query 查询串
     * @param limit 最多几条；≤0 时用 {@link #MAX_SUGGESTIONS}
     * @return 候选曲目；永不为 {@code null}
     */
    public static List<LocalSong> suggestions(List<LocalSong> songs, String query, int limit) {
        List<LocalSong> out = new ArrayList<LocalSong>();
        String keyword = safe(query);
        if (keyword.trim().isEmpty()) {
            return out;
        }
        int max = limit <= 0 ? MAX_SUGGESTIONS : limit;
        List<LocalSong> matched = MusicSearchIndex.search(songs, keyword);
        List<String> seen = new ArrayList<String>();
        for (int i = 0; i < matched.size() && out.size() < max; i++) {
            LocalSong song = matched.get(i);
            if (song == null) {
                continue;
            }
            String title = song.title == null ? "" : song.title.trim();
            if (seen.contains(title)) {
                continue;
            }
            seen.add(title);
            out.add(song);
        }
        return out;
    }

    /**
     * 结果区该说哪一句（空态判据）。
     *
     * @param query 查询串
     * @param hits  命中条数
     * @return 0 = 还没输入（不判空态）；1 = 搜了但没命中；2 = 有结果
     */
    public static int stateOf(String query, int hits) {
        if (safe(query).trim().isEmpty()) {
            return 0;
        }
        return hits > 0 ? 2 : 1;
    }

    /** 查询串打给人看的样子（空串显示占位提示，由界面决定文案）。 */
    public static String displayOf(String query) {
        return safe(query);
    }

    /** null → 空串。 */
    private static String safe(String query) {
        return query == null ? "" : query;
    }
}
