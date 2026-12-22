package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <hr>
 * <p><b>为什么要有这个用例</b>：{@link SoftGlassScheme#colorRes(int, int)} 是「角色 × 档 → 资源 id」
 * 的唯一那张表。取错档会让某个角色取到别人的颜色，而这种错误在界面上
 * 只是「某个角落颜色怪一点」，肉眼很难当场发现。
 *
 * 因此本用例从「一张表」变成「两张表」：
 * <ol>
 *   <li>19 个角色在<b>每一档</b>各自取到确定的那一个 {@code sg_*} 令牌（按令牌名比，不比资源 id）；</li>
 *   <li>19 个角色在<b>每一档内</b>两两不同——不许两个角色塌成同一个令牌；</li>
 *   <li>未知角色回落到<b>该档</b>的主文字（既有行为，不许变成 0）。</li>
 *   <li><b>两档的令牌不许相同</b>（分档角色的两支必须真的不同）——
 *       这一条是「不许留一条不分档的旁路」的可执行形式。</li>
 * </ol>
 *
 * <p><b>为什么比资源名而不是资源 id</b>：id 由 aapt 分配、会随编译顺序变，
 * 拿 id 写断言等于把断言绑在构建顺序上；资源名是稳定的语义标识。
 */
public class SoftGlassSchemeRoleTest {

    /** 全部 16 个角色（与 {@link SoftGlassScheme} 里的常量一一对应）。 */
    private static final int[] ALL_ROLES = {
            SoftGlassScheme.ROLE_PAGE_BG,
            SoftGlassScheme.ROLE_FOCUS_RING,
            SoftGlassScheme.ROLE_FOCUS_HALO,
            SoftGlassScheme.ROLE_TEXT_PRIMARY,
            SoftGlassScheme.ROLE_TEXT_SECONDARY,
            SoftGlassScheme.ROLE_TEXT_MUTED,
            SoftGlassScheme.ROLE_ACCENT,
            SoftGlassScheme.ROLE_ACCENT_SOFT,
            SoftGlassScheme.ROLE_DIVIDER,
            SoftGlassScheme.ROLE_SCRIM,
            SoftGlassScheme.ROLE_STATUS_OK,
            SoftGlassScheme.ROLE_STATUS_WARN,
            SoftGlassScheme.ROLE_STATUS_DANGER,
            SoftGlassScheme.ROLE_STATUS_OFFLINE,
            SoftGlassScheme.ROLE_CLIMATE_COLD,
            SoftGlassScheme.ROLE_CLIMATE_WARM,
    };

    /**
     * 分档角色在<b>日间档</b>该取到的那一个令牌（顺序与 {@link #ALL_ROLES} 逐项对应）。
     *
     * <p>后 6 个状态与冷暖角色<b>不分档</b>（功能色，两档同值），
     * 这里仍逐项列出——两档表长得一样才看得出「哪些角色是分档的」。
     *
     * 它们不再是「一个角色走一档」，而是四个区域各一档，归 {@code ui/GlassArea} 管。
     */
    private static final String[] EXPECTED_DAY_TOKENS = {
            "sg_page_bg_day",
            "sg_focus_ring_day",
            "sg_focus_halo_day",
            "sg_text_primary_day",
            "sg_text_secondary_day",
            "sg_text_muted_day",
            "sg_accent_day",
            "sg_accent_soft_day",
            "sg_divider_day",
            "sg_scrim_day",
            "sg_status_ok",
            "sg_status_warn",
            "sg_status_danger",
            "sg_status_offline",
            "sg_climate_cold",
            "sg_climate_warm",
    };

    /** 分档角色在<b>夜间档</b>该取到的那一个令牌。 */
    private static final String[] EXPECTED_NIGHT_TOKENS = {
            "sg_page_bg_night",
            "sg_focus_ring_night",
            "sg_focus_halo_night",
            "sg_text_primary_night",
            "sg_text_secondary_night",
            "sg_text_muted_night",
            "sg_accent_night",
            "sg_accent_soft_night",
            "sg_divider_night",
            "sg_scrim_night",
            "sg_status_ok",
            "sg_status_warn",
            "sg_status_danger",
            "sg_status_offline",
            "sg_climate_cold",
            "sg_climate_warm",
    };

    /** 分档角色的下标：前 10 个（状态与冷暖不分档）。 */
    private static final int TIERED_ROLE_COUNT = 10;

    /**
     * 逐个角色核对：19 个角色在日间档各自取到表上那一个令牌，一个不错位。
     */
    @Test
    public void everyRoleMapsToItsOwnTokenInDayTier() {
        assertEquals("角色数组与期望表长度必须一致", ALL_ROLES.length, EXPECTED_DAY_TOKENS.length);
        for (int i = 0; i < ALL_ROLES.length; i++) {
            String actual = nameOf(SoftGlassScheme.colorRes(ALL_ROLES[i], 0));
            assertEquals("日间档 角色 " + ALL_ROLES[i] + " 取到了错的令牌",
                    EXPECTED_DAY_TOKENS[i], actual);
        }
    }

    /** 逐个角色核对：19 个角色在夜间档各自取到表上那一个令牌。 */
    @Test
    public void everyRoleMapsToItsOwnTokenInNightTier() {
        assertEquals("角色数组与期望表长度必须一致", ALL_ROLES.length, EXPECTED_NIGHT_TOKENS.length);
        for (int i = 0; i < ALL_ROLES.length; i++) {
            String actual = nameOf(SoftGlassScheme.colorRes(ALL_ROLES[i], 1));
            assertEquals("夜间档 角色 " + ALL_ROLES[i] + " 取到了错的令牌",
                    EXPECTED_NIGHT_TOKENS[i], actual);
        }
    }

    /**
     * 19 个角色必须两两取到<b>不同的</b>令牌（每一档内各自验）。
     *
     * <p>为什么单独一条：上一条是「逐项点名」，这条是「不许重复」。
     * 若某个 case 被误抄成另一个角色的令牌，上一条会报；但若有人新增了角色却
     * 忘了加分支，它就会静默回落到默认值——这条能立刻抓住那种塌陷。
     */
    @Test
    public void rolesArePairwiseDistinctInBothTiers() {
        for (int tier = 0; tier <= 1; tier++) {
            for (int i = 0; i < ALL_ROLES.length; i++) {
                for (int j = i + 1; j < ALL_ROLES.length; j++) {
                    assertTrue("档 " + tier + "：角色 " + ALL_ROLES[i] + " 与 " + ALL_ROLES[j]
                                    + " 取到了同一个令牌 "
                                    + nameOf(SoftGlassScheme.colorRes(ALL_ROLES[i], tier)),
                            SoftGlassScheme.colorRes(ALL_ROLES[i], tier)
                                    != SoftGlassScheme.colorRes(ALL_ROLES[j], tier));
                }
            }
        }
    }

    /**
     * 分档角色的两支<b>必须真的不同</b>（不许留一条不分档的旁路）。
     *
     * 那就说明「切档时它不变」——界面上就会留一块上一档的底或一档错色的字。
     * 状态与冷暖色<b>是</b>不分档的（功能色），它们两档同值是对的，故不在此列。
     */
    @Test
    public void tieredRolesReallyDifferBetweenDayAndNight() {
        for (int i = 0; i < TIERED_ROLE_COUNT; i++) {
            assertTrue("分档角色 " + ALL_ROLES[i] + " 在两档取到了同一个令牌 "
                            + nameOf(SoftGlassScheme.colorRes(ALL_ROLES[i], 0))
                            + " —— 这就是一条不分档的旁路",
                    SoftGlassScheme.colorRes(ALL_ROLES[i], 0)
                            != SoftGlassScheme.colorRes(ALL_ROLES[i], 1));
        }
    }

    /**
     * 未判定（{@code MODE_UNSET} = -1）按<b>日间</b>处理。
     *
     * <p>冷启动第一帧必须是白的（派单 §2.1「不许先黑再闪白」），
     * 所以「还没判定」不能落到夜间那一支。
     */
    @Test
    public void unsetModeFallsBackToTheDayTier() {
        for (int i = 0; i < ALL_ROLES.length; i++) {
            assertEquals("未判定档 角色 " + ALL_ROLES[i] + " 没有按日间处理",
                    SoftGlassScheme.colorRes(ALL_ROLES[i], 0), SoftGlassScheme.colorRes(ALL_ROLES[i], -1));
            assertEquals("越界档 角色 " + ALL_ROLES[i] + " 没有按日间处理",
                    SoftGlassScheme.colorRes(ALL_ROLES[i], 0), SoftGlassScheme.colorRes(ALL_ROLES[i], 99));
        }
    }

    /**
     * 未知角色回落到<b>该档</b>的主文字（既有行为，不许变成 0）。
     */
    @Test
    public void unknownRoleFallsBackToThatTierPrimaryText() {
        assertEquals(R.color.sg_text_primary_day, SoftGlassScheme.colorRes(9999, 0));
        assertEquals(R.color.sg_text_primary_day, SoftGlassScheme.colorRes(-1, 0));
        assertEquals(R.color.sg_text_primary_night, SoftGlassScheme.colorRes(9999, 1));
        assertEquals(R.color.sg_text_primary_night, SoftGlassScheme.colorRes(-1, 1));
    }

    /** 角色常量必须连续（拆方法按区间分组，常量一动分组就错位）。 */
    @Test
    public void roleConstantsAreContiguous() {
        assertEquals(0, SoftGlassScheme.ROLE_PAGE_BG);
        assertEquals(15, SoftGlassScheme.ROLE_CLIMATE_WARM);
        assertEquals(ALL_ROLES.length, 16);
    }

    /** 资源 id → 资源名（靠 {@code R.color} 的字段名反射取；纯 JVM 可跑）。 */
    private static String nameOf(int colorRes) {
        for (java.lang.reflect.Field field : R.color.class.getFields()) {
            try {
                if (field.getInt(null) == colorRes) {
                    return field.getName();
                }
            } catch (IllegalAccessException e) {
                // 取不到就当没这个字段；断言会在后面报错
            }
        }
        return "unknown(" + colorRes + ")";
    }

    /**
     * 资源 id → 该令牌在 {@code colors.xml} 里的 ARGB 值。
     *
     * <p><b>为什么自己读 colors.xml</b>：JVM 单测拿不到 {@code Resources}
     * （{@code R.color.x} 只是编译期常量，值在资源表里）。
     *
     * @param colorRes 资源 id
     * @return 8 位 ARGB；找不到时抛 {@link IllegalStateException}（断言会报错）
     */
    static int argbOf(int colorRes) throws IOException {
        String name = nameOf(colorRes);
        Pattern pattern = Pattern.compile(
                "<color\\s+name=\"" + Pattern.quote(name) + "\"\\s*>(#[0-9A-Fa-f]{6,8})</color>");
        Matcher matcher = pattern.matcher(readColorsXml());
        if (!matcher.find()) {
            throw new IllegalStateException("colors.xml 里找不到令牌 " + name);
        }
        String hex = matcher.group(1);
        long value = Long.parseLong(hex.substring(1), 16);
        if (hex.length() == 6) {
            value |= 0xFF000000L;
        }
        return (int) value;
    }

    /** 读工程的 {@code res/values/colors.xml}。 */
    static String readColorsXml() throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        if (dir == null) {
            throw new IOException("找不到仓库根（settings.gradle 所在目录）");
        }
        File colors = new File(dir, "app/src/main/res/values/colors.xml");
        return new String(Files.readAllBytes(colors.toPath()), StandardCharsets.UTF_8);
    }
}
