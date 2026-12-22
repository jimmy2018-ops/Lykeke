package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.data.StorageEvents;
import com.lykeke.launcher.data.StorageVolumes;

/**
 * 本地曲库（业务领域层）：扫盘、排序、曲目标题的兜底文案。
 *
 * <p><b>为什么从 {@code MusicPageController} 里搬出来</b>：扫盘在<b>首屏之后</b>才跑，
 * 与「播放编排」是两条生命期完全不同的路径——前者是"进页面后台慢慢扫"，
 * 后者是"用户点一下就动"。混在一个类里的直接后果是控制器里既存着播放状态
 * 又存着扫描状态，谁都不敢释放谁。拆开后，控制器只持有 {@link #songs()}
 * 这一个只读视图，扫描自己的进度与回调全在本类内。
 *
 * 监听卷变化，挂上 / 拔掉都重扫一次曲库——拔盘后 MediaStore 的行会被系统删掉，
 * 重扫即得到「歌没了」的结果；插盘后媒体库若没索引它，重扫走
 * {@link LocalMusicScanner} 的直扫兜底把人肉扫到的歌补上。
 *
 * <p><b>线程</b>：扫描跑在调用方给的 IO 线程上，结果经 {@code Handler} 切回主线程，
 * 再由 {@link Sink} 交给 UI。本类不自己起线程；重扫请求也一律转交同一条 IO 线程，
 * 绝不在广播回调（主线程）里做 IO。
 */
public final class LocalLibrary {

    /** 曲库变化出口（主线程）。 */
    interface Sink {
        /**
         * 曲库更新（扫描中会多次回调）。
         *
         * @param songs 当前已扫到的全部曲目（只读快照）
         */
        void onSongs(java.util.List<LocalSong> songs);

        /** 扫描结束。 */
        void onFinished(int total);
    }

    /** 一次扫描也不能动。 */
    private final LocalMusicScanner scanner;
    private final StorageVolumes volumes;
    private final java.util.List<LocalSong> songs = new java.util.ArrayList<LocalSong>();
    /**
     * 是否正在扫。
     *
     * <p><b>为什么是 volatile</b>：读写发生在两个线程上——{@code scanIfNeeded} 由主线程
     * 调（界面点播放时兜底扫一次），{@link #rescan} 与收尾的 {@code onFinished}
     * 在 IO 线程上跑。不加 volatile 时主线程可能看不到「已经在扫」，
     * 于是并发起第二次扫描，两路结果互相覆盖。
     */
    private volatile boolean scanning;
    /** 已 {@link #release}：此后不再接受任何新的扫描请求。 */
    private volatile boolean released;
    private int index = -1;

    LocalLibrary(Context context, int sdkInt) {
        this.scanner = new LocalMusicScanner(context, sdkInt);
        this.volumes = new StorageVolumes(context, sdkInt);
    }

    /** 当前曲目快照（只读）。 */
    java.util.List<LocalSong> songs() {
        return songs;
    }

    /** 曲目数量。 */
    int size() {
        return songs.size();
    }

    /** 当前下标；{@code -1} 表示还没播过。 */
    int index() {
        return index;
    }

    /** 记下当前下标（由控制器在真的起播后回写）。 */
    void setIndex(int value) {
        this.index = value;
    }

    /** 当前曲目；没在播或曲库为空返回 null。 */
    LocalSong current() {
        return index >= 0 && index < songs.size() ? songs.get(index) : null;
    }

    /** 是否已扫到曲目。 */
    boolean isEmpty() {
        return songs.isEmpty();
    }

    /**
     * 开始监听 U 盘插拔；重复调用先停后起。
     *
     * <p>回调在主线程，只把「重扫」这件事转交给 {@code io}——控制器持有线程，
     * 本类不自己起第二条。
     *
     * @param io   扫盘用的后台执行器
     * @param main 主线程 Handler
     * @param sink 曲库出口
     */
    void startWatching(final java.util.concurrent.Executor io,
                       final android.os.Handler main, final Sink sink) {
        volumes.startWatch(new StorageEvents.Listener() {
            @Override
            public void onStorageChanged(final boolean rescan) {
                if (!rescan || released) {
                    return;
                }
                // 提交可能被拒（页面关闭时 io 已 shutdown）；那是正常收尾，不是故障
                try {
                    io.execute(new Runnable() {
                        @Override
                        public void run() {
                            rescan(io, main, sink);
                        }
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) {
                    // 执行器已关闭：此时页面已走，不需要再扫
                }
            }
        });
    }

    /**
     * 收尾：停掉插拔监听，并请求中止正在跑的那一次扫描。
     *
     * <p><b>为什么要中止扫描</b>：页面关闭后曲库没人看，让扫盘继续跑完是白烧 IO
     * 与电量（车机上拔钥匙前的那几秒最明显）。中止是协作式的——
     * 正在读的那个文件会读完，之后的循环立刻退出。
     *
     * <p>可重复调用；未在监听 / 未在扫描时无副作用。
     */
    void release() {
        released = true;
        volumes.stopWatch();
        scanner.cancel();
    }

    /**
     * 需要时扫一次（已有曲目或正在扫就什么都不做）。
     *
     * 结果落在 {@link LocalScanCache}；曲库页后到时若还自己从零扫一遍，
     * 用户就要再等一次 IO 才看得见歌。所以这里先问缓存：有结果就直接领走
     * （{@link #adoptCached}），没有才真扫。
     *
     * @return true 表示本次真的起了新扫描（领缓存不算起扫描）
     */
    boolean scanIfNeeded(java.util.concurrent.Executor io, android.os.Handler main, final Sink sink) {
        if (released || scanning) {
            return false;
        }
        if (!songs.isEmpty()) {
            //
            // 当时把 scanIfNeeded() 提到了 started 守卫之前。但这里还留着一条
            // 更早的早退：songs 非空就直接 return false，于是第二次及以后打开
            // 曲库页（或先扫完再挂的监听者）永远收不到 onSongs——实测 songs=1、
            // 界面仍停在「曲库是空的 / 0 首」。
            //
            // 回放走 main.post：songs 的读写只在主线程（与 startScan 的清空同一条纪律），
            // 且和 adoptCached 一样要发两次（第二次让「与上一批相同」的收尾判定成立）。
            replay(main, sink);
            return false;
        }
        if (adoptCached(main, sink)) {
            return false;
        }
        return startScan(io, main, sink, false);
    }

    /**
     *
     * <p>与 {@link #adoptCached} 同一套「发两次 + 收尾」协议：曲库页靠
     * 「{@code onSongs} 收到了与上一批相同的表」判收尾，只发一次会永远停在「正在扫描…」。
     */
    private void replay(android.os.Handler main, final Sink sink) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (released) {
                    return;             // 排队期间页面关了：不往已销毁的视图上打回调
                }
                sink.onSongs(songs);
                sink.onSongs(songs);
                sink.onFinished(songs.size());
            }
        });
    }

    /**
     * 领走启动预热的结果（有就直接用，不必再扫）。
     *
     * <p><b>为什么在 {@code main.post} 里领</b>：{@link #songs} 只在主线程被改
     * （与 {@link #startScan} 的清空同一条纪律），领缓存也照办。
     *
     * <p><b>为什么领完还要再发一次 {@code onFinished}</b>：曲库页靠
     * 「{@code onSongs} 收到了与上一批相同的表」判收尾（见 {@code MusicLibraryScanState}），
     * 而这里只发一次表、不会再发第二遍相同内容——若不补一次收尾回放，
     * 空曲库的情形会永远停在「正在扫描…」。所以先发一次表，再原样发一次。
     *
     * @return true 表示缓存里有可用的结果，已经交给 sink
     */
    private boolean adoptCached(android.os.Handler main, final Sink sink) {
        if (!LocalScanCache.hasReusableResult(LocalScanCache.settled(), LocalScanCache.size())) {
            return false;
        }
        final java.util.List<LocalSong> cached = LocalScanCache.snapshot();
        main.post(new Runnable() {
            @Override
            public void run() {
                if (released) {
                    return;             // 排队期间页面关了：不往已销毁的视图上打回调
                }
                songs.clear();
                songs.addAll(cached);
                sink.onSongs(songs);
                // 收尾回放：让曲库页的「这批与上批相同」判定成立（见方法注释）
                sink.onSongs(songs);
                sink.onFinished(songs.size());
            }
        });
        return true;
    }

    /**
     * 重扫一次（U 盘插拔后）：先清空旧结果再扫。
     *
     * <p><b>为什么要清空</b>：拔盘后系统已把对应行从 MediaStore 里删掉，
     * 若只做「追加」式的重扫，列表里会永久留着已经不存在的歌，点一下就播失败。
     *
     * <p><b>清空也走主线程</b>：{@link #songs} 只在一个线程上被改，读者（界面）
     * 就不会看到「清到一半」的列表；后台线程碰它只会制造竞态。
     *
     * <p>正在扫描时直接返回：那一次扫完自然反映最新卷状态，
     * 再叠一次只会让两路结果互相覆盖。
     */
    void rescan(java.util.concurrent.Executor io, android.os.Handler main, final Sink sink) {
        if (released || scanning) {
            return;
        }
        startScan(io, main, sink, true);
    }
    /**
     * 起一次扫描：结果切回主线程累加，最后回调 onFinished。
     *
     * <p>标志位的置位在<b>提交任务之前</b>完成：{@code scanOn} 可能在调用方线程上
     * 同步跑完整个扫描，若等到提交之后再置位就会漏掉「已经扫完」这件事，
     * {@code scanning} 永远停在 true、此后任何一次重扫都被挡掉。
     *
     * @param clearFirst true 表示先清空旧曲目（重扫路径）
     * @return true 表示这次真的提交了扫描
     */
    private boolean startScan(java.util.concurrent.Executor io, android.os.Handler main,
                              final Sink sink, boolean clearFirst) {
        if (released) {
            return false;
        }
        scanning = true;
        if (clearFirst) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    songs.clear();
                    index = -1;
                }
            });
        }
        scanner.scanOn(io, new ILocalMusicScanner.ScanCallback() {
            @Override
            public void onBatch(final java.util.List<LocalSong> batch) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        songs.addAll(batch);
                        // 打开曲库时若缓存已收尾，就能省掉这一遍 IO。
                        LocalScanCache.publish(songs);
                        sink.onSongs(songs);
                    }
                });
            }

            @Override
            public void onFinished(final int total) {
                scanning = false;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        LocalScanCache.settle(songs);
                        sink.onSongs(songs);
                        sink.onFinished(total);
                    }
                });
            }
        });
        return true;
    }

    /** 扫描结束后判断要不要给一句"选一首"的提示。 */
    boolean needsPickHint(int total) {
        return total > 0 && index < 0;
    }
}
