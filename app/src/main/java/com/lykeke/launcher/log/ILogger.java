package com.lykeke.launcher.log;

/**
 * 本机日志下沉通道（domain 层契约）。
 *
 * <p>车上抓错用：老车机 USB 口常被占用，ADB 不可靠，所以日志必须自己落到 SD 卡。
 * 全项目只用这一个接口，实现可以是 {@link FileLogger}（落盘），也可以是测试里的内存桩。
 *
 * <p>实现约定（实现方必须守住，调用方可以依赖）：
 * <ul>
 *   <li><b>不阻塞主线程</b>：方法立即返回，真正写文件在后台线程；</li>
 *   <li><b>熄火安全</b>：每次写入都 flush 到文件，不留内存缓冲；</li>
 *   <li><b>脱敏</b>：落盘前必须过一遍脱敏，车架号 / 定位 / 账号不进文件；</li>
 *   <li><b>不抛异常</b>：写盘失败只能吞掉，不能把调用方带崩。</li>
 * </ul>
 *
 * <p>分层：本接口与实现都在 domain 层，只依赖 {@code java.io} 与 Android 公开 API，
 * 不碰任何 View。UI 层通过 {@code LogChannel} 拿实例，不自己 new。
 */
public interface ILogger {

    /** 警告：功能降级但还能跑。 */
    void w(String tag, String msg);

    /** 警告带异常：异常栈会被截断后落盘。 */
    void w(String tag, String msg, Throwable t);

    /** 错误：功能失败。 */
    void e(String tag, String msg, Throwable t);

    /** 把队列里剩下的内容立刻写下去（熄火前、退出前调用）。 */
    void flush();

    /** 关闭日志文件；之后的写入直接丢弃，不抛异常。 */
    void close();
}
