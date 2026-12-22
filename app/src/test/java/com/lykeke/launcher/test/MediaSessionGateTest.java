package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 *
 * <p>锁住三件事：
 * <ol>
 *   <li>API 19（CS11 安卓车机，本项目硬件下限）判 false —— Dock 进度条走静态占位；</li>
 *   <li>API 21+ 判 true —— 真进度可用；</li>
 *   <li>它是版本能力段的一员，<b>写进登记表</b>而不是散落在 {@code can()} 的 if 里：
 *       文案、门槛、编号三者必须对齐（错位会导致「能力说可用但界面上写着不可用」）。</li>
 * </ol>
 */
public class MediaSessionGateTest {

    @Test
    public void api19HasNoMediaSession() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        assertFalse("API 19 没有 android.media.session，进度条必须走占位",
                gate.can(ICapabilityGate.FEATURE_MEDIA_SESSION));
    }

    @Test
    public void api20StillHasNoMediaSession() {
        assertFalse(CapabilityGate.forTest(20).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
    }

    @Test
    public void api21UnlocksMediaSession() {
        assertTrue("媒体会话 API 从 21 开始",
                CapabilityGate.forTest(21).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
    }

    @Test
    public void higherVersionsKeepTheCapability() {
        assertTrue(CapabilityGate.forTest(23).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
        assertTrue(CapabilityGate.forTest(26).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
        assertTrue(CapabilityGate.forTest(34).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
    }

    /** 新能力必须在版本能力段里：编号不能越过 {@code FEATURE_VERSION_LAST}。 */
    @Test
    public void newAbilityBelongsToTheVersionSegment() {
        assertTrue("媒体会话是版本能力，不是平台特有能力",
                ICapabilityGate.FEATURE_MEDIA_SESSION <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertTrue("版本段的末尾必须至少覆盖到它",
                ICapabilityGate.FEATURE_VERSION_LAST >= 14);
    }

    /** 编号不许与既有能力撞车（撞了会让两个功能共用一个判定）。 */
    @Test
    public void abilityNumberIsUnique() {
        int[] others = {
                ICapabilityGate.FEATURE_BASE, ICapabilityGate.FEATURE_BLE_SCAN_MODERN,
                ICapabilityGate.FEATURE_RUNTIME_PERM, ICapabilityGate.FEATURE_NOTIF_CHANNEL,
                ICapabilityGate.FEATURE_APP_WIDGET, ICapabilityGate.FEATURE_ADAPTIVE_ICON,
                ICapabilityGate.FEATURE_HUD_BLE, ICapabilityGate.FEATURE_FOREGROUND_SERVICE,
                ICapabilityGate.FEATURE_PICTURE_IN_PICTURE, ICapabilityGate.FEATURE_HOTSPOT_TETHER,
                ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM, ICapabilityGate.FEATURE_FILE_PROVIDER,
                ICapabilityGate.FEATURE_BLUR_SCRIPT,
        };
        for (int other : others) {
            assertNotEquals("编号撞车: " + other,
                    other, ICapabilityGate.FEATURE_MEDIA_SESSION);
        }
    }

    /** 缺失文案必须说人话：不出现 API / SDK 字样，且与其他能力的文案不重复。 */
    @Test
    public void reasonTextIsHumanReadable() {
        String reason = CapabilityGate.forTest(19).reasonOf(ICapabilityGate.FEATURE_MEDIA_SESSION);
        assertFalse("文案不许出现 API 字样", reason.contains("API"));
        assertFalse("文案不许出现 SDK 字样", reason.contains("SDK"));
        assertFalse("文案不能是空的", reason.trim().isEmpty());
        assertNotEquals("不能退化成通用兜底文案",
                CapabilityGate.forTest(19).reasonOf(9999), reason);
    }

    /**
     * API 21+ 时判定为可用，文案不能再声称这条路不通。
     *
     * <p>注意：本条的缺失文案里<b>本来就带「不可用」三个字</b>（「进度条按占位显示」那段），
     * 而能力具备时 {@code reasonOf} 会走通用兜底，因此这里不能拿「不可用」当否定词——
     * 判的是「可用的那条文案不许正是缺失的那一条」。
     */
    @Test
    public void availableReasonIsNotTheMissingMessage() {
        CapabilityGate missing = CapabilityGate.forTest(19);
        CapabilityGate present = CapabilityGate.forTest(24);
        assertNotEquals("可用与不可用必须给出不同的说明",
                missing.reasonOf(ICapabilityGate.FEATURE_MEDIA_SESSION),
                present.reasonOf(ICapabilityGate.FEATURE_MEDIA_SESSION));
        assertFalse("可用时不许再说「版本较低」",
                present.reasonOf(ICapabilityGate.FEATURE_MEDIA_SESSION).contains("版本较低"));
    }

    /** 与既有「高版本反而不可用」的热点能力不冲突：两者互不影响。 */
    @Test
    public void hotspotTetherStandIsUnaffected() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        assertTrue("API 19 热点反射仍可用", gate.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        assertFalse("API 19 媒体会话不可用", gate.can(ICapabilityGate.FEATURE_MEDIA_SESSION));

        CapabilityGate modern = CapabilityGate.forTest(26);
        assertFalse("API 26 热点反射不可用", modern.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        assertTrue("API 26 媒体会话可用", modern.can(ICapabilityGate.FEATURE_MEDIA_SESSION));
        assertEquals("两个能力各自独立", 26, modern.sdkInt());
    }
}
