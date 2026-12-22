package com.lykeke.launcher.storage;

/**
 * 一次长活的可中断标志（storage 层，纯逻辑）。
 *
 * <p><b>为什么单独一个接口而不是传 {@code volatile boolean}</b>：扫描与删除都要能中断，
 * 而「谁有权把标志置真」在两边不一样——扫描允许直接取消（结果作废，不落盘），
 * 删除则必须让它把<b>手上这一个文件</b>处理完再停（半删一个文件比不删更糟）。
 * 两边共用同一个读口，写口由各自持有者控制。
 *
 * <p>实现可以是任意线程安全的布尔量；本接口只承诺「读得到」。
 */
public interface CleanCancel {

    /**
     * 是否已请求中断。
     *
     * @return true 表示应尽快停下
     */
    boolean isCancelled();

    /** 永不中断的实现：给「不需要取消」的调用方一个现成实例。 */
    CleanCancel NEVER = new CleanCancel() {
        @Override
        public boolean isCancelled() {
            return false;
        }
    };
}
