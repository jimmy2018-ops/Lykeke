package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么用读源码的方式测</b>：{@code RadioPanel} 是 {@code LinearLayout} 子类，
 * 它的 {@code onKeyDown} / 焦点行为要真实 View 树才跑得起来，工程无 Robolectric，
 * 但本轮修掉的那个缺陷是<b>结构性</b>的——「按键拦在本页 dispatchKeyEvent 还是面板 onKeyDown」——
 * 它完全可以靠一行源码断言钉死，而且钉得比运行时测试更牢：
 * 只要有人把拦截改回页面级，测试立刻红。
 *
 * <p>守五件事：
 * <ol>
 *   <li>面板必须<b>自己</b>实现 {@code onKeyDown}（不是靠页面转发）；</li>
 *   <li>{@code MusicPageView} <b>不许</b>覆写 {@code dispatchKeyEvent}（那会吞掉焦点导航）；</li>
 *   <li>切到收音机态时要把焦点要过来（否则方向键到不了它）；</li>
 *   <li>面板必须给出<b>离开它自己的出路</b>（长按下键 / Tab）——否则「进得去、出不来」；</li>
 * </ol>
 */
public class RadioPanelKeyboardTest {

    private static final String PANEL =
            "app/src/main/java/com/lykeke/launcher/music/RadioPanel.java";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageView.java";
    private static final String SECTION =
            "app/src/main/java/com/lykeke/launcher/music/RadioSection.java";
    private static final String ACTIONS =
            "app/src/main/java/com/lykeke/launcher/music/RadioActionBar.java";
    private static final String STATIONS =
            "app/src/main/java/com/lykeke/launcher/music/RadioStationList.java";

    // ---------------- 1. 面板自己接键 ----------------

    @Test
    public void panelHandlesKeysItself() throws IOException {
        String source = read(PANEL);

        assertTrue("面板必须覆写 onKeyDown，否则方向键永远到不了它",
                source.contains("public boolean onKeyDown(int keyCode, KeyEvent event)"));
        assertTrue("面板必须在它自己持焦点时消费按键",
                source.contains("handleKey(keyCode)"));
    }

    /** 上下调频、左右切波段、确认键播暂停——四条映射都要在面板里。 */
    @Test
    public void panelMapsDpadAsSpecified() throws IOException {
        String source = read(PANEL);

        assertTrue("上下键必须调频", source.contains("KEYCODE_DPAD_UP")
                && source.contains("KEYCODE_DPAD_DOWN"));
        assertTrue("左右键必须切波段", source.contains("KEYCODE_DPAD_LEFT")
                && source.contains("KEYCODE_DPAD_RIGHT"));
        assertTrue("确认键必须能播 / 暂停", source.contains("KEYCODE_DPAD_CENTER"));
        assertTrue("面板要调 step / cycleBand / togglePlay 三个出口",
                source.contains("host.step(1)") && source.contains("host.cycleBand(")
                        && source.contains("host.togglePlay()"));
    }

    /** 不认的键必须返回 false，交给上层焦点导航。 */
    @Test
    public void panelDoesNotSwallowUnknownKeys() throws IOException {
        String source = read(PANEL);
        assertTrue("未识别的键码必须走 default 分支返回 false",
                source.contains("default:") && source.contains("return false;"));
        assertTrue("不认的键要交回父类", source.contains("super.onKeyDown(keyCode, event)"));
    }


    /**
     * 面板独占方向键，就<b>必须</b>给出离开它的办法。
     *
     * <p>否则进了收音机态，方向键全被调频吃掉，用户再也移不到操作条与来源片——
     */
    @Test
    public void panelOffersAWayOutToTheActionBar() throws IOException {
        String source = read(PANEL);

        assertTrue("长按方向下键要能把焦点交给操作条",
                source.contains("isLongPress()"));
        assertTrue("还要接 Tab（外接键盘 / 部分方控会发）",
                source.contains("KEYCODE_TAB"));
        assertTrue("出路要真的交出去，不是只返回 true",
                source.contains("handOffFocus()") && source.contains("host.focusActions()"));
    }

    /** 长按只管「离开」，短按仍然是调频——两条不能互相顶掉。 */
    @Test
    public void shortPressDownStillTunes() throws IOException {
        String source = read(PANEL);
        int escape = source.indexOf("isEscapeKey");
        assertTrue("出路判定必须单独成方法，否则容易把短按也吞掉", escape > 0);
        assertTrue("长按判定必须带 event.isLongPress()",
                source.contains("event.isLongPress()"));
        assertTrue("短按走调频", source.contains("host.step(-1)"));
    }

    // ---------------- 3. 页面不许抢先吞键 ----------------

    /**
     *
     * <p>在 {@code MusicPageView.dispatchKeyEvent} 里把方向键转给面板，会在事件到达
     * 焦点视图<b>之前</b>就吞掉：收音机态下用户按方向键再也移不到来源片，
     * 进得去、出不来。这条断言把它永久挡在源码层面。
     */
    @Test
    public void pageDoesNotInterceptKeysBeforeFocus() throws IOException {
        String source = read(PAGE);

        assertFalse("MusicPageView 不许覆写 dispatchKeyEvent——那会吞掉焦点导航，"
                        + "收音机态下用户就切不回本地 / 云盘了",
                source.contains("boolean dispatchKeyEvent("));
    }

    // ---------------- 4. 进收音机态要拿到焦点 ----------------

    @Test
    public void enteringRadioModeRequestsFocus() throws IOException {
        String section = read(SECTION);
        assertTrue("切到收音机态必须给面板要焦点，否则方向键到不了它",
                section.contains("panel.requestFocus()"));
        assertTrue("页面要真的把「进这一态」这个事实传下去",
                read(PAGE).contains("radioSection.apply("));
    }

    // ---------------- 5. 面板不许被挡在焦点链外 ----------------

    /**
     * 面板自己可聚焦、且挡住后代（三行只是展示，不该各自抢焦点）。
     *
     * <p>后代若不挡，方向键会在三行之间跳，上下调频就变成「换行」。
     */
    @Test
    public void panelIsFocusableAndBlocksDescendants() throws IOException {
        String source = read(PANEL);
        assertTrue("面板必须可聚焦", source.contains("setFocusable(true)"));
        assertTrue("面板必须能在触摸模式下拿到焦点",
                source.contains("setFocusableInTouchMode(true)"));
        assertTrue("面板必须挡住后代焦点，三行不许各自抢",
                source.contains("FOCUS_BLOCK_DESCENDANTS"));
    }

    // ---------------- 6. 操作条：六个动作各有入口 ----------------

    /**
     *
     * <p>协议接了但界面没入口等于没做——这条断言就是防「只改 session 不接 UI」。
     */
    @Test
    public void everyNewCodeHasAnActionCell() throws IOException {
        String source = read(ACTIONS);

        assertTrue("码 5 搜上一台", source.contains("current.seek(-1)"));
        assertTrue("码 5 搜下一台", source.contains("current.seek(1)"));
        assertTrue("码 6 全频段扫描", source.contains("current.scan()"));
        assertTrue("码 7 停止搜台", source.contains("current.stopSeekOrScan()"));
        assertTrue("码 9 下一存台", source.contains("current.nextStation(1)"));
        assertTrue("码 19 收藏", source.contains("current.toggleCollection()"));
    }

    /**
     * 每一格都必须可聚焦、可点、有文案——车规要求两套输入都能走完。
     *
     * {@code setFocusableInTouchMode(true)}。那是错的——格子同时是
     * {@code setClickable(true)} + {@code setOnClickListener(...)} 的可点条目，
     * 设了 touchFocus 之后手指第一下只会把触摸态焦点抢过去，
     * {@code performClick()} 被跳过（{@code View.onTouchEvent} 里
     * {@code if (!focusTaken) performClick();} 那一段），点下去没反应。
     * 方控不受影响：{@code setFocusable(true)} 就足以进焦点遍历。
     * 现在改成断言它<b>不在</b>，见 {@code TouchClickFocusGuardTest} 的主判据。
     */
    @Test
    public void everyCellIsFocusableAndLabelled() throws IOException {
        String source = read(ACTIONS);
        assertTrue("格子要可聚焦", source.contains("setFocusable(true)"));
        assertFalse("格子是可点条目，不许设 focusableInTouchMode"
                + "（设了点击会被抢掉，见早期迭代缺陷）",
                source.contains("setFocusableInTouchMode(true)"));
        assertTrue("格子要能点", source.contains("setOnClickListener"));
        assertTrue("每一格都要有自己的文案", source.contains("labelOf(action)"));
        assertTrue("格子高度要够（车规 ≥44dp）", source.contains("CELL_HEIGHT_DP = 48"));
    }

    /**
     * 动作全表与文案表不许错位：六格必须六个不同的文案资源。
     *
     * <p>两条平行数组错位的后果是「点了搜台结果在收藏」——静默且难查。
     */
    @Test
    public void everyActionHasItsOwnLabel() {
        int[] actions = RadioActionBar.actions();
        assertEquals("早期迭代接上 6 个动作（码 5/6/7/9/19 与双向搜台）", 6, actions.length);

        int[] seen = new int[actions.length];
        for (int i = 0; i < actions.length; i++) {
            int res = RadioActionBar.labelResOf(actions[i]);
            assertNotEquals("每一格必须有文案", 0, res);
            for (int j = 0; j < i; j++) {
                assertNotEquals("两格不许共用同一句文案（错位的典型症状）",
                        seen[j], res);
            }
            seen[i] = res;
        }
    }

    /** 动作码不许撞值（撞了就是一个键干两件事）。 */
    @Test
    public void actionCodesAreUnique() {
        int[] actions = RadioActionBar.actions();
        for (int i = 0; i < actions.length; i++) {
            for (int j = i + 1; j < actions.length; j++) {
                assertNotEquals("动作码不许重复", actions[i], actions[j]);
            }
        }
    }

    // ---------------- 7. 站点列表：三张表各有切换格 ----------------

    @Test
    public void stationListExposesAllThreeQueries() throws IOException {
        String source = read(STATIONS);

        // 只数切换格那张表里的三格：字符串常量也会出现在空表说明里，
        // 因此按「TAB_LABELS 那一块」精确数，不按全文数。
        int from = source.indexOf("TAB_LABELS");
        int to = source.indexOf('}', source.indexOf('{', from) + 1);
        assertTrue("切换格文案表要存在", from > 0 && to > from);
        assertEquals("三张表各一格切换", 3,
                countOf(source.substring(from, to), "R.string.music_radio_list_"));
        assertTrue("点一个台要去听它", source.contains("current.tuneTo(station)"));
        assertTrue("行要可聚焦", source.contains("setFocusable(true)"));
        assertTrue("行高要够（车规 ≥44dp）", source.contains("ROW_HEIGHT_DP = 44"));
    }

    /** 空表不许是空白：用户要看得到「为什么空」。 */
    @Test
    public void emptyListExplainsItself() throws IOException {
        String source = read(STATIONS);
        assertTrue("搜到的台为空时要说清是还没扫描",
                source.contains("music_radio_list_empty_scan"));
        assertTrue("收藏为空时要说清是怎么收藏",
                source.contains("music_radio_list_empty_collection"));
        assertTrue("台名表为空时要说清是车机没返回",
                source.contains("music_radio_list_empty_named"));
    }

    // ---------------- 8. 源片数量与文案 ----------------

    /** 三片来源：本地 / 云盘 / 收音机，一个不少。 */
    @Test
    public void sourceBarRebuildsThreeChips() throws IOException {
        String bar = read("app/src/main/java/com/lykeke/launcher/music/MusicSourceBar.java");

        assertTrue(bar.contains("R.string.music_source_local"));
        assertTrue(bar.contains("R.string.music_source_cloud"));
        assertTrue(bar.contains("R.string.music_source_radio"));
        assertTrue("收音机片必须有自己的动作出口", bar.contains("actions.useRadio()"));
    }

    /** 收音机的动作码与云盘的结果码不许撞值。 */
    @Test
    public void radioResultCodesDoNotCollideWithCloudOnes() {
        assertNotEquals(MusicPageController.CLOUD_OK, MusicSourceHost.RADIO_OK);
        assertNotEquals(MusicPageController.CLOUD_NOT_CONFIGURED,
                MusicSourceHost.RADIO_UNSUPPORTED);
        assertNotEquals(MusicPageController.CLOUD_UNAVAILABLE,
                MusicSourceHost.RADIO_UNAVAILABLE);
        assertEquals("收音机成功码是 200", 200, MusicSourceHost.RADIO_OK);
    }

    // ---------------- 工具 ----------------

    /** 子串出现次数。 */
    private static int countOf(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    /** 读工程内源码；找不到就失败（说明文件被挪走了，本守卫需要跟着改）。 */
    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("找不到源文件（本测试需在工程根目录下跑）: " + file.getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 从当前工作目录往上找含 {@code settings.gradle} 的那一层，兼容 IDE 与 CI 两种启动目录。 */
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
