package com.lykeke.launcher.domain;

/**
 * {@code policy_control} 这个系统键的读写契约（业务领域层）。
 *
 * <hr>
 * <p><b>为什么抽成接口</b>：真正碰 {@code Settings.Global} 的代码必须 import
 * {@code android.provider.Settings} 与 {@code ContentResolver}，那是平台适配层（{@code data/}）的事；
 * 而「什么时候快照、什么时候写、什么算写成功、写不进去怎么降级」是业务判断，
 * 必须能在 JVM 单测里跑。本接口就是这条缝。
 *
 * <p><b>全工程只允许一个实现</b>（{@code data/NavPolicySettings}），
 * 由 {@code dockoverlay/NavImmersiveWiringTest} 静态扫源码钉死：
 * 除实现文件外，任何 {@code app/src/main/java} 下的源码出现
 * {@code policy_control} 或 {@code Settings.Global} 一律判失败。
 * 这样「顺手在服务里直接写一行」这条路走不通，写入只会有快照与恢复包着的这一处。
 *
 * <p><b>三个方法为什么不是「读一个值」那么简单</b>：{@link #read()} 返回 null 有两种含义——
 * 「这个键本来就没有」与「这次读失败」。二者的后续动作完全相反：前者可以正常快照成 null
 * （恢复时删键），后者<b>必须放弃本次写入</b>——读不出原值就快照，等于把别人的配置写成「空」，
 * 恢复时把那一条彻底抹掉。所以读取成功与否要单独问一句 {@link #lastReadSucceeded()}。
 */
public interface INavPolicyStore {

    /**
     * 读当前值。
     *
     * <p><b>不抛异常</b>：任何失败都落成 null 并让 {@link #lastReadSucceeded()} 返回 false。
     *
     * @return 当前 {@code policy_control}；键不存在时为 null
     */
    String read();

    /**
     * 上一次 {@link #read()} 是不是真的读成功了。
     *
     * <p>只在 {@link #read()} 之后有意义；调用方必须紧挨着读，中间不要再插一次 {@code read()}。
     *
     * @return true 表示读成功（值可能是 null，那代表键不存在）
     */
    boolean lastReadSucceeded();

    /**
     * 写一个值。
     *
     * @param value 目标值；null 表示<b>删除这个键</b>（用于恢复「原来就没有」的那一档）
     * @return true 表示系统接受了这次写入。返回值只说明「写调用被接受」，
     *         不说明值最后是多少——确认一律以写入后再读一次为准（见 {@link PolicyControlJournal}）
     */
    boolean write(String value);
}
