package com.lykeke.launcher.data;

import com.lykeke.launcher.probe.IProbeSnapshot;
import com.lykeke.launcher.probe.IProbeSource;
import com.lykeke.launcher.probe.PropSnapshot;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 属性来源：{@code exec /system/bin/getprop} + 落盘（data 层，全工程唯一 exec 处）。
 *
 * <p>{@code android.os.SystemProperties} 是隐藏类，枚举属性名只能靠 {@code getprop}；只跑无参数形态
 * ＝列出全部，<b>绝不 setprop</b>。解析归 {@link PropSnapshot}（纯函数、可单测），本类只管跑命令与
 * 写文件：落盘进 {@code <filesDir>/probe/}，文件名即采集毫秒值，采完立刻写穿（熄火即断电）。
 */
public final class GetpropSource implements IProbeSource {

    private static final String CMD = "/system/bin/getprop";
    private static final int KEEP_FILES = 20;
    private static final String SUFFIX = ".txt";
    private final File dir;

    /** @param filesDir 应用私有目录；null 时退化为「不落盘，只返回内存快照」 */
    public GetpropSource(File filesDir) {
        this.dir = filesDir == null ? null : new File(filesDir, "probe");
    }

    @Override
    public IProbeSnapshot capture() {
        PropSnapshot snapshot = PropSnapshot.parse(System.currentTimeMillis(), execGetprop());
        write(snapshot);
        return snapshot;
    }

    /** 跑无参数的 {@code getprop} 取全部属性；进程起不来 / IO 异常都返回空串。 */
    private static String execGetprop() {
        try {
            Process process = Runtime.getRuntime().exec(CMD);
            try {
                String text = slurp(process.getInputStream());
                process.waitFor();
                return text;
            } finally {
                process.destroy();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    /** 同步写一份快照，再把旧的裁到 {@value #KEEP_FILES} 份；写失败静默跳过。 */
    private void write(IProbeSnapshot snapshot) {
        if (dir == null || snapshot == null || (!dir.exists() && !dir.mkdirs())) {
            return;
        }
        try (FileOutputStream out = new FileOutputStream(
                new File(dir, snapshot.capturedAtMs() + SUFFIX))) {
            out.write(PropSnapshot.toDiskText(snapshot).getBytes("UTF-8"));
            out.flush();
            out.getFD().sync();          // 熄火即断电：必须写穿，不能只留在页缓存
        } catch (Exception e) {
            return;                      // 闪存满 / 目录被删：结果照常返回
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        java.util.Arrays.sort(files);    // 文件名是毫秒时间戳，字典序即时间序
        for (int i = 0; i < files.length - KEEP_FILES; i++) {
            if (!files[i].delete()) {    // 删不掉就停手，不在循环里反复试
                return;
            }
        }
    }

    /** 读全输入流为 UTF-8 文本，并关闭它。 */
    private static String slurp(InputStream in) throws Exception {
        try (InputStream source = in; ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int count = source.read(chunk);
            while (count > 0) {
                buf.write(chunk, 0, count);
                count = source.read(chunk);
            }
            return new String(buf.toByteArray(), "UTF-8");
        }
    }
}
