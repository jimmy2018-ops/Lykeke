package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.ui.GlassRefraction;

import org.junit.Test;

/**
 *
 * <hr>
 * 「直接做，<b>所有车机都做，CS11 也做</b>，可以满足的」。
 * 而 CS11 是 <b>API 19</b>（本项目不可上抬的硬件下限），
 * 所以这个能力<b>必须在 19 上就为 true</b>——
 * 一旦有人「顺手」把门槛抬到 21 / 23 去「保守一点」，
 * CS11 就会静默退回渐变模拟，而界面上不会报任何错。
 *
 * <p><b>为什么它不属于版本能力段</b>：{@link #theCapabilitySitsOutsideTheVersionSegment}
 * 钉住 118 与 {@code FEATURE_VERSION_LAST} 的关系。落进版本段会被无条件当成
 * 「{@code SDK_INT >= 门槛}」，判断就变了语义（与 18 / 19 / 105 / 106 同一处置）。
 */
public class GlassRefractionCapabilityTest {

    /** 四类目标车机的系统版本（见 {@code 项目约定.md} §1）。 */
    private static final int[] TARGET_CAR_MACHINES = {19, 22, 28};

    /**
     * 四类车机<b>全开</b>：CS11（19）/ E01（22）/ E03 与 820A（28）都要为 true。
     *
     * <p>这条是用户口径的直接落点，也是本轮最容易被后人改坏的一条。
     */
    @Test
    public void everyTargetCarMachineGetsRefraction() {
        for (int sdk : TARGET_CAR_MACHINES) {
            CapabilityGate gate = CapabilityGate.forTest(sdk);
            assertTrue("API " + sdk + " 的车机必须支持真位移折射（用户要求全做，CS11 也做）",
                    gate.can(ICapabilityGate.FEATURE_GLASS_REFRACTION));
        }
    }

    /** 硬件下限之下（18 及更低）不假装支持：那里连桌面都不保证跑得起来。 */
    @Test
    public void belowTheHardwareFloorItIsHonestlyOff() {
        assertFalse(CapabilityGate.forTest(18)
                .can(ICapabilityGate.FEATURE_GLASS_REFRACTION));
    }

    /**
     * 这个能力<b>不随系统版本升档次变化</b>：从 19 到 34 一路为 true。
     *
     * <p>{@code drawBitmapMesh} 是 API 1 的方法，不存在「越高越好」的台阶。
     * 若有人把它写成 {@code sdkInt >= 23} 一类，这条会立刻红。
     */
    @Test
    public void itStaysOnAllTheWayUp() {
        for (int sdk = 19; sdk <= 34; sdk++) {
            assertTrue("API " + sdk + " 处能力意外被判为不可用",
                    CapabilityGate.forTest(sdk).can(ICapabilityGate.FEATURE_GLASS_REFRACTION));
        }
    }

    /**
     * 能力编号落在<b>版本段之外</b>，且不复用任何旧号。
     *
     * <p>落进版本段（{@code ≤ FEATURE_VERSION_LAST}）会让判定绕到
     * {@code minSdkOf} 那张登记表上；那条路是给「纯版本台阶」用的，
     * 这个能力不是那种东西。与 18 / 19 / 105 / 106 / 107 同一处置。
     */
    @Test
    public void theCapabilitySitsOutsideTheVersionSegment() {
        assertTrue("118 必须在版本段收口 " + ICapabilityGate.FEATURE_VERSION_LAST + " 之后",
                ICapabilityGate.FEATURE_GLASS_REFRACTION > ICapabilityGate.FEATURE_VERSION_LAST);
        assertEquals("编号不许被改动（它在多处按字面记着）", 118,
                ICapabilityGate.FEATURE_GLASS_REFRACTION);
        assertNotEquals("不许与可信副屏撞号", ICapabilityGate.FEATURE_TRUSTED_DISPLAY,
                ICapabilityGate.FEATURE_GLASS_REFRACTION);
    }

    /**
     * 反面文案说的是「跑不动」，<b>不是</b>「版本较低」。
     *
     * <p>这条路在 API 19 上就通，真会让它关掉的只有运行时测出这台机器扛不住。
     * 写成「本车机系统版本较低」是假话——用户按那句话去升级系统也升不出性能来。
     */
    @Test
    public void theUnavailableReasonBlamesThroughputNotTheVersion() {
        CapabilityGate gate = CapabilityGate.forTest(18);
        String reason = gate.reasonOf(ICapabilityGate.FEATURE_GLASS_REFRACTION);
        assertFalse("反面文案不许拿版本说事：" + reason, reason.contains("版本"));
        assertTrue("反面文案必须说清退到哪：" + reason,
                reason.contains("渐变") || reason.contains("跑不动"));
        assertEquals("能跑时给的必须是一句正向的话",
                "本机支持实时折射玻璃",
                CapabilityGate.forTest(19).reasonOf(ICapabilityGate.FEATURE_GLASS_REFRACTION));
    }

    /**
     * 网格与色散<b>按档调</b>，且三档的色散都取参考实现的 0.15。
     *
     * 那两台车<b>根本没有色散</b>，于是「边缘一圈彩色镶边」这个液态玻璃的
     * 标志性特征整站都没有。本轮统一到参考实现
     * （MIT {@code glasswork} 的 {@code lens.js:36}）的 <b>0.15</b>。
     *
     * <p>网格下限由 8 / 12 / 16 提到 <b>24 / 32 / 40</b>：
     * 带宽加宽到 56 px 之后，8×8 的网格一格 111 px，
     * 位移被线性插值抹平，边缘那圈弯折读出来只是一道斜坡。
     */
    @Test
    public void theTierParametersMatchTheTargetHardware() {
        assertEquals(24, GlassRefraction.gridFor(19));
        assertEquals(0.15, GlassRefraction.splitFor(19), 1e-12);
        assertEquals(32, GlassRefraction.gridFor(22));
        assertEquals(0.15, GlassRefraction.splitFor(22), 1e-12);
        assertEquals(40, GlassRefraction.gridFor(28));
        assertEquals(0.15, GlassRefraction.splitFor(28), 1e-12);
    }

    /**
     * 分档的<b>换档点只能落在 22 与 28</b>：这两个数以外任何一圈都不许改变结果。
     *
     * {@code SPLIT_API_26 = 0.10}，而本项目四类车机的系统版本只有
     * 19（CS11）/ 22（E01）/ 28（E03 / 820A）——26 与 27 一台车都命中不了。
     * 那种档位的害处不是「多写一行」，是**它看起来像是为某台车调的**，
     * 后人会照着它继续加（23 / 24 / 27 …），最后没人说得清哪个数在做主。
     *
     * <p>判据取「相邻两档是否相同」而不读源码文本：行为等于契约，
     * 谁再插一个 26 的阈值，{@code splitFor(26)} 立刻与 22 不同，这条就红。
     *
     * 19 与 22 两档的色散都是 0.0，所以把 {@code threshold 22} 改成 23 / 24 / 25
     * 不会改变任何 {@code sdkInt} 的输出，这条守卫<b>抓不到</b>（实测过：BUILD SUCCESSFUL）。
     * 这不是假绿——它是「行为判据」的固有限度：行为等价的改写本就不可观测。
     * 要钉住阈值<b>字面量</b>，得另加一条读源码文本的结构性断言；
     * 本轮按「行为等于契约」的口径，不为了钉字面量去造一条读代码形状的测试。
     * 真正会改变行为的两类错（插入 26 档、挪动 28 档）本条都能抓到。
     */
    @Test
    public void theTiersOnlySwitchAtTheThreeRealCarMachineVersions() {
        for (int sdk = 19; sdk < 34; sdk++) {
            int next = sdk + 1;
            if (next == 22 || next == 28) {
                // 这两个就是换档点本身（19→22、27→28 是允许变化的）
                continue;
            }
            assertEquals("API " + sdk + " 与 " + next + " 之间不许换档（换档点只许是 22 / 28）",
                    GlassRefraction.splitFor(sdk), GlassRefraction.splitFor(next), 1e-12);
            assertEquals("API " + sdk + " 与 " + next + " 之间网格不许换档",
                    GlassRefraction.gridFor(sdk), GlassRefraction.gridFor(next));
        }
    }

    /**
     * 三档车机 = 三套参数：19 / 22 / 28 上取到<b>三个不同的网格</b>，色散三档同值。
     *
     * <p>与 {@link #theTiersOnlySwitchAtTheThreeRealCarMachineVersions} 一对：
     * 那条钉「别处不许换档」，这条钉「这三处必须真的换档」。
     * 少任何一条都能被改坏——只钉前者的话，把三档合成一档也照样全绿。
     *
     * 所以「色散在 19 与 22 同档」这条仍在，
     * 但「色散在 22 与 28 之间必须换档」那条<b>不再成立</b>——
     * 参考实现三档的色散本来就是同一个值，
     * 本轮把这条判据改成「<b>三档的色散必须相同，且等于参考的 0.15</b>」。
     */
    @Test
    public void threeCarMachinesGetThreeDistinctTiers() {
        int grid19 = GlassRefraction.gridFor(19);
        int grid22 = GlassRefraction.gridFor(22);
        int grid28 = GlassRefraction.gridFor(28);
        assertNotEquals("CS11（19）与 E01（22）的网格必须不同", grid19, grid22);
        assertNotEquals("E01（22）与 E03/820A（28）的网格必须不同", grid22, grid28);
        assertNotEquals("CS11（19）与 E03/820A（28）的网格必须不同", grid19, grid28);

        assertEquals("三档的色散统一到参考实现的 0.15（早期迭代）",
                GlassRefraction.splitFor(19), GlassRefraction.splitFor(22), 1e-12);
        assertEquals("三档的色散统一到参考实现的 0.15（早期迭代）",
                GlassRefraction.splitFor(22), GlassRefraction.splitFor(28), 1e-12);
        assertEquals("色散必须等于参考实现的 0.15", 0.15,
                GlassRefraction.splitFor(19), 1e-12);
    }

    /**
     * 分档常量名里只许出现 19 / 22 / 28 —— 这三个就是目标车机的系统版本。
     *
     * <p>常量名是这一档的对外标签（{@code GRID_API_28} 一眼就知道是给 820A / E03 的）。
     * 名字里出现 21 / 23 / 24 / 26 / 27 就意味着又有一档「不知道给谁」，与本条同一命运。
     */
    @Test
    public void noTierConstantNamesAVersionNoCarRuns() {
        java.util.Set<Integer> allowed = new java.util.HashSet<>(java.util.Arrays.asList(19, 22, 28));
        java.util.regex.Pattern tier = java.util.regex.Pattern.compile("(GRID|SPLIT)_API_(\\d+)");
        int seen = 0;
        for (java.lang.reflect.Field field : GlassRefraction.class.getDeclaredFields()) {
            java.util.regex.Matcher m = tier.matcher(field.getName());
            if (!m.matches()) {
                continue;
            }
            seen++;
            int version = Integer.parseInt(m.group(2));
            assertTrue("常量 " + field.getName() + " 为 API " + version + " 分档，"
                            + "但本项目没有跑 API " + version + " 的车机（只有 19 / 22 / 28）",
                    allowed.contains(version));
        }
        assertEquals("GRID_ 与 SPLIT_ 两族各三档，共 6 个常量", 6, seen);
    }
}
