package com.lykeke.launcher.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 *
 * <p>守的是派单 A1 的五条设计裁决：字符集、长度、常量时间比较、前缀解析、补斜杠判定。
 * 全部在 JVM 上跑，不需要模拟器、不需要 socket。
 */
public class LanTokenGateTest {

    // ---------------- 生成：字符集与长度 ----------------

    @Test
    public void newTokenHasFixedLength() {
        Random random = new Random(20261026L);
        for (int i = 0; i < 50; i++) {
            assertEquals("口令长度恒为 " + LanTokenGate.TOKEN_LENGTH,
                    LanTokenGate.TOKEN_LENGTH, LanTokenGate.newToken(random).length());
        }
    }

    @Test
    public void newTokenOnlyUsesTheSafeAlphabet() {
        Random random = new Random(7L);
        for (int i = 0; i < 200; i++) {
            String token = LanTokenGate.newToken(random);
            for (int k = 0; k < token.length(); k++) {
                char c = token.charAt(k);
                assertTrue("字符 " + c + " 不在口令字符集里",
                        LanTokenGate.ALPHABET.indexOf(c) >= 0);
            }
        }
    }

    /**
     * 字符集里<b>不许</b>出现易混字符：0/O、1/l/I。
     *
     * <p>口令要用户肉眼从车机屏幕抄到手机上，一个 O 抄成 0 就是「怎么都不对」。
     */
    @Test
    public void alphabetExcludesLookAlikeCharacters() {
        String forbidden = "0O1lIi";
        for (int i = 0; i < forbidden.length(); i++) {
            char c = forbidden.charAt(i);
            assertFalse("易混字符 " + c + " 不许出现在口令里", LanTokenGate.ALPHABET.indexOf(c) >= 0);
        }
        assertEquals("字符集只允许小写字母 + 数字",
                LanTokenGate.ALPHABET, LanTokenGate.ALPHABET.toLowerCase());
    }

    @Test
    public void newTokenAcceptsNullRandom() {
        assertEquals("null 随机源回落到系统随机，不许抛异常",
                LanTokenGate.TOKEN_LENGTH, LanTokenGate.newToken(null).length());
    }

    /** 每次生成都不同：连生成 200 个，不该出现大量重复（同种子会假红，所以用系统随机）。 */
    @Test
    public void newTokensAreNotAllTheSame() {
        List<String> seen = new ArrayList<String>();
        for (int i = 0; i < 200; i++) {
            String token = LanTokenGate.newToken(null);
            if (!seen.contains(token)) {
                seen.add(token);
            }
        }
        assertTrue("200 次生成至少要出现 190 种不同口令（随机源正常工作的下限）",
                seen.size() >= 190);
    }

    // ---------------- 比较：正确性 ----------------

    @Test
    public void matchesAcceptsTheSameToken() {
        assertTrue(LanTokenGate.matches("abcd2345", "abcd2345"));
    }

    @Test
    public void matchesRejectsDifferentToken() {
        assertFalse(LanTokenGate.matches("abcd2345", "abcd2346"));
        assertFalse(LanTokenGate.matches("abcd2345", "abcd234"));
        assertFalse(LanTokenGate.matches("abcd2345", "abcd23456"));
        assertFalse(LanTokenGate.matches("abcd2345", "aXcd2345"));
    }

    @Test
    public void matchesRejectsNullAndEmpty() {
        assertFalse(LanTokenGate.matches(null, "abcd2345"));
        assertFalse(LanTokenGate.matches("abcd2345", null));
        assertFalse(LanTokenGate.matches("", ""));
        assertFalse(LanTokenGate.matches(LanTokenGate.EMPTY, LanTokenGate.EMPTY));
        assertFalse("空口令不许通过", LanTokenGate.matches("", "abcd2345"));
        assertFalse("空口令不许通过", LanTokenGate.matches("abcd2345", ""));
    }

    /**
     * 常量时间：比的是长度与逐字节，<b>不提前返回</b>。
     *
     * <p>真实耗时抖动在 JVM 上测不稳，所以守源码结构，并且守得足够紧：
     * ①不许出现 {@code equals(} 比较口令的写法；②比较循环体里<b>必须</b>是
     * 「把两侧字符异或后并进 diff」这一句（{@code diff |= a ^ b;}），
     * 换成 {@code a == b ? 0 : 1} 之类的写法会被这一条精确拦下——
     * 那种写法虽然也算全量遍历，但一旦有人再改成「不等就 break」就没有守卫兜底了。
     */
    @Test
    public void matchesIsWrittenAsConstantTimeLoop() throws Exception {
        String source = readSource("LanTokenGate.java");
        String code = withoutComments(source);
        assertFalse("口令比较不许用 equals 提前返回", code.contains(".equals(presented"));
        assertFalse("口令比较不许用 equalsIgnoreCase", code.contains("equalsIgnoreCase"));
        assertTrue("必须把两侧字符异或后累积进同一个 diff",
                code.contains("diff |= a ^ b;"));
        assertTrue("必须累积到同一个 diff 变量里，最后一次性判定",
                code.contains("return diff == 0"));
        assertTrue("长度差也要并进同一个 diff，不能单独提前 return",
                code.contains("diff = expected.length() ^ presented.length()"));
        assertFalse("比较循环里不许出现 break / return，那是提前返回",
                code.contains("if (a != b)") || code.contains("|| a !="));
    }

    /** 口令只许由 {@link LanTokenGate} 生成：别处不得再写一份随机逻辑。 */
    @Test
    public void tokenIsGeneratedInOnePlaceOnly() throws Exception {
        String gate = withoutComments(readSource("LanTokenGate.java"));
        assertTrue("生成逻辑只在这里", gate.contains("public static String newToken(Random random)"));

        String server = withoutComments(readSource("LanTransferServer.java"));
        assertFalse("服务器不许自己写随机口令，只许调闸门",
                server.contains("new Random().nextInt("));
        assertFalse("服务器里不许出现 Random 的字符串拼接",
                server.contains("\"abcdefghijk"));
        assertTrue("服务器必须经闸门生成", server.contains("LanTokenGate.newToken("));
    }

    // ---------------- 前缀解析 ----------------

    @Test
    public void prefixOfWrapsTheToken() {
        assertEquals("/t/abcd2345/", LanTokenGate.prefixOf("abcd2345"));
    }

    @Test
    public void prefixOfIsNullWithoutToken() {
        assertNull(LanTokenGate.prefixOf(null));
        assertNull(LanTokenGate.prefixOf(""));
    }

    @Test
    public void routeOfStripsThePrefix() {
        assertEquals("/list", LanTokenGate.routeOf("/t/abcd2345/list", "abcd2345"));
        assertEquals("/", LanTokenGate.routeOf("/t/abcd2345/", "abcd2345"));
        assertEquals("/download?name=x", LanTokenGate.routeOf("/t/abcd2345/download?name=x",
                "abcd2345"));
        assertEquals("/upload", LanTokenGate.routeOf("/t/abcd2345/upload", "abcd2345"));
    }

    @Test
    public void routeOfRejectsMissingPrefix() {
        assertNull("没前缀就是没前缀", LanTokenGate.routeOf("/list", "abcd2345"));
        assertNull(LanTokenGate.routeOf("/", "abcd2345"));
        assertNull(LanTokenGate.routeOf(null, "abcd2345"));
    }

    @Test
    public void routeOfRejectsWrongToken() {
        assertNull("错口令必须解析不出路由",
                LanTokenGate.routeOf("/t/abcd2346/list", "abcd2345"));
        assertNull("前缀不完整也不行", LanTokenGate.routeOf("/t/abcd234/list", "abcd2345"));
        assertNull("多一个字符也不行", LanTokenGate.routeOf("/t/abcd23455/list", "abcd2345"));
    }

    @Test
    public void routeOfRejectsWhenNoTokenIsConfigured() {
        assertNull("服务没有口令时任何路径都不许进",
                LanTokenGate.routeOf("/t/abcd2345/list", LanTokenGate.EMPTY));
        assertNull(LanTokenGate.routeOf("/t/abcd2345/list", null));
    }

    // ---------------- 补斜杠判定 ----------------

    @Test
    public void redirectOfCompletesTheMissingSlash() {
        assertEquals("/t/abcd2345/", LanTokenGate.redirectOf("/t/abcd2345", "abcd2345"));
    }

    @Test
    public void redirectOfIgnoresAlreadySlashedPaths() {
        assertNull("已经带斜杠的不该再跳", LanTokenGate.redirectOf("/t/abcd2345/", "abcd2345"));
        assertNull("带子路径的不该跳", LanTokenGate.redirectOf("/t/abcd2345/list", "abcd2345"));
    }

    @Test
    public void redirectOfIgnoresWrongOrMissingToken() {
        assertNull("错口令不许 302（先回 403）", LanTokenGate.redirectOf("/t/abcd2346", "abcd2345"));
        assertNull(LanTokenGate.redirectOf("/t/abcd2345", LanTokenGate.EMPTY));
        assertNull(LanTokenGate.redirectOf("/", "abcd2345"));
        assertNull(LanTokenGate.redirectOf(null, "abcd2345"));
    }

    // ---------------- 工具 ----------------

    /** 从测试类的编译位置往上找仓库根，读 {@code app/src/main/java/.../lan} 下的源码。 */
    private static String readSource(String fileName) throws Exception {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            java.io.File candidate = new java.io.File(dir,
                    "app/src/main/java/com/lykeke/launcher/lan/" + fileName);
            if (candidate.isFile()) {
                return new String(java.nio.file.Files.readAllBytes(candidate.toPath()),
                        java.nio.charset.Charset.forName("UTF-8"));
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("找不到 lan 包源码目录：" + fileName);
    }

    /** 去掉注释后的源码：守的是「代码里不许写」，注释里说明正当。 */
    private static String withoutComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)^\\s*//.*$", "");
    }

    /** 让「口令非空」这条断言有个显式锚点，避免被当作未使用 import。 */
    @Test
    public void emptyConstantIsUsableAsSentinel() {
        assertNotNull(LanTokenGate.EMPTY);
        assertEquals("", LanTokenGate.EMPTY);
    }
}
