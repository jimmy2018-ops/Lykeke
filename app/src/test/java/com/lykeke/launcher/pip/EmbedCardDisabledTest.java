package com.lykeke.launcher.pip;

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
 * 扫描发现<b>全工程没有任何一处调它</b>——注释自称给单测用，单测却一次都没调过，
 * 属于「注释撒谎」。判定表对它的处置是<b>补测试而不是删</b>：置灰态是本卡片唯一的
 * 对外状态出口，删掉之后「现在是不是置灰」这件事就没有可断言的入口了。
 *
 * <p><b>测的是什么</b>：置灰与否只由整块 alpha 决定（{@link EmbedCardView#DISABLED_ALPHA}
 * 压下去 = 置灰）。这里压两件事：
 * <ol>
 *   <li>判据本身：1f 及以上算正常，低于 1f 算置灰，卡片自己的 {@code DISABLED_ALPHA}
 *       必须落在置灰那一档；</li>
 *   <li>判据与视图状态一致：生产代码里 {@code isDisabled()} 必须读 {@code getAlpha()}，
 *       而不是另记一个布尔字段——两份状态迟早说成两件事。</li>
 * </ol>
 *
 * <p><b>为什么不 new 一个 EmbedCardView 直接点它</b>：本工程没有 Robolectric，
 * 单测跑在 android.jar 桩上，{@code View} 构造即取 {@code getResources()} 拿到 null，
 * 之后 {@code getDisplayMetrics()} 空指针——建不出视图，也点不出点击事件。
 * 所以走与 {@code ui/VinylCoverView#shouldSpin}、{@code pip/RoundClipGeometry} 相同的口径：
 * 把判定抽成纯函数在 JVM 上压，视图侧那条接缝用源码断言钉住。
 */
public class EmbedCardDisabledTest {

    private static final String VIEW = "app/src/main/java/com/lykeke/launcher/pip/EmbedCardView.java";

    // ---------------- 一、判据 ----------------

    /** 不透明就是正常态：宿主没置灰时不许报 true。 */
    @Test
    public void fullyOpaqueIsNotDisabled() {
        assertFalse("alpha=1f 是正常态", EmbedCardView.isDisabled(1f));
    }

    /** 只要压暗就算置灰：置灰态就是「整块被压到不透明以下」。 */
    @Test
    public void anythingBelowOpaqueIsDisabled() {
        assertTrue("alpha=0.99f 已经压暗了", EmbedCardView.isDisabled(0.99f));
        assertTrue("完全透明的极端值同样是置灰", EmbedCardView.isDisabled(0f));
    }

    /**
     * 本卡片自己的置灰档必须落进置灰那一档。
     *
     * <p>这条把 {@code DISABLED_ALPHA} 与判据锁在一起：谁把常量改成 1f（等于不置灰），
     * 卡片就再也画不出灰态，这条会立刻红。
     */
    @Test
    public void cardDisabledAlphaIsRecognisedAsDisabled() {
        assertEquals("与 FeatureAccess.DISABLED_ALPHA 同值同口径", 0.4f,
                EmbedCardView.DISABLED_ALPHA, 1e-6f);
        assertTrue("置灰档必须被 isDisabled 认出来",
                EmbedCardView.isDisabled(EmbedCardView.DISABLED_ALPHA));
    }

    // ---------------- 二、与视图状态一致 ----------------

    /**
     * 生产代码里 {@code isDisabled()} 必须读视图自己的 alpha。
     *
     * <p>若哪天有人把它改成读一个私有布尔字段，上面三条判据就与真实卡片脱钩了——
     * 绿着却没用。这条守住那条接缝。
     */
    @Test
    public void isDisabledReadsTheViewAlpha() throws IOException {
        String source = withoutComments(read(VIEW));
        assertTrue("isDisabled() 必须由 getAlpha() 判定",
                source.contains("return isDisabled(getAlpha());"));
        assertFalse("不许另记一个布尔字段来代替真实 alpha",
                source.contains("private boolean disabled"));
    }

    /** 置灰时仍然可点：点下去要给一句人话理由，不许做灰色死格子。 */
    @Test
    public void disabledCardStaysClickable() throws IOException {
        String source = withoutComments(read(VIEW));
        assertTrue("置灰只压 alpha，不摘点击",
                source.contains("setClickable(true);"));
        assertFalse("置灰态不许把卡片摘出焦点", source.contains("setEnabled(false)"));
    }

    // ---------------- 读文件 ----------------

    /** 去掉注释再判：注释里谈到的历史实现不是代码。 */
    private static String withoutComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    /** 单测工作目录是模块目录（{@code lynkco-android}），兜一层父目录。 */
    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        return new File("..", relativePath);
    }
}
