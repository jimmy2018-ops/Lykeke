package com.lykeke.launcher.domain;

/**
 * 诊断包生成契约（domain 层）：界面侧碰「打包」的唯一出口。
 *
 * <p><b>为什么要有这一层</b>：{@code ARCHITECTURE.md} §1.2 禁止 UI 跨层读写文件。
 * 故障汇报页只负责按钮与状态行，真正的「找日志 / 读探针快照 / 读设备信息 / 写 zip」
 * 全部落在 {@code data/DiagnosticExporter} 里，两层之间只认这一个接口与
 * {@link DiagnosticReport} 一个值对象。
 *
 * <p><b>零自动外联</b>：实现方只准碰本机文件系统。这个契约里<b>没有</b>「上传」一类的
 * 方法，也不接受任何地址参数——诊断包只落在车机上，出车机只能靠车主手动导出。
 *
 * <p><b>阻塞语义</b>：{@link #generate()} 会读盘写盘（几 MB），调用方必须在后台线程调，
 * 自己负责切回主线程刷新界面。
 */
public interface IDiagnosticExporter {

    /**
     * 打一次诊断包。
     *
     * <p>不抛异常：任何失败都收敛成 {@link DiagnosticReport#failure(String)}，
     * 老车机上闪存满了、SD 卡拔了都不许把页面带崩。
     *
     * @return 打包结果，永不为 null
     */
    DiagnosticReport generate();
}
