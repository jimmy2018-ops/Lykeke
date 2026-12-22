package com.lykeke.launcher.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>对应派单的五条验收，一条一组：
 * <ol>
 *   <li>{@link #streamsMatchThePlatformConstants} —— stream 列表与 {@code AudioManager} 常量对应正确；</li>
 *   <li>{@link #volumeChangesGoThroughSetStreamVolume} —— 调音量走 {@code setStreamVolume}（假实现验参数）；</li>
 *   <li>{@link #muteTogglesToZeroAndRestoresTheRememberedLevel} —— 静音是「切到 0 / 恢复上一档」；</li>
 *   <li>{@link #arrowKeysNavigateStreamsAndLevels} —— 方向键导航顺序正确；</li>
 *   <li>{@link #closingRestoresFocusToWhereItCameFrom} —— 关掉后焦点回到原处（状态机可验）。</li>
 * </ol>
 *
 * <p><b>全部用假 {@link IVolumePort}</b>，不 touch 任何 Android 音频服务——
 * 单测跑在 JVM 上，{@code AudioManager} 只有桩，真调测不出「参数对不对」。
 * 第 1 组例外：它显式引用 {@code AudioManager} 的常量做等值断言，
 * 这两个数在 android.jar 里是编译期常量，javac 会内联，因此不需要运行时。
 */
public class VolumePanelTest {

    private InMemorySharedPreferences prefs;
    private VolumeMemory memory;
    private FakePort port;
    private VolumePanel panel;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        memory = new VolumeMemory(new StorageRepository(prefs));
        port = new FakePort();
        panel = new VolumePanel(port, memory);
    }

    // ---------- 验收 1：stream 列表与 AudioManager 常量对应 ----------

    /**
     * 我们说的三路必须是平台的那三路。
     *
     * <p>这条是「不改数字也对」的守卫：{@link VolumeStreams} 里的常量是为了让 domain 层
     * 不 import {@code android.media} 才复写的，一旦有人手滑改错，
     * 面板就会去调一个完全不同的音频流（例如把提示音调成铃声）。
     */
    @Test
    public void streamsMatchThePlatformConstants() {
        assertEquals(android.media.AudioManager.STREAM_MUSIC, VolumeStreams.MUSIC);
        assertEquals(android.media.AudioManager.STREAM_NOTIFICATION, VolumeStreams.NAVIGATION);
        assertEquals(android.media.AudioManager.STREAM_SYSTEM, VolumeStreams.SYSTEM);
    }

    @Test
    public void panelExposesThreeRowsInStableOrder() {
        port.max = 20;
        assertEquals(3, panel.rowCount());
        // 顺序由「上下键切路」的落点验：打开在第 0 行（导航），按两次下键到第 2 行（提示音）
        panel.open(false);
        assertEquals(VolumeStreams.NAVIGATION, panel.currentStream());
        panel.navigate(VolumePanel.NAV_DOWN);
        assertEquals(VolumeStreams.MUSIC, panel.currentStream());
        panel.navigate(VolumePanel.NAV_DOWN);
        assertEquals(VolumeStreams.SYSTEM, panel.currentStream());

        assertEquals(0, VolumeStreams.indexOf(VolumeStreams.NAVIGATION));
        assertEquals(1, VolumeStreams.indexOf(VolumeStreams.MUSIC));
        assertEquals(2, VolumeStreams.indexOf(VolumeStreams.SYSTEM));
        assertEquals(-1, VolumeStreams.indexOf(999));
    }

    // ---------- 验收 2：调音量走 setStreamVolume ----------

    @Test
    public void volumeChangesGoThroughSetStreamVolume() {
        port.max = 30;
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(10));

        panel.setLevel(1, 17);

        assertEquals(1, port.writes.size());
        Write w = port.writes.get(0);
        assertEquals("必须写到媒体流", VolumeStreams.MUSIC, w.stream);
        assertEquals("必须写到目标档位", 17, w.level);
        assertEquals("flags 必须为 0：不许弹系统音量 UI、不许响提示音", 0, w.flags);
    }

    @Test
    public void levelIsClampedToMaxBeforeWriting() {
        port.max = 10;
        panel.setLevel(0, 99);
        assertEquals(10, port.writes.get(0).level);
        panel.setLevel(0, -5);
        assertEquals(0, port.writes.get(1).level);
    }

    @Test
    public void sameLevelIsNotWrittenTwice() {
        port.max = 20;
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(7));

        panel.setLevel(1, 7);

        assertEquals("同值不该再下发一次", 0, port.writes.size());
    }

    @Test
    public void unavailableStreamIsNeverWritten() {
        port.max = 0;       // 这台车的三路全都不可用

        assertFalse(panel.availableOf(0));
        assertFalse(panel.setLevel(0, 5));
        assertFalse(panel.toggleMute(0));
        assertEquals(0, port.writes.size());
    }

    /** 单路不可用（个别 ROM 把 STREAM_NOTIFICATION 的 max 设成 0）时，只灰那一路。 */
    @Test
    public void oneUnavailableStreamDoesNotAffectTheOthers() {
        port.maxByStream.put(Integer.valueOf(VolumeStreams.NAVIGATION), Integer.valueOf(0));
        port.max = 15;

        assertFalse(panel.availableOf(0));
        assertTrue(panel.availableOf(1));
        assertTrue(panel.availableOf(2));
        assertTrue(panel.setLevel(1, 9));
        assertEquals(1, port.writes.size());
    }

    // ---------- 验收 3：静音是「切到 0 / 恢复上一档」 ----------

    @Test
    public void muteTogglesToZeroAndRestoresTheRememberedLevel() {
        port.max = 30;
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(18));

        assertTrue(panel.toggleMute(1));
        assertEquals("静音 = 写到 0", 0, port.writes.get(0).level);
        assertEquals("静音必须记住原来的档位", 18,
                memory.recall(VolumeStreams.MUSIC, port.max));

        // 系统真回到 0 之后再取消静音
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(0));
        assertTrue(panel.toggleMute(1));
        assertEquals("取消静音要回到原来那一档，而不是拍一个中档",
                18, port.writes.get(1).level);
    }

    /**
     * 从没调过就按静音键（当前已经是 0）：恢复一个「听得见」的档位，不能还是 0。
     *
     * <p>「按了没反应」是车机上最糟的反馈之一——用户会以为按键坏了。
     */
    @Test
    public void unmuteFromSilenceFallsBackToAHalfLevel() {
        port.max = 20;
        port.currents.put(Integer.valueOf(VolumeStreams.SYSTEM), Integer.valueOf(0));

        assertTrue(panel.toggleMute(2));

        int level = port.writes.get(0).level;
        assertTrue("恢复后必须听得见：" + level, level > 0);
        assertEquals("没记过就取最大值的一半", 10, level);
    }

    /** 记忆要跨进程存活（熄火即断电，只记内存等于没记）。 */
    @Test
    public void rememberedLevelSurvivesRestart() {
        port.max = 30;
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(23));
        panel.toggleMute(1);

        // 同一份落盘、全新的状态机：等价于熄火后再上电
        VolumePanel reloaded = new VolumePanel(port, new VolumeMemory(
                new StorageRepository(prefs)));
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(0));
        assertTrue(reloaded.toggleMute(1));
        assertEquals(23, port.writes.get(port.writes.size() - 1).level);
    }

    /** 记下来的档位超过当前最大值（换了音频 profile）时不能越界写回。 */
    @Test
    public void rememberedLevelAboveMaxIsDiscarded() {
        memory.remember(VolumeStreams.MUSIC, 40);
        assertEquals("越界记忆按没有处理", -1, memory.recall(VolumeStreams.MUSIC, 15));
        assertFalse(VolumeStreams.restorable(40, 15));
        assertTrue(VolumeStreams.restorable(15, 15));
    }

    // ---------- 验收 4：方向键导航顺序 ----------

    @Test
    public void arrowKeysNavigateStreamsAndLevels() {
        port.max = 30;
        panel.open(false);
        assertEquals("打开时落在第一行", 0, panel.currentRow());
        assertEquals(VolumeStreams.NAVIGATION, panel.currentStream());

        panel.navigate(VolumePanel.NAV_DOWN);
        assertEquals("下键往下切一路", 1, panel.currentRow());
        assertEquals(VolumeStreams.MUSIC, panel.currentStream());

        panel.navigate(VolumePanel.NAV_DOWN);
        assertEquals(2, panel.currentRow());

        panel.navigate(VolumePanel.NAV_DOWN);
        assertEquals("到底不循环", 2, panel.currentRow());

        panel.navigate(VolumePanel.NAV_UP);
        assertEquals(1, panel.currentRow());
        panel.navigate(VolumePanel.NAV_UP);
        panel.navigate(VolumePanel.NAV_UP);
        assertEquals("到顶不再往上", 0, panel.currentRow());
    }

    @Test
    public void horizontalKeysChangeTheCurrentStreamLevel() {
        port.max = 30;
        port.currents.put(Integer.valueOf(VolumeStreams.NAVIGATION), Integer.valueOf(10));
        panel.open(false);

        panel.navigate(VolumePanel.NAV_PLUS);
        assertEquals(11, lastLevel());
        assertEquals("必须写在导航流上", VolumeStreams.NAVIGATION, lastStream());

        panel.navigate(VolumePanel.NAV_MINUS);
        assertEquals(10, lastLevel());
    }

    @Test
    public void navigationSkipsUnavailableStreams() {
        port.max = 20;
        port.maxByStream.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(0));
        panel.open(false);

        panel.navigate(VolumePanel.NAV_DOWN);

        assertEquals("媒体这一路不可用时要跳过", 2, panel.currentRow());
        assertEquals(VolumeStreams.SYSTEM, panel.currentStream());
    }

    @Test
    public void backClosesThePanelAndUnhandledKeysArePassedThrough() {
        panel.open(false);
        assertEquals(VolumePanel.HANDLED, panel.navigate(VolumePanel.NAV_DOWN));
        assertEquals(VolumePanel.IGNORED, panel.navigate(999));
        assertTrue(panel.isOpen());

        assertEquals("开着时返回键 = 关掉它", VolumePanel.CLOSED, panel.back());
        assertFalse(panel.isOpen());
        assertEquals("关掉之后不再吃键", VolumePanel.IGNORED,
                panel.navigate(VolumePanel.NAV_DOWN));
        assertEquals("已经关了再按返回，交还系统", VolumePanel.IGNORED, panel.back());
    }

    /** 面板没打开时不许吃方向键：那是别的东西（焦点遍历）在用。 */
    @Test
    public void closedPanelDoesNotSwallowKeys() {
        assertEquals(VolumePanel.IGNORED, panel.navigate(VolumePanel.NAV_DOWN));
        assertEquals(0, panel.currentRow());
    }

    // ---------- 验收 5：关掉后焦点回到原处 ----------

    @Test
    public void closingRestoresFocusToWhereItCameFrom() {
        panel.open(true);
        assertEquals(VolumePanel.FOCUS_RESTORE_PREVIOUS, panel.close());
    }

    @Test
    public void closingWithoutAFocusOriginReportsNone() {
        panel.open(false);
        assertEquals(VolumePanel.FOCUS_NONE, panel.close());
    }

    /** 连续两次关闭不该「第二次还报要还焦点」——那会让焦点被抢两次。 */
    @Test
    public void focusRestoreHappensOnce() {
        panel.open(true);
        assertEquals(VolumePanel.FOCUS_RESTORE_PREVIOUS, panel.close());
        assertEquals(VolumePanel.FOCUS_NONE, panel.close());
    }

    @Test
    public void reopeningResetsToTheFirstRow() {
        port.max = 20;
        panel.open(true);
        panel.navigate(VolumePanel.NAV_DOWN);
        panel.close();

        panel.open(true);

        assertEquals("重开必须回到第一行，不能停在上次那一行", 0, panel.currentRow());
    }

    // ---------- 零依赖兜底 ----------

    @Test
    public void nullPortDegradesToAllUnavailableWithoutThrowing() {
        VolumePanel bare = new VolumePanel(null, null);

        assertEquals(0, bare.maxOf(0));
        assertEquals(0, bare.levelOf(0));
        assertFalse(bare.availableOf(0));
        assertFalse(bare.setLevel(0, 5));
        assertFalse(bare.toggleMute(0));
        bare.open(false);
        assertEquals(VolumePanel.HANDLED, bare.navigate(VolumePanel.NAV_DOWN));
    }

    // ---------- 脚手架 ----------

    private int lastLevel() {
        return port.writes.get(port.writes.size() - 1).level;
    }

    private int lastStream() {
        return port.writes.get(port.writes.size() - 1).stream;
    }

    /** 一次写：流 / 档位 / flags。 */
    private static final class Write {
        final int stream;
        final int level;
        final int flags;

        Write(int stream, int level, int flags) {
            this.stream = stream;
            this.level = level;
            this.flags = flags;
        }
    }

    /**
     * 假音量出口：可设统一上限或按流设上限，记下每一次写。
     *
     * <p>写入时同步更新 {@code currents}——真实 {@code AudioManager} 也是这样：
     * 写完再读拿到的是新值。不模拟这一步就测不出「静音 → 取消静音」的往返。
     */
    private static final class FakePort implements IVolumePort {

        int max = 15;
        final List<Write> writes = new ArrayList<Write>();
        final java.util.Map<Integer, Integer> maxByStream =
                new java.util.HashMap<Integer, Integer>();
        final java.util.Map<Integer, Integer> currents =
                new java.util.HashMap<Integer, Integer>();

        @Override
        public int maxVolume(int stream) {
            Integer special = maxByStream.get(Integer.valueOf(stream));
            return special != null ? special.intValue() : max;
        }

        @Override
        public int currentVolume(int stream) {
            Integer value = currents.get(Integer.valueOf(stream));
            return value != null ? value.intValue() : 0;
        }

        @Override
        public boolean setVolume(int stream, int level, int flags) {
            writes.add(new Write(stream, level, flags));
            currents.put(Integer.valueOf(stream), Integer.valueOf(level));
            return true;
        }
    }

    /** 只用到落盘的记忆表，这里顺带钉住 key 的生成口径。 */
    @Test
    public void memoryKeyIsStablePerStream() {
        assertEquals("volume_before_mute_music", VolumeMemory.keyOf(VolumeStreams.MUSIC));
        assertEquals("volume_before_mute_navigation",
                VolumeMemory.keyOf(VolumeStreams.NAVIGATION));
        assertEquals("volume_before_mute_system", VolumeMemory.keyOf(VolumeStreams.SYSTEM));
        assertNotEquals(VolumeMemory.keyOf(VolumeStreams.MUSIC),
                VolumeMemory.keyOf(VolumeStreams.SYSTEM));
    }
}
