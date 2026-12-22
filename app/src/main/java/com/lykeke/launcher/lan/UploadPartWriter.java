package com.lykeke.launcher.lan;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * 把 multipart 里的一个文件 part 写进收件目录（domain 层）。
 *
 * <p>从 {@link LanTransferServer} 里拆出来的原因：服务器本体已经贴近 500 行红线，
 * 而「一个 part 的生命周期」是独立职责，拆开后两边都更好读。
 *
 * <p>落盘顺序与单文件上传完全一致：先写 {@code *.part}，part 收完再 rename 成正式名。
 * 传到一半断电只会留下临时文件，不会出现看起来正常、其实是半截的音频。
 */
final class UploadPartWriter implements MultipartParser.PartSink {

    private final File storageDir;
    private final List<ReceivedFile> saved;

    private OutputStream out;
    private File target;
    private File temp;
    private long size;

    UploadPartWriter(File storageDir, List<ReceivedFile> saved) {
        this.storageDir = storageDir;
        this.saved = saved;
    }

    @Override
    public void onPartStart(String name, String filename, String contentType) throws IOException {
        if (filename == null || filename.isEmpty()) {
            return;
        }
        target = LanFileName.uniqueFile(storageDir, LanFileName.sanitize(filename));
        temp = new File(target.getPath() + LanTransferServer.PART_SUFFIX);
        out = new BufferedOutputStream(new FileOutputStream(temp));
        size = 0;
    }

    @Override
    public void onData(byte[] buf, int off, int len) throws IOException {
        if (out != null && len > 0) {
            out.write(buf, off, len);
            size += len;
        }
    }

    @Override
    public void onPartEnd() throws IOException {
        if (out == null) {
            return;
        }
        closeQuietly(out);
        out = null;
        if (!temp.renameTo(target)) {
            temp.delete();
            throw new IOException("文件重命名失败");
        }
        saved.add(new ReceivedFile(target.getName(), size, target.lastModified()));
    }

    /** 解析中途失败：关流并删掉半截临时文件，不留垃圾。 */
    void abort() {
        closeQuietly(out);
        out = null;
        if (temp != null) {
            temp.delete();
        }
    }

    private static void closeQuietly(Closeable c) {
        if (c == null) {
            return;
        }
        try {
            c.close();
        } catch (IOException ignored) {
            // 关闭失败不影响主流程
        }
    }
}
