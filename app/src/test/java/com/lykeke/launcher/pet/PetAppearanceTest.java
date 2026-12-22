package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * 这条是派单的原话「默认保持现有工具球（不改变老用户观感）」，写成一个断言比写在注释里牢。
 *
 * <p><b>「关掉后不创建窗口」靠什么兑现</b>：{@link PetAppearance#shouldShowPet} 是唯一判据，
 * {@code PetBubble} 在它为假时连 {@code PetView} 都不 new。所以本类把它的
 * 三条组合（外观 × 开关）逐个钉住。
 */
public class PetAppearanceTest {

    private InMemorySharedPreferences prefs;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        StorageRepository storage = new StorageRepository(prefs);
        ISettingsStore store = SettingsStores.adapt(storage);
        // 三个静态入口都读 SettingsStores.get(context)，JVM 里拿不到 Context，
        // 所以这里只验「键名契约 + 默认值语义」，组合逻辑用 shouldShowPetOf 直接验。
        assertTrue("落盘仓库必须可用", store != null);
    }

    // ---------------- 键名是契约 ----------------

    @Test
    public void storageKeysArePartOfTheContract() {
        assertEquals("外观档位的键名改不得（改了老配置就失效）",
                "float_ball_appearance", PetAppearance.KEY_APPEARANCE);
        assertEquals("桌宠开关的键名同理", "pet_enabled", PetAppearance.KEY_PET_ENABLED);
    }

    @Test
    public void theTwoAppearanceValuesAreDistinctAndStable() {
        assertEquals("工具球 = 0（默认档，值改不得）", 0, PetAppearance.APPEARANCE_BALL);
        assertEquals("小宠物 = 1", 1, PetAppearance.APPEARANCE_PET);
    }

    // ---------------- 组合判据 ----------------

    @Test
    public void petShowsOnlyWhenBothTheLookAndTheSwitchAllowIt() {
        assertTrue("宠物外观 + 开关开着 → 画",
                PetAppearance.shouldShowPetOf(PetAppearance.APPEARANCE_PET, true));
        assertFalse("宠物外观但开关关着 → 一个视图都不建",
                PetAppearance.shouldShowPetOf(PetAppearance.APPEARANCE_PET, false));
        assertFalse("工具球外观 → 不建宠物视图（哪怕开关开着）",
                PetAppearance.shouldShowPetOf(PetAppearance.APPEARANCE_BALL, true));
        assertFalse("工具球 + 关着 → 更不建",
                PetAppearance.shouldShowPetOf(PetAppearance.APPEARANCE_BALL, false));
    }

    @Test
    public void unknownAppearanceFallsBackToTheOldLook() {
        // 被外部改坏 / 未来版本写入未知值时，回落方向永远是「老观感」
        assertEquals(PetAppearance.APPEARANCE_BALL, PetAppearance.normalize(7));
        assertEquals(PetAppearance.APPEARANCE_BALL, PetAppearance.normalize(-1));
        assertEquals(PetAppearance.APPEARANCE_PET, PetAppearance.normalize(1));
        assertEquals(PetAppearance.APPEARANCE_BALL, PetAppearance.normalize(0));
    }

    @Test
    public void togglingFlipsBetweenTheTwoLooks() {
        assertEquals("工具球 → 宠物", PetAppearance.APPEARANCE_PET,
                PetAppearance.oppositeOf(PetAppearance.APPEARANCE_BALL));
        assertEquals("宠物 → 工具球", PetAppearance.APPEARANCE_BALL,
                PetAppearance.oppositeOf(PetAppearance.APPEARANCE_PET));
        assertEquals("非法值按工具球的反面处理（即宠物），与 normalize 同一口径",
                PetAppearance.APPEARANCE_PET, PetAppearance.oppositeOf(7));
    }

    @Test
    public void nullContextNeverCrashesAndNeverShowsThePet() {
        // 服务被系统回收的瞬间可能拿不到 Context：宁可少画，不许崩
        assertFalse("null Context 一律按不画处理", PetAppearance.shouldShowPet(null));
        assertEquals("null Context 读外观回落默认档", PetAppearance.APPEARANCE_BALL,
                PetAppearance.appearance(null));
        assertTrue("开关的默认值是「开」（外观默认是工具球，所以并不会一装就看见宠物）",
                PetAppearance.petEnabled(null));
        // 三个写入口在 null 下都是空操作，不能把默认值改坏
        PetAppearance.setAppearance(null, PetAppearance.APPEARANCE_PET);
        PetAppearance.setPetEnabled(null, false);
        PetAppearance.toggleAppearance(null);
        assertEquals("写入口在 null 下不改任何东西", PetAppearance.APPEARANCE_BALL,
                PetAppearance.appearance(null));
        assertTrue("开关同样不受 null 写的影响", PetAppearance.petEnabled(null));
    }

    @Test
    public void defaultAppearanceIsTheBallSoOldUsersSeeNoChange() {
        assertFalse("没有落盘记录时必须回工具球，否则老用户升级后观感变了",
                PetAppearance.shouldShowPetOf(PetAppearance.appearance(null),
                        PetAppearance.petEnabled(null)));
        assertEquals("null Context 下外观读出的就是工具球",
                PetAppearance.APPEARANCE_BALL, PetAppearance.appearance(null));
    }
}
