package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.designer.DesignerPalette;

import org.junit.Test;

/**
 * 角色色板在样式段里的可达性（{@link DesignerStyleSession} + {@link DesignerPaletteSession}），
 *
 * <p><b>要钉住的三件事</b>：
 * <ul>
 *   <li>配色接上之后上下键能走到第 4 项，接不上时只在三项之间环绕；</li>
 *   <li>换一档 = 前后一套，环绕不越界；</li>
 *   <li>落盘失败时<b>界面上的档不动</b>，免得出现「看着换了、重启又回去」。</li>
 * </ul>
 *
 * <p>用假的 {@link com.lykeke.launcher.designer.DesignerPaletteStore} 子类是不行的
 * （它是 final），因此直接构造纯内存会话（store 传 null）与「写不进去」的会话两种。
 * 写失败路径用 {@link FailingStore}——它是 {@code DesignerPaletteStore} 的包装，
 * 通过覆盖 {@link #saveAndVerify} 拦截。
 */
public class DesignerPaletteSessionTest {

    /** 只读会话：store 为 null，走内存副本，永远成功。 */
    private static DesignerPaletteSession memorySession() {
        return new DesignerPaletteSession(null);
    }

    // ---------------- 1. 样式段项数 ----------------

    @Test
    public void paletteItemJoinsTheStyleRingOnlyWhenBound() {
        DesignerStyleSession style = new DesignerStyleSession();
        // 没接配色：三项环绕（字号 → 垂直位置 → 内边距 → 字号）
        assertEquals(3, style.itemCountTotal());
        style.begin();
        style.stepItem(1);
        assertEquals(DesignerStyleSession.ITEM_ALIGN, style.item());
        style.stepItem(1);
        assertEquals(DesignerStyleSession.ITEM_PADDING, style.item());
        style.stepItem(1);
        assertEquals("没接配色时必须回到字号，不能停在一个按了没反应的项上",
                DesignerStyleSession.ITEM_TEXT, style.item());

        // 接上配色：四项环绕
        DesignerStyleSession bound = new DesignerStyleSession();
        bound.bindPalette(memorySession());
        assertEquals(4, bound.itemCountTotal());
        bound.begin();
        bound.stepItem(-1);
        assertEquals("从字号往上一步就是配色", DesignerStyleSession.ITEM_PALETTE, bound.item());
        bound.stepItem(1);
        assertEquals("再往下回到字号", DesignerStyleSession.ITEM_TEXT, bound.item());
    }

    @Test
    public void paletteItemReportsNameAndValueCount() {
        DesignerStyleSession style = new DesignerStyleSession();
        style.bindPalette(memorySession());
        style.begin();
        style.stepItem(-1);
        assertEquals(DesignerPaletteSession.ITEM_NAME, style.itemName());
        assertEquals(DesignerPalette.size(), style.itemCount());
        // 档名走同一份预设表
        assertEquals(DesignerPalette.roles(0).name(), style.valueName(0));
        assertEquals(DesignerPalette.roles(DesignerPalette.size() - 1).name(),
                style.valueName(DesignerPalette.size() - 1));
        // 配色项不碰磁贴样式：stepValue 必须返回 false（由覆盖层转给 palette）
        assertFalse(style.stepValue(null, 1));
    }

    // ---------------- 2. 换档 ----------------

    @Test
    public void stepWrapsAroundBothDirections() {
        DesignerPaletteSession session = memorySession();
        assertEquals(DesignerPalette.DEFAULT_INDEX, session.index());
        assertTrue(session.step(1));
        assertEquals(1, session.index());
        assertTrue(session.step(-1));
        assertEquals(DesignerPalette.DEFAULT_INDEX, session.index());
        // 从出厂档往前一步绕到最后一档
        assertTrue(session.step(-1));
        assertEquals(DesignerPalette.size() - 1, session.index());
        // 从最后一档往后一步绕回出厂档
        assertTrue(session.step(1));
        assertEquals(DesignerPalette.DEFAULT_INDEX, session.index());
        // 方向 0 不算一次操作
        assertFalse(session.step(0));
    }

    @Test
    public void successfulStepReportsSaved() {
        DesignerPaletteSession session = memorySession();
        session.step(1);
        assertEquals("换档成功要如实报「已保存」", "已保存", session.status().text());
        assertTrue(session.status().isSaved());
        assertFalse(session.status().failed());
        assertEquals(DesignerPalette.roles(session.index()).name(), session.name());
    }

    // ---------------- 3. 落盘失败不谎报 ----------------

    @Test
    public void writeFailureKeepsTheOldTrackAndReportsFailed() {
        DesignerPaletteSession session = new DesignerPaletteSession(
                new com.lykeke.launcher.designer.DesignerPaletteStore(new ReadOnlyStore()));
        int before = session.index();
        assertFalse("写盘失败时 step 必须返回 false", session.step(1));
        assertEquals("写盘失败时界面上的档不许动", before, session.index());
        assertTrue("状态条必须报失败", session.status().failed());
        assertTrue("失败要带原因", session.status().text().contains("闪存"));
    }

    /** 只读落盘口（模拟闪存只读 / 空间不足）：读走默认值，写恒失败。 */
    private static final class ReadOnlyStore
            implements com.lykeke.launcher.domain.ISettingsStore {

        @Override
        public boolean putString(String key, String value) {
            return false;
        }

        @Override
        public String getString(String key, String defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            return false;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            return false;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            return false;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean remove(String key) {
            return false;
        }

        @Override
        public boolean clear() {
            return false;
        }
    }
}
