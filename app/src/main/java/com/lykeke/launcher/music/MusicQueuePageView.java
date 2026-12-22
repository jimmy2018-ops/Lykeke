package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import com.lykeke.launcher.R;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>信息结构</b>：队列<b>按组</b>显示——每组一条组头（「专辑 · 叶惠美」+ 「3 首」），
 * 组内照旧一行一首（曲名 / 歌手–专辑 / 时长），<b>当前曲高亮</b>；
 * 动作条上是上移 / 下移 / 移除 / 清空四项。
 *
 * 全由 {@link QueueGrouping#sections(List)} 给出，本页只按
 * 「组头 → 组内行 → 组头 → 组内行」的顺序铺。界面自己再判一次「下一行是不是同组」
 * 就是把切段规则复制一份，两处迟早不一致。
 *
 * <p><b>跨组不许拖动</b>：{@link QueueGrouping#sameSection} 说不行就不行——
 * 上移 / 下移到组边界时停住（与「到队列头尾停住」是同一种已有行为，不算新交互）。
 * 数据层 {@link PlayQueue#move} 也会拒绝一次，两边同一口径。
 *
 * <p><b>数据一律来自 {@link PlayQueue}</b>：顺序、当前下标、上移下移、移除、清空
 * 全部由那个值对象算（纯 Java、可 JVM 单测）。本页<b>不自己算下标</b>
 * （派单 §3.2 的硬要求）——移动 / 移除之后当前曲的身份由 {@code PlayQueue} 自己修正。
 *
 * <p><b>五态</b>：正常 / 空（队列是空的）/ 错误（读不了或写不进）/ 加载（正在读）。
 *
 * <p><b>方向键</b>：上下在列表内逐首走（<b>组头会被跳过</b>——它是说明，不是一条数据）；
 * 左右在 body 与行尾动作片之间走；确定键 = 跳到这一首并起播。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicQueuePageView extends MusicCollectionPageView {

    /** 队列的真相（纯 Java 值对象）。 */
    private PlayQueue queue;
    /** 曲库快照（按 path 查元数据用）。 */
    private List<LocalSong> library = Collections.emptyList();
    /** 当前队列的曲目路径（快照，便于渲染）。 */
    private List<String> paths = Collections.emptyList();
    /**
     *
     * <p>与 {@link #paths} 同一拍更新：两者不同步就会出现「组头说 3 首、下面摆了 2 行」
     * 这种一眼假的画面。所以刷新只走 {@link #reload()} 一处。
     */
    private List<QueueGrouping.Section> sections = Collections.emptyList();
    /** 读队列失败。 */
    private boolean broken;

    /**
     * @param context 宿主上下文
     * @param queue   队列的真相；为 null 时本页显示错误态（不崩）
     */
    public MusicQueuePageView(Context context, PlayQueue queue) {
        super(context);
        this.queue = queue;
        LayoutInflater.from(context).inflate(R.layout.page_music_collection, this, true);
        // 顺序要紧：先 onPageReady()（捡起视图），再 setTitle（填标题）。
        // 反过来的话标题会被静默丢掉——队列页整屏没有「播放队列」那四个字。
        onPageReady();
        setTitle(R.string.music_queue_title);
        reload();
    }

    /** 曲库快照更新：按路径查元数据用。 */
    public void setLibrary(List<LocalSong> songs) {
        library = emptyIfNull(songs);
        reload();
    }

    // ---------------- 五态文案：这一页有自己的一套 ----------------
    //
    // 基类默认给的是**收藏页**的那三组文案。队列页不覆写的话，
    // 空的时候屏幕上写着「还没有收藏」——用户根本不知道自己在看队列还是在看收藏。
    // （实拍抓出来的：队列页空态写的是「还没有收藏」。）

    @Override
    protected int emptyTitleRes() {
        return R.string.music_queue_empty_title;
    }

    @Override
    protected int emptyHintRes() {
        return R.string.music_queue_empty_hint;
    }

    @Override
    protected int errorTitleRes() {
        return R.string.music_queue_error_title;
    }

    @Override
    protected int errorHintRes() {
        return R.string.music_queue_error_hint;
    }

    @Override
    protected int loadingTitleRes() {
        return R.string.music_queue_loading_title;
    }

    @Override
    protected int loadingHintRes() {
        return R.string.music_queue_loading_hint;
    }

    /** 装上队列（控制器恢复完队列后交给本页）。 */
    public void setQueue(PlayQueue value) {
        queue = value;
        reload();
    }

    /** 重读队列并重画（路径表与段序列在同一拍更新，见 {@link #sections} 的注释）。 */
    public void reload() {
        broken = queue == null;
        paths = broken ? Collections.<String>emptyList() : queue.tracks();
        sections = broken ? Collections.<QueueGrouping.Section>emptyList()
                : QueueGrouping.sections(queue.groups());
        markFailed(broken);
        markLoading(false);
        markEmpty(!broken && paths.isEmpty());
        refresh();
    }

    /**
     * 铺行：一段一条组头，组内每首一行（当前曲高亮，行尾一枚「移除」）。
     *
     * <p>组头 <b>不可获焦</b>（见 {@link MusicQueueGroupRows} 的类注释），
     * 所以行容器里「第几个子视图」与「第几首」不是一回事——
     * {@link #dataIndexOfRow(int)} 负责换算。
     */
    @Override
    protected void renderContent() {
        if (broken) {
            return;
        }
        for (QueueGrouping.Section section : sections) {
            rows().addView(MusicQueueGroupRows.header(getContext(),
                    MusicQueueGroupRows.labelOf(getContext(), section.group),
                    section.count, night));
            for (int i = section.start; i < section.end(); i++) {
                renderTrackRow(i);
            }
        }
    }

    /** 铺一首曲目所在的那一行。 */
    private void renderTrackRow(int index) {
        final String path = paths.get(index);
        final LocalSong song = findByPath(path);
        final boolean current = index == (queue == null ? -1 : queue.index());
        rows().addView(MusicCollectionRows.queueRow(getContext(), song, path, current,
                rowBackgroundRes(), night,
                getContext().getString(R.string.music_action_queue_remove),
                new MusicCollectionRows.OnSongAction() {
                    @Override
                    public void run(LocalSong picked) {
                        playAt(path);
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        removeFocused();
                    }
                }));
    }

    /**
     * 铺动作条：上移 / 下移 / 移除 / 清空。
     *
     * <p>四个动作**全部交给宿主**（{@link Command} 出口）：队列的落盘与「当前曲跟着走」
     * 是队列宿主的职责（{@code PlayQueue} + 控制器），本页只发意图。
     * 页自己改队列会绕过落盘——用户改完顺序，重启就没了。
     */
    @Override
    protected void renderActions() {
        if (actions() == null) {
            return;
        }
        actions().removeAllViews();
        // **队列是空的时候，「上移 / 下移 / 移除」不画**
        // 没有行就没有作用对象——画出来按了没反应是本工程明令禁止的坑。
        //
        // 「清空队列」**照画**：空队列上按它是「清空一个已经是空的队列」，
        // 那是**有对象**的（队列本身就是对象），按了没反应才是坑。
        if (paths.isEmpty()) {
            addClearAction();
            return;
        }
        addAction(R.string.music_action_queue_up, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                move(-1);
            }
        });
        addAction(R.string.music_action_queue_down, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                move(1);
            }
        });
        addAction(R.string.music_action_queue_remove, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                removeFocused();
            }
        });
        addClearAction();
    }

    /** 动作条里的「清空队列」（与有没有行无关）。 */
    private void addClearAction() {
        addAction(R.string.music_action_queue_clear, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearQueue();
            }
        });
    }

    /**
     * 这一页有**几行数据**（队列长度）。
     *
     * <p>为什么要按数据数而不是行容器：空态 / 错误态 / 加载态下行容器是空的，
     * 行容器里还夹着组头，更数不得。
     *
     * @return 队列长度
     */
    @Override
    protected int dataRowCount() {
        return paths.size();
    }

    /**
     *
     * <p>行容器里除曲目行外还夹着组头，组头不占队列下标。这里数「这个子视图之前
     * 有几条<b>曲目行</b>」——判据是「有没有正文焦点站」，与基类筛行同一口径。
     *
     * @param rowIndex 行容器里的子视图下标
     * @return 对应的队列下标；该子视图不是曲目行（组头）时返回 {@code -1}
     */
    @Override
    protected int dataIndexOfRow(int rowIndex) {
        if (rows() == null || rowIndex < 0 || rowIndex >= rows().getChildCount()) {
            return -1;
        }
        int seen = 0;
        for (int i = 0; i < rowIndex; i++) {
            if (isTrackRow(rows().getChildAt(i))) {
                seen++;
            }
        }
        return isTrackRow(rows().getChildAt(rowIndex)) ? seen : -1;
    }

    /**
     * 这个子视图是不是一条曲目行。
     *
     * <p>判据是「有一个可获焦的子视图」——与基类 {@code bodyOfRow} 挑正文站的口径一致。
     * 组头整个是不可获焦的（{@link MusicQueueGroupRows} 里显式设了），所以这条判据分得开。
     */
    private static boolean isTrackRow(View row) {
        if (!(row instanceof android.view.ViewGroup)) {
            return false;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) row;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (group.getChildAt(i).isFocusable()) {
                return true;
            }
        }
        return false;
    }

    /** 动作条里加一枚动作片。 */
    private void addAction(int labelRes, View.OnClickListener listener) {
        actions().addView(MusicCollectionRows.actionChip(getContext(),
                getContext().getString(labelRes), rowBackgroundRes(), night ? 1 : 0,
                MusicCollectionRows.BAR_ACTION_HEIGHT_DP, listener));
    }

    /**
     * 上移 / 下移：把「第几行要挪」交给宿主（它才是队列的宿主，落盘在那儿）。
     *
     * 表现就是已有的「到头了停住」——跨组挪一首会让那一组的组头当场变成假的。
     */
    private void move(int delta) {
        int from = rememberedRowIndex();
        if (from < 0) {
            return;
        }
        int target = from + delta;
        if (target < 0 || target >= paths.size()) {
            return;
        }
        if (!QueueGrouping.sameSection(sections, from, target)) {
            return;
        }
        send(delta < 0 ? COMMAND_MOVE_UP : COMMAND_MOVE_DOWN, from);
    }

    /** 移除某一首（按路径找下标，交给宿主）。 */
    private void removeTrack(String path) {
        int index = indexOf(path);
        if (index < 0) {
            return;
        }
        send(COMMAND_REMOVE, index);
    }

    /** 移除记忆行的那一首。 */
    private void removeFocused() {
        int index = rememberedRowIndex();
        if (index < 0 || index >= paths.size()) {
            return;
        }
        removeTrack(paths.get(index));
    }

    /** 清空队列。 */
    private void clearQueue() {
        send(COMMAND_CLEAR, -1);
    }

    // 注：原来还有一个 afterQueueChanged()（动作之后重画），
    // 队列动作**全部交给宿主**之后本页不再需要它——宿主改完队列会自己
    // 调 setQueue()，那一路已经会重画。零调用，删掉了。

    /**
     * 队列动作出口（由宿主注入：落盘与播放跟随都在那一侧）。
     *
     * <p><b>带下标</b>：宿主拿到的是「动第几行」而不是「动焦点那一行」——
     * 行尾那枚「移除」动的就是它**自己所在那一行**，不一定是焦点所在行
     * （用户可以左右走到行尾的动作片上，那一行就是焦点行；但两处都指向同一行时
     * 传下标才不会有歧义）。
     *
     * <p>下标是<b>队列下标</b>（组头不算一行），见 {@link #dataIndexOfRow(int)}。
     */
    public interface Command {
        /**
         * 用户按了一个队列动作。
         *
         * @param command 动作码：{@link MusicQueuePageView#COMMAND_MOVE_UP} 等
         * @param index   作用的行下标；清空动作传 {@code -1}
         */
        void run(int command, int index);
    }

    /** 上移一行。 */
    public static final int COMMAND_MOVE_UP = 1;
    /** 下移一行。 */
    public static final int COMMAND_MOVE_DOWN = 2;
    /** 移除一行。 */
    public static final int COMMAND_REMOVE = 3;
    /** 清空整个队列。 */
    public static final int COMMAND_CLEAR = 4;

    private Command command;

    /** 装上队列动作出口。 */
    public void setCommand(Command value) {
        command = value;
    }

    /** 发一个队列动作（作用于第 index 行；{@code -1} 表示与行无关）。 */
    private void send(int code, int index) {
        if (command != null) {
            command.run(code, index);
        }
    }

    /**
     * 跳到某一首并起播。
     *
     * <p><b>队列游标由控制器挪</b>（{@code playQueuePath} 内部会
     * 「把游标移到这一项 + 按曲库下标起播」）。本页<b>不改游标</b>——
     * 游标是 {@link PlayQueue} 的内部状态，页自己改就多了一个真相：
     * 控制器挪过的游标与页记的那份不一致时，高亮就停在错的行上。
     *
     * <p>本页只做一件事：确认这一项在队列里（不在就是脏数据，不发请求）。
     *
     * @param path 要播的那一项的路径
     */
    private void playAt(String path) {
        if (path == null || indexOf(path) < 0) {
            return;
        }
        if (playRequest != null) {
            playRequest.onPlayRequested(path);
        }
    }

    /** 起播出口（由宿主注入：页面不认识控制器）。 */
    public interface PlayRequest {
        /**
         * 用户点了队列里的某一首。
         *
         * @param path 曲目路径（队列里的身份就是路径）
         */
        void onPlayRequested(String path);
    }

    private PlayRequest playRequest;

    /** 装上起播出口。 */
    public void setPlayRequest(PlayRequest request) {
        playRequest = request;
    }

    /** 按路径在曲库快照里找曲目；找不到返回 null。 */
    private LocalSong findByPath(String path) {
        if (path == null) {
            return null;
        }
        for (LocalSong song : library) {
            if (song != null && path.equals(song.path)) {
                return song;
            }
        }
        return null;
    }

    /** 路径在队列里的下标；不在返回 -1。 */
    private int indexOf(String path) {
        for (int i = 0; i < paths.size(); i++) {
            if (paths.get(i).equals(path)) {
                return i;
            }
        }
        return -1;
    }

    /** 当前段序列（取证页与单测读它核对组头）。 */
    List<QueueGrouping.Section> sections() {
        return Collections.unmodifiableList(sections);
    }

    /** 返回：交给宿主（回到音乐页）。 */
    @Override
    protected void onBackPressed() {
        if (closeRequest != null) {
            closeRequest.run();
        }
    }

    /** 关闭出口（由宿主注入）。 */
    public interface CloseRequest {
        /** 用户按了返回。 */
        void run();
    }

    private CloseRequest closeRequest;

    /** 装上关闭出口。 */
    public void setCloseRequest(CloseRequest request) {
        closeRequest = request;
    }
}
