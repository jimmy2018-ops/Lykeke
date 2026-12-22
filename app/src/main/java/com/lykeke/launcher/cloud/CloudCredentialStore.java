package com.lykeke.launcher.cloud;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.log.AppLog;

/**
 * 云盘配置与密码的落盘存取（domain 层：只认 {@link ISettingsStore} 的键值原语，
 * 不碰 {@code SharedPreferences}、不 import {@code storage} 包）。
 *
 * <p><b>落盘内容（全部落在应用私有存储的那一个偏好文件里）</b>：
 * <table border="1">
 *   <tr><th>键</th><th>内容</th><th>是否敏感</th></tr>
 *   <tr><td>{@code cloud_webdav_url}</td><td>基地址</td><td>否</td></tr>
 *   <tr><td>{@code cloud_webdav_user}</td><td>用户名</td><td>否（不是秘密，但也不打日志）</td></tr>
 *   <tr><td>{@code cloud_webdav_secret}</td><td><b>密码密文</b></td><td>是（AES 加密）</td></tr>
 *   <tr><td>{@code cloud_webdav_root}</td><td>根目录</td><td>否</td></tr>
 *   <tr><td>{@code cloud_webdav_http}</td><td>是否允许明文 http</td><td>否</td></tr>
 *   <tr><td>{@code cloud_cache_limit_mb}</td><td>缓存上限</td><td>否</td></tr>
 * </table>
 *
 * <p><b>明文从不落盘</b>：{@link #savePassword(char[])} 只把
 * {@link CloudCredentialCodec#encrypt} 的产出写进 {@code cloud_webdav_secret}。
 * 空密码写的是 <b>删除该键</b>，不是写空串——留着空串会让"有没有密码"变成三态。
 *
 * <p><b>断电安全</b>：所有写操作走 {@link ISettingsStore}，其实现同步 {@code commit()}。
 */
public class CloudCredentialStore {

    private static final String TAG = "CloudStore";

    /** 基地址。 */
    public static final String KEY_URL = "cloud_webdav_url";
    /** 用户名。 */
    public static final String KEY_USER = "cloud_webdav_user";
    /** 密码密文（唯一一个敏感键）。 */
    public static final String KEY_SECRET = "cloud_webdav_secret";
    /** 根目录。 */
    public static final String KEY_ROOT = "cloud_webdav_root";
    /** 是否允许明文 http。 */
    public static final String KEY_ALLOW_HTTP = "cloud_webdav_http";
    /** 缓存上限（MB）。 */
    public static final String KEY_CACHE_MB = "cloud_cache_limit_mb";

    private final ISettingsStore store;
    private final Context context;
    /** 指纹缓存：{@code /data/data} 里设备信息不会变，算一次就够。 */
    private byte[] cachedKey;

    public CloudCredentialStore(Context context) {
        this(context, SettingsStores.get(context));
    }

    /**
     * 单测 / 注入用构造。
     *
     * @param context 任意 Context（取指纹用）；允许 null
     * @param store   设置存取口；null 时所有读返回默认、写静默失败
     */
    public CloudCredentialStore(Context context, ISettingsStore store) {
        this.context = context == null ? null
                : (context.getApplicationContext() != null
                ? context.getApplicationContext() : context);
        this.store = store;
    }

    /**
     * 读配置快照。
     *
     * @return 永不返回 null；未配置时返回 {@link CloudConfig#EMPTY} 的等价物
     */
    public CloudConfig load() {
        if (store == null) {
            return CloudConfig.EMPTY;
        }
        return new CloudConfig(
                store.getString(KEY_URL, ""),
                store.getString(KEY_USER, ""),
                store.getString(KEY_ROOT, "/"),
                store.getBoolean(KEY_ALLOW_HTTP, false),
                store.getInt(KEY_CACHE_MB, CloudConfig.DEFAULT_CACHE_LIMIT_MB));
    }

    /**
     * 保存连接配置（不含密码）。
     *
     * @param baseUrl        已规范化的基地址
     * @param userName       用户名，可空
     * @param rootPath       根目录
     * @param allowPlainHttp 是否允许明文 http
     * @return 是否全部落盘成功
     */
    public boolean saveConnection(String baseUrl, String userName, String rootPath,
                                  boolean allowPlainHttp) {
        if (store == null) {
            return false;
        }
        String normRoot = WebDavPath.normalize(rootPath);
        boolean ok = store.putString(KEY_URL, baseUrl == null ? "" : baseUrl);
        ok &= store.putString(KEY_USER, userName == null ? "" : userName);
        ok &= store.putString(KEY_ROOT, normRoot == null ? "/" : normRoot);
        ok &= store.putBoolean(KEY_ALLOW_HTTP, allowPlainHttp);
        AppLog.w(TAG, "保存连接 地址=" + (baseUrl == null ? "-" : baseUrl)
                + " 用户=" + (userName == null || userName.isEmpty() ? "匿名" : "已填")
                + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /**
     * 保存缓存上限。
     *
     * @param limitMb 档位值
     * @return 是否落盘成功
     */
    public boolean saveCacheLimit(int limitMb) {
        return store != null && store.putInt(KEY_CACHE_MB, CloudConfig.sanitizeLimit(limitMb));
    }

    /**
     * 加密保存密码。
     *
     * <p><b>本方法不清零入参</b>——调用方若还要用同一个数组，清零是它自己的决定；
     * 但**保存完就该清**，见 {@link CloudCredentialCodec#wipe(char[])}。
     *
     * @param password 明文密码；null / 空串表示删除已存的密码
     * @return 是否落盘成功
     */
    public boolean savePassword(char[] password) {
        if (store == null) {
            return false;
        }
        if (password == null || password.length == 0) {
            boolean removed = store.remove(KEY_SECRET);
            AppLog.w(TAG, "清除密码 结果=" + (removed ? "成功" : "失败"));
            return removed;
        }
        String cipher = CloudCredentialCodec.encrypt(password, deviceKey());
        if (cipher == null) {
            AppLog.w(TAG, "加密失败，密码未落盘");
            return false;
        }
        boolean ok = store.putString(KEY_SECRET, cipher);
        // 只记算法档位与成败，绝不记密文本身（密文也属敏感材料）
        AppLog.w(TAG, "保存密码 算法=" + versionOf(cipher) + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /**
     * 取解密后的密码。
     *
     * @return 明文密码；没存过 / 换车机 / 密文损坏一律返回 null（**不抛异常**）
     */
    public char[] loadPassword() {
        if (store == null) {
            return null;
        }
        String cipher = store.getString(KEY_SECRET, "");
        if (cipher == null || cipher.isEmpty()) {
            return null;
        }
        char[] plain = CloudCredentialCodec.decrypt(cipher, deviceKey());
        if (plain == null) {
            AppLog.w(TAG, "密码解密失败（换车机 / 密文损坏），按未配置处理");
        }
        return plain;
    }

    /** 是否存过密码（不尝试解密，只看键在不在）。 */
    public boolean hasPassword() {
        if (store == null) {
            return false;
        }
        String cipher = store.getString(KEY_SECRET, "");
        return cipher != null && !cipher.isEmpty();
    }

    /** 当前密码用的算法档位（给设置页显示）；没存过返回空串。 */
    public String storedCipherVersion() {
        if (store == null) {
            return "";
        }
        return versionOf(store.getString(KEY_SECRET, ""));
    }

    /** 清空云盘全部配置（含密码）。 */
    public boolean clearAll() {
        if (store == null) {
            return false;
        }
        boolean ok = store.remove(KEY_URL);
        ok &= store.remove(KEY_USER);
        ok &= store.remove(KEY_SECRET);
        ok &= store.remove(KEY_ROOT);
        ok &= store.remove(KEY_ALLOW_HTTP);
        AppLog.w(TAG, "清空云盘配置 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /**
     * 设备指纹（带缓存）。
     *
     * @return 32 字节；算不出来返回空数组（此时加解密必然失败，调用方按"没有密码"处理）
     */
    private byte[] deviceKey() {
        if (cachedKey == null) {
            byte[] computed = DeviceFingerprint.of(context);
            cachedKey = computed == null ? new byte[0] : computed;
        }
        return cachedKey;
    }

    /** 密文的版本前缀（{@code v1} / {@code v1c} / …）；格式不对返回空串。 */
    static String versionOf(String cipher) {
        if (cipher == null) {
            return "";
        }
        int colon = cipher.indexOf(':');
        return colon <= 0 ? "" : cipher.substring(0, colon);
    }
}
