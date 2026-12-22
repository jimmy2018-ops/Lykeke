package com.lykeke.launcher.probe;

/**
 * 探测数据源契约（纯 Java，零 Android 依赖）。
 *
 * <p><b>只读</b>：只回答「这台车机暴露了什么」，没有任何写入系统的方法——
 * 不 {@code setprop}、不发车控指令、不注册广播。
 *
 * <p><b>为什么单列一层</b>：真正 {@code exec} 的代码必须跑在设备上，界面层不该知道命令
 * 长什么样、也不该自己碰文件。界面只认本契约，实现可换成假数据跑单测。
 *
 * <p><b>线程</b>：{@link #capture()} 会阻塞（等子进程退出、写闪存），调用方必须在后台线程调用。
 */
public interface IProbeSource {

    /**
     * 采集一份当前属性快照，并立即落盘（熄火即断电，不能只留在内存里）。
     *
     * <p>不抛异常：拿不到（命令缺失 / 被 SELinux 拒 / 输出为空）时返回 {@code size() == 0}
     * 的空快照，由调用方据此显示「一条都没读到」。落盘失败不影响返回值。
     *
     * @return 快照，永不返回 null
     */
    IProbeSnapshot capture();
}
