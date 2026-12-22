package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * Dock 快捷按钮的「动作 token → 图标 / 文案」口径单测。
 *
 * <p>背景：{@link NavBarController#parse} 用
 * {@code split()} / {@code trim()} 还原 token，拿到的是运行期新建字符串而不是驻留常量。
 * 渲染侧一旦用 {@code ==} 比 token，四个按钮会全部落到齿轮兜底图标。
 * 本测试用<b>真实落盘串恢复</b>出的 token 来锁死 {@link DockQuickButton#glyphOf(String)}
 * 与 {@link DockQuickButton#labelResOf(String)} 的判定口径。
 *
 * <p>纯 JVM 测试：只验证纯函数映射，不实例化 View（老车机 API 19 上没有 Robolectric）。
 */
public class DockQuickButtonTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private NavBarController controller() {
        return new NavBarController(SettingsStores.adapt(storage), CapabilityGate.forTest(19));
    }

    /** 模拟 split 产出的非驻留 token：内容相等但引用不同。 */
    private static String runtimeToken(String constant) {
        return new StringBuilder(constant).toString();
    }

    // ---------------- 1. 默认四槽逐个画对图标 ----------------

    @Test
    public void defaultSlotsMapToTheirOwnGlyphs() {
        NavBarController controller = controller();

        assertEquals(DockQuickButton.GLYPH_360, DockQuickButton.glyphOf(controller.actionAt(0)));
        assertEquals(DockQuickButton.GLYPH_HOME, DockQuickButton.glyphOf(controller.actionAt(1)));
        assertEquals(DockQuickButton.GLYPH_MEDIA, DockQuickButton.glyphOf(controller.actionAt(2)));
        assertEquals(DockQuickButton.GLYPH_APPS, DockQuickButton.glyphOf(controller.actionAt(3)));
    }

    @Test
    public void defaultSlotsGetDistinctGlyphsAndLabels() {
        NavBarController controller = controller();
        int count = controller.slotCount();
        for (int i = 0; i < count; i++) {
            int glyph = DockQuickButton.glyphOf(controller.actionAt(i));
            int label = DockQuickButton.labelResOf(controller.actionAt(i));
            for (int j = 0; j < i; j++) {
                assertFalse("按钮图标不得重复",
                        glyph == DockQuickButton.glyphOf(controller.actionAt(j)));
                assertFalse("按钮文案不得重复",
                        label == DockQuickButton.labelResOf(controller.actionAt(j)));
            }
        }
    }

    /** 每个图标与文案 id 都必须互不相同，否则按钮之间会「顶替」。 */
    @Test
    public void everyGlyphConstantIsDistinct() {
        int[] glyphs = {
                DockQuickButton.GLYPH_360, DockQuickButton.GLYPH_HOME,
                DockQuickButton.GLYPH_MEDIA, DockQuickButton.GLYPH_APPS,
                DockQuickButton.GLYPH_RECENT, DockQuickButton.GLYPH_VOLUME,
                DockQuickButton.GLYPH_SETTINGS,
        };
        for (int i = 0; i < glyphs.length; i++) {
            for (int j = i + 1; j < glyphs.length; j++) {
                assertNotSame("图标常量必须互不相同", glyphs[i], glyphs[j]);
            }
        }
    }

    @Test
    public void labelResourcesAreAllDeclared() {
        String[] tokens = {
                INavBarController.ACTION_360, INavBarController.ACTION_HOME,
                INavBarController.ACTION_MEDIA, INavBarController.ACTION_APPS,
                INavBarController.ACTION_RECENT, INavBarController.ACTION_VOLUME,
                INavBarController.ACTION_SETTINGS,
        };
        for (String token : tokens) {
            assertTrue("动作必须有文案资源: " + token, DockQuickButton.labelResOf(token) != 0);
        }
    }

    // ---------------- 2. 落盘恢复的 token 不是驻留字符串 ----------------

    @Test
    public void restoredTokensAreNotInternedButStillMapCorrectly() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                " camera360 , home , media , apps ").commit();
        NavBarController restored = controller();

        String camera = restored.actionAt(0);
        assertEquals(INavBarController.ACTION_360, camera);
        assertNotSame("落盘还原的 token 不应依赖驻留引用", INavBarController.ACTION_360, camera);
        assertEquals(DockQuickButton.GLYPH_360, DockQuickButton.glyphOf(camera));
    }

    @Test
    public void runtimeTokensDoNotCollapseIntoSettings() {
        assertEquals(DockQuickButton.GLYPH_360,
                DockQuickButton.glyphOf(runtimeToken(INavBarController.ACTION_360)));
        assertEquals(DockQuickButton.GLYPH_MEDIA,
                DockQuickButton.glyphOf(runtimeToken(INavBarController.ACTION_MEDIA)));
        assertEquals(DockQuickButton.GLYPH_APPS,
                DockQuickButton.glyphOf(runtimeToken(INavBarController.ACTION_APPS)));
    }

    @Test
    public void reorderedTokensFollowTheirActionNotTheirSlot() {
        NavBarController controller = controller();
        controller.moveSlot(0, 3);

        assertEquals(INavBarController.ACTION_360, controller.actionAt(3));
        assertEquals(DockQuickButton.GLYPH_360, DockQuickButton.glyphOf(controller.actionAt(3)));
        assertEquals(DockQuickButton.GLYPH_HOME, DockQuickButton.glyphOf(controller.actionAt(0)));
    }

    // ---------------- 3. 旧 token 兼容与兜底 ----------------

    @Test
    public void legacyTokensKeepTheirOwnGlyphs() {
        assertEquals(DockQuickButton.GLYPH_RECENT,
                DockQuickButton.glyphOf(INavBarController.ACTION_RECENT));
        assertEquals(DockQuickButton.GLYPH_VOLUME,
                DockQuickButton.glyphOf(INavBarController.ACTION_VOLUME));
        assertEquals(DockQuickButton.GLYPH_SETTINGS,
                DockQuickButton.glyphOf(INavBarController.ACTION_SETTINGS));
    }

    @Test
    public void unknownTokensFallBackToGear() {
        assertEquals(DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf(null));
        assertEquals(DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf(""));
        assertEquals(DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf("nope"));
        assertEquals(DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf("HOME"));
        assertEquals(DockQuickButton.GLYPH_SETTINGS, DockQuickButton.glyphOf(" home"));
    }

    /** 文案与图标必须由同一处判定驱动，不允许各写一份 token 比较链。 */
    @Test
    public void labelAndGlyphAlwaysAgree() {
        String[] tokens = {
                INavBarController.ACTION_360, INavBarController.ACTION_HOME,
                INavBarController.ACTION_MEDIA, INavBarController.ACTION_APPS,
                INavBarController.ACTION_RECENT, INavBarController.ACTION_VOLUME,
                INavBarController.ACTION_SETTINGS, "nope", null,
        };
        for (String token : tokens) {
            int expected = expectedLabelRes(DockQuickButton.glyphOf(token));
            assertEquals("文案必须跟着图标走: " + token, expected,
                    DockQuickButton.labelResOf(token));
        }
    }

    private static int expectedLabelRes(int glyph) {
        switch (glyph) {
            case DockQuickButton.GLYPH_360:
                return R.string.dock_quick_360;
            case DockQuickButton.GLYPH_HOME:
                return R.string.dock_quick_home;
            case DockQuickButton.GLYPH_MEDIA:
                return R.string.dock_quick_media;
            case DockQuickButton.GLYPH_APPS:
                return R.string.dock_quick_apps;
            case DockQuickButton.GLYPH_RECENT:
                return R.string.dock_quick_recent;
            case DockQuickButton.GLYPH_VOLUME:
                return R.string.dock_quick_volume;
            default:
                return R.string.dock_quick_settings;
        }
    }
}
