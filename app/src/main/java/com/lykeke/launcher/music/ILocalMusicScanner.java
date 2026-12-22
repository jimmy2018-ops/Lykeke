package com.lykeke.launcher.music;

import java.util.List;

/**
 * 本地音乐扫盘接口（见 ARCHITECTURE.md 2.7 节）。
 *
 * <p>车机首屏不能卡：实现方必须在自己持有的后台线程上完成 MediaStore 查询，
 * 每凑满一批就回调一次，避免一次性把上千条结果灌进主线程。
 */
public interface ILocalMusicScanner {

    /** 每批回调的歌曲条数。 */
    int BATCH_SIZE = 50;

    /**
     * 后台扫描本地音频，分批回调。
     *
     * <p>调用方需自行保证不在主线程触发（实现方也只应在后台线程执行查询）。
     * 同一实例上的重复调用行为未定义，调用方应自行避免。
     *
     * @param cb 回调，不能为 null；回调可能在实现方的后台线程上被调用
     */
    void scan(ScanCallback cb);

    /** 扫盘结果回调。 */
    interface ScanCallback {
        /** 每 {@value #BATCH_SIZE} 首一回；最后一批可能不足。 */
        void onBatch(List<LocalSong> batch);

        /** 扫描结束，total 为过滤后实际入库的歌曲数（不是文件总数）。 */
        void onFinished(int total);
    }
}
