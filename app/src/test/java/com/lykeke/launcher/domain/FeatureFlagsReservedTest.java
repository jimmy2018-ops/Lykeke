package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <p><b>它防的是什么</b>：体检查出 10 条业务功能点登记没有任何生产调用方。
 * 那种登记比没有登记更糟——台账里写着「有这条功能」，代码里却没有任何一处
 * 据此放行或置灰，等于一条永远为真的空记录；将来有人照着台账去改判定，
 * 改了也不生效。
 *
 * <p><b>本轮怎么处理</b>（逐条查清、不许一刀切删）：
 * <ul>
 *   <li>1002 / 1003 / 1009 / 1029 —— 该用而没用，<b>补接线</b>
 *       （见 {@code HudSettingsStore} / {@code EmbedWindowController} /
 *       {@code MainActivity} / {@code RadioSourceSwitch} 里的 {@code FeatureAccess.canOpen}）；</li>
 *   <li>1007（通知分组）/ 1008（自适应图标）—— 本工程<b>没有这个功能</b>，删登记；</li>
 *   <li>1001 / 1004 / 1015 / 1017 —— 功能真实存在但门槛恒为
 *       {@link ICapabilityGate#FEATURE_BASE}，<b>显式标预留</b>
 *       （见 {@link FeatureFlags#reservedFeatures()}）。</li>
 * </ul>
 *
 * <p><b>判据为什么是「扫源码」而不是手写白名单</b>：白名单是第二个真相源，
 * 有人接了线却忘了更新白名单，测试就会莫名其妙地红；反之有人删了调用点，
 * 白名单还在，测试照旧绿。直接扫 {@code app/src/main/java} 下对
 * {@code FeatureFlags.FEATURE_*} 的引用，得到的就是「此刻有没有人问它」这个事实——
 * 与 {@code RadioPanelKeyboardTest} 的实现同一种做法（工程无 Robolectric，
 * 结构性事实用源码断言钉得比运行时更牢）。
 */
public class FeatureFlagsReservedTest {

    private static final String FLAGS_FILE =
            "app/src/main/java/com/lykeke/launcher/domain/FeatureFlags.java";
    private static final String MAIN_ROOT = "app/src/main/java";

    /** `public static final int FEATURE_X = 1234;` —— 取名字与编号。 */
    private static final Pattern DECL = Pattern.compile(
            "public static final int (FEATURE_[A-Z0-9_]+) = (\\d+);");

    // ---------------- 1. 预留项本身的约束 ----------------

    /**
     * 预留项必须在总台账里，且约束能力必须是 BASE。
     *
     * <p>判据只有一条但很硬：<b>恒真才配叫「预留」</b>。一条有版本门槛的登记
     * 如果零消费，那不是预留，是漏接线——这条断言会把它挡在名单外，
     * 逼着人去接线或者去解释为什么门槛恒真。
     */
    @Test
    public void reservedFeaturesAreRealAndAlwaysAvailable() {
        int[] reserved = FeatureFlags.reservedFeatures();
        assertTrue("预留名单不能是空的（否则这个类就成摆设了）", reserved.length > 0);

        for (int feature : reserved) {
            assertTrue("预留项 " + feature + " 必须也在 businessFeatures() 里",
                    contains(FeatureFlags.businessFeatures(), feature));
            assertEquals("预留项 " + feature + " 的约束必须是 BASE——有门槛就必须去接线，"
                            + "不能拿「预留」当挡箭牌",
                    ICapabilityGate.FEATURE_BASE, FeatureFlags.capabilityOf(feature));
            assertTrue(FeatureFlags.isReserved(feature));
        }
    }

    /** 预留名单里不许有重复项（重复说明有人在名单里补了一行却没删旧的）。 */
    @Test
    public void reservedListHasNoDuplicates() {
        int[] reserved = FeatureFlags.reservedFeatures();
        for (int i = 0; i < reserved.length; i++) {
            for (int j = i + 1; j < reserved.length; j++) {
                assertFalse("预留名单里 " + reserved[i] + " 出现了两次",
                        reserved[i] == reserved[j]);
            }
        }
    }

    // ---------------- 2. 核心判据：零消费必须显式标预留 ----------------

    /**
     * <b>核心守卫</b>：台账里每一条业务功能点，要么在 {@code app/src/main/java} 下
     * 有一处生产引用，要么进了 {@link FeatureFlags#reservedFeatures()}。
     *
     *
     * <p><b>扫的时候排除 {@code FeatureFlags.java} 本身</b>：那个文件里每一行都是
     * 登记（声明、数组、映射表），把自引用算进「有人在用」会让本类恒绿。
     */
    @Test
    public void everyBusinessFeatureIsEitherUsedInProductionOrReserved() throws IOException {
        Map<String, Integer> declared = declaredConstants();
        List<String> unused = new ArrayList<String>();

        for (Map.Entry<String, Integer> entry : declared.entrySet()) {
            String name = entry.getKey();
            int value = entry.getValue();
            if (!contains(FeatureFlags.businessFeatures(), value)) {
                continue;                       // 声明了但不在总表里：由另一条断言管
            }
            if (FeatureFlags.isReserved(value)) {
                continue;                       // 显式预留，已由上面那条验过门槛
            }
            if (referencedInMainSources(name)) {
                continue;                       // 有真实消费方
            }
            unused.add(name + "(" + value + ")");
        }

        assertTrue("这些业务功能点零生产消费、也没有标预留：" + unused
                        + "。处置只有两条：接上消费方（FeatureAccess.canOpen），"
                        + "或加进 reservedFeatures() 并写明为什么门槛恒真。"
                        + "不许再留「台账里写着、代码里没人问」的空登记。",
                unused.isEmpty());
    }

    /**
     * 反向：预留项不许被生产代码引用。
     *
     * <p>真实用意是防「假预留」——把一条有消费方的功能点标成预留，等于用一句
     * 注释掩盖了「这里其实有人在用」。真有人接了线，它就该从名单里出来。
     */
    @Test
    public void reservedFeaturesHaveNoProductionReferences() throws IOException {
        Map<String, Integer> declared = declaredConstants();
        List<String> lying = new ArrayList<String>();

        for (Map.Entry<String, Integer> entry : declared.entrySet()) {
            if (!FeatureFlags.isReserved(entry.getValue())) {
                continue;
            }
            if (referencedInMainSources(entry.getKey())) {
                lying.add(entry.getKey() + "(" + entry.getValue() + ")");
            }
        }

        assertTrue("这些功能点被标成「预留」，但生产代码里已经有引用：" + lying
                        + "。要么把引用拆掉（回到真预留），要么把它从名单里移出来"
                        + "（说明它已经是活门，不需要「预留」这个说法）。",
                lying.isEmpty());
    }

    // ---------------- 3. 删掉的那两条不许回来 ----------------

    /** 删掉的那两条（1007 / 1008）不许在别处又被登记回来。 */
    @Test
    public void deletedFeaturesStayDeleted() {
        // 1007 通知分组、1008 自适应图标：本工程没有这两项功能
        assertFalse("1007（通知分组）已删除——本工程从未做通知分组，"
                        + "重建它请先补功能再补登记",
                contains(FeatureFlags.businessFeatures(), 1007));
        assertFalse("1008（自适应图标）已删除——res/ 下没有 anydpi-v26 资源，"
                        + "重建它请先补资源",
                contains(FeatureFlags.businessFeatures(), 1008));
        assertFalse(FeatureFlags.isReserved(1007));
        assertFalse(FeatureFlags.isReserved(1008));
    }

    /** 补接线的那四条必须仍然映射到各自的能力（接线不改映射）。 */
    @Test
    public void newlyWiredFeaturesStillMapToTheirCapability() {
        assertEquals("1002 HUD BLE → 21+ 的新式扫描",
                ICapabilityGate.FEATURE_BLE_SCAN_MODERN,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_HUD_BLE));
        assertEquals("1003 悬浮小窗 → 26+ 的公开接口",
                ICapabilityGate.FEATURE_APP_WIDGET,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_FLOAT_WINDOW));
        assertEquals("1009 现场授权 → 23+ 的 requestPermissions",
                ICapabilityGate.FEATURE_RUNTIME_PERM,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_RUNTIME_PERM_REQUEST));
        assertEquals("1029 收音机 → 仅探针的 18 号（不受车型档收窄）",
                ICapabilityGate.FEATURE_RADIO_SERVICE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_RADIO_SOURCE));
    }


    /**
     *
     * <p>守四条：① 编号就是 1048；② 在总表里且只出现一次；③ 显式映射到
     * {@code FEATURE_BASE}（不是靠未知号回落蒙的）；④ <b>不在</b>预留名单里。
     */
    @Test
    public void ambientLightFeatureIs1048AndExplicitlyMappedToBase() {
        assertEquals(1048, FeatureFlags.FEATURE_AMBIENT_LIGHT);

        int[] business = FeatureFlags.businessFeatures();
        int hits = 0;
        for (int feature : business) {
            if (feature == FeatureFlags.FEATURE_AMBIENT_LIGHT) {
                hits++;
            }
        }
        assertEquals("氛围灯 1048 必须且只能在总表里出现一次", 1, hits);

        assertEquals("1048 必须显式映射到 FEATURE_BASE",
                ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_AMBIENT_LIGHT));
        assertTrue("1048 准入门必须对 BASE 能力门返回真",
                FeatureFlags.requires(FeatureFlags.FEATURE_AMBIENT_LIGHT,
                        ICapabilityGate.FEATURE_BASE));

        assertFalse("1048 有真实生产消费方，不该进预留名单",
                FeatureFlags.isReserved(FeatureFlags.FEATURE_AMBIENT_LIGHT));
        for (int reserved : FeatureFlags.reservedFeatures()) {
            assertFalse("预留名单不得包含 1048", reserved == FeatureFlags.FEATURE_AMBIENT_LIGHT);
        }
    }

    /** 业务功能点编号全局唯一（1048 不得与既有业务号撞号）。 */
    @Test
    public void businessFeatureNumbersAreUnique() {
        int[] business = FeatureFlags.businessFeatures();
        for (int i = 0; i < business.length; i++) {
            for (int j = i + 1; j < business.length; j++) {
                assertFalse("业务功能点编号重复：" + business[i],
                        business[i] == business[j]);
            }
        }
    }

    // ---------------- 工具 ----------------

    /** 解析 {@code FeatureFlags.java}：常量名 → 编号（只取 {@code FEATURE_*}）。 */
    private static Map<String, Integer> declaredConstants() throws IOException {
        String source = read(FLAGS_FILE);
        Map<String, Integer> out = new HashMap<String, Integer>();
        Matcher matcher = DECL.matcher(source);
        while (matcher.find()) {
            out.put(matcher.group(1), Integer.valueOf(matcher.group(2)));
        }
        assertFalse("没能从 FeatureFlags.java 解析出任何常量——正则与文件结构脱节了",
                out.isEmpty());
        return out;
    }

    /**
     * 生产源码里有没有引用这个常量（排除 {@code FeatureFlags.java} 自身）。
     *
     * @param constantName 形如 {@code FEATURE_HUD_BLE}
     * @return true 表示主源码里至少有一处提到它
     */
    private static boolean referencedInMainSources(String constantName) throws IOException {
        File root = new File(repoRoot(), MAIN_ROOT);
        assertTrue("找不到主源码目录：" + root.getAbsolutePath(), root.isDirectory());
        String flagsPath = new File(repoRoot(), FLAGS_FILE).getAbsolutePath();
        return scanFor(root, constantName, flagsPath);
    }

    /** 递归扫目录：命中一次即返回 true。 */
    private static boolean scanFor(File dir, String needle, String skipPath) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (scanFor(child, needle, skipPath)) {
                    return true;
                }
                continue;
            }
            if (!child.getName().endsWith(".java")) {
                continue;
            }
            if (child.getAbsolutePath().equals(skipPath)) {
                continue;
            }
            if (read(child.getAbsolutePath()).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(int[] values, int target) {
        for (int value : values) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }

    /** 读工程内文件；找不到就失败（说明结构变了，本守卫需要跟着改）。 */
    private static String read(String absoluteOrRelative) throws IOException {
        File file = new File(absoluteOrRelative);
        if (!file.isAbsolute()) {
            file = new File(repoRoot(), absoluteOrRelative);
        }
        assertTrue("找不到文件（本测试需在工程根目录下跑）: " + file.getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 从当前工作目录往上找含 {@code settings.gradle} 的那一层，兼容 IDE 与 CI。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
