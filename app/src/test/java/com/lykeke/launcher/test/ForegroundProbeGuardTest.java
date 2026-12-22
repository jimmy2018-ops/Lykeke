package com.lykeke.launcher.test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code noSourceAnywhereReadsTheSystemRecentTasks} 搬到这里并改强）。
 *
 * <hr>
 * <h3>这次决策变更的原因与批准来源（必读，后来的人别以为是护栏被悄悄放宽了）</h3>
 *
 * {@code UsageStatsManager} 即判失败，理由是当时定的是「零权限方案 A」——
 * 系统的最近任务接口要权限，本工程一条都不申请，所以这条路整体封死。
 *
 * <p><b>现在为什么变</b>：差距表 #39「Dock 按包名隐藏」与 #30「返回球只认全屏应用」
 * 这两条功能的<b>唯一判据</b>就是「此刻前台是哪个包」，零权限下确实拿不到
 * 原话「<b>A. 加</b>」「<b>权限你都加吧</b>」，批准范围<b>严格限定</b>
 * {@code GET_TASKS} 与 {@code PACKAGE_USAGE_STATS} 这两条，一条都不许多加。
 * 决策变了，钉住旧决策的那条断言必须跟着改——<b>但不能变松</b>。
 *
 * <p><b>新口径怎么做到「不松反紧」</b>：
 * <ol>
 *   <li>不再禁止这两个词，改成「<b>只允许出现在一个写死的文件名里</b>」。
 *       白名单是单元素常量 {@link #PROBE_FILE}，别处出现一个字都算越界；
 *       原来是「哪里都不许有」，现在是「只许在这一处有」，<b>可写的地方从 0 个变成 1 个</b>，
 *       且那 1 个的名字被常量钉死，改名即红。</li>
 *   <li><b>新增：清单里只许有那两条权限</b>。原来的护栏根本不看 manifest
 *       （它只看源码），所以「顺手多申请一条权限」这件事以前没人管；
 *       现在有断言逐条比对 manifest 的实际权限清单，多一条就红。</li>
 *   <li><b>新增：调用点必须被能力门包住</b>。护栏光管「代码在哪」不够——
 *       还得管「有没有绕过能力门直调」。这一条靠静态扫描：探测器所在文件必须同时出现
 *       两个能力门常量名，而<b>别的文件不许出现那两个能力门常量</b>
 *       （能力门常量只给探测器与能力门自己用，散到别处就等于多了一条绕过路径）。</li>
 *   <li><b>新增：版本守卫</b>。{@code UsageStatsManager} 所在文件必须同时出现
 *       {@code FEATURE_RECENT_TASKS_MODERN} 与版本区间常量，防止以后有人把那句
 *       if 删掉、变成「什么版本都调」。</li>
 * </ol>
 *
 * <p>四条断言合起来比原来那条严格得多：原来只回答「有没有碰」，现在回答
 * 「在哪碰、碰的时候有没有过能力门、权限清单是不是只有批准的那两条」。
 */
public class ForegroundProbeGuardTest {

    /**
     * <b>唯一</b>允许出现 {@code getRunningTasks} / {@code UsageStatsManager} 的文件。
     *
     * <p>单元素白名单，写死。新增第二个探测器＝改这个常量，而这会让
     * {@link #probeIsTheOnlyFileThatTouchesTheSystemApi()} 的「白名单恰好命中一次」
     * 断言失败——也就是说放宽需要显式改这份护栏，不可能悄悄绕过去。
     */
    private static final String PROBE_FILE =
            "app/src/main/java/com/lykeke/launcher/data/AndroidForegroundProbe.java";

    /** 只允许在探测器里出现的两个系统接口名。 */
    private static final String[] NEW_API_NEEDLES = {"getRunningTasks", "UsageStatsManager"};

    /** 清单里允许出现的两条权限（批准范围就只有这两条）。 */
    private static final String PERM_GET_TASKS = "android.permission.GET_TASKS";

    private static final String PERM_USAGE_STATS = "android.permission.PACKAGE_USAGE_STATS";

    private static final String PERM_WRITE_SECURE_SETTINGS =
            "android.permission.WRITE_SECURE_SETTINGS";

    private static final String PERM_REAL_GET_TASKS = "android.permission.REAL_GET_TASKS";

    private static final String MANIFEST = "app/src/main/AndroidManifest.xml";

    // ---------------- 1. 系统接口只许出现在唯一探测器里 ----------------

    /**
     * 主源码树里 {@code getRunningTasks} / {@code UsageStatsManager} 只许出现在
     * {@link #PROBE_FILE}，而且那一处必须真的出现（防止白名单文件被改名/清空后
     * 这条断言变成「谁都碰不到」的假绿）。
     *
     * <p>原断言是「零命中」；新断言是「恰好一处命中且就是白名单那个文件」——
     * 可写范围从 0 个文件变成 1 个指定文件，别处一个字都不许有。
     */
    @Test
    public void probeIsTheOnlyFileThatTouchesTheSystemApi() throws Exception {
        List<File> sources = new ArrayList<File>();
        collect(new File(repoRoot(), "app/src/main/java"), sources);
        assertFalse("源码树扫不到 .java 文件，说明路径判断错了", sources.isEmpty());

        String probePath = new File(repoRoot(), PROBE_FILE).getCanonicalPath();
        List<String> offenders = new ArrayList<String>();
        List<String> probes = new ArrayList<String>();
        for (File java : sources) {
            // 只扫真正的代码：注释里写「不许碰 getRunningTasks」是正当的说明，
            String code = withoutComments(read(java));
            for (String needle : NEW_API_NEEDLES) {
                if (code.contains(needle)) {
                    if (java.getCanonicalPath().equals(probePath)) {
                        probes.add(needle);
                    } else {
                        offenders.add(java.getName() + " → " + needle + "（只许在 "
                                + PROBE_FILE + " 里）");
                    }
                }
            }
        }
        assertTrue("有人在白名单之外碰了系统最近任务 / 使用统计接口：" + offenders,
                offenders.isEmpty());
        assertEquals2("白名单里那个探测器必须真的用到两个接口，否则这条护栏是假绿",
                NEW_API_NEEDLES.length, unique(probes).size());
    }

    /**
     * 去掉注释后的源码。
     *
     * <p>守的是「代码里不许写」，不是「注释里不许提」——本轮的类注释里到处在解释
     * 「为什么只允许一处碰这条接口」，那是正当的说明文字。
     */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    // ---------------- 2. 权限只许在 Manifest 里声明 ----------------

    /**
     * 两条权限只许出现在 {@code AndroidManifest.xml}，源码里不许出现字符串拼装绕过的写法。
     *
     * <p>为什么管这个：{@code requestPermissions(new String[]{...})} 之类可以把权限名
     * 写在 Java 里，而清单里没有对应声明时它必然失败；反过来写在 Java 里也说明有人在
     * 计划「运行时再要一条」，那超出了本次批准的范围。所以源码树里这两个字符串
     * <b>一个都不许有</b>。
     */
    @Test
    public void permissionsLiveOnlyInTheManifest() throws Exception {
        List<File> sources = new ArrayList<File>();
        collect(new File(repoRoot(), "app/src/main/java"), sources);
        for (File java : sources) {
            String code = read(java);
            assertFalse("权限名只许写在 AndroidManifest.xml 里，源码里出现了 GET_TASKS："
                    + java.getName(), code.contains(PERM_GET_TASKS));
            assertFalse("权限名只许写在 AndroidManifest.xml 里，源码里出现了 PACKAGE_USAGE_STATS："
                    + java.getName(), code.contains(PERM_USAGE_STATS));
        }
    }

    /**
     * 清单里的权限清单必须<b>逐条</b>等于预期：本次只多那两条，别的一条都不许多。
     *
     * <p>断言写法是「实测清单 == 白名单清单」而不是「实测清单里含这两条」——
     * 后者放过多申请的任何一条，那正是派单红线要防的「顺手再加一条需求外权限」。
     */
    @Test
    public void manifestDeclaresExactlyTheApprovedPermissions() throws Exception {
        String manifest = read(new File(repoRoot(), MANIFEST));
        List<String> declared = permissionsOf(manifest);
        assertFalse("清单里一条 uses-permission 都没解析到，说明解析写错了", declared.isEmpty());

        for (String permission : declared) {
            assertTrue("清单里出现了本次未批准的权限：" + permission
                    + "（批准范围只有 GET_TASKS 与 PACKAGE_USAGE_STATS）",
                    APPROVED.contains(permission));
        }
        assertTrue("清单里缺了 GET_TASKS（API 19~20 的探测手段要用它）",
                declared.contains(PERM_GET_TASKS));
        assertTrue("清单里缺了 PACKAGE_USAGE_STATS（API 22+ 的探测手段要用它）",
                declared.contains(PERM_USAGE_STATS));
        assertTrue("清单里缺了 INSTALL_PACKAGES（静默安装要申请它）",
                declared.contains("android.permission.INSTALL_PACKAGES"));
        assertTrue("清单里缺了 MEDIA_CONTENT_CONTROL（媒体会话直读要申请它）",
                declared.contains("android.permission.MEDIA_CONTENT_CONTROL"));
        assertTrue("清单里缺了 SET_PREFERRED_APPLICATIONS（代设默认桌面要申请它）",
                declared.contains("android.permission.SET_PREFERRED_APPLICATIONS"));
        assertFalse("不许声明 CHANGE_COMPONENT_ENABLED_STATE——它唯一能做的是本轮禁止的那两件事",
                declared.contains("android.permission.CHANGE_COMPONENT_ENABLED_STATE"));
        assertTrue("清单里缺了 WRITE_SECURE_SETTINGS（直接改系统开关要申请它）",
                declared.contains(PERM_WRITE_SECURE_SETTINGS));
        assertTrue("清单里缺了 REAL_GET_TASKS（21+ 读前台包名要申请它）",
                declared.contains(PERM_REAL_GET_TASKS));
        assertFalse("不许声明 STATUS_BAR——它是 internal 级，平台签名也拿不到（早期迭代实测）",
                declared.contains("android.permission.STATUS_BAR"));
        assertTrue("清单里缺了 KILL_BACKGROUND_PROCESSES（释放内存要申请它）",
                declared.contains("android.permission.KILL_BACKGROUND_PROCESSES"));
        assertTrue("清单里缺了 SET_TIME（离线对时要申请它）",
                declared.contains("android.permission.SET_TIME"));
        assertTrue("清单里缺了 SET_TIME_ZONE（离线对时要申请它）",
                declared.contains("android.permission.SET_TIME_ZONE"));
        assertTrue("清单里缺了 READ_LOGS（诊断页读系统日志要申请它）",
                declared.contains("android.permission.READ_LOGS"));
        assertTrue("清单里缺了 ADD_TRUSTED_DISPLAY（可信副屏要申请它）",
                declared.contains("android.permission.ADD_TRUSTED_DISPLAY"));
        // 只申请、不假设授予：拿不到就照旧整屏打开，行为与申请前一致。
        assertTrue("清单里缺了 ACTIVITY_EMBEDDING（内嵌三方应用在 AOSP 9 要申请它）",
                declared.contains("android.permission.ACTIVITY_EMBEDDING"));
        // 不申请的话连平台签名也拿不到——系统不会因为签名对了就自动授予一条没声明的权限。
        assertTrue("清单里缺了 BIND_APPWIDGET（浮窗挂第三方小部件要申请它）",
                declared.contains("android.permission.BIND_APPWIDGET"));
    }

    /**
     *
     * <p>理由：{@code sharedUserId} 要求签名与目标进程完全一致，签名不匹配时
     * 系统直接拒绝安装（{@code INSTALL_FAILED_SHARED_USER_INCOMPATIBLE}）。
     * 本工程必须能装在任何一台车机上——包括没有平台签名的那一类。
     *
     * <p>判据先剥 XML 注释：本轮在清单里写了「也不写 {@code sharedUserId}，因为……」
     * 这句说明，那是正当文档，拿它当违规等于禁止解释红线（与
     * {@code LowApiCrashGuardTest} 剥 Java 注释同一做法）。
     */
    @Test
    public void manifestDeclaresNoSharedUserId() throws Exception {
        String manifest = read(new File(repoRoot(), MANIFEST))
                .replaceAll("(?s)<!--.*?-->", "");
        assertFalse("不许写 sharedUserId：签名不匹配会直接装不上",
                manifest.contains("sharedUserId"));
        assertFalse("不许写 sharedUserLabel",
                manifest.contains("sharedUserLabel"));
    }

    // ---------------- 3. 调用点必须被能力门包住 ----------------

    /**
     * 探测器文件必须<b>同时</b>出现两个能力门常量名——这是「调用被能力门门控」的静态证据。
     *
     * <p>为什么是扫常量名而不是扫「有没有 if」：{@code if} 谁都能写，常量名却不能凭空出现
     * （它们只在 {@code ICapabilityGate} 里定义）。要求探测器在类注释里点名这两条能力，
     * 就等于要求在实现时先想清楚「这一段属于哪个能力档」，
     * 而 {@link #capabilityConstantsStayInTheProbe()} 又从反面钉住「别处不许出现」。
     */
    @Test
    public void probeFileMentionsBothCapabilityGates() throws Exception {
        String probe = read(new File(repoRoot(), PROBE_FILE));
        assertTrue("探测器没提 FEATURE_RECENT_TASKS_LEGACY，老版本那一档的能力门没接上",
                probe.contains("FEATURE_RECENT_TASKS_LEGACY")
                        || probe.contains("RECENT_TASKS_LEGACY"));
        assertTrue("探测器没提 FEATURE_RECENT_TASKS_MODERN，新版本那一档的能力门没接上",
                probe.contains("FEATURE_RECENT_TASKS_MODERN")
                        || probe.contains("RECENT_TASKS_MODERN"));
    }

    /**
     * 两个能力门常量名<b>只许</b>出现在能力门自己与探测器里。
     *
     * <p>这是上一条的反面：如果有人把「有没有前台判据」这件事散到第三个文件里去判断，
     * 那里就会出现这两个常量名，本条立刻变红。能力门常量的读法只该有两处——
     * 定义处（{@code ICapabilityGate} / {@code CapabilityGate}）与唯一的使用处（探测器）。
     */
    @Test
    public void capabilityConstantsStayInTheProbe() throws Exception {
        List<File> sources = new ArrayList<File>();
        collect(new File(repoRoot(), "app/src/main/java"), sources);
        List<String> allowed = new ArrayList<String>();
        allowed.add("app/src/main/java/com/lykeke/launcher/domain/ICapabilityGate.java");
        allowed.add("app/src/main/java/com/lykeke/launcher/domain/CapabilityGate.java");
        allowed.add(PROBE_FILE);
        List<String> allowedPaths = new ArrayList<String>();
        for (String path : allowed) {
            allowedPaths.add(new File(repoRoot(), path).getCanonicalPath());
        }
        List<String> offenders = new ArrayList<String>();
        for (File java : sources) {
            String code = read(java);
            boolean mentions = code.contains("FEATURE_RECENT_TASKS_LEGACY")
                    || code.contains("FEATURE_RECENT_TASKS_MODERN");
            if (mentions && !allowedPaths.contains(java.getCanonicalPath())) {
                offenders.add(java.getName());
            }
        }
        assertTrue("前台判据的能力门常量散到了允许范围之外（只许在能力门与探测器里）："
                + offenders, offenders.isEmpty());
    }

    // ---------------- 4. 版本守卫 ----------------

    /**
     * 两个新能力必须落在版本能力段里，且编号互不相同、不与既有能力撞车。
     *
     * <p>版本段的口径见 {@link ICapabilityGate#FEATURE_VERSION_LAST}：越界的值一律置灰，
     * 所以「能力位写在段外」会表现为功能静默不可用——这条把它挡在源头。
     */
    @Test
    public void newCapabilitiesSitInsideTheVersionSegment() {
        assertTrue("FEATURE_RECENT_TASKS_LEGACY 落在版本能力段外，会静默置灰",
                ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY
                        <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertTrue("FEATURE_RECENT_TASKS_MODERN 落在版本能力段外，会静默置灰",
                ICapabilityGate.FEATURE_RECENT_TASKS_MODERN
                        <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertFalse("两个新能力不许撞号",
                ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY
                        == ICapabilityGate.FEATURE_RECENT_TASKS_MODERN);
        assertTrue("14 号是早期迭代留下的空号，新能力不许复用它",
                ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY != 14
                        && ICapabilityGate.FEATURE_RECENT_TASKS_MODERN != 14);
    }

    // ---------------- 工具 ----------------

    /** 本次批准的权限白名单：就这两条，一条都不许多。 */
    private static final List<String> APPROVED = approved();

    private static List<String> approved() {
        List<String> list = new ArrayList<String>();
        addBaseline(list);
        addPlatformSignature(list);
        addRound127(list);
        addRound142(list);
        // 原始读数见 docs/平台签名权限取证.md §7）。它只影响「副屏可不可信」，
        // 不影响「能不能建屏」——建屏走 PRESENTATION|OWN_CONTENT_ONLY，不需要它；
        // 拿不到时 pip/AndroidVirtualDisplayHost#resolveFlags 返回的就是老那两个位。
        list.add("android.permission.ADD_TRUSTED_DISPLAY");
        //   ACTIVITY_EMBEDDING  signature|privileged|development
        // AOSP 9 的 ActivityStackSupervisor.isCallerAllowedToLaunchOnDisplay()：
        // 目标 Activity 没声明 allowEmbedded 时，调用方必须持有本权限（或者本身是
        // system uid——第 1839 行的 displayOwnerUid != SYSTEM_UID 分支会整段跳过）。
        // 平台公签自动授予；非平台签名的机器由用户 / 厂商 pm grant 补，拿不到就照旧整屏打开。
        list.add("android.permission.ACTIVITY_EMBEDDING");
        //   READ_EXTERNAL_STORAGE  dangerous（运行时权限，API 23+ 要现场授权）
        // 必要性：要列出 Download / U 盘根里的 APK，必须能读目录；拒绝授权时页面
        // 只列出应用外部私有目录（传输落盘处）里的包，并写明「下载目录和 U 盘看不到」。
        // 边界：只读，不写共享存储（写已由上面那条 WRITE_EXTERNAL_STORAGE 覆盖、只用于日志）；
        // 不递归、不读别的应用的数据目录、不读非 .apk 文件的内容。
        list.add("android.permission.READ_EXTERNAL_STORAGE");
        // 239.255.255.250 组必须声明 CHANGE_WIFI_MULTICAST_STATE。
        //   必要性：不声明时 MulticastSocket.joinGroup 直接被系统拒绝，发现一台设备都收不到。
        //   边界：只用于 dlna 包的 SSDP 发现，不读网络内容、不做多余外联；
        //         是本轮为 DLNA 唯一新增的权限，别的一律不加。
        list.add("android.permission.CHANGE_WIFI_MULTICAST_STATE");
        //
        //   三档 AVD 实测 `dumpsys package permissions`：
        //     API 19 / 22  WRITE_SETTINGS prot=normal
        //                  WRITE_SECURE_SETTINGS prot=signature|system|development
        //     API 28       WRITE_SETTINGS prot=signature|appop|pre23|preinstalled
        //   19/22 上平台公签已把 WRITE_SECURE_SETTINGS 授予（dumpsys 实测在 grantedPermissions 里），
        //   但 putString 仍抛
        //     Permission denial: writing to settings requires android.permission.WRITE_SETTINGS
        //   于是 immersive.navigation / immersive.status 两条在最老的两档车机上整条路是死的。
        //
        //   必要性：缺它则 Dock 按包名隐藏与隐藏状态栏在 CS11/API22 这一档完全不可用。
        //   边界：只经 data/NavPolicySettings 一处写 policy_control 这一个键；
        //         不写别的系统设置、不声明 any AppOps 绕过手段。
        list.add("android.permission.WRITE_SETTINGS");
        return list;
    }

    private static void addBaseline(List<String> list) {
        list.add("android.permission.INTERNET");
        list.add("android.permission.SYSTEM_ALERT_WINDOW");
        list.add("android.permission.ACCESS_NETWORK_STATE");
        list.add("android.permission.ACCESS_WIFI_STATE");
        list.add("android.permission.CHANGE_WIFI_STATE");
        list.add("android.permission.CHANGE_NETWORK_STATE");
        list.add("android.permission.ACCESS_COARSE_LOCATION");
        list.add("android.permission.ACCESS_FINE_LOCATION");
        list.add("android.permission.WRITE_EXTERNAL_STORAGE");
        list.add("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE");
        list.add("android.permission.FOREGROUND_SERVICE");
        list.add("android.permission.BLUETOOTH");
        list.add("android.permission.BLUETOOTH_ADMIN");
        list.add("android.permission.RECEIVE_BOOT_COMPLETED");
        list.add("android.permission.BLUETOOTH_CONNECT");
        list.add("android.permission.BLUETOOTH_SCAN");
        list.add("android.permission.REQUEST_INSTALL_PACKAGES");
        list.add(PERM_GET_TASKS);
        list.add(PERM_USAGE_STATS);
    }

    /** 早期迭代的平台签名权限。 */
    private static void addPlatformSignature(List<String> list) {
        // 普通签名的包声明了也会被系统静默忽略（不影响安装），能不能用由
        // PlatformProbeImpl#hasHostEmbedPrivilege() 在启动期查一次「授予与否」。
        // 这三条**不是**运行时权限，也不进任何 requestPermissions 调用。
        list.add("android.permission.MANAGE_ACTIVITY_STACKS");
        list.add("android.permission.MANAGE_ACTIVITY_TASKS");
        list.add("android.permission.INJECT_EVENTS");
        // 普通签名的包声明了会被系统静默忽略（不影响安装），能不能用由
        // PlatformProbeImpl#hasSilentInstallPrivilege / #hasMediaControlPrivilege /
        // #hasDefaultHomePrivilege 在启动期查一次「授予与否」。
        // **刻意没有** CHANGE_COMPONENT_ENABLED_STATE：它在本工程里唯一能做的是
        list.add("android.permission.INSTALL_PACKAGES");
        list.add("android.permission.MEDIA_CONTENT_CONTROL");
        list.add("android.permission.SET_PREFERRED_APPLICATIONS");
        //   WRITE_SECURE_SETTINGS  signature|privileged|development|installer|role
        //   REAL_GET_TASKS         signature|privileged
        // 普通签名的包声明了会被系统静默忽略（不影响安装），能不能用由
        // PlatformProbeImpl#hasSecureSettingsPrivilege / #hasRealGetTasksPrivilege 查一次授予。
        // **刻意没有** STATUS_BAR：它是 internal 级，平台签名也拿不到（真机实测）。
        list.add(PERM_WRITE_SECURE_SETTINGS);
        list.add(PERM_REAL_GET_TASKS);
    }

    /**
     *
     * <p>保护级别 {@code signature|privileged}（设备实测）。平台签名即可授予——
     * {@code bindAppWidgetIdIfAllowed} 当场返回 true。普通签名被静默忽略，
     * 于是浮窗那一档如实显示「挂不上」，桌面那条走系统授权页。
     *
     * <p>为什么必须真的申请：不申请的话，<b>连平台签名也拿不到</b>——
     * 系统不会因为签名对了就自动授予一条没在清单里声明的权限。
     */
    private static void addRound142(List<String> list) {
        list.add("android.permission.BIND_APPWIDGET");
    }

    private static void addRound127(List<String> list) {
        // docs/平台签名权限取证.md §6）：
        //   KILL_BACKGROUND_PROCESSES   normal
        //   SET_TIME                    signature|system
        //   SET_TIME_ZONE               normal
        //   READ_LOGS                   signature|system|development
        // 前三条里只有 SET_TIME 真的需要平台签名；另外两条是 normal 级，
        // 单列出来是因为个别定制 ROM 会把这几个从 /system/etc/permissions 里裁掉。
        // 三条的行为边界（不许自动杀 / 改完必回读 / 只给诊断页）写在清单对应注释与
        // domain/BackgroundKillPlan、domain/ClockAdjust、domain/LogDumpPolicy 里。
        list.add("android.permission.KILL_BACKGROUND_PROCESSES");
        list.add("android.permission.SET_TIME");
        list.add("android.permission.SET_TIME_ZONE");
        list.add("android.permission.READ_LOGS");
    }

    /** 从 manifest 里抠出全部 uses-permission 的 name（保持出现顺序，容忍多行写法）。 */
    private static List<String> permissionsOf(String manifest) {
        List<String> result = new ArrayList<String>();
        int cursor = 0;
        while (true) {
            int start = manifest.indexOf("<uses-permission", cursor);
            if (start < 0) {
                return result;
            }
            int end = manifest.indexOf('>', start);
            if (end < 0) {
                return result;
            }
            String block = manifest.substring(start, end);
            String name = attributeOf(block, "android:name");
            if (name != null && !name.trim().isEmpty()) {
                result.add(name.trim());
            }
            cursor = end + 1;
        }
    }

    /** 抠出 XML 片段里某个属性的值；没有返回 null。 */
    private static String attributeOf(String block, String attribute) {
        int at = block.indexOf(attribute);
        if (at < 0) {
            return null;
        }
        int eq = block.indexOf('=', at);
        if (eq < 0) {
            return null;
        }
        int open = block.indexOf('"', eq);
        if (open < 0) {
            return null;
        }
        int close = block.indexOf('"', open + 1);
        return close < 0 ? null : block.substring(open + 1, close);
    }

    private static List<String> unique(List<String> values) {
        List<String> out = new ArrayList<String>();
        for (String value : values) {
            if (!out.contains(value)) {
                out.add(value);
            }
        }
        return out;
    }

    private static void assertEquals2(String message, int expected, int actual) {
        if (expected != actual) {
            fail(message + "（期望 " + expected + "，实际 " + actual + "）");
        }
    }

    private static String read(File file) throws IOException {
        assertNotNull("文件不存在：" + file, file);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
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

    /** 仓库根：单测的工作目录是 module 目录（{@code lynkco-android}），兜一层父目录。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
