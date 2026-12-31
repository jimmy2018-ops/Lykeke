package com.lykeke.launcher.music.source.js;

/**
 * JS 引擎的最小契约：把一份 JSON 交给脚本，把脚本的回答拿回来。
 *
 * <p><b>为什么要有这个接口</b>：真正的实现在 QuickJS 的 native 运行时里，
 * 而那是 Android 专属产物，JVM 单测加载不了。把引擎收成一个「字符串进、字符串出」的
 * 接口之后，上层（{@link JsScriptSourceManager}）的超时、取消、错误分类、状态复位
 * 全部可以对着一个内存假实现测——那些逻辑恰恰是最容易写错的部分。
 *
 * <p><b>回话格式</b>（实现必须遵守，上层据此解析）：
 * <pre>
 *   成功：播放地址原样（{"..."} 或裸地址均可）→ 由 JsSourceProtocol.parseStreamUrl 收口
 *   失败：{"error":"一句人话"}
 * </pre>
 *
 * <p><b>实现约束</b>：
 * <ul>
 *   <li>{@link #requestStream} 是阻塞调用，实现自己负责在引擎的单线程上等待脚本 settle；</li>
 *   <li>实现绝不把异常抛给调用方，一切失败都转成 {@code {"error":...}} 回话；</li>
 *   <li>实现必须保证同一时刻只有一个调用在引擎上跑（QuickJS 的 Context 不是线程安全的）。</li>
 * </ul>
 */
public interface JsEngineHost {

    /** 装载脚本并跑完初始化，失败抛异常。 */
    void load() throws Exception;

    /**
     * 触发一次取流并阻塞等待结果。
     *
     * @param eventJson {@link JsSourceProtocol#requestEventOf} 装配好的事件 JSON
     * @return 回话（契约见类注释）；实现永不为 {@code null}，永不自抛异常
     */
    String requestStream(String eventJson);

    /** 关闭运行时，释放 native 资源。可重复调用。 */
    void close();
}
