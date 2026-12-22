package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么值得单测</b>：用户实报「只看到空白内容的黑色框」「怎么去绑定对应的程序？」。
 * 本轮把那个框换成应用快捷磁贴，验收里有一条是<b>「杀进程重开还是那个应用」</b>——
 * 这条的一半在落盘：包名与名称必须同步写进闪存、冷启动读得回来。
 * 读盘之后「图标怎么取」「应用还在不在」是 {@code desktop/AppIcons} 的事，不在这里验。
 *
 * <p>全程走内存版 {@link StorageRepository}，不碰真实 SharedPreferences。
 */
public class OverlayWindowAppStoreTest {

    private static final String PKG = "com.tencent.qqmusic";

    private ISettingsStore prefs() {
        return SettingsStores.adapt(new StorageRepository(new InMemorySharedPreferences()));
    }

    /** 没选过：空槽位，且不是 null（调用方可以直接判 isEmpty）。 */
    @Test
    public void freshStoreIsEmpty() {
        OverlayWindowAppStore store = new OverlayWindowAppStore(prefs());

        assertTrue(store.current().isEmpty());
        assertEquals("", store.current().displayName());
    }

    /** 选过之后读回来是同一个包名与名称。 */
    @Test
    public void pickedAppRoundTrips() {
        ISettingsStore storage = prefs();
        OverlayWindowAppStore store = new OverlayWindowAppStore(storage);

        assertTrue(store.commit(OverlayWindowAppSlot.of(PKG, "QQ音乐")));

        OverlayWindowAppSlot read = new OverlayWindowAppStore(storage).current();
        assertEquals(PKG, read.packageName());
        assertEquals("QQ音乐", read.label());
        assertEquals("QQ音乐", read.displayName());
        assertFalse(read.isEmpty());
    }

    /**
     * 冷启动回读：换一个 {@link OverlayWindowAppStore} 实例读同一份存储，结果不变。
     *
     * <p>这条直接对应验收的「灭车再上电还在」：落盘不是内存态，
     * 实例重建（进程重启）之后必须一模一样。
     */
    @Test
    public void survivesANewStoreInstance() {
        ISettingsStore storage = prefs();
        new OverlayWindowAppStore(storage).commit(OverlayWindowAppSlot.of(PKG, "QQ音乐"));

        OverlayWindowAppSlot read = new OverlayWindowAppStore(storage).current();

        assertEquals("杀进程重开必须还是那个应用", PKG, read.packageName());
    }

    /** 清空：两个键一起删，不留「有名称没包名」的半截记录。 */
    @Test
    public void clearingRemovesBothKeys() {
        ISettingsStore storage = prefs();
        OverlayWindowAppStore store = new OverlayWindowAppStore(storage);
        store.commit(OverlayWindowAppSlot.of(PKG, "QQ音乐"));

        assertTrue(store.commit(OverlayWindowAppSlot.EMPTY));

        assertEquals("", storage.getString(OverlayWindowAppStore.KEY_PACKAGE, ""));
        assertEquals("", storage.getString(OverlayWindowAppStore.KEY_LABEL, ""));
        assertTrue(store.current().isEmpty());
    }

    /** 没有存储源：读恒为空、写不抛（服务在极端时序下拿不到存储也不能崩）。 */
    @Test
    public void worksWithoutStorage() {
        OverlayWindowAppStore store = new OverlayWindowAppStore(null);

        assertFalse(store.commit(OverlayWindowAppSlot.of(PKG, "QQ音乐")));
        assertTrue(store.current().isEmpty());
    }

    /** 空包名视为没选：不允许把空串写进去。 */
    @Test
    public void blankPackageEqualsNotPicked() {
        assertSame(OverlayWindowAppSlot.EMPTY, OverlayWindowAppSlot.of(null, "QQ音乐"));
        assertSame(OverlayWindowAppSlot.EMPTY, OverlayWindowAppSlot.of("   ", "QQ音乐"));
        assertTrue(OverlayWindowAppSlot.of("", "").isEmpty());
    }

    /** 只留了包名（用户从没选过名字）时，界面上那行字回落包名，不留空白。 */
    @Test
    public void displayNameFallsBackToPackage() {
        assertEquals(PKG, OverlayWindowAppSlot.of(PKG, "").displayName());
        assertEquals(PKG, OverlayWindowAppSlot.of(PKG, null).displayName());
    }

    /**
     * 落盘键必须挂在既有前缀 {@code overlay_window_} 之下。
     *
     * <p>为什么钉这一条：恢复出厂（{@code domain/FactoryResetPlan}）按前缀
     * {@code overlay_window_} 整族清理。键一旦脱离这个前缀，用户点「恢复出厂」之后
     * 浮窗里那个应用<b>不会</b>被清掉——看起来就是「恢复出厂没清干净」。
     */
    @Test
    public void keysShareTheOverlayWindowPrefix() {
        assertTrue(OverlayWindowAppStore.KEY_PACKAGE
                .startsWith(OverlayWindowController.KEY_PREFIX));
        assertTrue(OverlayWindowAppStore.KEY_LABEL
                .startsWith(OverlayWindowController.KEY_PREFIX));
    }

    /**
     * 源码守卫：窗口里必须是<b>活画面</b>，不许退回「只有标题的空壳」，也不许退回图标磁贴。
     *
     * 所以本用例钉住<b>三条</b>：正文是画面区、建屏走既有控制器、图标磁贴不许回来。
     */
    @Test
    public void windowViewShowsALiveScreen() throws IOException {
        String view = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowView.java"));
        assertTrue("窗口正文必须是活画面区", view.contains("new LiveScreenPane("));
        assertTrue("必须有「换应用」的入口", view.contains("public void setApp("));
        assertTrue("选应用必须报给装配层", view.contains("onPickAppRequested()"));
        assertTrue("整屏打开必须报给装配层", view.contains("onOpenFullScreenRequested()"));
        assertFalse("图标磁贴已被用户否掉，不许回来", view.contains("OverlayWindowAppTile"));
        assertFalse("不许再留着早期迭代那套轮换动作", view.contains("OverlayWindowView.Action"));
    }

    /**
     * 源码守卫：建屏逻辑只许复用既有控制器，不许在浮窗里新写一遍。
     *
     * <p>派单硬要求「不许新写建屏 / 注入逻辑」。真正的判据不是「有没有出现
     * {@code createVirtualDisplay}」——那是 {@code pip/AndroidVirtualDisplayHost} 的活——
     * 而是浮窗这条链上只出现 <b>既有</b>类的调用，不出现平台建屏 / 注入 API。
     */
    @Test
    public void liveScreenReusesExistingController() throws IOException {
        String presenter = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/floatball/LiveScreenPresenter.java"));
        assertTrue("必须复用 pip/VirtualDisplayController",
                presenter.contains("VirtualDisplayController.attach("));
        assertTrue("必须复用既有的注入实现",
                presenter.contains("new ReflectiveTouchInjector()"));
        assertTrue("必须复用既有的平台宿主",
                presenter.contains("new AndroidVirtualDisplayHost("));
        assertFalse("不许自己调平台建屏 API", presenter.contains("createVirtualDisplay("));
        assertFalse("不许自己注入触摸事件", presenter.contains("injectInputEvent"));
        assertFalse("不许自己搬坐标换算", presenter.contains("TouchMapping"));
    }

    /**
     * 源码守卫：装配层必须走既有启动出口，不许自己 {@code startActivity}。
     *
     * <p>本工程「从桌面启动应用」的唯一收口是
     * {@code desktop/LauncherManager#launchApp}（最近任务历史也只在那一处记）。
     * 浮窗里另开一条 {@code startActivity}，那个应用就永远不会出现在最近任务里。
     */
    @Test
    public void wiringLaunchesThroughTheSingleExit() throws IOException {
        String wiring = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowWiring.java"));
        assertTrue("必须走 LauncherManager.launchApp", wiring.contains("launchApp("));
        assertFalse("不许自己 startActivity", wiring.contains("startActivity("));
        assertTrue("必须复用既有选择弹层承载", wiring.contains("OverlayWindowAppPicker"));
    }

    /**
     * 源码守卫：窗口默认尺寸必须是派单定的 360×480dp，且必须夹进屏幕可用区。
     *
     * <p>用户要的是「够看清又不挡太多」。改这个数字等于改产品决定，所以钉住它，
     * 改动必须显式改测试。夹取那一条同样要钉：480dp 在 320dpi 的调试机上比整块屏还高，
     * 不夹就会把标题栏与「选应用」顶出屏幕——关掉它的唯一入口也随之消失。
     */
    @Test
    public void windowDefaultsTo360By480DpAndIsClampedToScreen() throws IOException {
        String wiring = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowWiring.java"));
        assertTrue("默认宽必须是 360dp", wiring.contains("WINDOW_WIDTH_DP = 360"));
        assertTrue("默认高必须是 480dp", wiring.contains("WINDOW_HEIGHT_DP = 480"));
        assertTrue("尺寸必须夹进屏幕可用区", wiring.contains("Math.min(dp(WINDOW_WIDTH_DP), maxWidth)"));
        assertTrue("高度同样要夹", wiring.contains("Math.min(dp(WINDOW_HEIGHT_DP), maxHeight)"));
    }

    // ---------------- 工具 ----------------

    /** 去掉注释行与行尾注释（判断「有没有用某个 API」时注释不算）。 */
    private static String withoutComments(String source) {
        StringBuilder sb = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                continue;
            }
            int comment = line.indexOf("//");
            sb.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return sb.toString();
    }

    private static String read(String path) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return new String(Files.readAllBytes(new File(dir, path).toPath()),
                StandardCharsets.UTF_8);
    }
}
