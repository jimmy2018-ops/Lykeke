package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.cloud.CloudBrowser;
import com.lykeke.launcher.cloud.CloudConfig;
import com.lykeke.launcher.cloud.CloudCredentialCodec;
import com.lykeke.launcher.cloud.CloudCredentialStore;
import com.lykeke.launcher.log.AppLog;

/**
 * 云盘凭据闸门（业务领域层）：决定「这一次能不能连上云盘」，并把连上之后的客户端交出去。
 *
 * <p><b>为什么单独一个类</b>：这段逻辑手里握着三样最敏感的东西——配置快照、密码明文、
 * 以及「解不开时怎么处理」的判断。把它与播放编排混在一个几百行的类里，最容易被后续轮次
 * 顺手改成"解不开就用空密码试试"。独立成类后，密文解密失败只有<b>一个</b>出口：返回
 * {@link Outcome#NEED_PASSWORD}，由界面引导重输。
 *
 * <p><b>密码纪律</b>：明文只在 {@link #open()} 的局部变量里存在，构造
 * {@link CloudBrowser} 后立即 {@link CloudCredentialCodec#wipe(char[])} 清零；
 * 本类不持有任何明文字段，也不打印它。
 *
 * <p><b>只在需要时碰磁盘</b>：{@link CloudCredentialStore} 与 {@link CloudBrowser}
 * 都是懒建的——首屏不切云盘的用户，一次 SharedPreferences 都不会多读。
 */
final class CloudCredentialGate {

    private static final String TAG = "CloudGate";

    /** 一次「能不能连」的判定结果。 */
    enum Outcome {
        /** 连得上，{@link Attempt#browser} 可用。 */
        READY,
        /** 没配地址（或地址非法），需要用户去设置页填。 */
        NOT_CONFIGURED,
        /** 配过，但密码解不开（换车机 / 密文损坏），需要用户重新输入。 */
        NEED_PASSWORD
    }

    /** 一次尝试的结果：判定 + 客户端。 */
    static final class Attempt {
        final Outcome outcome;
        final CloudBrowser browser;

        private Attempt(Outcome outcome, CloudBrowser browser) {
            this.outcome = outcome;
            this.browser = browser;
        }

        static Attempt of(Outcome outcome) {
            return new Attempt(outcome, null);
        }

        static Attempt ready(CloudBrowser browser) {
            return new Attempt(Outcome.READY, browser);
        }

        /** 是否可用。 */
        boolean ok() {
            return outcome == Outcome.READY && browser != null;
        }
    }

    private final Context app;
    private CloudCredentialStore store;
    private CloudBrowser browser;

    CloudCredentialGate(Context context) {
        this.app = context.getApplicationContext();
    }

    /**
     * 取一个可用的云盘客户端；已有实例直接复用。
     *
     * <p>失败时<b>不缓存失败结果</b>：用户在设置页填好地址后调 {@link #invalidate()}，
     * 下一次就能连上——这里没有"连不上就永远连不上"的状态。
     */
    Attempt open() {
        if (browser != null) {
            return Attempt.ready(browser);
        }
        CloudConfig config = store().load();
        if (!config.isConfigured()) {
            return Attempt.of(Outcome.NOT_CONFIGURED);
        }
        char[] password = store().loadPassword();
        if (password == null && !config.isAnonymous()) {
            // 存过密码但解不开（换车机 / 密文坏了）：按"要重输"处理，不用空密码硬连
            AppLog.w(TAG, "云盘密码解密失败，需重新输入");
            return Attempt.of(Outcome.NEED_PASSWORD);
        }
        CloudBrowser created = new CloudBrowser(app, config, password);
        if (password != null) {
            CloudCredentialCodec.wipe(password);
        }
        browser = created;
        return Attempt.ready(created);
    }

    /** 当前配置（不改磁盘，只读快照）。 */
    CloudConfig config() {
        return store().load();
    }

    /** 配置被改动：丢掉旧客户端，下次 {@link #open()} 重新读盘。 */
    void invalidate() {
        close();
    }

    /** 关闭客户端并清掉密码副本。可重复调用。 */
    void close() {
        CloudBrowser previous = browser;
        browser = null;
        if (previous != null) {
            previous.close();
        }
    }

    private CloudCredentialStore store() {
        if (store == null) {
            store = new CloudCredentialStore(app);
        }
        return store;
    }
}
