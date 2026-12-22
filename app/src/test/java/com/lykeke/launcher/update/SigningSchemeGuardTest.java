package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.Charset;

/**
 *
 * <p>守的是四件「一旦写反就静默出错、跑起来看不出」的事：
 * <ol>
 *       不该靠人记得加 {@code -Pflavor=platform}。这条同时钉住「默认档不许再退回
 *       release」，也不许再把 {@code -Pflavor=platform} 写成只有显式指定才可达；</li>
 *   <li><b>默认档缺平台材料时必须失败，不许悄悄换成我方 release 钥匙</b>：
 *       材料缺失却产出一个「装得上、没特权」的包，用户会以为特权生效了，实际没有——
 *   <li><b>缺材料不许回落 debug</b>：{@code release} 块里一旦出现
 *       {@code signingConfig signingConfigs.debug}，就会产出「看起来正常、其实白装」的废包；</li>
 *   <li><b>密钥与口令不进仓库</b>：{@code .gitignore} 必须拦住 {@code signing/}
 *       与 {@code *.p12}，且构建脚本里不许有明文口令。</li>
 * </ol>
 *
 * <p>为什么用「读文件断言」而不是跑一次 Gradle：签名配置的错法（默认挂错钥匙）
 * 不会让构建失败，只会让产物的证书不对；跑完还得再验一次证书才知道对错。
 * 静态守卫在 JVM 里几毫秒就能把这条钉死。
 */
public class SigningSchemeGuardTest {

    private static final String APP_GRADLE = "app/build.gradle";
    private static final String ROOT_GRADLE = "build.gradle";
    private static final String GITIGNORE = ".gitignore";
    private static final String GEN_SCRIPT = "仓库校验闸门";

    /** AOSP 公开测试密钥的证书 SHA-256（小写、无冒号）。 */
    private static final String AOSP_TESTKEY_SHA256 =
            "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8";

    // ---------------- 守卫 1：默认档是平台公签，且缺材料时不许悄悄换成我方钥匙 ----------------

    @Test
    public void platformFlavorIsTheDefault() {
        String gradle = read(APP_GRADLE);

        assertTrue("默认档必须是 platform（用户决定：上车要拿特权，不加 -P 也要是它）",
                gradle.contains("findProperty('flavor') ?: 'platform'"));
        assertFalse("默认档不许再退回 release",
                gradle.contains("findProperty('flavor') ?: 'release'"));
        assertTrue("平台签名要指向平台密钥库",
                gradle.contains("signing/platform/platform.p12"));
        assertTrue("release 钥匙仍要可达（无平台口令机器的退路）",
                gradle.contains("signing/release/release.p12"));
    }

    @Test
    public void missingPlatformMaterialFailsInsteadOfFallingBackToReleaseKey() {
        String gradle = read(APP_GRADLE);

        // 默认档 / system 档缺材料时必须有硬失败任务
        assertTrue("缺平台材料要有硬失败任务",
                gradle.contains("assertPlatformSigningMaterial"));
        assertTrue("硬失败任务只在平台档缺材料时注册",
                gradle.contains("if (platformFlavor && !platformSigningReady) {"));
        // 失败面必须只盖住 release 产物：debug / 单测在没有平台口令的机器上照样要能跑
        assertTrue("硬失败要挂在 preReleaseBuild，不许挂 preBuild",
                gradle.contains("it.name == 'preReleaseBuild'"));
        assertFalse("硬失败不许挂在 preBuild 上（那会把 assembleDebug / 单测一起卡死）",
                gradle.contains("tasks.named('preBuild').configure { dependsOn 'assertPlatformSigningMaterial' }"));
        // 报错要给出可执行动作，而不是一句「材料缺失」
        assertTrue("报错要写清环境变量名",
                gradle.contains("LYNKCO_PLATFORM_STORE_PASSWORD"));
        assertTrue("报错要写清 properties 文件路径",
                gradle.contains("signing/platform/keystore.properties"));
        assertTrue("报错要给出无特权退路",
                gradle.contains("-Pflavor=release"));
        // 关键：缺材料时不许改成挂我方 release 钥匙（那就是「装得上、没特权」的假绿灯）
        assertFalse("缺平台材料时不许回落我方 release 钥匙",
                gradle.contains("chosen == null ? signingConfigs.findByName('release')"));
    }

    @Test
    public void platformKeyOnlyReachableThroughThePlatformFlavor() {
        String gradle = read(APP_GRADLE);

        // platform 的两个用处都必须在 platformFlavor 判真之后
        int flavorCheck = gradle.indexOf("def platformFlavor = signingFlavor == 'platform'");
        assertTrue("必须能判出 platform 方案", flavorCheck > 0);

        int chosen = gradle.indexOf("def chosen = platformFlavor");
        assertTrue("选钥匙必须经过 platformFlavor 判定", chosen > flavorCheck);

        // 「platform 分支」与「release 分支」的三元表达式里，
        // 各侧必须挂自己那把钥匙
        String tail = gradle.substring(chosen);
        assertTrue("三元表达式的真分支要挂 platform 签名",
                tail.contains("(platformSigningReady ? signingConfigs.findByName('platform')"));
        assertTrue("三元表达式的假分支要挂我方 release 签名",
                tail.contains("(releaseSigningReady ? signingConfigs.findByName('release')"));
    }

    @Test
    public void releaseBuildTypePicksTheKeyThroughTheFlavorSwitch() {
        String gradle = read(APP_GRADLE);
        // buildTypes 里有 debug/release 两块，直接找「第一个 release {」会命中
        // signingConfigs 里的 release 配置块。先框到 buildTypes 内部再切。
        int buildTypes = gradle.indexOf("buildTypes {");
        assertTrue("找不到 buildTypes", buildTypes > 0);
        int releaseAt = gradle.indexOf("release {", buildTypes);
        assertTrue("buildTypes 里找不到 release 块", releaseAt > buildTypes);
        int end = gradle.indexOf("\n    }", releaseAt);
        assertTrue("release 块没有收尾", end > releaseAt);
        String releaseBlock = gradle.substring(releaseAt, end);

        // 改成钉住真正重要的那条：钥匙只经由 flavor 开关算出的 chosen 选择，
        // 既不许在块里硬写某一把，也不许回落 debug。
        assertTrue("release 块里必须走 chosen 这把钥匙", releaseBlock.contains("signingConfig chosen"));
        assertFalse("release 块里不许直接点名 platform.p12",
                releaseBlock.contains("platform.p12"));
        assertFalse("release 块里不许直接把某一把签名挂死",
                releaseBlock.contains("signingConfig signingConfigs.platform")
                        || releaseBlock.contains("signingConfig signingConfigs.release"));
    }

    @Test
    public void platformSigningConfigIsDocumentedAsInsecure() {
        String gradle = read(APP_GRADLE);

        assertTrue("注释里要写明 platform 是公开测试密钥",
                gradle.contains("公开的测试密钥") || gradle.contains("公开测试密钥"));
        assertTrue("注释里要写明它不提供安全保障", gradle.contains("不提供任何安全保障"));
    }

    // ---------------- 守卫 2：缺材料保持未签名，绝不回落 debug ----------------

    @Test
    public void releaseNeverFallsBackToDebugKey() {
        String gradle = read(APP_GRADLE);

        assertFalse("release 绝不许回落 debug 签名",
                gradle.contains("signingConfig signingConfigs.debug"));
        // 这条守卫跟着改成查「自动生成」，而不是查那条已删除的告警任务。
        assertTrue("release 缺密钥要有自动生成",
                gradle.contains("ensureReleaseKey"));
        assertTrue("自动生成要打印证书指纹", gradle.contains("新密钥证书 SHA-256"));
        // 查**代码**里还有没有那条告警任务。注释里提到它（说明为什么删掉）不算——
        // 所以这里比对的是去注释后的代码，而不是整份文件。
        assertFalse("绝不许再产出「保持未签名」这条路径",
                codeOnly(gradle).contains("warnReleaseUnsigned"));
    }


    /**
     * 验签任务必须挂在构建尾部。
     *
     * <p>第 129~131 轮它只写了 `dependsOn 'assembleRelease'`——方向反了，
     * 这条守卫钉住两件事：必须用 {@code finalizedBy} 挂在 assembleRelease / assembleDebug 上，
     * 且**不许再写反向依赖**（两个方向都写会成环，Gradle 直接报错）。
     */
    @Test
    public void verifyTasksAreHookedWithFinalizedBy() {
        String gradle = read(APP_GRADLE);

        assertTrue("assembleRelease 要用 finalizedBy 拉 verifyReleaseApkSignature",
                gradle.contains("it.name == 'assembleRelease'")
                        && gradle.contains("finalizedBy 'verifyReleaseApkSignature'"));
        assertTrue("assembleDebug 要用 finalizedBy 拉 verifyDebugApkSignature",
                gradle.contains("it.name == 'assembleDebug'")
                        && gradle.contains("finalizedBy 'verifyDebugApkSignature'"));
        // 反向依赖必须删干净：留着就是环。
        // 同样只看代码，且只看**验签这两个任务自己的块**——工程里别处合法的
        // `dependsOn 'assembleDebug'`（例如 collectLaunchLog 要先有包可装）不该被误伤。
        String releaseVerifyBlock = taskBlock(codeOnly(gradle), "verifyReleaseApkSignature");
        String debugVerifyBlock = taskBlock(codeOnly(gradle), "verifyDebugApkSignature");
        assertFalse("verifyReleaseApkSignature 里不许再 dependsOn assembleRelease（反向依赖会成环）",
                releaseVerifyBlock.contains("dependsOn 'assembleRelease'"));
        assertFalse("verifyDebugApkSignature 里不许再 dependsOn assembleDebug（反向依赖会成环）",
                debugVerifyBlock.contains("dependsOn 'assembleDebug'"));
    }

    /**
     * 取出一个 `tasks.register('<name>') { … }` 块的正文。
     *
     * <p>按大括号配平切，不是按下一个任务起点切——块里还会嵌 {@code doLast { }}。
     * 取不到时返回空串（断言会因此报红，不会被静默放过）。
     */
    private static String taskBlock(String source, String taskName) {
        String head = "tasks.register('" + taskName + "')";
        int start = source.indexOf(head);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        if (open < 0) {
            return "";
        }
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open, i + 1);
                }
            }
        }
        return "";
    }

    /**
     * 去掉整行 `//` 注释，留下可执行代码。
     *
     * <p>用途：本轮的守卫要断言「某段代码已经不在了」，而那些注释正是**解释它为什么
     * 不在了**的文字。直接 `contains` 整份文件会把说明文字当成实现，报假红
     */
    private static String codeOnly(String source) {
        StringBuilder sb = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            if (line.trim().startsWith("//")) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /**
     * 自动生成密钥必须在**配置期**发生。
     *
     * <p>签名配置在配置期定型；若等任务执行时再生成，`signingConfigs` 早已按
     * 「材料不全」算完，产物仍然是未签名包——那就是换了个地方的同一个 bug。
     */
    @Test
    public void releaseKeyGenerationRunsAtConfigurationTime() {
        String gradle = read(APP_GRADLE);

        int flavorResolve = gradle.indexOf("def signingFlavor =");
        int generation = gradle.indexOf("ensureReleaseKey()");
        assertTrue("找不到 signingFlavor 解析", flavorResolve > 0);
        assertTrue("必须在配置期直接调用 ensureReleaseKey()", generation > 0);
        assertTrue("自动生成要发生在 signingFlavor 解析之后（否则不知道要不要 release 档）",
                generation > flavorResolve);
        // 必须是裸调用，不是包在任务动作里（那样签名配置早已定型，产物还是未签名）
        assertFalse("生成逻辑不许塞进任务动作里（那样产物还是未签名）",
                codeOnly(gradle).contains("ensureReleaseKey()\n    }"));
        assertTrue("生成后要把口令写回变量，同一次构建立刻挂上签名",
                codeOnly(gradle).contains("releaseSigningReady = true"));
    }

    @Test
    public void missingMaterialLeavesSigningConfigUnset() {
        String gradle = read(APP_GRADLE);

        // 只有 ready 时才注册 signingConfigs；chosen 为 null 时整条 signingConfig 都不设
        assertTrue("release 签名块要由 releaseSigningReady 把关",
                gradle.contains("if (releaseSigningReady) {"));
        assertTrue("chosen 为 null 时不设 signingConfig",
                gradle.contains("if (chosen != null) {"));
    }

    // ---------------- 守卫 3：密钥与口令不进仓库 ----------------

    @Test
    public void gitignoreBlocksSigningMaterial() {
        String ignore = read(GITIGNORE);

        for (String pattern : new String[]{"signing/", "*.p12", "*.jks", "*.keystore",
                "keystore.properties", "*.pk8", "*.pem"}) {
            assertTrue(".gitignore 必须拦截 " + pattern, ignore.contains(pattern));
        }
        assertTrue("release 目录要单独拦一次", ignore.contains("signing/release/"));
    }

    @Test
    public void buildScriptHasNoHardcodedPassword() {
        String gradle = read(APP_GRADLE);

        // 口令只能从环境变量或 keystore.properties 读
        assertTrue("storePassword 必须从环境变量或 properties 取",
                gradle.contains("LYNKCO_RELEASE_STORE_PASSWORD")
                        || gradle.contains("signingPassword("));
        // 不允许出现「storePassword '字面量'」这种写法
        assertFalse("构建脚本里不许写死 release 口令",
                gradle.contains("storePassword 'LynkCo")
                        || gradle.contains("storePassword \"LynkCo"));
        assertFalse("平台密钥的口令也不许留旧默认值",
                gradle.contains("getProperty('storePassword', 'lynkco-platform')"));
    }

    @Test
    public void theAospTestKeyFingerprintIsNotHardcodedAnywhereInBuildFiles() {
        for (String path : new String[]{APP_GRADLE, ROOT_GRADLE}) {
            assertFalse(path + " 里不许出现 AOSP 测试密钥指纹",
                    read(path).toLowerCase(java.util.Locale.US).contains(AOSP_TESTKEY_SHA256));
        }
    }

    // ---------------- 生成脚本存在且能拒绝覆盖 ----------------

    @Test
    public void keyGeneratorExistsAndRefusesToOverwrite() {
        String script = read(GEN_SCRIPT);

        assertTrue("脚本要生成到 signing/release/release.p12",
                script.contains("signing/release"));
        assertTrue("已存在时必须要求 -Force 才覆盖", script.contains("-Force"));
        assertTrue("口令优先取环境变量", script.contains("LYNKCO_RELEASE_STORE_PASSWORD"));
        assertTrue("要打印证书指纹以便核对", script.contains("SHA256:"));
    }

    // ---------------- 版本号纪律 ----------------

    @Test
    public void versionCodeComesFromASingleSource() {
        String gradle = read(APP_GRADLE);

        assertTrue("versionCode 必须从 android/VERSION_CODE 读",
                gradle.contains("android/VERSION_CODE"));
        assertTrue("versionName 必须从 android/VERSION_NAME 读",
                gradle.contains("android/VERSION_NAME"));
        assertFalse("不许再把 versionCode 写成字面量",
                gradle.contains("versionCode 1\n"));
    }

    @Test
    public void declaredVersionFilesAreConsistent() throws Exception {
        String code = read("android/VERSION_CODE").trim();
        String name = read("android/VERSION_NAME").trim();

        int versionCode = Integer.parseInt(code);
        assertTrue("versionCode 必须 ≥ 1", versionCode >= 1);
        assertTrue("versionName 不能为空", !name.isEmpty());
        assertTrue("versionName 不许多行", name.indexOf('\n') < 0);
        // 项目约定 §2：语义版本三段式，发布 tag 直接用它
        assertTrue("versionName 应是 x.y.z 形式，实际：" + name,
                name.matches("\\d+\\.\\d+\\.\\d+"));
    }

    // ---------------- 工具 ----------------

    /** 读工程内文本文件（测试时 cwd 是 app/，故向上找一层兜底）。 */
    private static String read(String relativePath) {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, file.isFile());
        try {
            byte[] bytes = new byte[(int) file.length()];
            FileInputStream in = new FileInputStream(file);
            try {
                assertEquals("整份读进来", bytes.length, in.read(bytes));
            } finally {
                in.close();
            }
            return new String(bytes, Charset.forName("UTF-8"));
        } catch (Exception e) {
            throw new AssertionError("读取 " + relativePath + " 失败", e);
        }
    }
}
