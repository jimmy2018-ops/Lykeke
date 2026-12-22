package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 分批器（纯 JVM）：U 盘兜底段「边扫边发」的正确性。
 *
 * <p>三条验收口径：满 {@link ILocalMusicScanner#BATCH_SIZE} 才发一批、
 * 余数在收尾时发出、空结果也要 {@code onFinished(0)}。
 */
public class SongBatcherTest {

    /** 记录回调的桩。 */
    private static final class Recorder implements ILocalMusicScanner.ScanCallback {
        final List<Integer> batchSizes = new ArrayList<Integer>();
        int finishedCalls;
        int total = -1;

        @Override
        public void onBatch(List<LocalSong> batch) {
            batchSizes.add(batch.size());
        }

        @Override
        public void onFinished(int count) {
            finishedCalls++;
            this.total = count;
        }
    }

    private static LocalSong song(int index) {
        return new LocalSong(index, "t" + index, "a", "", 60_000L,
                "/storage/udisk/Music/t" + index + ".mp3", 1024L);
    }

    /** 一批都没满时不会提前发；收尾时余数一次性发出。 */
    @Test
    public void flushesRemainderOnFinish() {
        Recorder recorder = new Recorder();
        SongBatcher batcher = new SongBatcher(recorder);
        for (int i = 0; i < 10; i++) {
            batcher.add(song(i));
        }
        assertTrue(recorder.batchSizes.isEmpty());
        batcher.finish();
        assertEquals(1, recorder.batchSizes.size());
        assertEquals(Integer.valueOf(10), recorder.batchSizes.get(0));
        assertEquals(10, recorder.total);
        assertEquals(1, recorder.finishedCalls);
    }

    /** 正好一批：add 到 BATCH_SIZE 时立刻发出，收尾只报总数、不再发空批。 */
    @Test
    public void emitsExactlyWhenBatchFull() {
        Recorder recorder = new Recorder();
        SongBatcher batcher = new SongBatcher(recorder);
        for (int i = 0; i < ILocalMusicScanner.BATCH_SIZE; i++) {
            batcher.add(song(i));
        }
        assertEquals(1, recorder.batchSizes.size());
        assertEquals(Integer.valueOf(ILocalMusicScanner.BATCH_SIZE), recorder.batchSizes.get(0));
        batcher.finish();
        assertEquals(1, recorder.batchSizes.size());
        assertEquals(ILocalMusicScanner.BATCH_SIZE, recorder.total);
    }

    /** 多批：每批不超过 BATCH_SIZE，各批之和等于总数。 */
    @Test
    public void splitsIntoSeveralBatches() {
        Recorder recorder = new Recorder();
        SongBatcher batcher = new SongBatcher(recorder);
        int count = ILocalMusicScanner.BATCH_SIZE * 2 + 7;
        for (int i = 0; i < count; i++) {
            batcher.add(song(i));
        }
        batcher.finish();
        assertEquals(3, recorder.batchSizes.size());
        assertEquals(Integer.valueOf(ILocalMusicScanner.BATCH_SIZE), recorder.batchSizes.get(0));
        assertEquals(Integer.valueOf(ILocalMusicScanner.BATCH_SIZE), recorder.batchSizes.get(1));
        assertEquals(Integer.valueOf(7), recorder.batchSizes.get(2));
        assertEquals(count, recorder.total);
    }

    /** 空结果：一批都不发，但 onFinished(0) 必须到——界面靠它显示「没扫到音乐」。 */
    @Test
    public void emptyScanStillFinishes() {
        Recorder recorder = new Recorder();
        new SongBatcher(recorder).finish();
        assertTrue(recorder.batchSizes.isEmpty());
        assertEquals(0, recorder.total);
        assertEquals(1, recorder.finishedCalls);
    }

    /** null 曲目被忽略，不会占一批的位置。 */
    @Test
    public void ignoresNullSongs() {
        Recorder recorder = new Recorder();
        SongBatcher batcher = new SongBatcher(recorder);
        batcher.add(null);
        batcher.add(null);
        batcher.add(song(1));
        batcher.finish();
        assertEquals(1, recorder.batchSizes.size());
        assertEquals(Integer.valueOf(1), recorder.batchSizes.get(0));
        assertEquals(1, recorder.total);
    }

    /** 发出去的批是快照：之后再 add 不会改变已经交给界面那一批的内容。 */
    @Test
    public void deliveredBatchIsSnapshot() {
        final List<List<LocalSong>> delivered = new ArrayList<List<LocalSong>>();
        SongBatcher batcher = new SongBatcher(new ILocalMusicScanner.ScanCallback() {
            @Override
            public void onBatch(List<LocalSong> batch) {
                delivered.add(batch);
            }

            @Override
            public void onFinished(int total) {
            }
        });
        for (int i = 0; i < ILocalMusicScanner.BATCH_SIZE; i++) {
            batcher.add(song(i));
        }
        int deliveredSize = delivered.get(0).size();
        batcher.add(song(999));
        assertEquals(deliveredSize, delivered.get(0).size());
    }
}
