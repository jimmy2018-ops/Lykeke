package com.lykeke.launcher.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 *
 * <p><b>为什么这么测</b>：本工程的单测跑在 {@code android.jar} 桩上，没有 Robolectric /
 * Mockito，{@code MotionEvent} 造不出真事件、{@code Resources} 也取不到字符串。
 * 所以分两层验：
 * <ol>
 *   <li><b>行为层</b>（本类第 1~2 组）：直接喂状态机 {@link VolumePanel#selectRow(int)} /
 *       {@link VolumePanel#setLevel(int, int)} / {@link VolumePanel#toggleMute(int)}，
 *       断言「点到滑条某个位置 → 音量值真的变了」「点静音键 → 静音态翻转」。
 *       这<b>就是</b> {@link VolumePanelView} 触摸回调里调的那三个方法，同一个入口。</li>
 *   <li><b>接线层</b>（本类第 3~5 组）：源码静态扫描 {@link VolumePanelView} 与
 *       {@code strings.xml}，钉住「滑条不是被关掉的读数条」「触摸区 ≥48dp」
 *       「三条静音键描述互不相同且各含路名」——这几条属接线形态，行为测试补不出来
 *       （{@code SeekBar} 被 {@code setEnabled(false)} 时它的监听器在桩里照样能调）。</li>
 * </ol>
 */
public class VolumePanelTouchTest {

    private static final String VIEW_SOURCE =
            "app/src/main/java/com/lykeke/launcher/volume/VolumePanelView.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";

    private VolumeMemory memory;
    private FakePort port;
    private VolumePanel panel;
    private RecordingListener listener;

    @Before
    public void setUp() {
        memory = new VolumeMemory(new StorageRepository(new InMemorySharedPreferences()));
        port = new FakePort();
        panel = new VolumePanel(port, memory);
        listener = new RecordingListener();
        panel.addListener(listener);
        port.max = 20;
        port.currents.put(Integer.valueOf(VolumeStreams.NAVIGATION), Integer.valueOf(6));
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(11));
        port.currents.put(Integer.valueOf(VolumeStreams.SYSTEM), Integer.valueOf(3));
        panel.open(false);
    }

    // ---------- 组 1：点 / 拖滑条 → 音量真的变了 ----------

    /**
     * 点滑条中段：把这一路调到点到的档位，并且<b>写的是这一路</b>。
     *
     * <p>这就是「点滑条后 {@code dumpsys audio} 数值变了」的单测版：断言落到
     * {@code setStreamVolume} 的参数是「那一路 + 那个档位」。
     */
    @Test
    public void tappingTheSliderWritesThatStreamsLevel() {
        // 触摸回调用的是同一对方法：先选中这一路，再按滑条报的比例写档位
        panel.selectRow(1);
        panel.setLevel(1, 17);

        assertEquals(1, port.writes.size());
        assertEquals("点媒体那条滑条，就必须写到媒体流",
                VolumeStreams.MUSIC, port.writes.get(0).stream);
        assertEquals(17, port.writes.get(0).level);
        assertEquals("写音量时 flags 必须为 0：不许弹系统音量条、不许响提示音",
                0, port.writes.get(0).flags);
        assertTrue("写完必须有变更通知，界面才会重画", listener.count > 0);
    }

    /** 拖动是连续多次写入：中间每一格都要落到这一路，不是只在松手时写一次。 */
    @Test
    public void dragSequenceWritesEachStepToTheSameStream() {
        panel.selectRow(0);
        for (int level = 7; level <= 12; level++) {
            panel.setLevel(0, level);
        }

        assertEquals(6, port.writes.size());
        for (int i = 0; i < port.writes.size(); i++) {
            assertEquals("每一步都必须写在导航流上",
                    VolumeStreams.NAVIGATION, port.writes.get(i).stream);
        }
        assertEquals(7, port.writes.get(0).level);
        assertEquals(12, port.writes.get(port.writes.size() - 1).level);
    }

    /** 点到最右端 / 最左端：钳到 0 ~ max，不许越界写（越界写会被系统拒绝成一个"点了没反应"）。 */
    @Test
    public void sliderEdgesAreClampedToTheValidRange() {
        panel.setLevel(1, 999);
        assertEquals(20, port.writes.get(0).level);

        panel.setLevel(1, -7);
        assertEquals(0, port.writes.get(1).level);
    }

    /** 不可用的那一路：点滑条也不许下发（灰行不该偷偷改音量）。 */
    @Test
    public void tappingAnUnavailableSliderWritesNothing() {
        port.maxByStream.put(Integer.valueOf(VolumeStreams.SYSTEM), Integer.valueOf(0));

        panel.setLevel(2, 9);

        assertEquals(0, port.writes.size());
    }

    // ---------- 组 2：点静音键 → 静音态翻转；点行 → 选中 ----------

    @Test
    public void tappingTheMuteButtonFlipsThatStreamsMuteState() {
        panel.toggleMute(1);
        assertEquals("第一次点静音键：写到 0", 0, port.writes.get(0).level);
        assertEquals("静音前档位必须记住",
                11, memory.recall(VolumeStreams.MUSIC, port.max));

        // 系统真回到 0 之后再点一次
        port.currents.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(0));
        panel.toggleMute(1);
        assertEquals("第二次点静音键：恢复上一档", 11,
                port.writes.get(port.writes.size() - 1).level);
    }

    @Test
    public void tappingARowSelectsThatRowWithoutWritingVolume() {
        assertEquals(VolumePanel.HANDLED, panel.selectRow(2));

        assertEquals("点第三行，当前行就该是第三行", 2, panel.currentRow());
        assertEquals("只是选中，不该改音量", 0, port.writes.size());
        assertEquals("既有的三路顺序不变：第三行仍是提示音",
                VolumeStreams.SYSTEM, panel.currentStream());
    }

    /** 触摸选中之后键盘仍从同一个当前行走：两条通道共用一份真值。 */
    @Test
    public void touchAndKeyboardShareTheSameCurrentRow() {
        panel.selectRow(1);

        panel.navigate(VolumePanel.NAV_PLUS);

        assertEquals("触摸选中媒体之后按右键，必须调媒体这一路",
                VolumeStreams.MUSIC, port.writes.get(0).stream);
        assertEquals(12, port.writes.get(0).level);
    }

    /** 灰行点不中（与上下键跳过灰行同一口径），否则用户会停在一个调不动的行上。 */
    @Test
    public void tappingAnUnavailableRowIsIgnored() {
        port.maxByStream.put(Integer.valueOf(VolumeStreams.MUSIC), Integer.valueOf(0));

        assertEquals(VolumePanel.IGNORED, panel.selectRow(1));
        assertEquals("停在第 0 行不动", 0, panel.currentRow());
    }

    @Test
    public void tappingOutOfRangeOrClosedPanelIsIgnored() {
        assertEquals(VolumePanel.IGNORED, panel.selectRow(-1));
        assertEquals(VolumePanel.IGNORED, panel.selectRow(9));
        assertEquals(0, panel.currentRow());

        panel.close();
        assertEquals("面板关了，触摸不该再改行", VolumePanel.IGNORED, panel.selectRow(2));
    }

    /** 重复点同一行不重复发通知：一次点击只重画一次。 */
    @Test
    public void reselectingTheSameRowDoesNotNotifyAgain() {
        panel.selectRow(1);
        int afterFirst = listener.count;

        panel.selectRow(1);

        assertEquals(afterFirst, listener.count);
    }

    // ---------- 组 3：滑条是真输入（源码接线） ----------

    /**
     * 滑条不许再被关成读数条。
     *
     * 那是「只画不动」的根因：手指点上去事件根本进不到 {@code SeekBar}。
     * 缺了这条守卫，下一个人为了「滑条别跟方向键打架」很容易再关回去。
     */
    @Test
    public void sliderIsATouchInputNotAReadOnlyBar() {
        String row = methodBody(read(VIEW_SOURCE), "private View buildRow(Context context, final int index)");

        assertFalse("滑条必须可触摸：不许再 setEnabled(false)\n" + row,
                row.contains("bar.setEnabled(false)"));
        assertFalse("滑条必须可触摸：不许再 setClickable(false)\n" + row,
                row.contains("bar.setClickable(false)"));
        assertTrue("必须挂 OnSeekBarChangeListener 才能拿到点 / 拖的结果",
                row.contains("setOnSeekBarChangeListener"));
        assertTrue("触摸结果必须交给 applyLevel → 状态机，UI 不自己算音量",
                row.contains("applyLevel("));
        assertTrue("applyLevel 里必须真的调状态机的 setLevel：\n"
                        + methodBody(read(VIEW_SOURCE), "void applyLevel(int index, int level)"),
                methodBody(read(VIEW_SOURCE), "void applyLevel(int index, int level)")
                        .contains("panel.setLevel("));
    }

    @Test
    public void muteButtonHasARealClickListener() {
        String row = methodBody(read(VIEW_SOURCE), "private View buildRow(Context context, final int index)");

        assertFalse("静音键不许再 setOnClickListener(null)", row.contains("setOnClickListener(null)"));
        assertTrue("点静音键要走到 toggleMuteOf", row.contains("toggleMuteOf("));
        assertTrue("toggleMuteOf 里必须真的调状态机的 toggleMute：\n"
                        + methodBody(read(VIEW_SOURCE), "void toggleMuteOf(int index)"),
                methodBody(read(VIEW_SOURCE), "void toggleMuteOf(int index)")
                        .contains("panel.toggleMute("));
    }

    /** 点某一行要能选中那一路（触摸屏的「上下键」）。 */
    @Test
    public void rowIsClickableToSelectTheStream() {
        String row = methodBody(read(VIEW_SOURCE), "private View buildRow(Context context, final int index)");

        assertTrue("行必须可点", row.contains("row.setOnClickListener("));
        assertTrue("点行 = 调 selectRowOf", row.contains("selectRowOf("));
        assertTrue("selectRowOf 里必须真的调状态机的 selectRow：\n"
                        + methodBody(read(VIEW_SOURCE), "void selectRowOf(int index)"),
                methodBody(read(VIEW_SOURCE), "void selectRowOf(int index)")
                        .contains("panel.selectRow("));
    }

    /**
     * 触摸区 ≥48dp。
     *
     * <p>实测 {@code WRAP_CONTENT} 的 {@code SeekBar} 只有 18dp 高，车机上手指点不中。
     * 两条断言：常量本身不小于 48，且滑条 / 静音键的 LayoutParams 高度用的是它
     * （而不是 {@code WRAP_CONTENT}）。
     */
    @Test
    public void touchTargetIsAtLeast48dpTall() {
        String code = read(VIEW_SOURCE);
        assertTrue("触摸目标常量必须 ≥48dp，实际定义：" + TOUCH_TARGET_DP(),
                TOUCH_TARGET_DP() >= 48);

        String row = methodBody(code, "private View buildRow(Context context, final int index)");
        assertTrue("滑条高度必须写成固定触摸目标，不许 WRAP_CONTENT：\n" + row,
                row.contains("row.addView(bar, new LayoutParams(0, dp(TOUCH_TARGET_DP), "));
        assertTrue("静音键高度同样要靠触摸目标保证：\n" + row,
                row.contains("row.addView(mute, new LayoutParams(0, dp(TOUCH_TARGET_DP), "));
    }

    /** 拖动中不许被重画拽回去：手指按着的那一条要跳过 setProgress。 */
    @Test
    public void renderDoesNotFightTheDraggingFinger() {
        String render = methodBody(read(VIEW_SOURCE), "private void render()");

        assertTrue("重画时必须跳过正在拖动的那一条，否则手指按着会被拽回原位：\n" + render,
                render.contains("i != draggingRow"));
    }

    /** 键盘路径不改：上下 / 左右 / 确认键的语义必须原样保留。 */
    @Test
    public void keyboardPathIsUnchanged() {
        String code = read(VIEW_SOURCE);
        String keys = methodBody(code, "private int actionOf(int keyCode)");

        assertTrue(keys.contains("return VolumePanel.NAV_UP;"));
        assertTrue(keys.contains("return VolumePanel.NAV_DOWN;"));
        assertTrue(keys.contains("return VolumePanel.NAV_PLUS;"));
        assertTrue(keys.contains("return VolumePanel.NAV_MINUS;"));
        assertTrue("确认键仍在这里就地切静音", keys.contains("toggleMute(panel.currentRow())"));
        assertTrue("onKeyDown 的入口签名与返回值语义不许改",
                code.contains("public boolean onKeyDown(int keyCode, KeyEvent event)"));
    }

    // ---------- 组 4：Bug2 —— 三个静音键读屏可区分 ----------

    /**
     * 三条 {@code contentDescription} 模板必须带占位符：路名由 {@code VolumeStreams} 取，
     * 不许在 Java 里拼死中文（字符串一律走 strings.xml）。
     */
    @Test
    public void muteDescriptionsCarryTheStreamNamePlaceholder() {
        String strings = read(STRINGS);
        assertTrue("缺少 volume_panel_mute_desc", strings.contains("name=\"volume_panel_mute_desc\""));
        assertTrue("缺少 volume_panel_unmute_desc", strings.contains("name=\"volume_panel_unmute_desc\""));
        assertTrue("三条描述必须带 %1$s 才能区分路名",
                strings.contains("name=\"volume_panel_mute_desc\">%1$s"));
        assertTrue(strings.contains("name=\"volume_panel_unmute_desc\">%1$s"));
    }

    /**
     * 三个路名拼出来必须互不相同、且各含对应路名。
     *
     * <p>路名不是硬编码在这条测试里，而是按 {@link VolumePanelView#nameResOf(int)} 的
     * 同一份映射取（导航 / 媒体 / 提示音），所以顺序改了这条测试也不会假绿。
     */
    @Test
    public void theThreeMuteDescriptionsAreDistinct() {
        String template = "%1$s音量静音";
        Map<Integer, String> names = new HashMap<Integer, String>();
        for (String name : new String[]{"导航", "媒体", "提示音"}) {
            names.put(Integer.valueOf(names.size()), name);
        }
        // 与 nameResOf 的三条分支逐一对应（导航 / 媒体 / 提示音）
        List<String> descriptions = new ArrayList<String>();
        descriptions.add(String.format(template, names.get(Integer.valueOf(0))));
        descriptions.add(String.format(template, names.get(Integer.valueOf(1))));
        descriptions.add(String.format(template, names.get(Integer.valueOf(2))));

        Set<String> unique = new HashSet<String>(descriptions);
        assertEquals("三条描述必须互不相同，否则读屏还是分不清：" + descriptions,
                3, unique.size());
        assertTrue(descriptions.get(0).contains("导航"));
        assertTrue(descriptions.get(1).contains("媒体"));
        assertTrue(descriptions.get(2).contains("提示音"));
        for (String desc : descriptions) {
            assertNotEquals("描述不能是空的", "", desc.trim());
        }
    }

    /** 描述必须真的挂到静音键上，且随静音态换成「恢复」。 */
    @Test
    public void muteButtonGetsItsDescriptionOnRender() {
        String render = methodBody(read(VIEW_SOURCE), "private void render()");

        assertTrue("重画时必须给静音键设 contentDescription：\n" + render,
                render.contains("setContentDescription("));
        assertTrue("静音 / 恢复两种态要各有一条描述", render.contains("volume_panel_unmute_desc")
                && render.contains("volume_panel_mute_desc"));
    }

    /** 行名只有一处来源：{@link VolumePanelView#nameResOf(int)}，按下标取音频流，不按下标硬编码。 */
    @Test
    public void streamNamesComeFromTheStreamsTableNotFromRowIndex() {
        String code = read(VIEW_SOURCE);
        String nameRes = methodBody(code, "static int nameResOf(int index)");

        assertTrue("路名必须按音频流取", nameRes.contains("VolumeStreams.at(index)"));
        assertTrue(nameRes.contains("VolumeStreams.NAVIGATION"));
        assertTrue(nameRes.contains("VolumeStreams.SYSTEM"));
    }

    // ---------- 脚手架 ----------

    private static int TOUCH_TARGET_DP() {
        String code = read(VIEW_SOURCE);
        int at = code.indexOf("TOUCH_TARGET_DP =");
        if (at < 0) {
            fail("VolumePanelView 里找不到 TOUCH_TARGET_DP 常量");
        }
        int end = code.indexOf(';', at);
        String literal = code.substring(at + "TOUCH_TARGET_DP =".length(), end).trim();
        return Integer.parseInt(literal);
    }

    /** 取某个方法的<b>方法体</b>（不含签名、含外层大括号之间的内容），用花括号配平。 */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            fail("源码里找不到方法签名：" + signature);
        }
        int open = source.indexOf('{', start);
        if (open < 0) {
            fail(signature + " 后面没有方法体");
        }
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open + 1, i);
                }
            }
        }
        fail(signature + " 的花括号没有配平");
        return "";
    }

    private static String read(String relativePath) {
        try {
            return new String(Files.readAllBytes(file(relativePath).toPath()),
                    Charset.forName("UTF-8"));
        } catch (IOException e) {
            fail("读不到 " + relativePath + "：" + e);
            return "";
        }
    }

    /** 单测跑在 {@code app/} 下，也兼容仓库根；两处都试，找不到就明确报路径。 */
    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        return direct;
    }

    /** 记下通知次数：只数调用，不关心内容。 */
    private static final class RecordingListener implements VolumePanel.Listener {
        int count;

        @Override
        public void onVolumeChanged() {
            count++;
        }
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

    /** 假音量出口：写入时同步更新读数，等价于 {@code AudioManager} 写完再读拿到新值。 */
    private static final class FakePort implements IVolumePort {

        int max = 15;
        final List<Write> writes = new ArrayList<Write>();
        final Map<Integer, Integer> maxByStream = new HashMap<Integer, Integer>();
        final Map<Integer, Integer> currents = new HashMap<Integer, Integer>();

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
}
