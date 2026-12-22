package com.lykeke.launcher.lan;

/**
 * 已收到的文件（domain 层值对象）。
 *
 * <p>不可变，只承载「名字 / 字节数 / 落盘时间」三项，供
 * {@link HttpResponder} 拼 JSON、{@link com.lykeke.launcher.desktop.LanTransferPageView} 列清单。
 * 不持有 {@link java.io.File}，避免把存储细节泄露给界面层。
 */
public final class ReceivedFile {

    /** 文件名（已去掉目录部分）。 */
    public final String name;

    /** 文件字节数。 */
    public final long size;

    /** 落盘时间（毫秒）。 */
    public final long modified;

    public ReceivedFile(String name, long size, long modified) {
        this.name = name == null ? "" : name;
        this.size = size;
        this.modified = modified;
    }
}
