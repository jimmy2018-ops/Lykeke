package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 本地曲库的搜索索引（业务领域层纯函数，零 {@code android.*}）。
 *
 * <p><b>补的是什么</b>：曲库页此前没有任何搜索入口。搜「晴天」要么靠用户自己在
 * 上百行里滚，要么走设置页那张与音乐页毫无关系的在线检索表单
 * （{@code MusicSearchHelper}，那是另一条功能线，本轮<b>一个字都不改</b>）。
 * 本类是那条「在<b>已经扫出来的本地曲目</b>里筛」的纯计算，界面只需要一个输入框。
 *
 * <p><b>匹配口径</b>（派单 155·B §2.1）：
 * <ul>
 *   <li><b>四个字段</b>：曲名 / 歌手 / 专辑 / 文件名。任一命中即算命中；</li>
 *   <li><b>大小写不敏感</b>：双方都按 {@link Locale#US} 折成小写再比；</li>
 *   <li><b>中文按字匹配</b>：判据是「子串包含」，不做分词——
 *       中文没有词边界，按字取子串正是用户敲「晴」想看到「晴天」的那个行为；</li>
 *   <li><b>多词是「与」</b>：空格切开后<b>每个</b>词都要出现（「周杰伦 晴」= 艺人含周杰伦且命中晴天），
 *       不是「或」。或的语义会让多打一个字反而多出结果，与用户预期相反；</li>
 *   <li><b>顺序稳定</b>：输出保持入参顺序（曲库顺序由 {@link LocalMusicScanner} 的
 *       标题排序定死，见 {@link LocalGrouping} 的同类约定），本类<b>不重排</b>；</li>
 *   <li><b>去重</b>：按路径去重。同一个文件在曲库快照里出现两次只回一条。</li>
 * </ul>
 *
 * <p><b>空关键词返回全部</b>：搜索框没输入时，列表该是「全部曲目」而不是「什么都没有」。
 * 这与「搜了但没命中」是两件事，调用方据返回条数就能区分。
 *
 * <p><b>拼音首字母：本轮跳过</b>。全工程没有拼音工具类
 * （{@code grep 拼音|Pinyin} 只命中两处注释，没有实现），自建一张汉字→声母表是
 * 上千行数据表，属独立一块活。派单 §2.1 写的是「若已有工具类则复用，没有就跳过并注明」——
 * 按此跳过，等后续轮次单独立项。
 *
 * <p><b>文件名为什么去掉扩展名</b>：{@code 晴天.mp3} 如果连扩展名一起进索引，
 * 用户敲 {@code mp3} 会把整个曲库都搜出来——那不是搜索，那是一次误操作。
 */
public final class MusicSearchIndex {

    /** 字段之间的分隔符：用空格而不是空串，避免「歌手的尾字 + 曲名的首字」拼出假命中。 */
    private static final char SEP = ' ';

    private MusicSearchIndex() {
    }

    /**
     * 在曲库里筛出命中的曲目。
     *
     * @param songs   曲库快照；{@code null} 或空表返回空表
     * @param keyword 关键词；{@code null} / 空串 / 全空白返回<b>全部</b>曲目（见类注释）
     * @return 命中曲目，保持入参顺序、按路径去重；永不为 {@code null}
     */
    public static List<LocalSong> search(List<LocalSong> songs, String keyword) {
        List<LocalSong> out = new ArrayList<LocalSong>();
        if (songs == null || songs.isEmpty()) {
            return out;
        }
        List<String> tokens = tokenize(keyword);
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < songs.size(); i++) {
            LocalSong song = songs.get(i);
            if (song == null || !matchesAll(song, tokens)) {
                continue;
            }
            if (!seen.add(identityOf(song))) {
                continue;               // 同一路径已在结果里：只留第一条
            }
            out.add(song);
        }
        return out;
    }

    /**
     * 单曲是否命中（界面的「高亮当前曲是否在结果里」这类判断题用）。
     *
     * @param song    曲目；{@code null} 返回 {@code false}
     * @param keyword 关键词；空词对任何非 null 曲目都算命中（与 {@link #search} 一致）
     * @return true 表示命中
     */
    public static boolean matches(LocalSong song, String keyword) {
        return song != null && matchesAll(song, tokenize(keyword));
    }

    /**
     * 关键词切词：空白（含全角空格）切开、折小写、丢空段。
     *
     * <p>切完为空（没输入 / 只敲了空格）时返回空表，{@link #matchesAll} 把空表读作「全命中」。
     *
     * @param keyword 原始关键词；{@code null} 返回空表
     * @return 小写词表；永不为 {@code null}
     */
    static List<String> tokenize(String keyword) {
        List<String> out = new ArrayList<String>();
        if (keyword == null) {
            return out;
        }
        int start = -1;
        int length = keyword.length();
        for (int i = 0; i <= length; i++) {
            boolean boundary = i == length || Character.isWhitespace(keyword.charAt(i));
            if (boundary) {
                if (start >= 0) {
                    out.add(lower(keyword.substring(start, i)));
                    start = -1;
                }
            } else if (start < 0) {
                start = i;
            }
        }
        return out;
    }

    /**
     * 取文件名（去掉目录与扩展名）。
     *
     * <p>目录名不参与匹配：{@code /storage/udisk/Music/a.mp3} 里的 {@code Music}
     * 是文件夹名，不是这首歌的任何属性，把它算进去会让敲 {@code music} 搜出整个 U 盘。
     *
     * @param path 绝对路径或裸文件名；{@code null} / 空串返回空串
     * @return 不含扩展名的文件名；永不为 {@code null}
     */
    public static String fileName(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);      // dot == 0 是隐藏文件（.mp3）：没有可去的名字
        }
        return name;
    }

    // ---------------- 内部 ----------------

    /** 每个词都要出现在该曲的可搜串里；空词表（没输入）一律算命中。 */
    private static boolean matchesAll(LocalSong song, List<String> tokens) {
        if (tokens.isEmpty()) {
            return true;
        }
        String haystack = haystackOf(song);
        for (int i = 0; i < tokens.size(); i++) {
            if (haystack.indexOf(tokens.get(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    /** 可搜串：曲名 + 歌手 + 专辑 + 文件名，折小写、以空格相接。 */
    private static String haystackOf(LocalSong song) {
        StringBuilder sb = new StringBuilder(64);
        append(sb, song.title);
        append(sb, song.artist);
        append(sb, song.album);
        append(sb, fileName(song.path));
        return sb.toString();
    }

    private static void append(StringBuilder sb, String part) {
        if (part == null || part.isEmpty()) {
            return;                     // 缺字段不占位：多一个空格不会改变子串判定
        }
        if (sb.length() > 0) {
            sb.append(SEP);
        }
        sb.append(lower(part));
    }

    /** 去重键：路径（曲目的唯一身份）；路径缺失时退到「id + 曲名」。 */
    private static String identityOf(LocalSong song) {
        if (song.path != null && !song.path.trim().isEmpty()) {
            return lower(song.path.trim());
        }
        return song.id + "\u0000" + lower(song.title);
    }

    /** 按 {@link Locale#US} 折小写：车机系统语言可能是土耳其语，{@code "I"→"ı"} 会让英文搜索失灵。 */
    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }
}
