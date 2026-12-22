package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么值得单独测</b>：这个工程没有 Robolectric，{@code setText} 在开发机上跑不动；
 * 而这三行最容易出的错就是拼装上的——把「✓ 可用」贴到不可用的那一档、
 * 原因漏拼、原因拼到可用那一档去。抽成纯函数（{@link PlatformPrivilegeText}）
 * 之后这些都能直接断言。
 *
 * <p><b>格式与「主机内嵌」那一行的口径一致</b>：{@code 功能名：✓ 可用} /
 * {@code 功能名：✗ 没有平台签名授权 —— 原因}。
 */
public class PlatformPrivilegeTextTest {

    private static final String NAME = "静默安装";
    private static final String OK = "✓ 可用";
    private static final String NO = "✗ 没有平台签名授权";
    private static final String REASON = "本应用没有平台签名授权，安装时会弹出系统安装器";

    // ---------------- 1. 可用 ----------------

    /** 可用：功能名 + 冒号 + ✓ 标签，<b>不带原因</b>（可用时说「为什么不能」是自相矛盾）。 */
    @Test
    public void availableLineHasNameAndOkLabelOnly() {
        String line = PlatformPrivilegeText.of(NAME, OK, NO, true, REASON);
        assertEquals("静默安装：✓ 可用", line);
        assertFalse("可用时不许拼原因那一段", line.contains(REASON));
        assertFalse("可用时不许出现 ✗", line.contains("✗"));
    }

    /** 可用时即便调用方传了原因也不拼——防御「上层忘了判」那种传法。 */
    @Test
    public void reasonIsIgnoredWhenAvailableEvenIfPassed() {
        assertFalse(PlatformPrivilegeText.of(NAME, OK, NO, true, "随便一句原因")
                .contains("随便一句原因"));
    }

    // ---------------- 2. 不可用 ----------------

    /** 不可用：功能名 + ✗ 标签 + 「 —— 」+ 原因。 */
    @Test
    public void unavailableLineCarriesTheReasonAfterADash() {
        String line = PlatformPrivilegeText.of(NAME, OK, NO, false, REASON);
        assertEquals("静默安装：✗ 没有平台签名授权 —— " + REASON, line);
        assertTrue("必须带原因", line.contains(REASON));
        assertTrue("原因前要有分隔破折号", line.contains(" —— "));
        assertFalse("不可用时不许出现 ✓", line.contains("✓"));
    }

    /** 原因是空白（null / 空串 / 全空格）时不拼那一段，也不留一个孤零零的破折号。 */
    @Test
    public void blankReasonLeavesNoDanglingDash() {
        for (String blank : new String[]{null, "", "   "}) {
            String line = PlatformPrivilegeText.of(NAME, OK, NO, false, blank);
            assertEquals("静默安装：✗ 没有平台签名授权", line);
            assertFalse("不许留悬空破折号：" + line, line.contains("——"));
        }
    }

    /** 原因两端空白被 trim：能力门给的句子偶尔带缩进时，界面不该跟着歪。 */
    @Test
    public void reasonIsTrimmed() {
        assertEquals("静默安装：✗ 没有平台签名授权 —— 原因",
                PlatformPrivilegeText.of(NAME, OK, NO, false, "  原因  "));
    }

    // ---------------- 3. 三种功能名 ----------------

    /** 三行各用各的名字，拼出来的前缀可区分（否则界面上三行长得一样）。 */
    @Test
    public void eachFeatureGetsItsOwnNamePrefix() {
        String silent = PlatformPrivilegeText.of("静默安装", OK, NO, true, "");
        String media = PlatformPrivilegeText.of("媒体直读", OK, NO, true, "");
        String home = PlatformPrivilegeText.of("默认桌面", OK, NO, true, "");

        assertEquals("静默安装：✓ 可用", silent);
        assertEquals("媒体直读：✓ 可用", media);
        assertEquals("默认桌面：✓ 可用", home);
        assertFalse(silent.equals(media));
        assertFalse(media.equals(home));
    }

    // ---------------- 4. 汇总 ----------------

    /** 三条全不可用（模拟器/普通签名车机）时汇总为 false。 */
    @Test
    public void noPrivilegeAtAllIsNotAnyAvailable() {
        assertFalse(PlatformPrivilegeText.anyAvailable(false, false, false));
    }

    /** 任意一条可用即为 true。 */
    @Test
    public void anySinglePrivilegeCounts() {
        assertTrue(PlatformPrivilegeText.anyAvailable(true, false, false));
        assertTrue(PlatformPrivilegeText.anyAvailable(false, true, false));
        assertTrue(PlatformPrivilegeText.anyAvailable(false, false, true));
        assertTrue(PlatformPrivilegeText.anyAvailable(true, true, true));
    }

    // ---------------- 5. 健壮性 ----------------

    /** 名字或标签传 null 不许 NPE（拼字符串的地方不该成为新的崩溃点）。 */
    @Test
    public void nullLabelsNeverThrow() {
        String line = PlatformPrivilegeText.of(null, null, null, true, null);
        assertEquals("：", line);
    }
}
