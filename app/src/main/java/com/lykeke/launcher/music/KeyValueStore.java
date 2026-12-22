package com.lykeke.launcher.music;

/**
 * 键值落盘抽象：收藏 / 歌单 / 队列这些业务数据的<b>唯一</b>持久化入口。
 *
 * <p><b>为什么要有这一层</b>：业务层要能在 JVM 上单测，就不能 {@code import android.content}
 * 去拿 {@code SharedPreferences}。收藏与歌单的状态是「谁喜欢哪首歌」这种纯数据，
 * 它的存储介质（本机偏好文件、内存表）与业务规则无关，所以拆成一个两方法的接口：
 * 业务类只认 {@link #get} / {@link #put}，介质由数据层 {@link SharedPrefsKeyValueStore} 提供，
 * 单测用内存实现。这样「收藏重复点两次 / 歌单删了又建」这类规则能一条条钉死，
 * 不必真机手点。
 *
 * <p><b>契约</b>：
 * <ul>
 *   <li>{@code key} 为 {@code null} 时 {@link #get} 返回 {@code defValue}、{@link #put} 返回
 *       {@code false}，不抛；</li>
 *   <li>{@link #put} 是<b>同步落盘</b>语义（车机熄火即断电，写完才算数），
 *       返回值就是「这次写有没有成功」；</li>
 *   <li>本接口不做序列化：值的格式（本工程用 JSON 串）由调用方定。</li>
 * </ul>
 */
public interface KeyValueStore {

    /**
     * 读一个键。
     *
     * @param key      键名；{@code null} 视为「读不到」
     * @param defValue 键不存在时的返回值，可以是 {@code null}
     * @return 已落盘的值；不存在时返回 {@code defValue}
     */
    String get(String key, String defValue);

    /**
     * 写一个键并<b>同步</b>落盘。
     *
     * @param key   键名；{@code null} 时直接返回 {@code false}
     * @param value 值；实现负责处理 {@code null}（不得把 {@code null} 交给底层偏好编辑器）
     * @return {@code true} 表示这次写入已经落盘
     */
    boolean put(String key, String value);
}
