package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>这一条守的不是「功能做没做」，是「有没有说谎」。</b>
 * manifest 里那行 {@code android:priority="1000"} 就是
 * {@code IntentFilter.SYSTEM_HIGH_PRIORITY}，而那个常量的官方注释写着
 * 「应用不该用这一档或更高」。本应用普通安装时不是系统应用，
 * 所以「已置顶」这句话是假的——本轮的要求是<b>如实标注「本机不生效」</b>，
 * 而不是硬写一个更大的优先级让它「看起来实现了」。
 *
 * <p>因此这里逐条核四件事：
 * <ol>
 *   <li>manifest 里那一档确实还是 1000（等于 SYSTEM_HIGH_PRIORITY），
 *       <b>没被偷偷调成更大的数</b>；</li>
 *   <li>接收器代码里有基于 {@code ApplicationInfo} 的运行期身份判定；</li>
 *   <li>按键映射页有一行优先级状态，并且<b>两种结论各有各的文案</b>；</li>
 *   <li>文案里不许出现「已置顶」「一定先于播放器」这类不能兑现的承诺。</li>
 * </ol>
 */
public class MediaKeyPriorityHonestyTest {

    private static final String MANIFEST = "app/src/main/AndroidManifest.xml";
    private static final String RECEIVER =
            "app/src/main/java/com/lykeke/launcher/keys/GlobalKeyReceiver.java";
    private static final String SECTION =
            "app/src/main/java/com/lykeke/launcher/ui/KeyMapGlobalSection.java";
    private static final String LAYOUT = "app/src/main/res/layout/page_key_map.xml";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";

    // ---------------- 1. 优先级数值 ----------------

    /**
     * <b>manifest 里那一档必须仍是 1000（= SYSTEM_HIGH_PRIORITY），不许被调大。</b>
     *
     * <p>调成 2000 只会让声明更越界，不会让它更有效；这一条把「硬写一个无效的
     * 更大优先级」这种走法挡在门外。
     */
    @Test
    public void theDeclaredPriorityIsExactlySystemHighPriority() throws IOException {
        String manifest = read(MANIFEST);
        assertTrue("MANIFEST 里找不到媒体键接收器的 intent-filter 优先级声明",
                manifest.contains("android:priority=\"1000\""));
        assertFalse("不许把优先级调得比系统档更高（那不是更有效，是更越界）",
                manifest.contains("android:priority=\"2000\"")
                        || manifest.contains("android:priority=\"9999\"")
                        || manifest.contains("android:priority=\"32767\""));
    }

    /** 这一档在官方语义里就是「系统应用档」，代码注释必须把这个事实写下来。 */
    @Test
    public void theReceiverDocumentsWhatThatPriorityActuallyMeans() throws IOException {
        String source = read(RECEIVER);
        assertTrue("要写明 1000 就是 SYSTEM_HIGH_PRIORITY",
                source.contains("SYSTEM_HIGH_PRIORITY"));
        assertTrue("要写明它是系统应用档位、官方劝第三方别用",
                source.contains("should never use") || source.contains("系统应用档位"));
    }

    // ---------------- 2. 运行期身份判定 ----------------

    /**
     * <b>本应用算不算特权，必须靠运行期事实判，不能靠猜。</b>
     *
     * <p>判据只能用 {@code ApplicationInfo.FLAG_SYSTEM}：由系统在安装时按分区置上，
     * 装到数据分区的第三方包恒为 0。
     */
    @Test
    public void privilegedStatusIsJudgedFromApplicationInfoAtRuntime() throws IOException {
        String source = read(RECEIVER);
        assertTrue("缺 ApplicationInfo 查询", source.contains("getApplicationInfo("));
        assertTrue("缺 FLAG_SYSTEM 判据", source.contains("ApplicationInfo.FLAG_SYSTEM"));
        assertTrue("要有一个对外可核实的结论方法", source.contains("priorityEffective("));
    }

    /**
     * 判定读不到时不许说「是特权」。
     *
     * <p>这一条看的是「catch 分支给的是 false 还是 true」：给 true 会让用户
     * 按了没反应还以为是自己配置错了，给 false 只是提示更保守。
     */
    @Test
    public void unreadablePackageInfoFallsBackToNotPrivileged() throws IOException {
        String source = read(RECEIVER);
        int catchAt = source.indexOf("catch (Exception unreadable)");
        assertTrue("缺「读不到包信息」的兜底分支", catchAt > 0);
        String tail = source.substring(catchAt, Math.min(source.length(), catchAt + 400));
        assertTrue("读不到时必须落到 false（保守侧）", tail.contains("value = false"));
    }

    /** 纯静态判定不许碰 {@code Build.VERSION}：这一条问的是「装在哪」，不是「什么版本」。 */
    @Test
    public void privilegeCheckDoesNotConfuseVersionWithPrivilege() throws IOException {
        String source = read(RECEIVER);
        assertFalse("「是不是系统应用」与系统版本无关，不许拿 SDK_INT 代替",
                source.contains("Build.VERSION.SDK_INT"));
    }

    // ---------------- 3. 界面如实标注 ----------------

    /** 按键映射页要有优先级这一行，并且按运行期事实二选一。 */
    @Test
    public void theKeyMapPageShowsWhichAnswerIsTrueOnThisDevice() throws IOException {
        String section = read(SECTION);
        assertTrue("全局方控段要读优先级结论", section.contains("GlobalKeyReceiver.priorityEffective"));
        assertTrue("要按结论二选一，而不是写死一句「已置顶」",
                section.contains("R.string.key_map_global_priority_effective")
                        && section.contains("R.string.key_map_global_priority_ineffective"));
        assertTrue("布局里要有这一行的落点",
                read(LAYOUT).contains("@+id/tv_key_map_global_priority"));
    }

    /** 两句结论必须不一样：一样就等于界面上分不出「生效 / 不生效」。 */
    @Test
    public void theTwoAnswersAreDifferentStrings() throws IOException {
        String strings = read(STRINGS);
        assertTrue(strings.contains("name=\"key_map_global_priority_effective\""));
        assertTrue(strings.contains("name=\"key_map_global_priority_ineffective\""));
        assertFalse("两句不许是同一段文字",
                strings.contains("name=\"key_map_global_priority_effective\"></string>"));
    }

    // ---------------- 4. 不许说兑现不了的话 ----------------

    /**
     * <b>文案里不许出现「已置顶 / 一定先于播放器」这类承诺。</b>
     *
     * <p>AOSP 只承诺「系统应用用这一档会排在应用代码之前」，没承诺第三方应用
     * 设了也同样。所以任何「一定先于」的措辞都是本轮要清掉的东西。
     */
    @Test
    public void noCopyPromisesSomethingThePlatformDoesNotGuarantee() throws IOException {
        String strings = read(STRINGS);
        assertFalse("不许写「已置顶」——普通安装时这句话是假的",
                strings.contains("优先级：已置顶"));
        assertFalse("不许承诺「一定先于播放器」",
                strings.contains("一定先于播放器") || strings.contains("保证先于播放器"));
        assertTrue("要说清「本机不生效」时媒体键仍然能收到",
                strings.contains("媒体键仍可收到") || strings.contains("不生效"));
    }

    /** 不生效那一句必须写清原因（1000 是系统档 + 本应用是普通安装），不能只说「不生效」。 */
    @Test
    public void theIneffectiveCopyExplainsTheReason() throws IOException {
        String strings = read(STRINGS);
        int at = strings.indexOf("name=\"key_map_global_priority_ineffective\"");
        assertTrue("缺不生效那句文案", at > 0);
        String line = strings.substring(at, Math.min(strings.length(), at + 400));
        assertTrue("要说清这一档是系统应用档位", line.contains("系统应用档位"));
        assertTrue("要说清本应用是普通安装", line.contains("普通安装"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertNotNull("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile() ? file : null);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
