package com.lykeke.launcher.update;

import android.content.Context;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;

/**
 *
 * <p><b>只在能力门说「有 {@code INSTALL_PACKAGES}」之后才会被加载</b>——那意味着本包
 * 是平台签名装上去的。没有这条权限时 {@link ApkInstaller} 走的是原来的系统安装器路径，
 * 本类连类加载都不会发生，{@code PackageInstaller} 这些 21+ 的类也就不会被碰到。
 *
 * <h3>两条路，按系统版本分</h3>
 * <ul>
 *   <li><b>API 21+</b>：{@link PackageInstaller} 会话。这是<b>公开 API</b>，不需要反射；
 *       建会话 → 写入包体 → 提交。提交后由 {@link ResultReceiver} 收系统给的状态。</li>
 *   <li><b>API 19</b>：{@code PackageManager#installPackage(Uri, IPackageInstallObserver, int)}
 *       已被移出公开 API（{@code api-versions.xml} 记 {@code removed="4"}），只能反射。
 *       反射拿不到方法 / 参数对不上 / 调不动，一律<b>放弃并退回系统安装器</b>，
 *       绝不因为「反射没成功」就把更新页带崩。</li>
 * </ul>
 *
 * <h3>为什么 19 上不一定成</h3>
 * <p>{@code installPackage} 自 API 4 起就被隐藏，各厂商 ROM 是否还留着这个方法、
 * 签名是否对得上，<b>只有装上去才知道</b>。本类因此把它写成「尽力一试」：
 * 失败路径与「根本没有这条权限」完全一样——退回系统安装器，用户仍能点确认装上。
 * 派单要求「如实说做不了」，这里就是那条如实的分界。
 *
 * <p><b>不做的事</b>：不静默卸载、不改系统应用、不装任何第三方包——只装本应用自己的新版本。
 */
final class SilentInstaller {

    private static final String TAG = "LykekeUpdate";

    /** 会话写入的缓冲区大小；4 KB 是老车机上闪存最友好的档。 */
    private static final int BUFFER = 4096;

    /**
     * API 19 反射那一档用的「替换安装」标志。
     *
     * <p>{@code PackageManager.INSTALL_REPLACE_EXISTING} 是 API 4 起的公开常量，
     * 但值不在本工程的契约里；这里只用到它<b>允许覆盖同包名</b>这一个语义。
     * 传 0 也能装（系统会按「不替换」处理并拒掉升级），所以这个值不是可有可无的。
     */
    private static final int FLAG_REPLACE_EXISTING = 0x00000002;

    private final Context context;

    SilentInstaller(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
    }

    /**
     * 尽力静默装一次。
     *
     * @param apk 已经过完整性 / 摘要 / 包名 / 签名 / versionCode 五道校验的安装包
     * @return {@link ApkInstaller#OK_SILENT} 表示已提交给系统且这一步没报错；
     *         其余一律表示「这条路走不通」，由调用方退回系统安装器
     */
    int install(File apk) {
        if (context == null || apk == null || !apk.isFile()) {
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        }
        // 21 以上走公开 API；19~20 走反射。判据就地写完，不依赖调用方上下文——
        // 本类只在「有平台签名」时才被加载，那时系统版本与特权是两件独立的事。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return commitSession(apk);
        }
        return installViaReflection(apk);
    }

    // ---------------- API 21+：PackageInstaller 会话 ----------------

    /**
     * 公开 API 那条：建会话 → 写包体 → 提交。
     *
     * <p><b>任何一步失败都要把会话放弃掉</b>（{@link PackageInstaller#abandonSession}）：
     * 留着半截会话会在系统的「正在安装」列表里挂一个永远不动的东西，
     * 车主下次进来会看到一个自己没发起过的安装。
     */
    private int commitSession(File apk) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            // PackageInstaller 是 API 21；调用方 install() 已做外层守卫，此处为 lint 兜底
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        }
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        if (installer == null) {
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        }
        int sessionId = -1;
        PackageInstaller.Session session = null;
        try {
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            if (session == null) {
                throw new IllegalStateException("openSession 返回 null");
            }
            writeSession(session, apk);
            // 提交走的是 Session#commit —— PackageInstaller#commitSession(int, IntentSender)
            // 已不在公开 API 里（javap 查 android-34 的 android.jar 只剩
            // commitSessionAfterInstallConstraintsAreMet，那是 34 才有的）。
            session.commit(InstallResultReceiver.intentSenderOf(context));
            return ApkInstaller.OK_SILENT;
        } catch (Exception e) {
            // IOException / SecurityException / 厂商 ROM 的 RuntimeException 都归这里
            Log.w(TAG, "静默安装会话不可用: " + e.getClass().getSimpleName());
            abandon(installer, sessionId);
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        } finally {
            closeQuietly(session);
        }
    }

    /** 把安装包体写进会话；写完必须关流，否则提交时会缺一段。 */
    private void writeSession(PackageInstaller.Session session, File apk) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return; // commitSession() 已守卫，此处为 lint 对私有方法的静态可见性兜底
        }
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new FileInputStream(apk);
            out = session.openWrite("lykeke-update", 0L, apk.length());
            byte[] buffer = new byte[BUFFER];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            session.fsync(out);
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    private static void abandon(PackageInstaller installer, int sessionId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return;
        }
        if (sessionId < 0) {
            return;
        }
        try {
            installer.abandonSession(sessionId);
        } catch (RuntimeException gone) {
            // 会话可能已经自己没了：放弃失败不值得再报一次
        }
    }

    // ---------------- API 19：反射 installPackage ----------------

    /**
     * API 19~20 的反射那条。
     *
     * <p>{@code installPackage(Uri, IPackageInstallObserver, int)} 在
     * {@code api-versions.xml} 里标着 {@code removed="4"}——公开 SDK 里没有它，
     * 只能 {@code getMethod} 反射。观察者参数传 {@code null}：本工程不需要
     * 那次回调（安装结果另有 {@code InstallResultTracker} 按 {@code lastUpdateTime} 判定），
     * 而 {@code IPackageInstallObserver} 是个隐藏接口，凭空造一个只会多一处会崩的反射。
     *
     * <p><b>参数对不上就放弃</b>：{@code NoSuchMethodException} / 签名不符 / 调用抛错，
     * 一律返回「走不通」，由调用方退回系统安装器。绝不猜一个别的重载去试——
     * 猜错的那次可能真的把包装到一半。
     */
    private int installViaReflection(File apk) {
        try {
            Method method = Class.forName("android.content.pm.PackageManager")
                    .getMethod("installPackage", android.net.Uri.class,
                            Class.forName("android.content.pm.IPackageInstallObserver"), int.class);
            Object manager = context.getPackageManager();
            method.invoke(manager, android.net.Uri.fromFile(apk), null, FLAG_REPLACE_EXISTING);
            return ApkInstaller.OK_SILENT;
        } catch (NoSuchMethodException absent) {
            // 这条 ROM 上根本没有这个方法（很常见：AOSP 早把这个入口删了）
            Log.w(TAG, "本机包管理器没有 installPackage 入口，静默安装不可用");
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        } catch (Exception broken) {
            // InvocationTargetException（里面可能是 SecurityException）/ ClassNotFound / 权限被拒
            Log.w(TAG, "反射静默安装失败: " + broken.getClass().getSimpleName());
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        }
    }

    /** 关流；关不掉不值得影响主流程。 */
    private static void closeQuietly(java.io.Closeable target) {
        if (target == null) {
            return;
        }
        try {
            target.close();
        } catch (Exception ignored) {
            // 关不上就算了，调用方已经拿到了它要的数据
        }
    }
}
