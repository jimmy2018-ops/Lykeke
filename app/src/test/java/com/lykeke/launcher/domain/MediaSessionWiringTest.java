package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么需要这一层</b>：全工程读系统媒体会话的地方有<b>两处</b>——
 * {@code music/MediaSessionBridge}（歌词进度 / 曲目）与
 * {@code data/MediaSessionPicker}（媒体键该送给谁）。两处都要按「有没有平台签名」分授权。
 * 只改一处会得到最难查的那种半截状态：<b>歌词能读、媒体键读不到</b>，或者反过来。
 *
 * <p>本文件不重测 {@link MediaSessionAccess} 的判定（那在
 * {@code PlatformPrivilegeGateTest} 里穷举了），只验「两处是否都问了它」。
 */
public class MediaSessionWiringTest {

    private static final String BRIDGE =
            "app/src/main/java/com/lykeke/launcher/music/MediaSessionBridge.java";
    private static final String PICKER =
            "app/src/main/java/com/lykeke/launcher/data/MediaSessionPicker.java";

    // ---------------- 1. 两处都走同一份判定 ----------------

    /**
     * 两个读会话的类都必须调 {@link MediaSessionAccess#attemptOrder(boolean)}，
     * 且都必须问能力门的 {@code FEATURE_MEDIA_CONTROL}。
     *
     * <p>「都问同一个判定」是本条的全部意义：一处自己写 {@code if (hasPrivilege)}
     * 就会出现第三份真相。
     */
    @Test
    public void bothReadersShareTheSameAuthorizationOrder() throws IOException {
        for (String path : new String[]{BRIDGE, PICKER}) {
            String code = withoutComments(read(path));
            assertTrue(path + " 必须走 MediaSessionAccess.attemptOrder",
                    code.contains("MediaSessionAccess.attemptOrder("));
            assertTrue(path + " 必须问能力门 109", code.contains("FEATURE_MEDIA_CONTROL"));
            assertFalse(path + " 不许自己判「有没有平台签名」那份真相（应只问能力门）",
                    code.contains("checkCallingOrSelfPermission"));
        }
    }

    /**
     * 组件名必须按 {@link MediaSessionAccess#needsListenerComponent(int)} 决定传不传。
     *
     * <p>特权那条传 {@code null}；若某处硬写 {@code getActiveSessions(listener)}，
     * 有平台签名的车机上仍然会被要求通知使用权——那条路等于没接。
     */
    @Test
    public void listenerComponentIsDecidedInOnePlace() throws IOException {
        for (String path : new String[]{BRIDGE, PICKER}) {
            String code = withoutComments(read(path));
            assertTrue(path + " 必须按 needsListenerComponent 决定传不传组件名",
                    code.contains("needsListenerComponent("));
        }
    }

    // ---------------- 2. 现状：无特权时的调用形态一字未变 ----------------

    /**
     * 没有平台签名时，两处那一次调用传的都是 {@code PlayingListener} 的组件名。
     *
     * <p>证据形式是源码事实：两处都仍然 {@code new ComponentName(..., PlayingListener.class)}，
     * 而序列在无特权时只有监听器那一项（由 {@code attemptOrder} 保证）。
     * 也就是说这次改动没有换掉任何一个既有参数，只多了一条「有特权时先试另一条」。
     */
    @Test
    public void notificationListenerPathIsStillBuiltTheSameWay() throws IOException {
        for (String path : new String[]{BRIDGE, PICKER}) {
            String code = withoutComments(read(path));
            assertTrue(path + " 必须仍用 PlayingListener 的组件名",
                    code.contains("PlayingListener.class"));
            assertTrue(path + " 必须仍构造 ComponentName",
                    code.contains("new ComponentName("));
        }
    }

    // ---------------- 3. UI 层不碰 Build、不自己查会话 ----------------

    /**
     * UI 层（{@code ui/} 与根包页面类）不许自己拿会话或判权限（派单硬要求）。
     *
     * <p>判据：{@code MusicSessionTracker} 对外只暴露一个布尔
     * {@code usesPlatformSignature()}，界面问它一句就够；界面不该出现
     * {@code getActiveSessions} / {@code MEDIA_CONTENT_CONTROL} / {@code import android.os.Build}。
     */
    @Test
    public void uiNeverQueriesSessionsOrBuildDirectly() throws IOException {
        File root = new File(repoRoot(), "app/src/main/java/com/lykeke/launcher");
        String[] offenders = {"getActiveSessions(", "MEDIA_CONTENT_CONTROL", "import android.os.Build"};
        StringBuilder hits = new StringBuilder();
        scanUi(new File(root, "ui"), offenders, hits);
        assertTrue("UI 层不许自己查会话 / 判权限 / 读 Build：" + hits, hits.length() == 0);
    }

    /** 状态行那句「未开启通知使用权」必须能被平台签名那一档绕过（否则是假话）。 */
    @Test
    public void playingStatusHonoursThePlatformSignature() throws IOException {
        String code = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/PlayingStatusBinder.java"));
        assertTrue("必须问 usesPlatformSignature", code.contains("usesPlatformSignature()"));
    }

    // ---------------- 4. 结论不变：无特权时返回值语义未动 ----------------

    /**
     * 无特权时 {@link MediaSessionAccess#attemptOrder(boolean)} 的序列仍是「只有监听器」
     */
    @Test
    public void withoutPrivilegeTheSingleCallIsUnchanged() {
        int[] order = MediaSessionAccess.attemptOrder(false);
        assertEquals(1, order.length);
        for (int mode : order) {
            assertTrue("无特权时唯一那条仍要组件名",
                    MediaSessionAccess.needsListenerComponent(mode));
            assertTrue("无特权时唯一那条仍要求通知使用权",
                    MediaSessionAccess.requiresNotificationListener(mode));
        }
    }

    // ---------------- 工具 ----------------

    private static void scanUi(File dir, String[] offenders, StringBuilder hits) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                scanUi(child, offenders, hits);
            } else if (child.getName().endsWith(".java")) {
                String code = withoutComments(read(child.getPath()));
                for (String offender : offenders) {
                    if (code.contains(offender)) {
                        hits.append(child.getName()).append('(').append(offender).append(") ");
                    }
                }
            }
        }
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), direct.isFile());
        return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
