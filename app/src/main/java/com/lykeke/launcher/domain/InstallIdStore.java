package com.lykeke.launcher.domain;

import com.lykeke.launcher.storage.StorageRepository;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * 随机安装号（domain 层）：首次启动生成一次，之后落盘不再变。
 *
 * <p><b>它解决什么问题</b>：车主发来两份诊断包，维护者得判断「这是不是同一台车」。
 * 用 VIN 最准，但那是红线；用机型也不够（同款车几十万辆）。所以生成一个与车辆信息
 * <b>完全无关的随机串</b>，只在本机存在，谁拿到也反推不出任何东西。
 *
 * <p><b>为什么是 16 位十六进制</b>：64 bit 随机量，撞号概率可以忽略；纯 ASCII 小写，
 * 写进 manifest、文件名、issue 正文都不用转义，也不会被脱敏规则误伤。
 *
 * <p><b>生成源</b>：{@link SecureRandom}。不用 {@code Math.random()}——同一个种子在多台
 * 车机上若撞出同样的号，安装号就失去了「同车识别」的意义。拿不到 {@code SecureRandom}
 * （极端裁剪的 ROM）时退回 {@code Random}，绝不因为取随机数把功能弄挂。
 *
 * <p><b>落盘</b>：走 {@link StorageRepository} 的同步 {@code commit()}（车机熄火即断电，
 * 不能等 onPause）。落盘失败时本次仍返回一个可用的号——界面等得起下一次，但不能开天窗。
 *
 * <p><b>并发</b>：单例 + {@code synchronized}。桌面、工具箱、诊断页可能同时问一句
 * 「安装号是多少」，各生成一次就会出现两个号，那正是本类要防的事。
 */
public final class InstallIdStore {

    /** 落盘键。改它等于让所有老用户换新号，不许动。 */
    public static final String KEY_INSTALL_ID = "diagnostic_install_id";

    /** 安装号的长度（16 位十六进制）。 */
    public static final int LENGTH = 16;

    private static volatile InstallIdStore instance;

    private final StorageRepository storage;

    /** 便于单测注入内存存储与固定随机源。 */
    public InstallIdStore(StorageRepository storage) {
        this.storage = storage;
    }

    /** 进程内单例。 */
    public static InstallIdStore getInstance(android.content.Context context) {
        if (instance == null) {
            synchronized (InstallIdStore.class) {
                if (instance == null) {
                    instance = new InstallIdStore(StorageRepository.getInstance(context));
                }
            }
        }
        return instance;
    }

    /**
     * 取本机的随机安装号；没有就生成一个、立刻落盘、再返回。
     *
     * @return 16 位小写十六进制串，永不为 null、永不为空串
     */
    public synchronized String installId() {
        String existing = storage == null
                ? null : storage.getString(KEY_INSTALL_ID, null);
        String normalized = normalize(existing);
        if (normalized != null) {
            return normalized;
        }
        String created = randomHex();
        if (storage != null) {
            storage.putString(KEY_INSTALL_ID, created);
        }
        return created;
    }

    /**
     * 校验并归一化一个落盘值。
     *
     * <p>只认「恰好 {@value #LENGTH} 位十六进制」：早期版本手改过的键、被截断的串、
     * 混进来的其它内容一律当没有，重新生成——宁可选一个新号，也不让一个畸形串进 manifest。
     *
     * @param raw 落盘原文；null / 空返回 null
     * @return 归一化为小写后的号；不合规返回 null
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.length() != LENGTH) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!hex) {
                return null;
            }
        }
        return value.toLowerCase(Locale.US);
    }

    /** 生成一个 16 位小写十六进制串。 */
    private static String randomHex() {
        long value = randomLong();
        String hex = Long.toHexString(value);
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = hex.length(); i < LENGTH; i++) {
            sb.append('0');
        }
        return sb.append(hex).toString();
    }

    /**
     * 64 bit 随机量。
     *
     * <p>{@link SecureRandom} 在极老的 ROM 上可能初始化很慢（首次要读 {@code /dev/urandom}），
     * 但它只在本机第一次启动时调用一次；失败才退回 {@link java.util.Random}。
     */
    private static long randomLong() {
        try {
            return new SecureRandom().nextLong();
        } catch (RuntimeException e) {
            return new java.util.Random().nextLong();
        }
    }
}
