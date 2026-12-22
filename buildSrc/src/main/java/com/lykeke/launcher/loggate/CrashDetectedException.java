package com.lykeke.launcher.loggate;

import java.io.File;

/**
 * 判定为崩溃时抛的异常：报告**已经写好**，调用方不许再用「采集失败」的提示把它盖掉。
 *
 * <p>分成子类是为了让失败报告只有一个作者：采集环节出错时写「未能完成」，
 * 判定发现崩溃时保留完整堆栈原文。两者混用会把最有价值的堆栈冲掉。</p>
 */
public class CrashDetectedException extends LogGateException {

    private static final long serialVersionUID = 1L;

    private final transient File reportFile;

    public CrashDetectedException(String message, File reportFile) {
        super(message);
        this.reportFile = reportFile;
    }

    public File getReportFile() {
        return reportFile;
    }
}
