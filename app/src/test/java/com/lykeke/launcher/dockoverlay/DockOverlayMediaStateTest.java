package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.NowPlaying;

import org.junit.Test;

/**
 *
 * <p>守派单 B1 的三条设计裁决与 B3 第 1 条：
 * 无曲目 → 隐藏；{@code playing == true} → 暂停图标；{@code playing == false} → 播放图标；
 *
 * <p>全部在 JVM 上跑：本类只依赖 {@link NowPlaying}（纯值对象），不需要模拟器、
 * 不需要真实媒体会话。
 */
public class DockOverlayMediaStateTest {

    // ---------------- 有没有曲目：决定三键出不出现 ----------------

    @Test
    public void nullNowPlayingHasNoTrack() {
        DockOverlayMediaState state = DockOverlayMediaState.of(null);
        assertFalse("拿不到播放信息时不许显示控制键", state.hasTrack());
        assertFalse("控制键不可用", state.controlsAvailable());
        assertEquals("没有曲目时文字为空（界面显示占位）", "", state.line());
        assertNull("没有曲目时播放态是未知，不是暂停", state.playing());
    }

    @Test
    public void emptyNowPlayingHasNoTrack() {
        DockOverlayMediaState state = DockOverlayMediaState.of(NowPlaying.empty());
        assertFalse("空信息不算有曲目", state.hasTrack());
        assertFalse(state.controlsAvailable());
    }

    @Test
    public void blankTitleAndArtistHaveNoTrack() {
        DockOverlayMediaState state = DockOverlayMediaState.of(
                playing("", "", null, Boolean.TRUE));
        assertFalse("歌名与歌手都空，不许因为 playing==true 就显示控制键", state.hasTrack());
    }

    @Test
    public void titleOnlyIsATrack() {
        DockOverlayMediaState state = DockOverlayMediaState.of(playing("歌名", "", "album", null));
        assertTrue("只有歌名也是真实曲目", state.hasTrack());
        assertTrue(state.controlsAvailable());
        assertEquals("没有歌手就不拼分隔符", "歌名", state.line());
    }

    @Test
    public void artistOnlyIsATrack() {
        DockOverlayMediaState state = DockOverlayMediaState.of(playing(null, "歌手", null, null));
        assertTrue("只有歌手也是真实曲目", state.hasTrack());
        assertEquals("没有歌名就不要前导分隔符", "歌手", state.line());
    }

    @Test
    public void noneIsASingleton() {
        assertSame("空状态只有一份，界面比较对象身份也安全",
                DockOverlayMediaState.none(), DockOverlayMediaState.of(null));
        assertSame(DockOverlayMediaState.none(), DockOverlayMediaState.of(NowPlaying.empty()));
    }

    // ---------------- 播放键三态 ----------------

    @Test
    public void playingTrueDrawsPauseIcon() {
        assertEquals("已知在播 → 键的动作是暂停，所以画暂停图标",
                DockOverlayMediaState.ICON_PAUSE,
                DockOverlayMediaState.playPauseIcon(Boolean.TRUE));
        assertEquals(DockOverlayMediaState.ICON_PAUSE,
                DockOverlayMediaState.of(playing("x", "y", null, Boolean.TRUE)).playPauseIcon());
    }

    @Test
    public void playingFalseDrawsPlayIcon() {
        assertEquals("已知暂停 → 画播放图标",
                DockOverlayMediaState.ICON_PLAY,
                DockOverlayMediaState.playPauseIcon(Boolean.FALSE));
        assertEquals(DockOverlayMediaState.ICON_PLAY,
                DockOverlayMediaState.of(playing("x", "y", null, Boolean.FALSE)).playPauseIcon());
    }

    /**
     * 播放态未知：不许声称在播，也不许声称暂停——画「播放 / 暂停合一」形态。
     *
     * <p>把 null 当 false 处理，界面会在音乐明明放着的时侯显示一个「播放」键。
     */
    @Test
    public void playingNullDrawsCombinedIcon() {
        assertEquals("未知态必须是第三态，不许退化成播放或暂停",
                DockOverlayMediaState.ICON_UNKNOWN,
                DockOverlayMediaState.playPauseIcon(null));
        assertEquals(DockOverlayMediaState.ICON_UNKNOWN,
                DockOverlayMediaState.of(playing("x", "y", null, null)).playPauseIcon());
        assertTrue("三态必须互不相同",
                DockOverlayMediaState.ICON_PLAY != DockOverlayMediaState.ICON_PAUSE
                        && DockOverlayMediaState.ICON_PAUSE != DockOverlayMediaState.ICON_UNKNOWN
                        && DockOverlayMediaState.ICON_PLAY != DockOverlayMediaState.ICON_UNKNOWN);
    }


    /**
     *
     * <p>把它迁到本类是为了让「键出不出现」与「文字显示什么」出自同一个判断，
     * 界面上看到的字不许有任何一处改动——这几条就是那道「不许多改一个字」的锁。
     */
    @Test
    public void lineJoinsTitleAndArtistExactlyAsBefore() {
        assertEquals("歌名 - 歌手", "晴天 - 周杰伦",
                DockOverlayMediaState.of(playing("晴天", "周杰伦", "叶惠美", null)).line());
        assertEquals("只有歌名", "晴天",
                DockOverlayMediaState.of(playing("晴天", null, null, null)).line());
        assertEquals("只有歌手", "周杰伦",
                DockOverlayMediaState.of(playing(null, "周杰伦", null, null)).line());
        assertEquals("空串歌手不拼多余分隔符", "晴天",
                DockOverlayMediaState.of(playing("晴天", "", null, null)).line());
        assertEquals("空串歌名不留前导空格", "周杰伦",
                DockOverlayMediaState.of(playing("", "周杰伦", null, null)).line());
    }

    // ---------------- 分层与静态守卫 ----------------

    /**
     * 业务层零 {@code android.*} import：这是它能被 JVM 单测、也只该做纯判断的前提。
     */
    @Test
    public void stateHasNoAndroidImport() throws Exception {
        String source = readSource("DockOverlayMediaState.java");
        assertFalse("DockOverlayMediaState 不许 import 任何 android.*（连 R 都不许）",
                source.contains("import android."));
        assertFalse("不许引 R：它不碰资源", source.contains("import com.lykeke.launcher.R"));
    }

    /**
     * 取图标色的入口只有一处：{@link DockOverlayPalette}。
     *
     */
    @Test
    public void controlsTakeColorsOnlyFromPalette() throws Exception {
        String source = readSource("DockOverlayMediaControls.java");
        assertFalse("不许写死 0xAARRGGBB 色值", source.matches("(?s).*0[xX][0-9a-fA-F]{8}.*"));
        assertTrue("三键的取色必须走 DockOverlayPalette",
                source.contains("DockOverlayPalette.textRes("));
        assertTrue("applyNight 必须存在（切日夜档要一起换）",
                source.contains("void applyNight(boolean night)"));
    }

    /** 三键只做触摸：源码里不许出现任何 setFocusable(true) 一类的写法。 */
    @Test
    public void controlsNeverBecomeFocusable() throws Exception {
        String source = readSource("DockOverlayMediaControls.java");
        assertFalse("控制组不许 setFocusable(true)",
                source.contains("setFocusable(true)"));
        assertFalse("不许 setFocusableInTouchMode(true)",
                source.contains("setFocusableInTouchMode(true)"));
        assertTrue("必须显式声明不可获焦", source.contains("setFocusable(false)"));
        assertTrue("touch mode 那一半也必须显式关掉",
                source.contains("setFocusableInTouchMode(false)"));
    }

    /**
     * 可点区域 48dp：从 dimens 直接读，不许在代码里写死一个像素数。
     *
     * <p>项目约定 §1 的「戴手套也能按」是硬要求，写死数值就没法再被量。
     */
    @Test
    public void touchTargetIsAtLeast48dp() throws Exception {
        String dimens = readResource("values/dimens.xml");
        assertTrue("必须有 dock_overlay_media_touch 尺寸",
                dimens.contains("name=\"dock_overlay_media_touch\">48dp<"));
        String source = readSource("DockOverlayMediaControls.java");
        assertTrue("代码必须读这个 dimens，不许写死像素",
                source.contains("R.dimen.dock_overlay_media_touch"));
    }

    // ---------------- 工具 ----------------

    private static NowPlaying playing(String title, String artist, String album, Boolean playing) {
        return new NowPlaying("com.example.music", title, artist, album, playing, 0L);
    }

    /** 从测试类的编译位置往上找仓库根，读 dockoverlay 包源码。 */
    private static String readSource(String fileName) throws Exception {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            java.io.File candidate = new java.io.File(dir,
                    "app/src/main/java/com/lykeke/launcher/dockoverlay/" + fileName);
            if (candidate.isFile()) {
                return read(candidate);
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("找不到 dockoverlay 包源码目录：" + fileName);
    }

    /** 读 {@code app/src/main/res/} 下的资源文件。 */
    private static String readResource(String relative) throws Exception {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            java.io.File candidate = new java.io.File(dir, "app/src/main/res/" + relative);
            if (candidate.isFile()) {
                return read(candidate);
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("找不到资源：" + relative);
    }

    private static String read(java.io.File file) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }
}
