package com.lykeke.launcher.tire;

/**
 * OBD 蓝牙链路抽象：编排层（{@link TirePressureReader}）只依赖这个接口，
 * 平台实现是 {@link ObdConnection}（真实 SPP 串口），单测用内存假实现。
 *
 * <p>独立成顶层类型而不是嵌在实现类里：Java 不允许类实现自己的成员接口
 * （构成循环继承），而让编排层去引用实现类里的接口又会让依赖方向倒过来。
 *
 * <p>所有方法都是阻塞调用，必须在工作线程上执行。
 */
public interface ObdLink {

    /**
     * 建立连接（阻塞）。
     *
     * @param address   已配对的适配器地址
     * @param timeoutMs 连接超时毫秒
     * @return true 表示可收发
     */
    boolean open(String address, long timeoutMs);

    /**
     * 发一条命令并读回一条响应（阻塞）。
     *
     * <p>实现负责补 {@code \r} 结束符；返回的是不含提示符的响应原文，
     * 超时或读失败返回已读到的部分（可能为空串，不返回 null）。
     *
     * @param command   纯命令，如 {@code ATZ} / {@code 0222}
     * @param timeoutMs 读超时毫秒
     */
    String request(String command, long timeoutMs);

    /** 当前是否已连接。 */
    boolean isOpen();

    /** 关闭连接，可重复调用。 */
    void close();

    /** 最近一次失败的人话说明；没失败过返回 null。 */
    String lastError();
}
