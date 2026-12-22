package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.update.UpdateInfo;
import com.lykeke.launcher.update.UpdateManager;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * {@code update_notes_empty}（「发布者没有填写更新说明」）<b>永远走不到</b>。
 * 根因是缓存键把「还没画过」与「查过是空的」压成同一个空串，
 * 首帧就短路。修法有两条主线，各要一条守卫：
 * <ol>
 *   <li>形态判定必须把「还没查过」与「查过是空」分开
 *       （{@link UpdateNotesState#of(int, UpdateInfo)}，纯函数，本文前半段穷举）；</li>
 *   <li><b>页面真的调了它、且首帧一定画</b>——这一条只能读源码断言。
 *       （复用 {@code update/SigningSchemeGuardTest} 那套做法）。</li>
 * </ol>
 */
public class UpdateNotesStateTest {

    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/desktop/UpdatePageView.java";
    private static final String STRINGS = "app/src/main/res/values/strings_update.xml";

    /** 有版本描述、正文为空（发布者没写说明）。 */
    private static UpdateInfo emptyNotes() {
        return new UpdateInfo("0.2.0", "https://example.com/a.apk", "",
                "2024-05-06T00:00:00Z", 1024L);
    }

    /** 有版本描述、正文有字。 */
    private static UpdateInfo withNotes() {
        return new UpdateInfo("0.2.0", "https://example.com/a.apk", "修好了两处",
                "2024-05-06T00:00:00Z", 1024L);
    }

    // ---------------- 1. 三种形态 ----------------

    /** 还没查过：一个字都不画——页面上「点检查更新」「从未检查过」已经在说这件事。 */
    @Test
    public void beforeAnyCheckTheNotesAreaStaysSilent() {
        assertEquals("初始态不许画占位文案（会与「从未检查过」重复）",
                UpdateNotesState.PENDING, UpdateNotesState.of(UpdateManager.STATE_IDLE, null));
        assertEquals("正在检查也还没有结论",
                UpdateNotesState.PENDING,
                UpdateNotesState.of(UpdateManager.STATE_CHECKING, null));
    }

    /** 查过了、结果是「没有说明」：这是**必须**画占位文案的那一档。 */
    @Test
    public void afterAVerdictWithNoNotesThePlaceholderIsShown() {
        assertEquals("拿到了版本描述但正文为空",
                UpdateNotesState.EMPTY,
                UpdateNotesState.of(UpdateManager.STATE_UPDATE_AVAILABLE, emptyNotes()));
        assertEquals("查完已是最新（没有版本描述）",
                UpdateNotesState.EMPTY,
                UpdateNotesState.of(UpdateManager.STATE_UP_TO_DATE, null));
        assertEquals("检查失败也是结论，此时同样没有说明可显示",
                UpdateNotesState.EMPTY,
                UpdateNotesState.of(UpdateManager.STATE_ERROR, null));
        assertEquals("已下载完但清单正文为空",
                UpdateNotesState.EMPTY,
                UpdateNotesState.of(UpdateManager.STATE_READY_TO_INSTALL, emptyNotes()));
    }

    /** 有说明：按行画原文，不画占位。 */
    @Test
    public void notesTextWinsOverThePlaceholder() {
        assertEquals(UpdateNotesState.TEXT,
                UpdateNotesState.of(UpdateManager.STATE_UPDATE_AVAILABLE, withNotes()));
        assertEquals("未检查过但已有版本描述（单测注入的极端情况）也按有字处理",
                UpdateNotesState.TEXT,
                UpdateNotesState.of(UpdateManager.STATE_IDLE, withNotes()));
    }

    /**
     * <b>根因断言</b>：同一份「空正文」在两种生命周期阶段给出<b>不同</b>形态。
     *
     * <p>这一点正是原实现丢掉的信息——它只看正文，于是「没查过」与「查过是空」
     * 都是空串，空态分支被去重逻辑吃掉。
     */
    @Test
    public void pendingAndEmptyAreDistinguishableForTheSameBlankBody() {
        int before = UpdateNotesState.of(UpdateManager.STATE_IDLE, null);
        int after = UpdateNotesState.of(UpdateManager.STATE_ERROR, null);
        assertTrue("两档必须不同，否则首帧缓存键又会与空态撞在一起", before != after);
        assertEquals(UpdateNotesState.PENDING, before);
        assertEquals(UpdateNotesState.EMPTY, after);
    }

    // ---------------- 2. 页面真的用了它 ----------------

    /**
     * 页面必须经 {@link UpdateNotesState} 判形态——不许再在页面里写一套「原文等于空」
     * 的判据（那正是本轮修的代码）。
     */
    @Test
    public void thePageAsksTheStateClassifier() throws IOException {
        String page = read(PAGE);
        assertTrue("renderNotes 必须按形态分支", page.contains("UpdateNotesState.of("));
        assertTrue("占位文案仍要由 update_notes_empty 提供（不许换文案）",
                page.contains("R.string.update_notes_empty"));
    }

    /**
     * <b>首帧必须画</b>：缓存键的初值不许等于任何真实形态产出的键。
     *
     * <p>这条是缺陷原文的直接守卫：改回 {@code notesSignature = ""} 或
     * {@code notesSignature = null} 之外的「空内容键」时，本断言会红。
     */
    @Test
    public void theCacheStartsInAStateThatNoRealShapeCanProduce() throws IOException {
        String page = read(PAGE);
        int at = page.indexOf("private String notesSignature");
        assertTrue("找不到缓存字段", at > 0);
        String line = page.substring(at, page.indexOf(';', at));
        assertTrue("初值必须是「还没画过」这个专用常量，收到的： " + line,
                line.contains("RENDERED_NOTHING"));
        assertFalse("初值不许是空串——那正是本缺陷的成因",
                line.contains("= \"\""));

        int constAt = page.indexOf("private static final String RENDERED_NOTHING");
        assertTrue("找不到 RENDERED_NOTHING 常量", constAt > 0);
        String constValue = page.substring(constAt, page.indexOf(';', constAt));
        assertFalse("常量值不许是空串", constValue.contains("\"\""));
        assertFalse("常量值不许以数字开头（真实键恒带数字形态前缀）",
                constValue.matches(".*\"\\d.*"));
    }

    /** 缓存键必须含形态，不只是原文——否则「没查过」与「空」又会撞成同一个键。 */
    @Test
    public void theCacheKeyCarriesTheShapeNotJustTheText() throws IOException {
        String page = read(PAGE);
        int at = page.indexOf("private void renderNotes(");
        assertTrue("找不到 renderNotes", at > 0);
        String body = page.substring(at, Math.min(page.length(), at + 1200));
        assertTrue("键里要拼上形态", body.contains("shape + "));
        assertTrue("仍要按原文去重（免得切档时把方向键焦点冲掉）", body.contains("notes"));
    }

    /** 占位文案必须是既有的那一句，不许新写。 */
    @Test
    public void thePlaceholderTextStaysTheExistingSentence() throws IOException {
        String strings = read(STRINGS);
        assertTrue("占位文案必须仍是既有键",
                strings.contains("name=\"update_notes_empty\""));
        assertTrue("文案内容不变", strings.contains("发布者没有填写更新说明"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
