package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么值得单测</b>：用户实报「车厢气流点了没反应」。修法里最容易再错的一段是
 * 「点哪里算点到座位」——它同时决定「点座位切空调」与「点图里别处开面板」两条语义，
 * 偏一格就会变成「我点主驾，副驾的空调被切了」。这是纯几何，可以在 JVM 里逐点钉死。
 *
 * <p>坐标口径：{@link CabinFlowHit#seatAt} 收的是视图坐标（px），按
 * {@link CabinGeometry} 的归一化数据判命中。这里用一块 1280×720 的假画布把归一化坐标乘回去。
 */
public class CabinFlowHitTest {

    /** 与真实 1280×720 车机屏同尺寸的假画布。 */
    private static final int W = 1280;
    private static final int H = 720;

    private static float xOf(int seat) {
        return CabinGeometry.seatX(seat) * W;
    }

    private static float yOf(int seat) {
        return CabinGeometry.seatY(seat) * H;
    }

    /** 座位中心必须命中它自己——四个座位逐个验，防止「都命中主驾」这类错。 */
    @Test
    public void eachSeatCenterHitsItsOwnSeat() {
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            assertEquals("座位中心应命中它自己", seat,
                    CabinFlowHit.seatAt(xOf(seat), yOf(seat), W, H));
        }
    }

    /**
     * 座位下方那行「风量 N」也算该座位的热区。
     *
     * <p>用户会直接点那个数字（它就在座位正下方）；不算进来就成了「点了数字没反应」,
     * 正是这条反馈的原始症状。
     */
    @Test
    public void fanLabelBelowSeatHitsTheSameSeat() {
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            float labelY = yOf(seat) + 0.10f * H;
            assertEquals("座位下方十个百分点仍属该座位", seat,
                    CabinFlowHit.seatAt(xOf(seat), labelY, W, H));
        }
    }

    /** 车顶 / 车底这些明显不是座位的地方必须不命中（否则「点空白开面板」永远走不到）。 */
    @Test
    public void cabinRoofAndFloorMiss() {
        assertEquals("车顶不属任何座位", -1,
                CabinFlowHit.seatAt(0.5f * W, 0.05f * H, W, H));
        assertEquals("车底不属任何座位", -1,
                CabinFlowHit.seatAt(0.5f * W, 0.98f * H, W, H));
    }

    /** 视图还没量过（宽高为 0）时一律不命中，也不崩。 */
    @Test
    public void zeroSizedViewNeverHits() {
        assertEquals(-1, CabinFlowHit.seatAt(10f, 10f, 0, 0));
        assertEquals(-1, CabinFlowHit.seatAt(10f, 10f, 100, 0));
    }

    /**
     * 相邻两座中心之间的中点<b>不会命中第三个座位</b>。
     *
     * <p>它要么落进相邻两座之一的热区，要么落在两座之间的空档里（返回 -1，
     * 那个空档归「点图里别处 → 开空调面板」）。<b>唯一不允许的结果</b>是
     * 跳到更远处的座位上去——那才是「点主驾、副驾被切了」这类错。
     */
    @Test
    public void midpointBetweenNeighboursNeverHitsAThirdSeat() {
        for (int seat = 0; seat + 1 < CabinGeometry.SEAT_COUNT; seat++) {
            float boundary = (CabinGeometry.seatX(seat) + CabinGeometry.seatX(seat + 1)) / 2f;
            int hit = CabinFlowHit.seatAt(boundary * W, yOf(seat), W, H);
            assertTrue("两座之间的中点只可能落在相邻两座之一或空档，实际 " + hit,
                    hit == -1 || hit == seat || hit == seat + 1);
        }
    }

    /**
     * 同一点在不同密度 / 尺寸下给出同一个座位——归一化坐标的整个意义。
     *
     * <p>三档车机屏宽度不同（1024 / 1280），但座位在画面里的相对位置一致，
     * 「看到哪就点到哪」因此不依赖具体分辨率。
     */
    @Test
    public void sameRelativePointResolvesTheSameSeatAcrossScreens() {
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            float nx = CabinGeometry.seatX(seat);
            float ny = CabinGeometry.seatY(seat);
            int small = CabinFlowHit.seatAt(nx * 1024, ny * 600, 1024, 600);
            int large = CabinFlowHit.seatAt(nx * 1280, ny * 720, 1280, 720);
            assertEquals("1024×600 命中" + seat, seat, small);
            assertEquals("1280×720 命中" + seat, seat, large);
        }
    }
}
