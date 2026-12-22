package com.lykeke.launcher.dockoverlay;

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
 * <p><b>守六条硬约束</b>（派单里写着「违反即打回」）：
 * <ul>
 *   <li>① {@link DockOverlayController} 零 {@code android.view} / {@code android.content} /
 *       {@code android.app} import——它必须能在 JVM 单测里跑；</li>
 *   <li>② {@code dockoverlay} 包内零 {@code startActivity}——启动应用只走既有
 *       {@code desktop/LauncherManager#launchApp}；</li>
 *   <li>③ {@code setSystemUiVisibility} 全工程仍然只有 {@code desktop/DockBarWindowApplier}
 *       一处（新包不许写第二份）；</li>

 *   <li>⑤ <b>悬浮 Dock 任何状态都不许撤 {@code FLAG_NOT_FOCUSABLE}</b>：抢焦点会打断
 *   <li>⑥ 服务 {@code onDestroy} 必须调 {@code DockOverlayForeground.removeListener}：
 *       项目约定 §4 给该类的静态字段豁免把「onDestroy 退订且有守卫」写成了附加约束，
 *       这一条就是那道守卫。</li>
 * </ul>
 *
 * <p><b>为什么用读源码而不是反射</b>：反射只看得到「运行期加载了什么」，
 * 一个写错但没被执行到的 {@code startActivity} 是查不出来的；源码扫描能如实拦住。
 * 本测试只读仓库内的源码文件，不依赖任何 Android 运行时。
 */
public class DockOverlayLayeringTest {

    /** 从测试类的编译位置往上找到仓库根：{@code app/src/test/java/...} 的第三级。 */
    private static final File REPO_ROOT = locateRepoRoot();

    private static final String PACKAGE_DIR =
            "app/src/main/java/com/lykeke/launcher/dockoverlay";

    @Test
    public void controllerHasNoAndroidFrameworkImport() throws IOException {
        String source = read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayController.java"));

        String[] forbidden = {"import android.view.", "import android.content.", "import android.app."};
        for (String prefix : forbidden) {
            assertFalse("控制器必须能在 JVM 单测里跑，不许 " + prefix,
                    source.contains(prefix));
        }
        assertTrue("控制器本来就不该 import 任何 android.*",
                !source.contains("import android."));
    }

    @Test
    public void stateAndStyleHaveNoAndroidImport() throws IOException {
        assertNoAndroidImport("DockOverlayState.java");
        assertNoAndroidImport("DockOverlayStyle.java");
    }

    /** 包内每一个源文件都不许 {@code startActivity}：启动应用唯一出口是 LauncherManager。 */
    @Test
    public void packageNeverStartsActivitiesItself() throws IOException {
        File dir = new File(REPO_ROOT, PACKAGE_DIR);
        File[] files = dir.listFiles();
        assertTrue("找不到 dockoverlay 包源码目录：" + dir, files != null && files.length > 0);
        for (File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            String source = withoutComments(read(file));
            assertFalse("dockoverlay 包里不许 startActivity（" + file.getName()
                    + "）：启动应用只走 desktop/LauncherManager#launchApp",
                    source.contains("startActivity"));
        }
    }

    /** 沉浸式标志位仍只有一处实现：本包不许碰 {@code setSystemUiVisibility}。 */
    @Test
    public void packageNeverWritesSystemUiVisibility() throws IOException {
        File dir = new File(REPO_ROOT, PACKAGE_DIR);
        File[] files = dir.listFiles();
        assertTrue(files != null && files.length > 0);
        for (File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            assertFalse("setSystemUiVisibility 全工程只许出现在 desktop/DockBarWindowApplier",
                    withoutComments(read(file)).contains("setSystemUiVisibility"));
        }
    }

    /** 分层：业务层（本包 Controller / State / Style / Settings）不许 import UI 表现层。 */
    @Test
    public void businessLayerDoesNotReachIntoUiPackage() throws IOException {
        String[] businessFiles = {"DockOverlayController.java", "DockOverlayState.java",
                "DockOverlayStyle.java"};
        for (String name : businessFiles) {
            String source = read(new File(REPO_ROOT, PACKAGE_DIR + "/" + name));
            assertFalse(name + " 不许 import UI 表现层", source.contains("import android.view.View"));
        }
    }

    /**
     * 悬浮 Dock <b>任何状态</b>都不许撤 {@code FLAG_NOT_FOCUSABLE}。
     *
     * 正在导航的应用，这在车里是安全问题。方向键路径由桌面内既有底栏承担，
     * 悬浮 Dock 只做触摸（{@code PRODUCT.md} §1.1）。
     *
     * <p>守两条：①代码里不许出现清位写法（{@code &= ~…FLAG_NOT_FOCUSABLE}）；
     * ②{@code render()} 里必须仍然把该位<b>置上</b>——连置位一起被删掉，
     * 说明有人把标志位搬走了，同样要拦。
     */
    @Test
    public void overlayWindowNeverDropsNotFocusable() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayWindow.java")));

        assertFalse("任何状态都不许撤 FLAG_NOT_FOCUSABLE（PM 裁决 #1：只做触摸）",
                source.contains("& ~") && source.contains("FLAG_NOT_FOCUSABLE"));
        assertFalse("不许用 &= ~ 清位", source.contains("&= ~"));

        int renderAt = source.indexOf("public void render(");
        assertTrue("找不到 render(boolean)", renderAt >= 0);
        int renderEnd = source.indexOf("\n    }", renderAt);
        String renderBody = renderEnd > renderAt
                ? source.substring(renderAt, renderEnd) : source.substring(renderAt);
        assertTrue("render() 里必须继续把 FLAG_NOT_FOCUSABLE 置上",
                renderBody.contains("params.flags |= LayoutParams.FLAG_NOT_FOCUSABLE"));
    }

    /**
     * 服务 {@code onDestroy} 必须退订 {@link DockOverlayForeground}。
     *
     * <p>项目约定 §4 给 {@code DockOverlayForeground} 的静态字段豁免，附加约束第三条是
     * 「服务侧必须在 {@code onDestroy} 退订，且要有单测或静态守卫钉住」——本条即该守卫。
     * 少了这一句，进程级静态表会一直引用已销毁的服务实例。
     */
    @Test
    public void serviceUnsubscribesForegroundInOnDestroy() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayService.java")));

        int destroyAt = source.indexOf("public void onDestroy()");
        assertTrue("服务必须有 onDestroy()", destroyAt >= 0);

        int destroyEnd = source.indexOf("\n    }", destroyAt);
        assertTrue("找不到 onDestroy() 的函数体结束位置", destroyEnd > destroyAt);
        String destroyBody = source.substring(destroyAt, destroyEnd);

        assertTrue("onDestroy 必须调 DockOverlayForeground.removeListener（项目约定 §4 附加约束）",
                destroyBody.contains("DockOverlayForeground.removeListener("));
    }

    /**
     * 落盘配置类不许再留「只给单测用」的写入口。
     *
     * 只有单测调它。要么接真实入口、要么删——本轮删。这条守卫防止它被重新加回来
     * 而依旧没有界面入口。
     */
    @Test
    public void settingsHasNoTestOnlyWriteEntry() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlaySettings.java")));

        assertFalse("自动收回时长没有界面入口，不许留只给单测用的写方法",
                source.contains("setAutoCollapseMs"));
    }

    /**
     *
     * {@code FLAG_NOT_FOCUSABLE}，所以窗内的键也不许可获焦——否则在导航里按方向键，
     * 焦点会跑到悬浮条上。守两条：①不许出现 {@code setFocusable(true)} 一类写法；
     * ②三个键的构造里必须显式写死 {@code false}。
     */
    @Test
    public void mediaControlsNeverTakeFocus() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayMediaControls.java")));

        assertFalse("控制组不许 setFocusable(true)", source.contains("setFocusable(true)"));
        assertFalse("控制组不许 setFocusableInTouchMode(true)",
                source.contains("setFocusableInTouchMode(true)"));
        assertTrue("控制组必须显式 setFocusable(false)",
                source.contains("setFocusable(false)"));
        assertTrue("touch mode 那一半也必须显式关掉",
                source.contains("setFocusableInTouchMode(false)"));
        assertFalse("控制组不许碰任何窗口标志位",
                source.contains("FLAG_NOT_FOCUSABLE") || source.contains("FLAG_"));
    }

    /**
     *
     * <p>与「预览不真的启动应用」同一口径：设置页里点一下下一首，后台音乐就真的切了歌，
     * 而用户只是想看看这条 Dock 长什么样。守两条：①设置页不许 import {@code MediaKeys}；
     * ②预览绑定三键时必须传 {@code null} 宿主（键在、按了不做事）。
     */
    @Test
    public void settingsPreviewNeverSendsMediaKeys() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlaySettingsPage.java")));

        assertFalse("设置页不许直接发媒体键", source.contains("MediaKeys."));
        assertFalse("设置页不许 import domain 层媒体键",
                source.contains("import com.lykeke.launcher.domain.MediaKeys"));
        assertTrue("预览绑定三键时必须传 null 宿主（键在但按了不做事）",
                source.contains("bindMedia(DockOverlayMediaState.of(")
                        && source.contains("), null)"));
    }

    /**
     * 且每次动作后都必须复位自动收回倒计时。
     *
     * <p>键码与 DOWN/UP 成对发送的唯一实现是 {@code domain/MediaKeys}；本包再写一遍
     * 就是两份规则各说各话。倒计时复位是派单 B1 第 6 条的硬要求——漏了它，
     * 第一下点完、第二下就够不着了。
     */
    @Test
    public void serviceForwardsMediaActionsAndResetsTheTimer() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayService.java")));

        assertTrue("上一首必须走既有 MediaKeys",
                source.contains("MediaKeys.previous(this)"));
        assertTrue("播放暂停必须走既有 MediaKeys",
                source.contains("MediaKeys.playPause(this)"));
        assertTrue("下一首必须走既有 MediaKeys", source.contains("MediaKeys.next(this)"));
        assertFalse("本包不许自己拼媒体广播（ACTION_MEDIA_BUTTON 只在 MediaKeys 一处）",
                source.contains("ACTION_MEDIA_BUTTON"));
        assertFalse("本包不许自己造 KeyEvent", source.contains("new KeyEvent("));

        int actionAt = source.indexOf("boolean performMediaAction(");
        assertTrue("服务必须有 performMediaAction(int)", actionAt >= 0);
        int end = source.indexOf("\n    }", actionAt);
        String body = end > actionAt ? source.substring(actionAt, end) : source.substring(actionAt);
        assertTrue("每次动作后必须重置自动收回倒计时", body.contains("controller.onInteraction()"));
    }

    /**
     *
     * <p>判据只有 {@code DockOverlayMediaState#controlsAvailable()} 一处（控制组自己问状态，
     * 行视图只把状态转发下去）；行视图若改用 {@code line.isEmpty()} 之类的旁证，
     * 迟早出现「有文字没键」的半截状态。
     */
    @Test
    public void rowForwardsMediaStateInsteadOfGuessing() throws IOException {
        String row = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayRow.java")));
        String controls = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayMediaControls.java")));

        assertTrue("控制组必须问业务层要不要显示自己",
                controls.contains("controlsAvailable()"));
        assertTrue("行视图必须把整个状态对象交给控制组，不许只传一行字",
                row.contains("mediaControls.bind(current,"));
        assertTrue("三键的点击必须上报宿主，不许自己发广播",
                row.contains("host.onMediaAction(action)"));
        assertFalse("行视图不许自己碰 MediaKeys", row.contains("MediaKeys."));
    }

    // ---------------- 内部 ----------------

    /**
     *
     * <p><b>为什么要有这一条</b>：{@code cell} 是 {@code WRAP_CONTENT} 且竖向，宽度被图标
     * 定死在 40px；标签用默认 {@code LayoutParams} 拿的是 {@code MATCH_PARENT}，于是
     * {@code setSingleLine(true)} 直接把超宽的字**硬切**在边界上——实测「高德地图」
     * 最后一字只剩 1px 墨迹（完整字 16px）。这类缺陷单测跑不出来、源码断言也看不出来，
     * 只有实拍才看得见，所以这里把**五个必要条件**钉死在源码上：
     * ①标签有宽度约束（{@code setMaxWidth}）；②标签有省略号（{@code setEllipsize}）；
     * ③<b>上限按三个字算</b>——按图标宽（40px）限会把三字名压成「工…」，信息全丢；
     * ④<b>格子定宽</b>——格子宽度决定步距，若让格子随名字长短自己撑开，
     * 各格宽度不一、图标就错位（实测三字名会把 46px 步距撑到 47.6px）；
     * ⑤<b>先乘后取整</b>——{@code 3 * (int) px} 把单字的截断误差放大三倍，
     * fontScale 1.15 时 16.1px 截成 16、三字上限 48 &lt; 实际 48.3，第三个字照样被切。
     */
    @Test
    public void slotLabelNeverGetsCutInHalf() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayRow.java")));

        assertTrue("展开态应用名必须有省略号（界面规范 §10.7）："
                + "只设 setSingleLine 会把超宽的字硬切在边界上",
                source.contains("setEllipsize("));
        assertTrue("展开态应用名必须有宽度约束，否则宽度被图标定死后照样切字",
                source.contains("setMaxWidth("));
        assertTrue("宽度上限必须按「三个字」算，不能直接用图标宽——"
                + "图标 40px 容不下三字 42px，三字名会被压成「工…」",
                source.contains("3 * getContext().getResources().getDimension("));
        // 正向钉死写法本身，不只钉「不要写成 3 * (int)」：
        // 截断缺陷有一族等价写法（`(int)(3 * px)`、先存 int 再乘），逐个拉黑拉不完；
        // 断言「必须先乘、再 ceil」这个正确形态，任何走回截断的改法都过不去。
        assertTrue("宽度上限必须是 `ceil(3 × 字号px)`：先乘再向上取整。"
                + "`3 * (int) px` 与 `(int)(3 * px)` 都把截断误差带进上限，"
                + "大字号下第三个字仍会被切",
                source.contains("Math.ceil(3 * getContext().getResources().getDimension("));
        assertTrue("格子必须定宽，不能 WRAP_CONTENT——否则名字长的格子更宽，"
                + "各格步距不一、图标错位",
                source.contains("new LayoutParams(labelWidth, LayoutParams.WRAP_CONTENT)"));
    }

    private static void assertNoAndroidImport(String fileName) throws IOException {
        String source = read(new File(REPO_ROOT, PACKAGE_DIR + "/" + fileName));
        assertFalse(fileName + " 不该 import 任何 android.*", source.contains("import android."));
    }

    private static String read(File file) throws IOException {
        assertTrue("源码文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /**
     * 去掉注释后的源码。
     *
     * <p>守的是「代码里不许写」，不是「注释里不许提」——本包的类注释里要说明为什么
     * 不复用 {@code setSystemUiVisibility}、为什么不能出现那个守卫词，那是正当的说明文字。
     * 只看真正的代码行才不会被自己的说明绊倒。
     */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /**
     * 从当前工作目录往上找 {@code app/src/main/java} 所在的那一级。
     *
     * <p>Gradle 单测的工作目录是 {@code app/}，IDE 里可能是仓库根，所以两种都要认。
     */
    private static File locateRepoRoot() {
        File current = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (current != null) {
            if (new File(current, PACKAGE_DIR).isDirectory()) {
                return current;
            }
            current = current.getParentFile();
        }
        throw new IllegalStateException("找不到仓库根（含 " + PACKAGE_DIR + " 的那一级）");
    }
}
