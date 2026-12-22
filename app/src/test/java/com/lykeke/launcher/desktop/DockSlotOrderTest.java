package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * Dock 槽位顺序的单测。
 *
 * <p>出厂横向顺序是 360 → Home → Media → Apps，
 * 之后才接空调快控段与媒体信息段。{@link DockBarView} 只按 {@link INavBarController}
 * 渲染，因此「顺序对不对」这件事必须在 domain 层就被锁死：
 * 一旦有人改了 {@link NavBarController} 的默认顺序，Dock 的图标会整体错位，
 * 而界面上看不出来是哪一处改坏的。
 *
 * <p>纯 JVM 测试：只验证纯数据，不实例化 View（老车机 API 19 上没有 Robolectric）。
 */
public class DockSlotOrderTest {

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

    @Test
    public void factoryOrderMatchesThePrototypeSlotSequence() {
        NavBarController controller = controller();

        assertEquals("首槽是 360", INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals("次槽是 Home", INavBarController.ACTION_HOME, controller.actionAt(1));
        assertEquals("第三槽是 Media", INavBarController.ACTION_MEDIA, controller.actionAt(2));
        assertEquals("末槽是 Apps", INavBarController.ACTION_APPS, controller.actionAt(3));
    }

    /** 每个默认槽位都必须有自绘图标与文案：缺一个就会露出齿轮兜底，等于槽位是坏的。 */
    @Test
    public void everyFactorySlotRendersItsOwnGlyphAndLabel() {
        NavBarController controller = controller();
        for (int i = 0; i < controller.slotCount(); i++) {
            String token = controller.actionAt(i);
            assertNotNull("槽位 " + i + " 不应为空", token);
            assertEquals("槽位 " + i + " 的图标必须与动作一致",
                    expectedGlyph(token), DockQuickButton.glyphOf(token));
            assertEquals("槽位 " + i + " 的文案必须与图标一致",
                    expectedLabel(token), DockQuickButton.labelResOf(token));
        }
    }

    /** 四个默认槽位正好覆盖 360 / 主页 / 音乐 / 应用，一个不多一个不少。 */
    @Test
    public void factorySlotsCoverExactlyTheFourNavActions() {
        NavBarController controller = controller();
        int count = controller.slotCount();
        assertEquals(4, count);

        String[] expected = {
                INavBarController.ACTION_360, INavBarController.ACTION_HOME,
                INavBarController.ACTION_MEDIA, INavBarController.ACTION_APPS,
        };
        for (String token : expected) {
            boolean found = false;
            for (int i = 0; i < count; i++) {
                if (token.equals(controller.actionAt(i))) {
                    found = true;
                    break;
                }
            }
            assertEquals("默认槽位缺少动作 " + token, true, found);
        }
    }

    /** 重排后顺序变化，但每个动作仍然画自己的图标——图标跟动作走，不跟槽位走。 */
    @Test
    public void reorderedSlotsKeepTheirOwnGlyphs() {
        NavBarController controller = controller();
        controller.moveSlot(3, 0);

        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(0));
        assertEquals(DockQuickButton.GLYPH_APPS, DockQuickButton.glyphOf(controller.actionAt(0)));
        assertEquals(DockQuickButton.GLYPH_360, DockQuickButton.glyphOf(controller.actionAt(1)));
    }

    private static int expectedGlyph(String token) {
        if (INavBarController.ACTION_360.equals(token)) {
            return DockQuickButton.GLYPH_360;
        }
        if (INavBarController.ACTION_HOME.equals(token)) {
            return DockQuickButton.GLYPH_HOME;
        }
        if (INavBarController.ACTION_MEDIA.equals(token)) {
            return DockQuickButton.GLYPH_MEDIA;
        }
        return DockQuickButton.GLYPH_APPS;
    }

    private static int expectedLabel(String token) {
        if (INavBarController.ACTION_360.equals(token)) {
            return com.lykeke.launcher.R.string.dock_quick_360;
        }
        if (INavBarController.ACTION_HOME.equals(token)) {
            return com.lykeke.launcher.R.string.dock_quick_home;
        }
        if (INavBarController.ACTION_MEDIA.equals(token)) {
            return com.lykeke.launcher.R.string.dock_quick_media;
        }
        return com.lykeke.launcher.R.string.dock_quick_apps;
    }
}
