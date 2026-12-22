package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.KeyValueStore;
import com.lykeke.launcher.music.LocalSong;
import com.lykeke.launcher.net.HttpFetcher;

import java.util.ArrayList;
import java.util.List;

/**
 * 远端来源的工厂（业务层给 UI 的唯一出口）。
 *
 * <p>形状与 {@code music/MusicStores} 一致：UI 只 import 本类，不碰 {@code storage} 包、
 * 不自己 {@code new} 数据层实现。这里把三步收起来——
 * {@code KeyValueStore} → {@link SourceStore} → {@link SourceSync} → {@link SourceLibrary}。
 *
 * <p><b>为什么必须是进程单例</b>：{@link SourceStore} 内部有「存储串变了才重解析」的缓存。
 * 两个实例指向同一份偏好时虽会各自重读而保持一致，但「添加来源页写完 → 曲库页要立刻看到」
 * 这条路径若各持一个实例，用户加完 NAS 回到曲库页还得等下次冷启动。
 *
 * <p><b>context 为 null 时返回 null</b>：没有 Context 就拿不到落盘源，造一个纯内存的
 * 来源表会让用户填完地址、下次进页面就没了——那比「显示错误态」更坏。调用方判空后显示错误态。
 *
 * <p><b>线程</b>：{@code volatile} + 双检锁，UI 与同步回调同时首次调用也只有一个实例。
 */
public final class SourceStores {

    private static volatile SourceLibrary instance;

    private SourceStores() {
    }

    /**
     * 远端来源门面，进程单例。
     *
     * @param media 落盘介质；{@code null} 时返回 {@code null}（调用方显示错误态）
     * @return 门面；参数为空时返回 {@code null}
     */
    public static SourceLibrary of(KeyValueStore media) {
        if (media == null) {
            return null;
        }
        if (instance == null) {
            synchronized (SourceStores.class) {
                if (instance == null) {
                    instance = create(media);
                }
            }
        }
        return instance;
    }

    /**
     * 用现成介质造一套<b>独立</b>的门面（不进进程单例）。
     *
     * <p>单测与「临时视图」用它；生产路径用 {@link #of(KeyValueStore)}。
     *
     * <p>同一份介质喂给 {@link SourceIndexStore}：配置与离线索引落在
     * 同一份偏好里，用户删来源、清数据时两者一起走，不会出现「配置没了索引还在」。
     *
     * @param media 落盘介质，不可为 {@code null}
     * @return 新的门面
     */
    public static SourceLibrary create(KeyValueStore media) {
        if (media == null) {
            throw new IllegalArgumentException("media 不能为 null");
        }
        return new SourceLibrary(new SourceStore(media),
                new SourceSync(new HttpFetcher()),
                new SourceIndexStore(media));
    }

    /**
     * 只在本进程里合流一次（给曲库页调用的便捷入口）。
     *
     * @param library 门面
     * @param locals  本机曲库
     * @return 合流列表；{@code library} 为 {@code null} 时原样返回本机曲目
     */
    public static List<MergedSong> mergeOrLocal(SourceLibrary library, List<LocalSong> locals) {
        if (library != null) {
            return library.merged(locals);
        }
        List<MergedSong> out = new ArrayList<MergedSong>();
        if (locals != null) {
            for (LocalSong song : locals) {
                if (song != null) {
                    out.add(MergedSong.ofLocal(song));
                }
            }
        }
        return out;
    }
}

