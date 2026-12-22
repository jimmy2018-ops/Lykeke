package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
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
 * <p><b>为什么皮肤也能测</b>：{@link SelfDrawnPetSkin#breathOf} 是纯算术，
 * 假相位进去、亮度出来，可以把四态曲线的高低与端点逐条钉住；
 * 真正的 {@code Canvas} 绘制在 JVM 里是桩，不做像素级断言（不写假测试）。
 *
 * <p><b>派单验收第 3 条</b>「自绘代码不引用任何 {@code R.drawable}」由本类扫源码钉死。
 */
public class SelfDrawnPetSkinTest {

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String PET_DIR = "com/lykeke/launcher/pet/";

    // ---------------- 亮度曲线 ----------------

    @Test
    public void idleBreathesBetweenItsFloorAndOne() {
        long cycle = PetState.IDLE.cycleMs();
        float atStart = SelfDrawnPetSkin.breathOf(PetState.IDLE, 0L, cycle);
        float atHalf = SelfDrawnPetSkin.breathOf(PetState.IDLE, cycle / 2L, cycle);
        assertEquals("待机起点是最亮（呼吸从这里往下降）", 1.0f, atStart, 0.01f);
        assertEquals("待机半周期落到呼吸下限 0.55", 0.55f, atHalf, 0.01f);
        assertTrue("待机永远不低于 0.55",
                SelfDrawnPetSkin.breathOf(PetState.IDLE, cycle / 4L, cycle) >= 0.54f);
        assertTrue("待机必须有起伏（否则看不出在呼吸）", atStart - atHalf > 0.4f);
    }

    @Test
    public void activePulsesOncePerBeat() {
        long cycle = PetState.ACTIVE.cycleMs();
        float start = SelfDrawnPetSkin.breathOf(PetState.ACTIVE, 0L, cycle);
        float peak = SelfDrawnPetSkin.breathOf(PetState.ACTIVE, cycle / 2L, cycle);
        assertTrue("活动态谷底不该低于 0.65", start >= 0.64f);
        assertEquals("活动态峰值是 1.0", 1.0f, peak, 0.01f);
        assertTrue("节拍必须有起伏（否则看不出在动）", peak - start > 0.2f);
    }

    @Test
    public void sleepingIsConstantAndClearlyDimmer() {
        long cycle = PetState.SLEEPING.cycleMs();
        float a = SelfDrawnPetSkin.breathOf(PetState.SLEEPING, 0L, cycle);
        float b = SelfDrawnPetSkin.breathOf(PetState.SLEEPING, cycle / 3L, cycle);
        assertEquals("休眠态亮度恒定（静止零重绘的前提）", a, b, 0.0001f);
        assertTrue("休眠必须明显比待机最暗时还暗", a < 0.55f);
    }

    @Test
    public void alertFadesOutFromFullBrightness() {
        long cycle = PetState.ALERT.cycleMs();
        assertEquals("提醒起点全亮", 1.0f, SelfDrawnPetSkin.breathOf(PetState.ALERT, 0L, cycle), 0.01f);
        assertEquals("提醒到周期末最暗", 0.0f,
                SelfDrawnPetSkin.breathOf(PetState.ALERT, cycle, cycle), 0.01f);
        assertTrue("提醒是递减的",
                SelfDrawnPetSkin.breathOf(PetState.ALERT, cycle / 2L, cycle)
                        < SelfDrawnPetSkin.breathOf(PetState.ALERT, 0L, cycle));
    }

    @Test
    public void breathIsAlwaysInsideTheUnitRange() {
        for (PetState state : PetState.values()) {
            long cycle = state.cycleMs();
            for (long phase = 0; phase <= cycle; phase += Math.max(1L, cycle / 24L)) {
                float value = SelfDrawnPetSkin.breathOf(state, phase, cycle);
                assertTrue(state + " 在相位 " + phase + " 的亮度越界：" + value,
                        value >= 0f && value <= 1f);
            }
        }
    }

    @Test
    public void degenerateInputsDoNotBlowUp() {
        assertEquals("null 状态按全亮处理", 1f, SelfDrawnPetSkin.breathOf(null, 0L, 100L), 0.0001f);
        assertEquals("零周期不许除零", 1.0f, SelfDrawnPetSkin.breathOf(PetState.IDLE, 5L, 0L), 0.0001f);
    }

    // ---------------- 尺寸与配色 ----------------

    @Test
    public void radiiShrinkOnSmallBubblesAndStayRounded() {
        SelfDrawnPetSkin skin = new SelfDrawnPetSkin(PetPalette.fallback());
        skin.resize(61, 61);
        assertTrue("半径必须为正", skin.radius() > 0f);
        assertTrue("核心圆必须落在视图之内（留出柔光与扩散环的空间）",
                skin.radius() * 2f < 61f);
        skin.resize(0, 0);
        assertEquals("零尺寸时不画（半径归零，draw 里直接返回）", 0f, skin.radius(), 0.0001f);
    }

    @Test
    public void fallbackPaletteMatchesTheExistingColorTokens() {
        // 兜底常量与 colors.xml 的既有令牌必须逐字节相同，否则「只用既有颜色」这句话就是假的
        assertEquals("兜底青必须等于 accent_cyan", 0xFF06B6D4, PetPalette.FALLBACK_CYAN);
        assertEquals("兜底蓝必须等于 accent_blue", 0xFF3B82F6, PetPalette.FALLBACK_BLUE);
        assertEquals("眼白必须等于 fg", 0xFFF8FAFC, PetPalette.FALLBACK_EYE);
    }

    @Test
    public void fallbackPaletteIsFullyOpaque() {
        PetPalette palette = PetPalette.fallback();
        assertEquals("核心渐变起点必须不透明", 0xFF, (palette.cyan() >>> 24) & 0xFF);
        assertEquals("核心渐变终点必须不透明", 0xFF, (palette.blue() >>> 24) & 0xFF);
        assertEquals("眼白必须不透明", 0xFF, (palette.eye() >>> 24) & 0xFF);
    }

    @Test
    public void paletteIsNeverNull() {
        assertNotNull("null Context 也要给得出配色", PetPalette.of(null));
    }

    // ---------------- 「零图片素材」静态守卫 ----------------

    /**
     * 自绘代码的文件白名单。
     *
     * <p><b>为什么是「白名单逐个列」而不是「整个 pet 包」</b>：{@code PetBubble} 在切回
     * 那颗白点的既有外观，与桌宠自绘无关。派单第 3 条说的是「<b>自绘代码</b>不引用任何
     * {@code R.drawable}」，所以这里只列真正画桌宠的那几个类。
     */
    private static final String[] DRAWING_SOURCES = {
            "SelfDrawnPetSkin.java", "PetSkin.java", "PetView.java", "PetPalette.java",
            "PetState.java", "PetStateMachine.java", "PetSurface.java",
    };

    @Test
    public void theSelfDrawnCodeNeverReferencesAnyDrawableResource() throws IOException {
        List<String> offenders = new ArrayList<String>();
        for (String name : DRAWING_SOURCES) {
            File file = new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR + name);
            assertTrue("自绘类不见了：" + name, file.isFile());
            // 先剥注释：解释性注释里要能写「本类零 R.drawable 引用」，否则这句话无从落笔
            String code = stripComments(read(file));
            if (code.contains("R.drawable") || code.contains("R.mipmap")
                    || code.contains("R.raw")) {
                offenders.add(name);
            }
        }
        assertEquals("自绘代码不许引用任何图片 / 位图 / 原始资源：" + offenders, 0, offenders.size());
    }

    @Test
    public void theSelfDrawnCodeNeverDecodesOrLoadsAnyBitmap() throws IOException {
        // 比「不引 R.drawable」更狠一条：连 BitmapFactory / decodeResource / setImage 都不许出现
        for (String name : DRAWING_SOURCES) {
            String code = stripComments(read(new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR + name)));
            assertFalse(name + " 里不许解码任何位图（全自绘）",
                    code.contains("BitmapFactory") || code.contains("decodeResource")
                            || code.contains("setImageDrawable") || code.contains("setImageBitmap"));
        }
    }

    /** 剥掉注释，只留可执行的代码（与扫描器同一套口径，避免注释里的例子误报）。 */
    static String stripComments(String source) {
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

    @Test
    public void thePetPackageHasNoImageAssetOfAnyKind() {
        File dir = new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR);
        File[] files = dir.listFiles();
        assertNotNull("找不到 pet 包：" + dir.getAbsolutePath(), files);
        for (File file : files) {
            String name = file.getName().toLowerCase();
            assertFalse("桌宠包里不许出现图片文件：" + name,
                    name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".webp")
                            || name.endsWith(".gif"));
        }
    }

    @Test
    public void theSkinContractIsAnInterfaceWithExactlyOneImplementation() throws IOException {
        // 派单要求「留一个 ImagePetSkin 的空位说明（注释即可，不要留空实现类 = 死代码）」：
        // 就只有一个实现类，多出来的空壳会在本断言里现形
        int implementations = 0;
        for (File file : javaFiles(new File(repoRoot(), MAIN_JAVA + "/" + PET_DIR))) {
            String source = read(file);
            if (source.contains("implements PetSkin")) {
                implementations++;
            }
        }
        assertEquals("PetSkin 目前只许有一个实现（多出来的空壳就是死代码）",
                1, implementations);
    }

    // ---------------- 扫描工具 ----------------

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

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
