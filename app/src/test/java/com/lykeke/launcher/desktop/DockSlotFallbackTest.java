package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateState;

import org.junit.Test;

/**
 *
 * <p>派单点名的两条硬要求在这里锁死：
 * <ol>
 *   <li>温度槽拿不到读数时显示占位 {@code --}，不崩、不空白；</li>
 *   <li>媒体槽没在播放时显示「未在播放」一类文案，不显示空。</li>
 * </ol>
 *
 * <p>另附两条同源的降级：能力门不放行时温度槽也走占位；纯装饰图标位不可点。
 * 全部是纯函数 / 不依赖 Resources 的静态口径，JVM 直接跑。
 */
public class DockSlotFallbackTest {

    /** 温度槽的占位串，与空调组合格 {@link DockClimateCell} 同一份。 */
    private static final String PLACEHOLDER = "--";

    // ---------------- 1. 温度槽：拿不到读数就占位 ----------------

    @Test
    public void climateShowsPlaceholderWithoutState() {
        assertEquals("没快照必须显示占位，不许编 0.0°", PLACEHOLDER,
                DockClimateSlot.textOf(null, true));
    }

    @Test
    public void climateShowsPlaceholderWhenGateBlocked() {
        ClimateState state = state(24.5f);
        assertEquals("能力门不放行时哪怕有快照也不显示读数", PLACEHOLDER,
                DockClimateSlot.textOf(state, false));
    }

    /** 有快照时复用组合格的格式化：一位小数 + 度数符号。 */
    @Test
    public void climateReusesTheCombinationCellFormatting() {
        ClimateState state = state(24.5f);
        assertEquals(DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER, state),
                DockClimateSlot.textOf(state, true));
        assertEquals("24.5°", DockClimateSlot.textOf(state, true));
    }

    /** 温度槽的占位串必须与组合格一致，否则同一辆车两个位置写法不同。 */
    @Test
    public void placeholderMatchesTheCombinationCell() {
        assertEquals(DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER, null),
                DockClimateSlot.textOf(null, true));
    }

    // ---------------- 2. 媒体槽：没在播也要有话说 ----------------

    @Test
    public void mediaShowsIdleTextWithoutTrack() {
        assertEquals("未在播放", DockMediaSlot.lineOf(null, null, "未在播放"));
        assertEquals("未在播放", DockMediaSlot.lineOf("", "", "未在播放"));
        assertEquals("未在播放", DockMediaSlot.lineOf("   ", null, "未在播放"));
    }

    @Test
    public void mediaJoinsTitleAndArtistWithADot() {
        assertEquals("海阔天空 · Beyond",
                DockMediaSlot.lineOf("海阔天空", "Beyond", "未在播放"));
    }

    /** 只有歌名时不硬拼一个分隔符尾巴（那会显示成「海阔天空 · 」）。 */
    @Test
    public void mediaOmitsSeparatorWhenArtistMissing() {
        assertEquals("海阔天空", DockMediaSlot.lineOf("海阔天空", null, "未在播放"));
        assertEquals("海阔天空", DockMediaSlot.lineOf("海阔天空", "  ", "未在播放"));
    }

    /** 任何输入都不许返回空串——空块在底栏里无法与「这一格坏了」区分。 */
    @Test
    public void mediaNeverReturnsEmptyText() {
        String[] titles = {null, "", "  ", "海阔天空"};
        String[] artists = {null, "", "  ", "Beyond"};
        for (String title : titles) {
            for (String artist : artists) {
                String line = DockMediaSlot.lineOf(title, artist, "未在播放");
                assertFalse("标题=" + title + " 歌手=" + artist + " 不该是空串",
                        line == null || line.isEmpty());
            }
        }
    }

    // ---------------- 3. 图标槽：装饰态不可点 ----------------

    /**
     * 图标槽的动作语义：载荷为空 = 纯装饰（不可点），有值 = 可点。
     *
     * <p>这里用 {@code NavBarSlot.hasAction()} 判定——它是落盘载荷的唯一解释，
     * 与视图里的 {@code actionable()} 读的是同一个字段。
     */
    @Test
    public void decorativeIconHasNoAction() {
        NavBarSlot decorative = new NavBarSlot(INavBarController.SLOT_TYPE_ICON, "");
        assertFalse("空载荷的图标位是纯装饰，不可点", decorative.hasAction());
        assertTrue("但它仍是图标槽", decorative.isIcon());
        assertFalse("图标槽不是动作槽", decorative.isAction());
    }

    @Test
    public void actionableIconStillReportsItsAction() {
        NavBarSlot actionable = new NavBarSlot(INavBarController.SLOT_TYPE_ICON,
                INavBarController.ACTION_360);
        assertTrue(actionable.hasAction());
        assertEquals(INavBarController.ACTION_360, actionable.payload);
    }

    /** 动作槽恒有动作；读数型与装饰型恒无。 */
    @Test
    public void onlyActionAndIconMayCarryAnAction() {
        assertTrue(new NavBarSlot(INavBarController.SLOT_TYPE_ACTION, "home").hasAction());
        assertFalse(new NavBarSlot(INavBarController.SLOT_TYPE_MEDIA, "").hasAction());
        assertFalse(new NavBarSlot(INavBarController.SLOT_TYPE_CLIMATE, "").hasAction());
        assertFalse(new NavBarSlot(INavBarController.SLOT_TYPE_SEPARATOR, "").hasAction());
        assertFalse(new NavBarSlot(INavBarController.SLOT_TYPE_EMPTY, "").hasAction());
    }

    // ---------------- 4. 图标体系仍是一份 ----------------

    /** 动作 → 图标种类的映射不许因为抽出 {@code DockGlyphs} 而变。 */
    @Test
    public void glyphMappingIsUnchangedAfterExtraction() {
        assertEquals(DockQuickButton.GLYPH_360, DockQuickButton.glyphOf(
                INavBarController.ACTION_360));
        assertEquals(DockQuickButton.GLYPH_HOME, DockQuickButton.glyphOf(
                INavBarController.ACTION_HOME));
        assertEquals(DockQuickButton.GLYPH_MEDIA, DockQuickButton.glyphOf(
                INavBarController.ACTION_MEDIA));
        assertEquals(DockQuickButton.GLYPH_APPS, DockQuickButton.glyphOf(
                INavBarController.ACTION_APPS));
        assertEquals("未知 token 仍回落齿轮",
                DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf("nope"));
        assertEquals("空载荷也回落齿轮",
                DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf(""));
    }

    /** 工具——只造一个温度快照。 */
    private static ClimateState state(float driverTemp) {
        return new ClimateState(true, driverTemp, driverTemp, 3,
                true, false, false, true, false, false, 0, 0, 0, 0);
    }
}
