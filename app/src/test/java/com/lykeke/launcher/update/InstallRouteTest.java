package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>派单要求「每个功能至少覆盖：探测持有→走特权路径 / 探测不持有→走原路径 /
 * 特权路径抛异常→退回原路径」。三条都在本文件里，用<b>调用序列</b>证明而不是口头保证：
 * 每一次尝试往 {@link Recorder} 里记一笔，最后断言记下的序列。
 *
 * <p><b>为什么必须有「不持有」那条</b>：静默安装最容易出的错不是「装不上」，
 * 而是「顺手把没签名那条路也改了」。所以那条断言要的是<b>静默入口被调用 0 次</b>，
 * 不是「结果一样」——结果一样可能是走了一遍又退回来。
 */
public class InstallRouteTest {

    // ---------------- 1. 有特权：先走静默，成了就不再弹安装器 ----------------

    /**
     * 持有 {@code INSTALL_PACKAGES} 且静默成功：返回 {@link ApkInstaller#OK_SILENT}，
     * <b>系统安装器一次都不能被调到</b>。
     *
     * <p>「一次都不能」是本条的要害：静默装完又把安装器弹出来，用户会以为要装两遍。
     */
    @Test
    public void privilegeAndSilentSuccessNeverTouchesTheSystemInstaller() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(true,
                recorder.silent(ApkInstaller.OK_SILENT),
                recorder.system(ApkInstaller.OK));

        assertEquals("静默成功要报这一个码，不能复用 OK", ApkInstaller.OK_SILENT, result);
        assertEquals("只该试一次静默", 1, recorder.silentCalls);
        assertEquals("静默成了就不该再弹安装器", 0, recorder.systemCalls);
        assertEquals("调用序列", "[silent]", recorder.sequence());
    }

    // ---------------- 2. 有特权但静默失败：退回系统安装器 ----------------

    /**
     * 静默那条报「走不通」时，结果必须是<b>系统安装器</b>的返回值。
     *
     * <p>这就是派单那句「静默失败要退回 Intent 路径，不能点了没反应」的执行点。
     */
    @Test
    public void silentFailureFallsBackToTheSystemInstaller() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(true,
                recorder.silent(ApkInstaller.ERR_SILENT_UNSUPPORTED),
                recorder.system(ApkInstaller.OK));

        assertEquals("退回之后用户看到的是安装器已打开", ApkInstaller.OK, result);
        assertEquals(1, recorder.silentCalls);
        assertEquals("必须真的退回去试一次", 1, recorder.systemCalls);
        assertEquals("[silent, system]", recorder.sequence());
    }

    /** 系统安装器那一步自己也可能失败（没安装器 / 未放行未知来源），返回值原样透出。 */
    @Test
    public void fallbackKeepsTheSystemInstallerErrorCode() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(true,
                recorder.silent(ApkInstaller.ERR_SILENT_UNSUPPORTED),
                recorder.system(ApkInstaller.ERR_NO_INSTALLER));

        assertEquals("系统安装器的错误码不许被静默那条覆盖",
                ApkInstaller.ERR_NO_INSTALLER, result);
    }

    // ---------------- 3. 无特权：静默入口一次都不许被调 ----------------

    /**
     * 没有平台签名时：静默入口<b>调用 0 次</b>，返回值就是系统安装器那条的返回值。
     *
     * <p>这是「没有特权时行为完全一致」最硬的证据——不是「结果一样」，
     * 而是<b>那段代码根本没被执行</b>。断言 0 次而不是「最终返回 OK」，
     * 是因为后者在「先试了静默、失败后退回」的实现里同样成立。
     */
    @Test
    public void withoutPrivilegeTheSilentPathIsNeverEvenAttempted() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(false,
                recorder.silent(ApkInstaller.OK_SILENT),
                recorder.system(ApkInstaller.OK));

        assertEquals("返回系统安装器的结果", ApkInstaller.OK, result);
        assertEquals("没有特权就一次都不许试静默", 0, recorder.silentCalls);
        assertEquals(1, recorder.systemCalls);
        assertEquals("[system]", recorder.sequence());
    }

    /** 无特权 + 系统安装器也失败：错误码照旧透出，与加本功能之前一致。 */
    @Test
    public void withoutPrivilegeSystemErrorsAreUnchanged() {
        int[] codes = {ApkInstaller.ERR_NO_PERMISSION, ApkInstaller.ERR_NO_INSTALLER,
                ApkInstaller.ERR_URI, ApkInstaller.ERR_FILE};
        for (int code : codes) {
            Recorder recorder = new Recorder();
            assertEquals("错误码 " + code + " 必须原样透出",
                    code, InstallRoute.install(false,
                            recorder.silent(ApkInstaller.OK_SILENT), recorder.system(code)));
            assertEquals(0, recorder.silentCalls);
        }
    }

    // ---------------- 4. 特权路径抛异常：退回原路径 ----------------

    /**
     * 静默那条抛 {@code SecurityException}（权限被拒）：退回系统安装器，不上抛。
     *
     * <p>{@code SecurityException} 是 {@code RuntimeException}，但下一条的
     * {@code NoSuchMethodError} 不是——两个都要接住，所以实现接的是 {@code Throwable}。
     */
    @Test
    public void securityExceptionInSilentPathFallsBack() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(true,
                recorder.silentThrowing(new SecurityException("no INSTALL_PACKAGES")),
                recorder.system(ApkInstaller.OK));

        assertEquals("异常必须被折成「没试成」并退回", ApkInstaller.OK, result);
        assertEquals(1, recorder.systemCalls);
    }

    /**
     * 静默那条抛 {@link NoSuchMethodError}（反射签名对不上，API 19 的真实风险）：
     * 同样退回，<b>不许把更新页带崩</b>。
     *
     * <p>{@code NoSuchMethodError} 是 {@link Error} 不是 {@code RuntimeException}——
     * 只 catch RuntimeException 的实现会让这条红，这正是本条存在的理由。
     */
    @Test
    public void noSuchMethodErrorInSilentPathFallsBack() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(true,
                recorder.silentThrowing(new NoSuchMethodError("installPackage")),
                recorder.system(ApkInstaller.OK));

        assertEquals("Error 也必须接住并退回", ApkInstaller.OK, result);
        assertEquals(1, recorder.systemCalls);
    }

    /** 任意 {@code Throwable}（含 {@code AssertionError} / 厂商自定义 Error）都不许外泄。 */
    @Test
    public void anyThrowableFromSilentPathIsSwallowed() {
        Throwable[] wild = {new AssertionError("rom"), new IllegalStateException("rom"),
                new NullPointerException()};
        for (Throwable t : wild) {
            Recorder recorder = new Recorder();
            assertEquals("必须退回而不是崩：" + t.getClass().getSimpleName(),
                    ApkInstaller.OK, InstallRoute.install(true,
                            recorder.silentThrowing(t), recorder.system(ApkInstaller.OK)));
            assertEquals(1, recorder.systemCalls);
        }
    }

    /**
     * 静默那条「既不成功也不抛」地返回了一个错码：按没试成处理，退回。
     *
     * <p>这是 {@link ApkInstaller#ERR_SILENT_UNSUPPORTED} 之外的一种防御：
     * 将来若有人让静默入口返回别的错码，路由必须仍然退回，而不是把那个码当结果交给界面。
     */
    @Test
    public void unknownSilentResultIsTreatedAsFailure() {
        Recorder recorder = new Recorder();
        int result = InstallRoute.install(true,
                recorder.silent(ApkInstaller.ERR_FILE),
                recorder.system(ApkInstaller.OK));
        assertEquals("静默返回非 OK_SILENT 一律算没成", ApkInstaller.OK, result);
        assertEquals(1, recorder.systemCalls);
    }

    // ---------------- 5. 边界 ----------------

    /** 系统安装器入口为 null 时给「没有安装器」，不许 NPE。 */
    @Test
    public void nullSystemAttemptReportsNoInstaller() {
        assertEquals(ApkInstaller.ERR_NO_INSTALLER,
                InstallRoute.install(false, null, null));
        assertEquals(ApkInstaller.ERR_NO_INSTALLER,
                InstallRoute.install(true, null, null));
    }

    /** 静默入口为 null（不该发生，但路由不许因此少走一条）：直接走系统安装器。 */
    @Test
    public void nullSilentAttemptFallsStraightThrough() {
        Recorder recorder = new Recorder();
        assertEquals(ApkInstaller.OK, InstallRoute.install(true, null,
                recorder.system(ApkInstaller.OK)));
        assertEquals(1, recorder.systemCalls);
    }

    /** 结果码不许撞号：新的两个码与既有的四个都不同。 */
    @Test
    public void newResultCodesDoNotCollideWithExistingOnes() {
        int[] all = {ApkInstaller.OK, ApkInstaller.OK_SILENT,
                ApkInstaller.ERR_FILE, ApkInstaller.ERR_NO_PERMISSION,
                ApkInstaller.ERR_NO_INSTALLER, ApkInstaller.ERR_URI,
                ApkInstaller.ERR_SILENT_UNSUPPORTED};
        for (int i = 0; i < all.length; i++) {
            for (int j = i + 1; j < all.length; j++) {
                assertTrue("结果码撞号：" + all[i] + " / " + all[j], all[i] != all[j]);
            }
        }
        assertTrue("静默成功码不许复用 OK", ApkInstaller.OK_SILENT != ApkInstaller.OK);
    }

    // ---------------- 工具 ----------------

    /** 记账用的伪安装器：只往三个计数器里写，不碰 Android。 */
    private static final class Recorder {

        int silentCalls;
        int systemCalls;
        private final List<String> calls = new ArrayList<String>();

        InstallRoute.Attempt silent(final int result) {
            return new InstallRoute.Attempt() {
                @Override
                public int attempt() {
                    silentCalls++;
                    calls.add("silent");
                    return result;
                }
            };
        }

        InstallRoute.Attempt silentThrowing(final Throwable error) {
            return new InstallRoute.Attempt() {
                @Override
                public int attempt() {
                    silentCalls++;
                    calls.add("silent");
                    if (error instanceof RuntimeException) {
                        throw (RuntimeException) error;
                    }
                    if (error instanceof Error) {
                        throw (Error) error;
                    }
                    throw new AssertionError("测试里只造 RuntimeException 与 Error", error);
                }
            };
        }

        InstallRoute.Attempt system(final int result) {
            return new InstallRoute.Attempt() {
                @Override
                public int attempt() {
                    systemCalls++;
                    calls.add("system");
                    return result;
                }
            };
        }

        String sequence() {
            return calls.toString();
        }
    }
}
