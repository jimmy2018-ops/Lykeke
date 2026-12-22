package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么用静态守卫而不是运行期断言</b>：这两条说的是「某个对象不该存在」，
 * 而 JVM 单测里造不出真 {@code Service}。所以直接读源码：
 * <ul>
 *   <li>{@code PetBubble#showPet} 之前必须先判 {@link PetAppearance#shouldShowPet}——
 *       判在 {@code apply} 的第一层，视图只有走到那里才会被 new；</li>
 *   <li>全工程不许出现第二个 {@code WindowManager.addView} 的桌宠专属窗口，
 *       也不许新起 Service 承载桌宠。</li>
 * </ul>
 */
public class PetLifecycleGuardTest {

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String PET_DIR = "com/lykeke/launcher/pet/";
    private static final String BUBBLE = PET_DIR + "PetBubble.java";
    private static final String MANIFEST = "app/src/main/AndroidManifest.xml";

    @Test
    public void thePetViewIsOnlyCreatedBehindTheShouldShowPetGate() throws IOException {
        String source = read(repoRoot(), MAIN_JAVA + "/" + BUBBLE);
        int gate = source.indexOf("PetAppearance.shouldShowPet");
        int creation = source.indexOf("new PetView(");
        assertTrue("PetBubble 里必须真的判 shouldShowPet", gate >= 0);
        assertTrue("PetBubble 里必须真的 new PetView", creation >= 0);
        assertTrue("判据必须写在建视图之前（否则关掉了也照样建）", gate < creation);
    }

    @Test
    public void theGateIsTheFirstThingApplyDoes() throws IOException {
        String source = read(repoRoot(), MAIN_JAVA + "/" + BUBBLE);
        int applyStart = source.indexOf("public void apply(Context context)");
        assertTrue("PetBubble 必须有 apply(Context) 这个唯一入口", applyStart >= 0);
        int gate = source.indexOf("PetAppearance.shouldShowPet", applyStart);
        int creation = source.indexOf("new PetView(", applyStart);
        assertTrue("shouldShowPet 必须在 apply 内被判", gate > applyStart);
        assertTrue("apply 里要建视图", creation > applyStart);
        assertTrue("先判再建", gate < creation);
    }

    @Test
    public void closingThePetReleasesThePlaybackCallback() throws IOException {
        String source = read(repoRoot(), MAIN_JAVA + "/" + BUBBLE);
        assertTrue("关掉桌宠必须注销播放回调，否则静态回调表会钉住它",
                source.contains("PlayingListener.removeCallback"));
        int register = source.indexOf("PlayingListener.addCallback");
        int unregister = source.indexOf("PlayingListener.removeCallback");
        assertTrue("注册与注销必须成对出现", register >= 0 && unregister > 0);
    }

    @Test
    public void noSecondServiceWasCreatedForThePet() throws IOException {
        // 派单红线：不许另起一个 Service。桌宠必须挂在既有 FloatBallService 上。
        String manifest = read(repoRoot(), MANIFEST);
        assertFalse("AndroidManifest 里不许新增桌宠专属 Service",
                manifest.contains("PetService") || manifest.contains("pet.PetService"));
        assertTrue("既有悬浮球服务必须还在", manifest.contains("FloatBallService"));
    }

    @Test
    public void thePetPackageNeverStartsAServiceOrActivity() throws IOException {
        List<String> offenders = new ArrayList<String>();
        for (File file : javaFiles(new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR))) {
            String source = readText(file);
            if (source.contains("startService(") || source.contains("bindService(")
                    || source.contains("startActivity(")) {
                offenders.add(file.getName());
            }
        }
        assertEquals("桌宠包不许自己起服务或跳页面（该交给宿主）：" + offenders, 0, offenders.size());
    }

    @Test
    public void thePetPackageNeverPollsWithItsOwnThread() throws IOException {
        // 派单：休眠判定必须省电，用已有时间戳，不要起轮询线程
        List<String> offenders = new ArrayList<String>();
        for (File file : javaFiles(new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR))) {
            String source = readText(file);
            if (source.contains("new Thread(") || source.contains("ScheduledExecutor")
                    || source.contains("TimerTask") || source.contains("postDelayed(")) {
                offenders.add(file.getName());
            }
        }
        assertEquals("桌宠包不许起轮询线程 / 定时器：" + offenders, 0, offenders.size());
    }

    @Test
    public void thePetPackageNeverImportsTheForbiddenVendorPackage() throws IOException {
        for (File file : javaFiles(new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR))) {
            assertFalse("不许 import com.ecarx.*（只用反射 + 公开 API）",
                    readText(file).contains("import com.ecarx."));
        }
    }

    @Test
    public void petViewsAreNotFocusableSoTheyNeverStealTheDesktopDpad() throws IOException {
        String source = read(repoRoot(), MAIN_JAVA + "/" + PET_VIEW());
        assertTrue("桌宠视图必须显式不可获焦：悬浮窗抢焦点会吃掉桌面方向键",
                source.contains("setFocusable(false)"));
    }

    /**
     *
     * 因为当时工具球球心挂着一个 {@code FloatBallMenuGlyphView}（三根横条），
     * 换皮时忘了摘就压在宠物身上（实拍：蓝色光球头顶挂着三条灰杠）。
     *
     * 不能只有圆形叠加吗」——他要纯圆形。于是那个类整个删除，
     * 球心从此<b>没有任何子视图</b>，「切档时忘了摘」这个 bug 的<b>载体本身没了</b>。
     *
     * <p><b>为什么还要留一条守卫</b>：将来若有人又想「给球加个图标」，
     * 「能点」这件事由<b>按压 / 聚焦时球心整体变亮</b>交代（既有背景 selector），
     * 不靠画线条。
     *
     * 第一版守卫只判「代码里不许出现 {@code FloatBallMenuGlyphView} 这个类名」，
     * 变异验证时在 {@code applyBallLook} 里加了一个 {@code new View(...)} 子视图——
     * 守卫**没红**（BUILD SUCCESSFUL）。原因很直白：
     * 那次变异没有用那个类名，而守卫只认类名。
     * 所以现在判据改成<b>结构性</b>的：<b>工具球档的换皮路径里不许出现
     * {@code addView}</b>——球心要挂任何东西都必须走这一行，
     * 这一行在，就说明球心又被塞进了子视图。
     */
    @Test
    public void theToolBallCenterCarriesNoGlyphSubView() throws IOException {
        // **只查代码，不查注释**：类注释里要能写「这个类已经删了」，
        // 否则「删掉它」这件事连记录都留不下。剥注释的口径与
        // SelfDrawnPetSkinTest#stripComments 同一套。
        String bubble = stripComments(read(repoRoot(), MAIN_JAVA + "/" + BUBBLE));
        assertFalse("工具球球心不许再挂图形子视图（早期迭代：三根横条整个删掉了）",
                bubble.contains("FloatBallMenuGlyphView"));
        assertFalse("不许再新建菜单图形",
                bubble.contains("new FloatBallMenuGlyphView"));
        assertFalse("摘图形的出口也不该留（已经没有图形可摘）",
                bubble.contains("removeMenuGlyph"));
        assertFalse("挂图形的出口也不该留",
                bubble.contains("attachMenuGlyph"));

        // 工具球档的换皮路径不许往气泡里 addView：
        // 球心一旦有子视图，就不是用户要的「纯圆形叠加」了。
        // 这一条是**结构性**判据（不认类名），所以「换个类名再加回来」照样被拦。
        int applyStart = bubble.indexOf("private void applyBallLook(Context context)");
        assertTrue("PetBubble 里必须仍然有 applyBallLook", applyStart > 0);
        int applyEnd = bubble.indexOf("private void applyLookBackground(", applyStart);
        assertTrue("applyBallLook 后面必须还有 applyLookBackground", applyEnd > applyStart);
        String applyBody = bubble.substring(applyStart, applyEnd);
        assertFalse("工具球档的换皮路径不许往气泡里加子视图（早期迭代：球心是纯圆）",
                applyBody.contains("addView"));
        assertFalse("工具球档的换皮路径不许再摘图形（已经没有图形可摘）",
                applyBody.contains("removeView"));

        // 那个类本身必须真的不在了（留个空壳类等于留了个死代码）
        File gone = new File(repoRoot(),
                MAIN_JAVA + "/com/lykeke/launcher/floatball/FloatBallMenuGlyphView.java");
        assertFalse("FloatBallMenuGlyphView 必须随早期迭代一起删除（不留死代码）：" + gone,
                gone.exists());
    }

    /**
     * 「这颗球点得动」没有跟着横条一起消失。
     *
     * 球心不再有任何图形提示「这里能点」。替代信号是
     * <b>按压 / 聚焦时球心整体变亮一档</b>——
     * 即既有背景 selector 的 {@code state_pressed} / {@code state_focused} 那一支。
     *
     * <p>所以本守卫钉的是：那张 selector 里，那一支还在，且它指向的背景
     * 确实是「更亮一档」的那张（{@code bg_float_ball_focused}）。
     */
    @Test
    public void thePressedStateStillBrightensTheBall() throws IOException {
        String selector = read(repoRoot(),
                "app/src/main/res/drawable/bg_float_ball_selector.xml");
        assertTrue("按压态必须换背景（否则删掉横条后球就没有任何反馈）",
                selector.contains("android:state_pressed=\"true\""));
        assertTrue("聚焦态必须换背景（方控走到球上时也要看得见）",
                selector.contains("android:state_focused=\"true\""));
        assertTrue("按压 / 聚焦用的必须是更亮那一支",
                selector.contains("bg_float_ball_focused"));

        String focused = read(repoRoot(),
                "app/src/main/res/drawable/bg_float_ball_focused.xml");
        assertTrue("按压 / 聚焦态必须比常态更亮（60% 白压 40% 白）",
                focused.contains("@color/dock_icon_secondary"));
        assertTrue("按压 / 聚焦态的描边必须更粗（暗环境里唯一稳的差别）",
                focused.contains("android:width=\"2dp\""));
    }

    private static String PET_VIEW() {
        return PET_DIR + "PetView.java";
    }

    // ---------------- 工具 ----------------

    @Test
    public void theDirectoryReallyContainsTheFilesWeThinkItDoes() {
        File dir = new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR);
        assertTrue("pet 包必须存在", dir.isDirectory());
        assertNotNull("pet 包必须可读", dir.listFiles());
        assertTrue("pet 包里必须有 PetBubble", new File(dir, "PetBubble.java").isFile());
        assertTrue("pet 包里必须有 PetView", new File(dir, "PetView.java").isFile());
        assertTrue("pet 包里必须有 PetWiring", new File(dir, "PetWiring.java").isFile());
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        fail("找不到仓库根（settings.gradle 所在目录）");
        return null;
    }

    private static List<File> javaFiles(File root) {
        List<File> out = new ArrayList<File>();
        collect(root, out);
        return out;
    }

    private static void collect(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collect(child, out);
            } else if (child.getName().endsWith(".java")) {
                out.add(child);
            }
        }
    }

    private static String read(File root, String relative) throws IOException {
        File file = new File(root, relative);
        assertTrue("找不到 " + relative, file.isFile());
        return readText(file);
    }

    /** 按 UTF-8 读一个已存在的文件。 */
    private static String readText(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * 剥掉注释，只留可执行的代码。
     *
     * 而 {@code PetBubble} 的类注释里<b>必须</b>写清「这个类已经删了、为什么删」——
     * 那是后来人读代码时的唯一线索。若不剥注释，连这句说明都会把守卫判红。
     * 口径与 {@code SelfDrawnPetSkinTest#stripComments} 同一套。
     */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
