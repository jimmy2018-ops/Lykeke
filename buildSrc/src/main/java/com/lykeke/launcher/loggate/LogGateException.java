package com.lykeke.launcher.loggate;

/** 日志门禁的唯一失败类型：采集不了或环境不对，一律走这里，绝不让任务静默通过。 */
public class LogGateException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public LogGateException(String message) {
        super(message);
    }

    public LogGateException(String message, Throwable cause) {
        super(message, cause);
    }
}
