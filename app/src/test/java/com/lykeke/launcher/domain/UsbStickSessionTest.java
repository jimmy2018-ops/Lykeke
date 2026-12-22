package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>全部用注入的假设备与假探针</b>：没有真 U 盘、没有 {@code UsbManager}、
 * 不碰文件系统。会话逻辑只认 {@link UsbStickSession.Stick} 与
 * {@link UsbStickSession.Port}，所以「插上 → 询问 → 交给既有能力」这条链能在 JVM 上走完整。
 *
 * <p><b>「既有能力」用 {@link RecordingPort} 记账</b>：音乐档是否真的调了既有扫盘入口、
 * 忽略档是否真的一次扫描都没触发——这类要求只有记账式假件能钉死。
 */
public class UsbStickSessionTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;
    private UsbStickMemory memory;
    private RecordingPort port;
    private UsbStickSession session;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);
        memory = new UsbStickMemory(SettingsStores.adapt(repository));
        port = new RecordingPort();
        session = new UsbStickSession(memory, port);
    }

    // ---------------- 第 1 条：插入 → 一次选择请求；已知选择 → 不再问 ----------------

    @Test
    public void firstAttachAsksOnce() {
        UsbStickSession.Request request = session.onAttached(stick("UDISK-A"));

        assertEquals("第一次插上要问", UsbStickSession.Request.ASK, request);
        assertTrue(session.isAsking());
        assertEquals("只问一次", 1, session.askedKeys().size());
        assertTrue("问之前不许触发任何扫描", port.musicScans.isEmpty());
        assertTrue(port.galleryRoots.isEmpty());
    }

    @Test
    public void knownStickIsNotAskedAgain() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.MUSIC, true);

        // 拔掉再插上同一块盘
        session.onDetached("UDISK-A");
        int scansBefore = port.musicScans.size();
        UsbStickSession.Request request = session.onAttached(stick("UDISK-A"));

        assertEquals("记住的盘不该再问", UsbStickSession.Request.RESUMED_MUSIC, request);
        assertFalse("此刻不该有待答的选择", session.isAsking());
        assertEquals("只该多扫一次", scansBefore + 1, port.musicScans.size());
    }

    /** 只这一次（不记）时下一次还要问 —— 与「总是这样」形成对照。 */
    @Test
    public void answerWithoutRememberingAsksAgainNextTime() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.IGNORE, false);

        session.onDetached("UDISK-A");
        assertEquals("没记过就要再问", UsbStickSession.Request.ASK,
                session.onAttached(stick("UDISK-A")));
    }

    // ---------------- 第 2 条：选「音乐」 → 交给既有音乐源路径 ----------------

    @Test
    public void musicChoiceHandsOverToTheExistingScanner() {
        session.onAttached(stick("UDISK-A"));
        assertTrue(session.answer("UDISK-A", UsbStickChoice.MUSIC, true));

        assertEquals("必须交给既有扫盘入口一次", 1, port.musicScans.size());
        assertEquals("/storage/UDISK-A", port.musicScans.get(0));
        assertTrue("音乐档不该登记图片根", port.galleryRoots.isEmpty());
        assertEquals("要记下来", UsbStickChoice.MUSIC, memory.recall("UDISK-A"));
    }

    // ---------------- 第 3 条：选「忽略」 → 不触发任何扫描 ----------------

    @Test
    public void ignoreChoiceTriggersNothingAtAll() {
        session.onAttached(stick("UDISK-A"));
        assertTrue(session.answer("UDISK-A", UsbStickChoice.IGNORE, true));

        assertTrue("忽略档一次扫描都不许触发", port.musicScans.isEmpty());
        assertTrue("忽略档也不许登记图片根", port.galleryRoots.isEmpty());
        assertEquals("忽略也要记下来，下次别再问", UsbStickChoice.IGNORE,
                memory.recall("UDISK-A"));
        assertEquals("忽略档不算「正在用」，拔出时无需停", 0, port.stops.size());
    }

    /** 图库档单独记：不扫音频，只登记根。 */
    @Test
    public void galleryChoiceRegistersTheRootOnly() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.GALLERY, true);

        assertTrue("图库档不该扫音频", port.musicScans.isEmpty());
        assertEquals(1, port.galleryRoots.size());
        assertEquals("/storage/UDISK-A", port.galleryRoots.get(0));
    }

    // ---------------- 第 4 条：拔出 → 若正在使用则发停止信号，且不崩 ----------------

    @Test
    public void detachStopsTheStickInUse() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.MUSIC, true);
        assertNotNull("正在用", session.inUse());

        boolean stopped = session.onDetached("UDISK-A");

        assertTrue("正在用的盘被拔了要发停止信号", stopped);
        assertEquals(1, port.stops.size());
        assertEquals("/storage/UDISK-A", port.stops.get(0));
        assertNull("停完之后不再持有", session.inUse());
    }

    /** 忽略档的盘拔了：没在用，不许发停止信号（不然正在播的本机歌会被莫名停掉）。 */
    @Test
    public void detachOfIgnoredStickSendsNoStopSignal() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.IGNORE, true);

        assertFalse(session.onDetached("UDISK-A"));
        assertTrue(port.stops.isEmpty());
        assertFalse(session.isAsking());
    }

    /** 停止信号自己抛异常：绝不许把插拔路径带崩。 */
    @Test
    public void stopSignalThrowingDoesNotCrash() {
        port.explodeOnStop = true;
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.MUSIC, true);

        session.onDetached("UDISK-A");      // 不该抛
        assertNull(session.inUse());
    }

    /** 拔的不是正在用的那块盘：不许误停。 */
    @Test
    public void detachOfAnotherStickDoesNotStopTheCurrentOne() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.MUSIC, true);

        assertFalse(session.onDetached("UDISK-B"));
        assertTrue(port.stops.isEmpty());
        assertNotNull(session.inUse());
    }

    // ---------------- 第 5 条：拔出后重插同设备 → 记忆生效 ----------------

    @Test
    public void replugAfterDetachHonoursTheMemory() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.MUSIC, true);
        session.onDetached("UDISK-A");

        UsbStickSession.Request again = session.onAttached(stick("UDISK-A"));

        assertEquals(UsbStickSession.Request.RESUMED_MUSIC, again);
        assertFalse("重插不该再问", session.isAsking());
        assertEquals("两次都要真的交给扫盘", 2, port.musicScans.size());
    }

    /** 换一块盘要重新问：记忆是按卷标识分条存的，不是「问过一次就再也不问」。 */
    @Test
    public void aDifferentStickIsAskedAgain() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.MUSIC, true);

        assertEquals("另一块盘要重新问", UsbStickSession.Request.ASK,
                session.onAttached(stick("UDISK-B")));
    }

    // ---------------- 第 6 条：无权限 / 打不开 → 提示不支持，不崩 ----------------

    @Test
    public void unreadableStickReportsUnsupportedWithoutScanning() {
        UsbStickSession.Stick broken =
                new UsbStickSession.Stick("UDISK-X", "/storage/UDISK-X", "U 盘", false);

        UsbStickSession.Request request = session.onAttached(broken);

        assertEquals(UsbStickSession.Request.UNSUPPORTED, request);
        assertEquals("要提示一次", 1, port.unsupported.size());
        assertTrue("读不了就一条都不许扫", port.musicScans.isEmpty());
        assertTrue(port.galleryRoots.isEmpty());
        assertFalse("没在问用户", session.isAsking());
        assertNull("也没在用", session.inUse());
    }

    /** 读不了的盘也不会被记忆污染：同一块盘修好之后插上，还要问一次。 */
    @Test
    public void unreadableStickIsNotRemembered() {
        session.onAttached(new UsbStickSession.Stick("UDISK-X", "/storage/UDISK-X", "", false));
        assertNull(memory.recall("UDISK-X"));
        assertEquals(UsbStickSession.Request.ASK, session.onAttached(stick("UDISK-X")));
    }

    /** 卷标识为空（固件没给 UUID 也拿不到路径）：按「问一次」处理，绝不拿空 key 去记忆。 */
    @Test
    public void stickWithoutVolumeKeyIsAskedButNeverRemembered() {
        UsbStickSession.Stick noKey =
                new UsbStickSession.Stick("", "/storage/UDISK-Z", "U 盘", true);

        assertEquals(UsbStickSession.Request.ASK_UNREMEMBERABLE, session.onAttached(noKey));
        session.answer("", UsbStickChoice.MUSIC, true);

        assertEquals("空 key 不许写进记忆表", 0, memory.size());
        assertEquals(UsbStickSession.Request.ASK_UNREMEMBERABLE,
                session.onAttached(noKey));
    }

    // ---------------- 迟到的回答 / 空载荷 ----------------

    /** 没在问的时候收到回答：不许误记，返回 false。 */
    @Test
    public void lateAnswerForNothingPendingIsRejected() {
        assertFalse(session.answer("UDISK-A", UsbStickChoice.MUSIC, true));
        assertNull(memory.recall("UDISK-A"));
        assertTrue(port.musicScans.isEmpty());
    }

    /** 回答针对的是另一块盘：同样拒绝（防串台）。 */
    @Test
    public void answerForAnotherStickIsRejected() {
        session.onAttached(stick("UDISK-A"));
        assertFalse(session.answer("UDISK-B", UsbStickChoice.MUSIC, true));
        assertTrue(session.isAsking());
        assertTrue(port.musicScans.isEmpty());
    }

    /** 空载荷 / 空口：一律不崩。 */
    @Test
    public void nullInputsAreHarmless() {
        assertEquals(UsbStickSession.Request.UNSUPPORTED, session.onAttached(null));
        assertFalse(session.onDetached(null));
        assertFalse(session.answer(null, null, true));
        assertFalse(session.isAsking());
    }

    /** Port 为 null（还没装配好）时：判定照走，动作静默丢弃，不崩。 */
    @Test
    public void nullPortKeepsTheStateMachineAlive() {
        UsbStickSession bare = new UsbStickSession(memory, null);
        assertEquals(UsbStickSession.Request.ASK, bare.onAttached(stick("UDISK-A")));
        assertTrue(bare.answer("UDISK-A", UsbStickChoice.MUSIC, true));
        assertNotNull(bare.inUse());
        // 音乐档算「在用」，拔出时该发停止信号（这里没有 Port，只是状态收口）
        assertTrue(bare.onDetached("UDISK-A"));
    }

    /** 图库档也算「在用」：图库页可能正开着这块盘。 */
    @Test
    public void detachStopsTheGalleryStickToo() {
        session.onAttached(stick("UDISK-A"));
        session.answer("UDISK-A", UsbStickChoice.GALLERY, true);

        assertTrue(session.onDetached("UDISK-A"));
        assertEquals(1, port.stops.size());
    }

    // ---------------- 记忆表格式 ----------------

    /** 记忆表按卷标识分条存、覆盖写、坏行丢弃。 */
    @Test
    public void memoryStoresPerVolumeAndOverwrites() {
        memory.remember("UDISK-A", UsbStickChoice.MUSIC);
        memory.remember("UDISK-B", UsbStickChoice.GALLERY);
        memory.remember("UDISK-A", UsbStickChoice.IGNORE);

        assertEquals("覆盖写不该变成两条", 2, memory.size());
        assertEquals(UsbStickChoice.IGNORE, memory.recall("UDISK-A"));
        assertEquals(UsbStickChoice.GALLERY, memory.recall("UDISK-B"));
        assertNull("没记过的盘返回 null", memory.recall("UDISK-C"));

        // 落盘串是可读的 一行一条
        String raw = repository.getString(UsbStickMemory.KEY_MEMORY, "");
        assertTrue("落盘串应含 A 的档位", raw.contains("UDISK-A=ignore"));
        assertTrue("落盘串应含 B 的档位", raw.contains("UDISK-B=gallery"));
    }

    /** 坏行整行丢弃，不许被解析成默认档（否则那块盘永远不再问）。 */
    @Test
    public void brokenLinesAreDroppedRatherThanDefaulted() {
        repository.putString(UsbStickMemory.KEY_MEMORY,
                "UDISK-A=music\nUDISK-B=nonsense\n=noKey\nnoValue=\nUDISK-C=ignore");
        UsbStickMemory parsed = new UsbStickMemory(SettingsStores.adapt(repository));

        assertEquals(UsbStickChoice.MUSIC, parsed.recall("UDISK-A"));
        assertNull("认不出的档位要整行丢弃", parsed.recall("UDISK-B"));
        assertEquals(UsbStickChoice.IGNORE, parsed.recall("UDISK-C"));
        assertEquals("只留两条合法记录", 2, parsed.size());
    }

    /** 条数上限：超过之后丢最旧的，新写的永远在。 */
    @Test
    public void memoryIsCappedAndKeepsTheNewest() {
        for (int i = 0; i < UsbStickMemory.MAX_ENTRIES + 5; i++) {
            memory.remember("STICK-" + i, UsbStickChoice.MUSIC);
        }
        assertEquals("不许无限长", UsbStickMemory.MAX_ENTRIES, memory.size());
        assertNotNull("刚写进去的必须在", memory.recall("STICK-28"));
        assertNull("最旧的该被丢掉", memory.recall("STICK-0"));
    }

    /** forget 之后又要问一次。 */
    @Test
    public void forgetBringsTheQuestionBack() {
        memory.remember("UDISK-A", UsbStickChoice.MUSIC);
        assertTrue(memory.forget("UDISK-A"));
        assertNull(memory.recall("UDISK-A"));
        assertEquals(UsbStickSession.Request.ASK, session.onAttached(stick("UDISK-A")));
    }

    /** 超长 key 不落盘：那种串只可能是坏数据，截断会造出一个「看起来认识」的键。 */
    @Test
    public void overlongVolumeKeyIsRefused() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            sb.append('k');
        }
        assertFalse(memory.remember(sb.toString(), UsbStickChoice.MUSIC));
        assertEquals(0, memory.size());
    }

    // ---------------- 工具 ----------------

    private static UsbStickSession.Stick stick(String key) {
        return new UsbStickSession.Stick(key, "/storage/" + key, "U 盘", true);
    }

    /** 记账式 Port：记下每一次「交给既有能力」的调用，不触发任何真实动作。 */
    private static final class RecordingPort implements UsbStickSession.Port {

        final List<String> musicScans = new ArrayList<String>();
        final List<String> galleryRoots = new ArrayList<String>();
        final List<String> stops = new ArrayList<String>();
        final List<String> unsupported = new ArrayList<String>();

        boolean explodeOnStop;

        @Override
        public void startMusicScan(UsbStickSession.Stick stick) {
            musicScans.add(stick.root);
        }

        @Override
        public void registerGalleryRoot(String root) {
            galleryRoots.add(root);
        }

        @Override
        public void stopUsing(UsbStickSession.Stick stick) {
            if (explodeOnStop) {
                throw new IllegalStateException("停止信号炸了");
            }
            stops.add(stick.root);
        }

        @Override
        public void reportUnsupported(UsbStickSession.Stick stick) {
            unsupported.add(stick.root);
        }
    }
}
