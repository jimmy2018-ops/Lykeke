package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>对应派单的四条验收，一条一组：
 * <ol>
 *   <li>{@link #bluetoothSessionWithMetadataShowsTitleAndArtist} —— 有蓝牙会话 → 能取到歌名/歌手；</li>
 *   <li>{@link #noSessionFallsBackToAReadablePlaceholder} —— 无会话 → 占位文案（不空、不 "unknown"）；</li>
 *   <li>{@link #emptyMetadataOfABluetoothSessionUsesThePlaceholder} —— 元数据为空 → 同样走占位；</li>
 *   <li>{@link #reusesTheExistingSessionPipeline} —— 不重复造轮子（静态扫源码树，没有第二个会话查询入口）。</li>
 * </ol>
 *
 * <p><b>第 1 组为什么不 new 一个 MediaController</b>：{@code android.media.session} 在 JVM 单测里
 * 只有桩，构造不出能报元数据的会话。真正要验的是「链路能把 (包名, 歌名, 歌手) 变成界面文字」，
 * 那一段全在 {@link BluetoothTitle} 与 {@link MusicSessionTracker#applySessionTrack} 里，
 * 两者都是纯逻辑，可以直接喂值。
 */
public class BluetoothTitleTest {

    private static final String BT = BluetoothMusic.BT_PHONE_PACKAGE;
    private static final String QQ = "com.tencent.qqmusic";

    // ---------- 验收 1：有蓝牙会话能取到歌名 / 歌手 ----------

    @Test
    public void bluetoothSessionWithMetadataShowsTitleAndArtist() {
        NowPlaying now = new NowPlaying(BT, "晴天", "周杰伦", "叶惠美", Boolean.TRUE, 0L);

        assertEquals("晴天", BluetoothTitle.display(BT, now.title, "未知曲目"));
        assertEquals("周杰伦", BluetoothTitle.display(BT, now.artist, "未知歌手"));
        assertTrue("蓝牙来源必须被认出来", BluetoothTitle.isBluetooth(BT));
        assertFalse("不是蓝牙来源不许误判", BluetoothTitle.isBluetooth(QQ));
        assertFalse(BluetoothTitle.isBluetooth(null));
    }

    /** 会话链路真的把蓝牙曲目送进当前播放态（复用既有 tracker，不另建一条）。 */
    @Test
    public void sessionTrackOfBluetoothPackageReachesTheCurrentTrack() {
        // 仲裁器可能已被其它用例改过；这里先复位到「没有结论」，走既有放行分支
        MusicSessionTracker.onSessionGone(BT);

        boolean accepted = MusicSessionTracker.applySessionTrack(BT, "晴天", "周杰伦", null, true);

        assertTrue("蓝牙包名在白名单里，理应被采纳", accepted);
        NowPlaying now = PlayingListener.current();
        assertEquals(BT, now.pkg);
        assertEquals("晴天", now.title);
        assertEquals("周杰伦", now.artist);
    }

    // ---------- 验收 2：无会话 → 占位文案 ----------

    @Test
    public void noSessionFallsBackToAReadablePlaceholder() {
        // 蓝牙在放但一个字段都没报：占位必须是「蓝牙音乐」，不是空串、不是 unknown
        String text = BluetoothTitle.display(BT, null, "未知歌手");

        assertEquals("蓝牙音乐", text);
        assertFalse("不许是空串", text.isEmpty());
        assertFalse("不许出现工程语言", text.toLowerCase().contains("unknown"));
        assertFalse("不许出现工程语言", text.contains("未知"));
    }

    @Test
    public void placeholderIsStableAndNonEmpty() {
        String first = BluetoothTitle.display(BT, null, "未知曲目");
        String second = BluetoothTitle.display(BT, "", "未知歌手");
        assertEquals("两次算出来的占位必须一样", first, second);
        assertFalse(first.trim().isEmpty());
        assertEquals("占位必须是「蓝牙音乐」四个字", "蓝牙音乐", first);
    }

    /** 非蓝牙来源保留既有兜底：那几路真可能是标签没写，用户需要知道这个事实。 */
    @Test
    public void nonBluetoothKeepsTheExistingFallback() {
        assertEquals("未知歌手", BluetoothTitle.display(QQ, null, "未知歌手"));
        assertEquals("未知曲目", BluetoothTitle.display(QQ, "  ", "未知曲目"));
        assertEquals("未知歌手", BluetoothTitle.display(null, null, "未知歌手"));
    }

    // ---------- 验收 3：元数据为空 → 同样走占位 ----------

    @Test
    public void emptyMetadataOfABluetoothSessionUsesThePlaceholder() {
        String[] empties = {null, "", "   ", "\t"};

        for (int i = 0; i < empties.length; i++) {
            assertEquals("空值必须走占位：" + empties[i],
                    "蓝牙音乐", BluetoothTitle.display(BT, empties[i], "未知曲目"));
        }
    }

    @Test
    public void nonEmptyMetadataIsNeverReplaced() {
        assertEquals("晴天", BluetoothTitle.display(BT, "晴天", "未知曲目"));
        assertEquals("隔壁泰山", BluetoothTitle.display(BT, "隔壁泰山", "未知歌手"));
    }

    /** 兜底本身也没给（调错参数）时不许返回 null——界面拿 null 会在 setText 上崩。 */
    @Test
    public void nullFallbackDegradesToEmptyStringNotNpe() {
        String text = BluetoothTitle.display(QQ, null, null);
        assertEquals("", text);
    }

    // ---------- 验收 4：不重复造轮子 ----------

    /**
     * 静态检查：全工程只有<b>三处</b>会话查询入口。
     *
     * <p>派单要求「复用既有 tracker，不另起一套」。已有的三个合法入口是：
     * <ul>
     *   <li>{@code music/MediaSessionBridge}：歌词/曲目跟踪用；</li>
     *   <li>{@code data/MediaSessionPicker}：媒体键转发用；</li>
     *       需要完整列表（不是只选一个），使用通知使用权相同授权路径，不新申请权限。</li>
     * </ul>
     * <b>任何新文件</b>再写一次 {@code getActiveSessions} 都算失败。
     */
    @Test
    public void reusesTheExistingSessionPipeline() throws IOException {
        File src = new File("src/main/java/com/lykeke/launcher");
        assertTrue("找不到源码目录：" + src.getAbsolutePath(), src.isDirectory());

        List<String> withSessionQuery = new ArrayList<String>();
        collect(src, withSessionQuery);

        assertEquals("会话查询入口只允许三个（MediaSessionBridge / MediaSessionPicker / InterfaceSnapshotSource）："
                        + withSessionQuery,
                3, withSessionQuery.size());
        assertTrue(withSessionQuery.toString().contains("MediaSessionBridge.java"));
        assertTrue(withSessionQuery.toString().contains("MediaSessionPicker.java"));
        assertTrue("早期迭代：诊断包实际接口数据需要完整会话列表",
                withSessionQuery.toString().contains("InterfaceSnapshotSource.java"));
        assertFalse("本轮新增的文件不许自己再查一次会话",
                withSessionQuery.toString().contains("BluetoothTitle.java"));
    }

    /** 递归找出「自己调 getActiveSessions」的文件。 */
    private static void collect(File dir, List<String> out) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (int i = 0; i < children.length; i++) {
            File child = children[i];
            if (child.isDirectory()) {
                collect(child, out);
                continue;
            }
            if (!child.getName().endsWith(".java")) {
                continue;
            }
            if (containsSessionQuery(child)) {
                out.add(child.getName());
            }
        }
    }

    /** 读整个文件找 {@code getActiveSessions}（只认真正的调用点，注释里提到不算）。 */
    private static boolean containsSessionQuery(File file) throws IOException {
        String text = readAll(file);
        return text.contains("getActiveSessions(") && !isCommentOnly(text);
    }

    /** 本工程的文件头注释里常出现「不用 getActiveSessions」这类说明，逐个剔除注释行。 */
    private static boolean isCommentOnly(String text) {
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.contains("getActiveSessions(") && !line.startsWith("*")
                    && !line.startsWith("//") && !line.startsWith("/*")) {
                return false;       // 有一处是真正的代码
            }
        }
        return true;
    }

    private static String readAll(File file) throws IOException {
        java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(file), "UTF-8"));
        try {
            StringBuilder sb = new StringBuilder((int) file.length());
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } finally {
            reader.close();
        }
    }

    /** 两条兜底路径必须真的不同——相同就说明「蓝牙特判」根本没生效。 */
    @Test
    public void bluetoothAndOtherSourcesProduceDifferentText() {
        assertNotEquals(BluetoothTitle.display(BT, null, "未知歌手"),
                BluetoothTitle.display(QQ, null, "未知歌手"));
    }
}
