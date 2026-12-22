package com.lykeke.launcher.test.multiversion;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么需要静态守卫，而不只靠能力门单测</b>：能力门单测验的是「判定对不对」，
 * 但本轮真找到的两个崩溃<b>压根没问能力门</b>——它们直接调了一个高版本才有的方法，
 * 而调用点外面没有任何版本判断。单测跑在构建机的 JDK 上，那个方法永远存在，所以
 * <b>任何注入式单测都抓不到它</b>；只有真机（或 lint 的 NewApi 检查）能抓。
 * 于是把「这几处不许再出现」写成可执行的断言，下次有人手滑就立刻红。
 *
 * <p>本类守两件事：
 * <ol>
 *   <li>{@code desktop/TileStyleApplier} 不许调 {@code LinearLayout#getGravity()}
 *       （API 24）——它在桌面首帧排版路径上，minSdk 19 会 {@code NoSuchMethodError}；</li>
 *   <li>{@code ui/CardPressFeedback} 的触摸路径不许对 {@code RippleDrawable}（API 21）
 *       做 {@code instanceof}——那会在 API 19/20 上走到。
 * </ol>
 */
public class LowApiCrashGuardTest {

    private static final String TILE_STYLE =
            "app/src/main/java/com/lykeke/launcher/desktop/TileStyleApplier.java";

    private static final String PRESS_FEEDBACK =
            "app/src/main/java/com/lykeke/launcher/ui/CardPressFeedback.java";

    // ---------------- 1. TileStyleApplier：不许调 API 24 的 getGravity ----------------

    /**
     * 每次取快照都调 {@code ((LinearLayout) view).getGravity()}。
     *
     * <p>那个方法 {@code since="24"}（证据：{@code $ANDROID_HOME/platforms/android-34/data/api-versions.xml}
     * 里 {@code <method name="getGravity()I" since="24"/>}）。而本类被
     * {@code DesignerHost} 构造期的 {@code bindDesigner} 触发，即<b>桌面首帧排版</b>就会跑到；
     * 抛的是 {@code NoSuchMethodError}（{@code Error} 不是 {@code Exception}），
     * 外面那些 {@code catch (RuntimeException)} 全都接不住 → 桌面白屏重启。
     */
    @Test
    public void tileStyleApplierNeverCallsGetGravity() throws Exception {
        String code = withoutComments(read(new File(repoRoot(), TILE_STYLE)));
        assertFalse("TileStyleApplier 不许调 LinearLayout#getGravity（API 24）。"
                        + "它在桌面首帧排版路径上，minSdk 19 会 NoSuchMethodError。"
                        + "要找原 gravity 请另想办法，不要用这个方法。",
                code.contains(".getGravity("));
    }

    /** 顺带钉住：类里不许再出现「原 gravity 字段」（删了字段就没人会再想着去读它）。 */
    @Test
    public void tileStyleBaselineCarriesNoGravity() throws Exception {
        String code = withoutComments(read(new File(repoRoot(), TILE_STYLE)));
        assertFalse("Baseline 不该再存 gravity（那份值从来没有人读，却要付一次越界调用）",
                code.contains("gravity;"));
    }

    /**
     * 这一类文件（在桌面首帧路径上、且不做版本判断）里出现的高版本 API 白名单。
     *
     * <p>白名单目前为空——意思是「这一处一个越界调用都不许有」。将来真需要某个
     * 24+ 的方法时，必须同时给出能力门判据并把条目连同理由加进来，
     * 而不是直接把断言放宽。
     */
    @Test
    public void tileStyleApplierTouchesNoApi24OrAboveSymbol() throws Exception {
        String code = withoutComments(read(new File(repoRoot(), TILE_STYLE)));
        String[] forbidden = {
                "getGravity(",
                "setForeground(",
                "getForeground(",
                "setTooltipText(",
                "setImportantForAccessibility(",
                "setElevation(",
                "setTranslationZ(",
                "setClipToOutline(",
                "getColorStateList(",
                "getDrawable(",
        };
        List<String> hits = new ArrayList<String>();
        for (String symbol : forbidden) {
            if (code.contains(symbol)) {
                hits.add(symbol);
            }
        }
        assertTrue("TileStyleApplier 出现了高版本 API：" + hits
                + "。本类在桌面首帧排版路径上，minSdk 19 会崩。", hits.isEmpty());
    }

    // ---------------- 2. CardPressFeedback：触摸路径不许碰 RippleDrawable 类型 ----------------

    /**
     * {@code inner instanceof RippleDrawable}（API 21）。这两个方法在<b>每一次按下与抬起</b>
     * 都会被调用，是 API 19/20 车机上的触摸热路径。
     *
     * <p>现在改成构造期由 {@code useRipple(sdkInt)} 定好一个 {@code boolean ripple}，
     * 触摸路径上一个高版本类型都不出现。本断言钉住「{@code instanceof RippleDrawable}
     * 在触摸分支里彻底消失」。
     */
    @Test
    public void pressPathNeverTestsRippleDrawableType() throws Exception {
        String code = withoutComments(read(new File(repoRoot(), PRESS_FEEDBACK)));
        assertFalse("触摸路径不许对 RippleDrawable（API 21）做 instanceof——"
                        + "那会在 API 19/20 上的每次按下 / 抬起都走到。改用构造期算好的 boolean。",
                code.contains("instanceof RippleDrawable"));
    }

    /** 但类里仍然必须有 {@code RippleDrawable} 的构造（21+ 那一档的观感不许退化）。 */
    @Test
    public void ripplePathStillExistsOnApi21AndAbove() throws Exception {
        String code = withoutComments(read(new File(repoRoot(), PRESS_FEEDBACK)));
        assertTrue("21+ 的水波纹档不许被顺手删掉",
                code.contains("new RippleDrawable("));
        assertTrue("分档判据必须仍在 useRipple 里",
                code.contains("useRipple("));
    }

    // ---------------- 3. 门槛常量与真实 API 级别一致性（防「>= 写错成 >」） ----------------

    /**
     * 能力门里的门槛常量必须与 AOSP 的真实 API 级别逐条对上。
     *
     * <p>这条<b>不是</b>把被测逻辑抄一遍：这些数字来自
     * {@code platforms/android-34/data/api-versions.xml}（AOSP 自己的 API 级别表），
     * 是外部事实。能力门把它写成常量，本断言把它钉回去。
     */
    @Test
    public void capabilityThresholdsMatchPublishedApiLevels() {
        // 音频焦点新版：AudioFocusRequest 类 since=26
        assertTrue("音频焦点新版门槛必须是 26",
                MultiApiHarness.atSdk(25).can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN) == false
                        && MultiApiHarness.atSdk(26).can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN));
        // 通知渠道：NotificationChannel 类 since=26
        assertFalse(MultiApiHarness.atSdk(25).can(ICapabilityGate.FEATURE_NOTIF_CHANNEL));
        assertTrue(MultiApiHarness.atSdk(26).can(ICapabilityGate.FEATURE_NOTIF_CHANNEL));
        // 应用覆盖层窗口：TYPE_APPLICATION_OVERLAY 字段 since=26
        assertFalse(MultiApiHarness.atSdk(25).can(ICapabilityGate.FEATURE_PICTURE_IN_PICTURE));
        assertTrue(MultiApiHarness.atSdk(26).can(ICapabilityGate.FEATURE_PICTURE_IN_PICTURE));
        // 运行时权限：API 23
        assertFalse(MultiApiHarness.atSdk(22).can(ICapabilityGate.FEATURE_RUNTIME_PERM));
        assertTrue(MultiApiHarness.atSdk(23).can(ICapabilityGate.FEATURE_RUNTIME_PERM));
        // 媒体会话：MediaSessionManager 类 since=21
        assertFalse(MultiApiHarness.atSdk(20).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
        assertTrue(MultiApiHarness.atSdk(21).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
        // FileProvider 那一档：API 24
        assertFalse(MultiApiHarness.atSdk(23).can(ICapabilityGate.FEATURE_FILE_PROVIDER));
        assertTrue(MultiApiHarness.atSdk(24).can(ICapabilityGate.FEATURE_FILE_PROVIDER));
        // 最近任务旧手段：19~20 可用，21 起断（targetSdk>=21 只返回自己的任务）
        assertTrue(MultiApiHarness.atSdk(19).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        assertTrue(MultiApiHarness.atSdk(20).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        assertFalse("21 起 getRunningTasks 只剩自己的任务，旧手段必须关掉",
                MultiApiHarness.atSdk(21).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        // 区间能力的上沿：热点反射 19~25 可用，26 起断
        assertTrue(MultiApiHarness.atSdk(25).can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        assertFalse(MultiApiHarness.atSdk(26).can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
    }

    // ---------------- 工具 ----------------

    /**
     * 去掉注释后的源码。
     *
     * <p>守的是「代码里不许写」，不是「注释里不许提」——本轮的说明文字里到处在解释
     * 「为什么不许用 getGravity」，那是正当的文档，拿它当违规就等于惩罚写注释的人
     */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    private static String read(File file) throws IOException {
        assertTrue("文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 仓库根：单测的工作目录是 module 目录（{@code lynkco-android}），兜一层父目录。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
