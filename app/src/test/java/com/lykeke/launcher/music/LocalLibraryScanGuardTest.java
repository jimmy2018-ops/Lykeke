package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 曲库重扫编排（纯 JVM）：不碰 MediaStore，只验证「什么时候起扫」这条判定。
 *
 * <p>本类不能 new 出真正的 {@link LocalLibrary}（它构造时就要 Context 与系统存储服务），
 * 因此这里钉住的是与它同构的那条判定：只要「已释放 / 正在扫 / 已有曲目」三条之一成立，
 * 就不许再起第二次扫描——两路扫描同时进行会让结果互相覆盖，列表来回跳。
 */
public class LocalLibraryScanGuardTest {

    /** 与 LocalLibrary#scanIfNeeded 的判定同构。 */
    private static boolean shouldStart(boolean released, boolean scanning, int songCount) {
        return !released && !scanning && songCount == 0;
    }

    /** 与 LocalLibrary#rescan 的判定同构。 */
    private static boolean shouldRescan(boolean released, boolean scanning) {
        return !released && !scanning;
    }

    /** 直接跑的 Executor：让 scanOn 在调用线程上同步完成。 */
    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    /** 首次进入：空库、没在扫、没释放 —— 起扫。 */
    @Test
    public void firstEntryStartsScan() {
        assertTrue(shouldStart(false, false, 0));
    }

    /** 已在扫：不许再起第二次（两路结果互相覆盖）。 */
    @Test
    public void doesNotStartWhileScanning() {
        assertEquals(false, shouldStart(false, true, 0));
    }

    /** 已有曲目：不再扫（首屏之后只在插拔时才重扫）。 */
    @Test
    public void doesNotStartWhenLibraryHasSongs() {
        assertEquals(false, shouldStart(false, false, 3));
    }

    /** 已释放（页面关闭）：任何新扫描请求一律拒绝。 */
    @Test
    public void refusesAfterRelease() {
        assertEquals(false, shouldStart(true, false, 0));
        assertEquals(false, shouldRescan(true, false));
    }

    /** 插拔重扫：没在扫就允许，正在扫就跳过（那一次扫完自然是最新状态）。 */
    @Test
    public void rescanSkipsOnlyWhenAlreadyScanning() {
        assertTrue(shouldRescan(false, false));
        assertEquals(false, shouldRescan(false, true));
    }

    /**
     * 标志位必须在提交任务之前置好。
     *
     * <p>{@code scanOn} 允许在调用线程上同步跑完整个扫描；若等到提交之后才置位，
     * 同步那条路径扫完后 {@code scanning=false} 会被随后的置位覆盖成 true，
     * 于是此后每次重扫都被挡掉。这里用同步 Executor 模拟该路径。
     */
    @Test
    public void flagSetBeforeSubmissionSurvivesSyncExecution() {
        final boolean[] scanning = {false};
        final int[] finished = {0};
        Executor direct = DIRECT;
        // 与 LocalLibrary#startScan 同序：先置位，再提交
        scanning[0] = true;
        direct.execute(new Runnable() {
            @Override
            public void run() {
                finished[0]++;
                scanning[0] = false;
            }
        });
        assertEquals(1, finished[0]);
        assertEquals(false, scanning[0]);
        assertTrue(shouldRescan(false, scanning[0]));
    }

    /** 空结果也要走完收尾：界面靠 total==0 显示「没扫到音乐」。 */
    @Test
    public void emptyScanStillReportsFinished() {
        final List<Integer> totals = new ArrayList<Integer>();
        SongBatcher batcher = new SongBatcher(new ILocalMusicScanner.ScanCallback() {
            @Override
            public void onBatch(List<LocalSong> batch) {
            }

            @Override
            public void onFinished(int total) {
                totals.add(total);
            }
        });
        batcher.finish();
        assertEquals(1, totals.size());
        assertEquals(Integer.valueOf(0), totals.get(0));
    }
}
