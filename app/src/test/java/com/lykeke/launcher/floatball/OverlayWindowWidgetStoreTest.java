package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;
import com.lykeke.launcher.widget.AppWidgetHostController;
import com.lykeke.launcher.widget.WidgetProvider;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * <p><b>要钉住什么</b>：用户的原话是「改成悬浮窗挂第三方小部件，不就行了吗，功能都有，
 * 大家都能用，不要老是想着功能取消」。所以本轮不是「多加一个页面」，而是
 * <b>把一条降级路换成一条真能用的路</b>。四件事必须钉住：
 * <ol>
 *   <li><b>落盘</b>：选中的提供方写进闪存，杀进程重开还在（灭车再上电还在）；</li>
 *   <li><b>键前缀</b>：三个键都在 {@code overlay_window_} 之下，恢复出厂会一起清；</li>
 *   <li><b>不许新写宿主</b>：浮窗这条链只能复用 {@code AppWidgetHostController} /
 *       {@code AppWidgetPlatform} / {@code WidgetPickerView}，不许自己碰
 *       {@code AppWidgetHost} 或新造一个小部件宿主；</li>
 *   <li><b>降级不被删</b>：建不了屏且挂不了小部件时，原来那句「系统版本太低」+
 *       「整屏打开」必须还在——本轮是<b>加一条路</b>，不是拆掉一条路。</li>
 * </ol>
 *
 * <p>全程走内存版 {@link StorageRepository}，不碰真实 SharedPreferences。
 */
public class OverlayWindowWidgetStoreTest {

    private static final String PKG = "com.android.deskclock";
    private static final String CLS = "com.android.alarmclock.DigitalAppWidgetProvider";

    private static final String WIRING =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowWiring.java";
    private static final String PRESENTER =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWidgetPresenter.java";
    private static final String PICKER =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWidgetPicker.java";
    private static final String VIEW =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowView.java";
    private static final String LIVE =
            "app/src/main/java/com/lykeke/launcher/floatball/LiveScreenPresenter.java";

    private ISettingsStore prefs() {
        return SettingsStores.adapt(new StorageRepository(new InMemorySharedPreferences()));
    }

    // ---------------- 1. 落盘 ----------------

    /** 没选过：null（不是空对象——界面靠 null 判空态，画引导语而不是空白框）。 */
    @Test
    public void freshStoreHasNoWidget() {
        assertNull(new OverlayWindowWidgetStore(prefs()).current());
    }

    /** 选过之后读回来是同一个提供方。 */
    @Test
    public void pickedWidgetRoundTrips() {
        ISettingsStore storage = prefs();
        OverlayWindowWidgetStore store = new OverlayWindowWidgetStore(storage);

        assertTrue(store.commit(new WidgetProvider(PKG, CLS, "数字时钟")));

        WidgetProvider read = new OverlayWindowWidgetStore(storage).current();
        assertNotNull(read);
        assertEquals(PKG, read.packageName());
        assertEquals(CLS, read.className());
        assertEquals("数字时钟", read.displayName());
    }

    /**
     * 冷启动回读：换一个实例读同一份存储，结果不变。
     *
     * <p>直接对应验收的「重开 → 还是那个小部件」：落盘不是内存态，
     * 实例重建（进程重启 / 灭车再上电）之后必须一模一样。
     */
    @Test
    public void survivesANewStoreInstance() {
        ISettingsStore storage = prefs();
        new OverlayWindowWidgetStore(storage).commit(new WidgetProvider(PKG, CLS, "数字时钟"));

        WidgetProvider read = new OverlayWindowWidgetStore(storage).current();

        assertEquals("灭车再上电必须还是那个小部件", CLS, read.className());
    }

    /** 清空：三个键一起删，不留「有类名没包名」的半截记录。 */
    @Test
    public void clearingRemovesAllKeys() {
        ISettingsStore storage = prefs();
        OverlayWindowWidgetStore store = new OverlayWindowWidgetStore(storage);
        store.commit(new WidgetProvider(PKG, CLS, "数字时钟"));

        store.commit(null);

        assertEquals("", storage.getString(OverlayWindowWidgetStore.KEY_PACKAGE, ""));
        assertEquals("", storage.getString(OverlayWindowWidgetStore.KEY_CLASS, ""));
        assertEquals("", storage.getString(OverlayWindowWidgetStore.KEY_LABEL, ""));
        assertNull(store.current());
    }

    /** 半截存档（只有包名）按「没选过」处理，不返回一个建不出来的提供方。 */
    @Test
    public void halfSavedRecordIsTreatedAsEmpty() {
        ISettingsStore storage = prefs();
        storage.putString(OverlayWindowWidgetStore.KEY_PACKAGE, PKG);

        assertNull("只有包名没有类名不算选过", new OverlayWindowWidgetStore(storage).current());
    }

    /** 没有存储源：读恒为空、写不抛（服务在极端时序下拿不到存储也不能崩）。 */
    @Test
    public void worksWithoutStorage() {
        OverlayWindowWidgetStore store = new OverlayWindowWidgetStore(null);

        assertFalse(store.commit(new WidgetProvider(PKG, CLS, "数字时钟")));
        assertNull(store.current());
    }

    /**
     * 落盘键必须挂在既有前缀 {@code overlay_window_} 之下。
     *
     * <p>为什么钉这一条：恢复出厂（{@code domain/FactoryResetPlan}）按前缀
     * {@code overlay_window_} 整族清理。键一旦脱离这个前缀，用户点「恢复出厂」之后
     * 浮窗里那个小部件<b>不会</b>被清掉——看起来就是「恢复出厂没清干净」。
     */
    @Test
    public void keysShareTheOverlayWindowPrefix() {
        assertTrue(OverlayWindowWidgetStore.KEY_PACKAGE
                .startsWith(OverlayWindowController.KEY_PREFIX));
        assertTrue(OverlayWindowWidgetStore.KEY_CLASS
                .startsWith(OverlayWindowController.KEY_PREFIX));
        assertTrue(OverlayWindowWidgetStore.KEY_LABEL
                .startsWith(OverlayWindowController.KEY_PREFIX));
    }

    /** 小部件键不许撞桌面的绑定键：那是两件事（挂在哪块磁贴上 / 浮窗里挂哪个）。 */
    @Test
    public void keysDoNotCollideWithDesktopWidgetKeys() {
        assertFalse("不许复用桌面的宿主号键",
                OverlayWindowWidgetStore.KEY_PACKAGE.equals(AppWidgetHostController.KEY_HOST_ID));
        assertFalse("不许复用桌面的绑定清单键",
                OverlayWindowWidgetStore.KEY_CLASS.equals(AppWidgetHostController.KEY_BINDINGS));
        assertFalse("小部件键前缀与桌面绑定键必须分得开",
                OverlayWindowWidgetStore.KEY_LABEL.startsWith("appwidget_"));
    }

    // ---------------- 2. 复用既有宿主（源码守卫） ----------------

    /**
     * 源码守卫：<b>不许新写小部件宿主</b>（派单硬要求）。
     *
     * <p>判据不是「有没有出现 AppWidgetHost」——那是复用；而是「有没有自己
     * {@code new AppWidgetHost(...)}」或者自己写一套 {@code allocateAppWidgetId}。
     * 另外必须走 {@code AppWidgetHostController} 与 {@code AppWidgetPlatform}，
     * 且<b>不许出现 Activity</b>：浮窗是服务窗口，硬造 Activity 就违背了派单的「选后者优先」。
     */
    @Test
    public void presenterReusesExistingHostAndNeedsNoActivity() throws IOException {
        String code = withoutComments(read(PRESENTER));

        assertTrue("必须复用业务层控制器", code.contains("AppWidgetHostController"));
        assertTrue("必须复用平台端口", code.contains("AppWidgetPlatform"));
        assertTrue("必须走既有的绑定号注销出口", code.contains("unbind("));
        assertFalse("不许自己 new AppWidgetHost（那就是新写一个宿主）",
                code.contains("new AppWidgetHost("));
        assertFalse("不许自己分配绑定号", code.contains("allocateAppWidgetId("));
        assertFalse("不许自己 deleteAppWidgetId", code.contains("deleteAppWidgetId("));
        assertFalse("浮窗没有 Activity，不许硬造", code.contains("Activity"));
        assertFalse("不许通过 desktop/WidgetHost 装配（那个入口吃 Activity）",
                code.contains("WidgetHost.attach"));
    }

    /** 源码守卫：选择弹层必须复用既有 {@code WidgetPickerView}，不许新写一个小部件选择器。 */
    @Test
    public void pickerReusesExistingWidgetPickerView() throws IOException {
        String code = withoutComments(read(PICKER));

        assertTrue("必须复用 desktop/WidgetPickerView", code.contains("WidgetPickerView"));
        assertTrue("选中必须落盘", code.contains("store.commit("));
        assertFalse("不许自己读包管理器枚举小部件",
                code.contains("queryIntentActivities"));
        assertFalse("不许自己 new AppWidgetHost", code.contains("new AppWidgetHost("));
    }

    /** 装配层必须把「建不了屏 → 挂小部件」这条出路真接上，且在关窗时释放。 */
    @Test
    public void wiringEngagesWidgetTierAndReleasesIt() throws IOException {
        String code = withoutComments(read(WIRING));

        assertTrue("必须实现并装上这条出路", code.contains("setWidgetFallback("));
        assertTrue("建不了屏时要切档", code.contains("enterWidgetMode()"));
        assertTrue("必须新建小部件编排", code.contains("new OverlayWidgetPresenter("));
        assertTrue("关窗必须释放（不泄漏绑定号）", code.contains("widget.release()"));
        assertTrue("服务销毁必须一并释放", code.contains("widgetPresenters.clear()"));
        assertTrue("「选小部件」必须有入口", code.contains("onPickWidgetRequested()"));
    }

    /** 建不了屏又挂不了小部件时，原来那一档「整屏打开」必须还在（本轮是加路不是拆路）。 */
    @Test
    public void originalFallbackIsKept() throws IOException {
        String code = withoutComments(read(LIVE));

        assertTrue("接不了小部件时要落回「整屏打开」", code.contains("showUnavailable("));
        assertTrue("档次文案必须仍在", code.contains("overlay_window_live_too_old"));
        assertTrue("没签名那一句必须仍在", code.contains("overlay_window_live_no_privilege"));
        assertTrue("不许把 SDK 判断写进浮窗层（走能力门）", code.contains("ICapabilityGate"));
    }

    /**
     * 窗口视图必须提供两档互斥的入口按钮，且小部件档能获焦（方向键可达）。
     *
     * （文案随档位换，位置永不动）。所以焦点落点那一行从
     * {@code pickWidgetButton.requestFocus()} 变成了 {@code actionButton.requestFocus()}——
     * <b>守卫的意图一个字没变</b>：小部件档的方向键落点必须在<b>我们自己的</b>控件上，
     * 不能落进别人（第三方）的视图树里（那会抢走 BACK 键，浮窗关不掉）。
     */
    @Test
    public void windowViewExposesBothEntries() throws IOException {
        String code = withoutComments(read(VIEW));

        assertTrue("必须有「选小部件」按钮", code.contains("overlay_window_pick_widget"));
        assertTrue("必须有「选应用」按钮", code.contains("overlay_window_pick_app"));
        assertTrue("必须有至少两档的切档出口", code.contains("widgetMode"));
        assertTrue("小部件档的焦点必须落在按钮上", code.contains("actionButton.requestFocus()"));
        assertTrue("小部件视图必须自己的容器", code.contains("widgetHost"));
    }

    /**
     * 源码守卫：系统小部件视图<b>不许</b>被设成可获焦。
     *
     * 想的是「方向键也能落进小部件里点它」。结果它抢走了落在窗上的 BACK 键——
     * <b>返回键再也关不掉浮窗</b>，而右上角的「关闭」又正好落在状态栏下面点不中，
     * 于是一个窗口开了就关不掉。
     *
     * <p>本工程既有的 {@code desktop/WidgetTileView#showWidget} 早就定了口径：
     * 「别人的视图树不参与我们的方向键遍历：焦点必须留在磁贴本体上」。
     * 浮窗沿用这一条，方向键的落点留在我们自己的两枚控件上。
     * 小部件是普通 View，<b>触摸不需要焦点</b>，所以这个改法不损失任何操作方式。
     */
    @Test
    public void widgetViewNeverTakesFocus() throws IOException {
        String code = withoutComments(read(PRESENTER));

        assertTrue("必须显式摘掉焦点（与 WidgetTileView 同一口径）",
                code.contains("view.setFocusable(false)"));
        assertTrue("触摸模式同样要摘",
                code.contains("view.setFocusableInTouchMode(false)"));
        assertFalse("不许把系统视图设成可获焦——它会抢走 BACK 键，窗就关不掉了",
                code.contains("view.setFocusable(true)"));
    }

    /**
     * 源码守卫：BACK 必须在<b>分发链最前面</b>就吃掉，不能只写在 {@code onKeyDown} 里。
     *
     * 交给已聚焦的子视图，子视图不消费 BACK 时还会先兜一圈焦点搜索，才回到
     * {@code onKeyDown}。小部件档把焦点停在了「选小部件」按钮上，于是那一圈转完按键就没了
     * ——<b>浮窗的返回键关不掉窗</b>。
     *
     * <p>改法是把 BACK 提到 {@code dispatchKeyEvent} 里先处理：不管焦点在谁身上都先关窗。
     * 这条守卫钉住的是「别再退回只写 onKeyDown」，不是某个具体写法。
     */
    @Test
    public void backKeyIsHandledBeforeDispatch() throws IOException {
        String code = withoutComments(read(VIEW));

        assertTrue("必须重写 dispatchKeyEvent 把 BACK 提到分发链最前面",
                code.contains("public boolean dispatchKeyEvent(KeyEvent event)"));
        assertTrue("dispatchKeyEvent 里必须处理 BACK",
                code.contains("KeyEvent.KEYCODE_BACK"));
        assertTrue("两侧都要能关（onKeyDown 留着，作为分发链尾部兜底）",
                code.contains("public boolean onKeyDown(int keyCode, KeyEvent event)"));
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
