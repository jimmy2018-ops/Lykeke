package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 边压边发的分批器（业务领域层）：把「一首一首冒出来的扫盘结果」按
 * {@link ILocalMusicScanner#BATCH_SIZE} 切开交给界面。
 *
 * <p><b>为什么不能先攒全量再切</b>：U 盘上有几千首时，先攒成一个大 List 再
 * {@code subList} 是两倍驻留——而车机的可用堆本来就只有几十 MB。
 * 本类只持有一个不足一批的小缓冲：满了就交出去并清空，任何时刻驻留都不超过
 * {@code BATCH_SIZE} 条。
 *
 * <p><b>空结果也要回调 onFinished(0)</b>：界面用 total==0 显示「没扫到音乐」，
 * 因此 {@link #finish()} 无论有没有发过批都必须走到。
 *
 * <p>本类不做线程切换：调用方在哪个线程喂它，回调就在哪个线程发生。
 */
final class SongBatcher {

    private final ILocalMusicScanner.ScanCallback sink;
    private final List<LocalSong> buffer = new ArrayList<LocalSong>(ILocalMusicScanner.BATCH_SIZE);
    private int total;

    SongBatcher(ILocalMusicScanner.ScanCallback sink) {
        this.sink = sink;
    }

    /**
     * 收一首；凑满一批立刻发出。
     *
     * @param song 曲目；null 直接忽略（遍历侧偶有读不到标签的残缺项）
     */
    void add(LocalSong song) {
        if (song == null) {
            return;
        }
        buffer.add(song);
        if (buffer.size() >= ILocalMusicScanner.BATCH_SIZE) {
            flush();
        }
    }

    /**
     * 收尾：把不满一批的余数发出，再报总数。
     *
     * <p>只应由扫盘器在收尾路径上调一次；重复调用会让 {@code onFinished} 再报一遍。
     */
    void finish() {
        flush();
        sink.onFinished(total);
    }

    /** 把缓冲发出去并清空；空缓冲不发（避免空批打到界面上）。 */
    private void flush() {
        if (buffer.isEmpty()) {
            return;
        }
        total += buffer.size();
        List<LocalSong> batch = new ArrayList<LocalSong>(buffer);
        buffer.clear();
        sink.onBatch(batch);
    }
}
