package com.lykeke.launcher.dashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Method;

/**
 *
 * <p>钉住四件事：
 * <ul>
 *   <li><b>契约是新的、不塞进 {@link IDashboardCast}</b>：旧契约仍是 8 个方法
 *       （派单「不许推翻既有方法」），多媒体契约 4 个；</li>
 *   <li><b>封面传输量的口径是字节数</b>：{@link MediaCastInfo#coverBytes} 必须等于
 *       {@code cover.length}，不是估算；</li>
 *   <li><b>预算的边界</b>：{@link MediaCoverBudget} 的缩边与准入逐档都对得上，
 *       超预算一律 0 / null（跳过封面），不截断、不放行；</li>
 *   <li><b>null 语义</b>：歌名歌手归一为空串，未知数值是 -1 而非 0。</li>
 * </ul>
 */
public class DashboardMediaContractTest {

    private static final int LEGACY_CONTRACT_METHODS = 8;

    /** 新契约的方法数：isSupported / push / clear / coverByteLimit。 */
    private static final int MEDIA_CONTRACT_METHODS = 4;

    @Test
    public void legacyDashboardCastIsUntouched() {
        assertEquals("IDashboardCast 的既有方法一个都不许少、也不许多",
                LEGACY_CONTRACT_METHODS, IDashboardCast.class.getDeclaredMethods().length);
    }

    @Test
    public void mediaContractHasExactlyFourMethods() {
        assertEquals(MEDIA_CONTRACT_METHODS, IDashboardMediaCast.class.getDeclaredMethods().length);
    }

    @Test
    public void mediaContractOnlyPushAndClearAreVoid() throws Exception {
        assertEquals(boolean.class,
                IDashboardMediaCast.class.getMethod("isSupported").getReturnType());
        assertEquals(int.class,
                IDashboardMediaCast.class.getMethod("coverByteLimit").getReturnType());
        assertEquals(void.class,
                IDashboardMediaCast.class.getMethod("push", MediaCastInfo.class).getReturnType());
        assertEquals(void.class,
                IDashboardMediaCast.class.getMethod("clear").getReturnType());
    }

    /** 媒体契约不许长出「导航方法」：两条线不能混（派单边界）。 */
    @Test
    public void mediaContractCarriesNoNavigationMethods() {
        for (Method method : IDashboardMediaCast.class.getDeclaredMethods()) {
            String name = method.getName().toLowerCase(java.util.Locale.US);
            assertFalse("多媒体卡契约不该有导航相关方法: " + name,
                    name.contains("navi") || name.contains("lane") || name.contains("presentation"));
        }
    }

    // ---------------- 值对象 ----------------

    @Test
    public void coverBytesEqualsRealArrayLength() {
        byte[] cover = new byte[1234];
        MediaCastInfo info = new MediaCastInfo("歌名", "歌手",
                MediaCastInfo.STATE_PLAYING, 1000L, 200000L, cover);
        assertEquals(1234, info.coverBytes);
        assertTrue(info.hasCover());
    }

    @Test
    public void coverBytesIsZeroWhenNoCover() {
        MediaCastInfo info = new MediaCastInfo("歌名", "歌手",
                MediaCastInfo.STATE_PLAYING, 0L, 0L, null);
        assertEquals(0, info.coverBytes);
        assertFalse(info.hasCover());
        assertNull(info.cover);
    }

    @Test
    public void nullTextNormalizesToEmpty() {
        MediaCastInfo info = new MediaCastInfo(null, null,
                MediaCastInfo.STATE_IDLE, -1L, -1L, null);
        assertNotNull(info.title);
        assertNotNull(info.artist);
        assertEquals("", info.title);
        assertEquals("", info.artist);
        assertFalse(info.hasContent());
    }

    @Test
    public void negativeNumbersNormalizeToUnknown() {
        MediaCastInfo info = new MediaCastInfo("a", "b", MediaCastInfo.STATE_PAUSED, -5L, -9L, null);
        assertEquals(MediaCastInfo.UNKNOWN, info.positionMs);
        assertEquals(MediaCastInfo.UNKNOWN, info.durationMs);
        assertEquals(-1L, MediaCastInfo.UNKNOWN);
    }

    @Test
    public void idleIsFullyBlank() {
        MediaCastInfo idle = MediaCastInfo.idle();
        assertEquals(MediaCastInfo.STATE_IDLE, idle.state);
        assertFalse(idle.hasContent());
        assertFalse(idle.hasCover());
        assertEquals(MediaCastInfo.UNKNOWN, idle.positionMs);
        assertEquals(MediaCastInfo.UNKNOWN, idle.durationMs);
    }

    /**
     * {@code sameContent} <b>刻意不比封面</b>：同一首歌的封面可能稍后才到，
     * 那时内容没变但必须推封面。
     */
    @Test
    public void sameContentIgnoresCover() {
        MediaCastInfo without = new MediaCastInfo("a", "b",
                MediaCastInfo.STATE_PLAYING, 0L, 1L, null);
        MediaCastInfo with = new MediaCastInfo("a", "b",
                MediaCastInfo.STATE_PLAYING, 0L, 1L, new byte[8]);
        assertTrue(without.sameContent(with));
        assertTrue(with.sameContent(without));
    }

    /** 同样不比进度：进度一直在走，不能因此判成「内容变了」。 */
    @Test
    public void sameContentIgnoresProgress() {
        MediaCastInfo early = new MediaCastInfo("a", "b",
                MediaCastInfo.STATE_PLAYING, 1000L, 200000L, null);
        MediaCastInfo later = new MediaCastInfo("a", "b",
                MediaCastInfo.STATE_PLAYING, 9000L, 200000L, null);
        assertTrue(early.sameContent(later));
    }

    @Test
    public void sameContentDetectsDifferentState() {
        MediaCastInfo playing = new MediaCastInfo("a", "b",
                MediaCastInfo.STATE_PLAYING, 0L, 1L, null);
        MediaCastInfo paused = new MediaCastInfo("a", "b",
                MediaCastInfo.STATE_PAUSED, 0L, 1L, null);
        assertFalse(playing.sameContent(paused));
    }

    // ---------------- 封面预算 ----------------

    @Test
    public void defaultLimitIsBelowBinderLimit() {
        MediaCoverBudget budget = MediaCoverBudget.standard();
        assertEquals(MediaCoverBudget.DEFAULT_LIMIT_BYTES, budget.limitBytes());
        assertTrue("默认预算必须留出余量给同一次事务里的其它字段",
                budget.limitBytes() < MediaCoverBudget.BINDER_LIMIT_BYTES);
    }

    @Test
    public void limitIsClampedToBinderCeiling() {
        MediaCoverBudget huge = new MediaCoverBudget(Integer.MAX_VALUE);
        assertEquals(MediaCoverBudget.BINDER_LIMIT_BYTES, huge.limitBytes());
    }

    @Test
    public void limitHasFloorOfOne() {
        assertEquals(1, new MediaCoverBudget(0).limitBytes());
        assertEquals(1, new MediaCoverBudget(-100).limitBytes());
    }

    @Test
    public void allowsBytesBoundary() {
        MediaCoverBudget budget = new MediaCoverBudget(1024);
        assertTrue(budget.allowsBytes(1));
        assertTrue(budget.allowsBytes(1024));
        assertFalse(budget.allowsBytes(1025));
        assertFalse("0 字节不算有封面", budget.allowsBytes(0));
    }

    @Test
    public void clipReturnsSameArrayWhenWithinBudget() {
        MediaCoverBudget budget = new MediaCoverBudget(1024);
        byte[] cover = new byte[1024];
        assertTrue(budget.clip(cover) == cover);
    }

    @Test
    public void clipReturnsNullWhenOverBudget() {
        MediaCoverBudget budget = new MediaCoverBudget(1024);
        assertNull(budget.clip(new byte[1025]));
        assertNull(budget.clip(null));
        assertNull(budget.clip(new byte[0]));
    }

    /** 1080×1080 的位图 ≈ 4.37 MB，必须被缩到预算内，而不是原样放过。 */
    @Test
    public void fitEdgeShrinksLargeCoverIntoBudget() {
        MediaCoverBudget budget = MediaCoverBudget.standard();
        int edge = budget.fitEdge(1080, 1080);
        assertTrue("必须给出一个正的最长边", edge > 0);
        assertTrue("该边长的像素占用必须装得下",
                MediaCoverBudget.pixelBytes(edge) <= budget.limitBytes());
    }

    @Test
    public void fitEdgeKeepsSmallCoverUnscaled() {
        MediaCoverBudget budget = MediaCoverBudget.standard();
        assertEquals(64, budget.fitEdge(64, 64));
    }

    @Test
    public void fitEdgeCapsAtMaxEdge() {
        MediaCoverBudget big = new MediaCoverBudget(MediaCoverBudget.BINDER_LIMIT_BYTES);
        assertEquals(MediaCoverBudget.MAX_EDGE_PX, big.fitEdge(4000, 4000));
    }

    /** 预算小到连下限都装不下：返回 0 = 跳过封面，绝不返回一个「凑合」的尺寸。 */
    @Test
    public void fitEdgeReturnsZeroWhenHopeless() {
        MediaCoverBudget tiny = new MediaCoverBudget(64);
        assertEquals(0, tiny.fitEdge(1080, 1080));
    }

    @Test
    public void fitEdgeRejectsInvalidSource() {
        MediaCoverBudget budget = MediaCoverBudget.standard();
        assertEquals(0, budget.fitEdge(0, 100));
        assertEquals(0, budget.fitEdge(100, 0));
        assertEquals(0, budget.fitEdge(-1, -1));
    }

    /** 非正方形：按最长边算，缩完仍装得下。 */
    @Test
    public void fitEdgeHandlesNonSquare() {
        MediaCoverBudget budget = MediaCoverBudget.standard();
        int edge = budget.fitEdge(1920, 480);
        assertTrue(edge > 0);
        assertTrue(MediaCoverBudget.pixelBytes(edge) <= budget.limitBytes());
    }

    @Test
    public void pixelBytesMatchesArgb8888() {
        assertEquals(0, MediaCoverBudget.pixelBytes(0));
        assertEquals(0, MediaCoverBudget.pixelBytes(-1));
        assertEquals(4 * 100 * 100, MediaCoverBudget.pixelBytes(100));
    }
}
