package com.lykeke.launcher.desktop;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 *
 * <p>格式与短码全在 {@link ConfigBackup}（纯逻辑、有单测）；本类只做三件平台接触面的事：
 * <b>挑目录</b>、<b>写穿到盘</b>、<b>按路径读回并回写配置</b>。
 *
 * <p><b>落在哪</b>：`<应用私有 files>/config-backup/`。与故障汇报页的日志快照
 * （`files/logs/`）同一个口径——私有目录不需要存储权限、不随 U 盘拔插丢文件，
 * 导出后由用户在文件管理页 / 局域网传输页取走。外部存储权限本工程不申请，
 * 也不会为了这个功能去申请。
 *
 * <p><b>不写账号 / 定位 / 车架号</b>：可导出的键由 {@link ConfigBackup#isSafeKey} 白名单定，
 * 本类不做第二套筛选——两套口径迟早会分叉。
 *
 * <p><b>熄火即断电</b>：写完 {@code flush} 再 {@code FD.sync()} 写穿；中途异常删掉半截文件，
 * 绝不留一个打不开的坏 JSON。
 *
 * <p><b>导入不校验短码</b>：版本对、结构对就写。手改过的配置照样能导（排障正需要这个），
 * 短码只是给人核对「两份是不是同一份」用。
 */
public final class ConfigBackupFiles {

    /** 导出目录名（在 {@code filesDir} 下）。 */
    public static final String DIR_NAME = "config-backup";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final Context appContext;
    private final File filesDir;
    private final ISettingsStore settings;

    /**
     * @param context  任意 Context；内部只取应用上下文
     * @param settings 配置读写口；null 时读不到任何键、写全部失败（不抛）
     */
    ConfigBackupFiles(Context context, ISettingsStore settings) {
        this.appContext = context == null ? null : context.getApplicationContext();
        Context safe = appContext != null ? appContext : context;
        this.filesDir = safe == null ? null : safe.getFilesDir();
        this.settings = settings;
    }

    /**
     * 生产装配：目录与配置读写口都从应用上下文取。
     *
     * @param context 任意 Context
     * @return 读写落地对象，永不为 null
     */
    public static ConfigBackupFiles create(Context context) {
        return new ConfigBackupFiles(context,
                context == null ? null
                        : com.lykeke.launcher.domain.SettingsStores.get(context));
    }

    // ---------------- 导出 ----------------

    /**
     * 导出：把白名单里的配置写成一份 JSON 文件。
     *
     * @param nowMs 当前时刻，用来生成文件名（多次导出不互相覆盖）
     * @return 导出结果；成功时带文件绝对路径与短码
     */
    public Export export(long nowMs) {
        File dir = backupDir();
        if (dir == null) {
            return Export.failure(ConfigBackup.Reason.IO_FAILED);
        }
        Map<String, String> snapshot = snapshot();
        String json = ConfigBackup.serialize(snapshot);
        File target = new File(dir, ConfigBackup.fileNameOf(nowMs));
        if (!writeThrough(target, json)) {
            return Export.failure(ConfigBackup.Reason.IO_FAILED);
        }
        return Export.success(target.getAbsolutePath(), ConfigBackup.shareCodeOf(snapshot),
                snapshot.size());
    }

    /**
     * 读一份现成的配置快照（不落盘，供界面立即显示短码）。
     *
     * @return 键值表，永远非 null
     */
    public Map<String, String> snapshot() {
        TreeMap<String, String> out = new TreeMap<String, String>();
        if (settings == null) {
            return out;
        }
        for (String key : ConfigBackup.whitelistedKeys()) {
            if (!ConfigBackup.isSafeKey(key)) {
                continue;
            }
            String value = settings.getString(key, null);
            if (value != null) {
                out.put(key, value);
            }
        }
        return out;
    }

    /** 备份目录：不存在就建；建不出来返回 null（不假装成功）。 */
    File backupDir() {
        if (filesDir == null) {
            return null;
        }
        File dir = new File(filesDir, DIR_NAME);
        if (dir.isDirectory() || dir.mkdirs()) {
            return dir.canWrite() ? dir : null;
        }
        return null;
    }

    /**
     * 目录里现成的备份文件（新的在前）。
     *
     * @return 文件清单；目录不存在时是空表
     */
    public List<File> existingBackups() {
        File dir = backupDir();
        List<File> out = new ArrayList<File>();
        if (dir == null) {
            return out;
        }
        File[] all = dir.listFiles();
        if (all == null) {
            return out;
        }
        for (File file : all) {
            if (file.isFile() && file.getName().endsWith(ConfigBackup.FILE_SUFFIX)) {
                out.add(file);
            }
        }
        java.util.Collections.sort(out, new java.util.Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                return right.getName().compareTo(left.getName());   // 文件名带时间戳，倒序即新的在前
            }
        });
        return out;
    }

    // ---------------- 导入 ----------------

    /**
     * 导入一份备份：读文件 → 解析 → 版本对才回写。
     *
     * @param path 文件路径（用户从清单里选的那一份）
     * @return 导入结果；失败时带原因，且<b>一个键都没写</b>
     */
    public Import importFrom(String path) {
        if (path == null || path.trim().isEmpty()) {
            return Import.failure(ConfigBackup.Reason.NOT_FOUND);
        }
        File file = new File(path);
        if (!file.isFile()) {
            return Import.failure(ConfigBackup.Reason.NOT_FOUND);
        }
        String text = readText(file);
        if (text == null) {
            return Import.failure(ConfigBackup.Reason.IO_FAILED);
        }
        ConfigBackup.Result parsed = ConfigBackup.parse(text);
        if (!parsed.ok()) {
            return Import.failure(parsed.reason());
        }
        Map<String, String> values = parsed.settings();
        if (values.isEmpty()) {
            return Import.failure(ConfigBackup.Reason.NO_SETTINGS);
        }
        if (!writeBack(values)) {
            return Import.failure(ConfigBackup.Reason.IO_FAILED);
        }
        return Import.success(values.size());
    }

    /**
     * 回写配置：一次事务写完全部键，只落盘一次。
     *
     * @param values 键值表（值都是字符串）
     * @return true 表示写盘成功
     */
    private boolean writeBack(Map<String, String> values) {
        if (settings == null || values == null || values.isEmpty()) {
            return false;
        }
        java.util.LinkedHashMap<String, Object> batch =
                new java.util.LinkedHashMap<String, Object>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            batch.put(entry.getKey(), entry.getValue());
        }
        return settings.putAll(batch);
    }

    // ---------------- 文件 IO ----------------

    /**
     * 写穿到盘：写完 {@code flush} + {@code FD.sync()}；失败删半截文件。
     *
     * @param target 目标文件
     * @param text   正文（UTF-8）
     * @return true 表示真的写进去了
     */
    private static boolean writeThrough(File target, String text) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(target);
            out.write(text.getBytes(UTF8));
            out.flush();
            out.getFD().sync();          // 熄火即断电：必须写穿，不能只留在页缓存
            return true;
        } catch (IOException e) {
            deleteQuietly(target);
            return false;
        } finally {
            closeQuietly(out);
        }
    }

    /** 读整份文件（UTF-8）；读失败返回 null。 */
    private static String readText(File file) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), UTF8);
        } catch (IOException e) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 上面已经处理了真正的失败原因，收尾再抛会盖掉它
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            return;                      // 删不掉也无妨：下次导出会另起一个文件名
        }
    }

    /** 导出结果：成功带路径与短码，失败带原因。 */
    public static final class Export {

        private final String path;
        private final String shareCode;
        private final int keyCount;
        private final ConfigBackup.Reason reason;

        private Export(String path, String shareCode, int keyCount, ConfigBackup.Reason reason) {
            this.path = path;
            this.shareCode = shareCode;
            this.keyCount = keyCount;
            this.reason = reason;
        }

        public static Export success(String path, String shareCode, int keyCount) {
            return new Export(path, shareCode, keyCount, null);
        }

        public static Export failure(ConfigBackup.Reason reason) {
            return new Export(null, null, 0, reason);
        }

        /** 是否成功。 */
        public boolean ok() {
            return reason == null;
        }

        /** 文件绝对路径；失败时为 null。 */
        public String path() {
            return path;
        }

        /** 8 位短码；失败时为空串。 */
        public String shareCode() {
            return shareCode == null ? "" : shareCode;
        }

        /** 写进去了几个键。 */
        public int keyCount() {
            return keyCount;
        }

        /** 失败原因；成功时为 null。 */
        public ConfigBackup.Reason reason() {
            return reason;
        }
    }

    /** 导入结果：成功带写入键数，失败带原因。 */
    public static final class Import {

        private final int keyCount;
        private final ConfigBackup.Reason reason;

        private Import(int keyCount, ConfigBackup.Reason reason) {
            this.keyCount = keyCount;
            this.reason = reason;
        }

        public static Import success(int keyCount) {
            return new Import(keyCount, null);
        }

        public static Import failure(ConfigBackup.Reason reason) {
            return new Import(0, reason);
        }

        /** 是否成功。 */
        public boolean ok() {
            return reason == null;
        }

        /** 写进去了几个键。 */
        public int keyCount() {
            return keyCount;
        }

        /** 失败原因；成功时为 null。 */
        public ConfigBackup.Reason reason() {
            return reason;
        }
    }
}
