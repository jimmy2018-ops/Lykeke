package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.dashboard.IDashboardMediaCast;
import com.lykeke.launcher.dashboard.MediaCastInfo;
import com.lykeke.launcher.music.NowPlaying;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>钉三件事：
 * <ul>
 *   <li><b>降级零成本</b>：{@code isSupported() == false} 时 {@code attach()} 不注册任何回调，
 *       之后 {@code onPlaying} 一次都不翻译、不推送（验收第 1 条在接线层的形态）；</li>
 *   <li><b>{@code NowPlaying} → {@link MediaCastInfo} 的翻译</b>：播放态、切歌清进度、
 *       无效内容清卡；</li>
 *   <li><b>封面超预算在这里就被拦掉</b>，不会走到客户端（与 data 层同一套预算规则）。</li>
 * </ul>
 */
public class DashboardMediaCastHostTest {

    /** 记账假客户端：只记调用，不碰 Android。 */
    private static final class FakeCast implements IDashboardMediaCast {

        final List<MediaCastInfo> pushed = new ArrayList<MediaCastInfo>();
        int clears;
        boolean supported = true;

        @Override
        public boolean isSupported() {
            return supported;
        }

        @Override
        public void push(MediaCastInfo info) {
            pushed.add(info);
        }

        @Override
        public void clear() {
            clears++;
        }

        @Override
        public int coverByteLimit() {
            return 256 * 1024;
        }
    }

    private FakeCast cast;
    private DashboardMediaCastHost host;

    @Before
    public void setUp() {
        cast = new FakeCast();
        host = new DashboardMediaCastHost(cast);
    }

    // ---------------- 验收 1：降级 ----------------

    /**
     * 验收 1：厂商接口不在位 → 调用零次、无异常、不产生任何可见 UI。
     *
     * <p>接线层的形态：不支持时 {@code attach()} 不进回调表，{@code onPlaying} 静默返。
     */
    @Test
    public void unsupportedClientDoesNothing() {
        cast.supported = false;
        host.attach();
        host.onPlaying(nowPlaying("歌名", "歌手", true));
        assertTrue("不支持时不该有任何推送", cast.pushed.isEmpty());
        assertEquals("不支持时也不该清卡", 0, cast.clears);
        host.detach();      // 不该抛
    }

    /** 客户端为 null（工厂直接返回 null 的路径）：同样什么都不做。 */
    @Test
    public void nullClientDoesNothing() {
        DashboardMediaCastHost nullHost = new DashboardMediaCastHost(null);
        nullHost.attach();
        nullHost.onPlaying(nowPlaying("歌名", "歌手", true));
        assertNull(nullHost.lastContent());
        nullHost.stop();        // 不该抛
    }

    /** 支持时：attach 之后推一首就落地一次。 */
    @Test
    public void supportedClientPushes() {
        host.attach();
        host.onPlaying(nowPlaying("歌名甲", "歌手乙", true));
        assertEquals(1, cast.pushed.size());
        assertEquals("歌名甲", cast.pushed.get(0).title);
        assertEquals("歌手乙", cast.pushed.get(0).artist);
        assertEquals(MediaCastInfo.STATE_PLAYING, cast.pushed.get(0).state);
    }

    // ---------------- 验收 4（接线层）：停止清卡 ----------------

    /** 播放停止 → {@code stop()} 必须清卡，不是留着上一首。 */
    @Test
    public void stopClearsCard() {
        host.attach();
        host.onPlaying(nowPlaying("上一首", "歌手", true));
        host.stop();
        assertEquals("停止必须清卡", 1, cast.clears);
        assertNull("内容快照也要清掉", host.lastContent());
    }

    /** 无效播放信息（歌名歌手都空）→ 推空摘要，不是把空值当成"没变化"忽略掉。 */
    @Test
    public void invalidNowPlayingPushesIdle() {
        host.attach();
        host.onPlaying(NowPlaying.empty());
        assertEquals(1, cast.pushed.size());
        assertFalse(cast.pushed.get(0).hasContent());
        assertEquals(MediaCastInfo.STATE_IDLE, cast.pushed.get(0).state);
    }

    // ---------------- 翻译纯函数 ----------------

    /** 切歌：进度必须重置为 UNKNOWN，绝不把上一首的位置带过去。 */
    @Test
    public void trackChangeResetsProgress() {
        MediaCastInfo previous = new MediaCastInfo("旧歌", "旧人",
                MediaCastInfo.STATE_PLAYING, 120000L, 200000L, null);
        MediaCastInfo next = DashboardMediaCastHost.toCastInfo(
                nowPlaying("新歌", "新人", true), previous);
        assertEquals("新歌", next.title);
        assertEquals("切歌不能沿用上一首的进度", MediaCastInfo.UNKNOWN, next.positionMs);
    }

    /** 同一首歌：进度可以继续（这里只钉「不会被无故清成 UNKNOWN」）。 */
    @Test
    public void sameTrackKeepsProgress() {
        MediaCastInfo previous = new MediaCastInfo("同一首", "同一人",
                MediaCastInfo.STATE_PLAYING, 1000L, 200000L, null);
        NowPlaying same = nowPlaying("同一首", "同一人", true);
        com.lykeke.launcher.music.NowPlaying.setRealPosition(5000L);
        MediaCastInfo next = DashboardMediaCastHost.toCastInfo(same, previous);
        assertEquals(5000L, next.positionMs);
        com.lykeke.launcher.music.NowPlaying.clearRealPosition();
    }

    /** 暂停 → 状态是 PAUSED，不是 IDLE（暂停要保留卡片）。 */
    @Test
    public void pausedMapsToPausedState() {
        MediaCastInfo info = DashboardMediaCastHost.toCastInfo(
                nowPlaying("甲", "乙", false), null);
        assertEquals(MediaCastInfo.STATE_PAUSED, info.state);
    }

    /** 播放态未知（{@code playing == null}）按暂停处理：宁可显示暂停，也不谎报在播。 */
    @Test
    public void unknownPlayingMapsToPaused() {
        NowPlaying unknown = new NowPlaying("pkg", "甲", "乙", null, null, 0L);
        MediaCastInfo info = DashboardMediaCastHost.toCastInfo(unknown, null);
        assertEquals(MediaCastInfo.STATE_PAUSED, info.state);
    }

    // ---------------- 验收 3（接线层）：超预算封面在这里就拦掉 ----------------

    /**
     * 封面超预算：接线层直接丢弃，<b>连 push 都不调</b>。
     *
     * <p>两道关口的意图：这一层保证「明显超限的东西根本不上行」，
     * data 层保证「到了那儿也还能再挡一次」。两层各自可测，且规则同源。
     */
    @Test
    public void oversizedCoverIsDroppedBeforePush() {
        host.attach();
        host.onPlaying(nowPlaying("甲", "乙", true));
        int before = cast.pushed.size();
        host.pushCover(new byte[MediaCoverBudgetLimit + 1]);
        assertEquals("超预算封面不该产生任何推送", before, cast.pushed.size());
    }

    /** 预算内的封面正常补推（封面晚于歌名到达是常态）。 */
    @Test
    public void smallCoverIsPushed() {
        host.attach();
        host.onPlaying(nowPlaying("甲", "乙", true));
        host.pushCover(new byte[512]);
        MediaCastInfo last = cast.pushed.get(cast.pushed.size() - 1);
        assertEquals(512, last.coverBytes);
        assertEquals("甲", last.title);
    }

    /** 没有在播内容时推封面毫无意义：不推。 */
    @Test
    public void coverWithoutContentIsIgnored() {
        host.attach();
        host.pushCover(new byte[512]);
        assertTrue(cast.pushed.isEmpty());
    }

    // ---------------- 辅助 ----------------

    /** 与 {@code DashboardMediaCastHost} 内部预算同值（256 KB）。 */
    private static final int MediaCoverBudgetLimit = 256 * 1024;

    private static NowPlaying nowPlaying(String title, String artist, boolean playing) {
        return new NowPlaying("com.example.player", title, artist, null,
                Boolean.valueOf(playing), System.currentTimeMillis());
    }

    /** 值对象不可为 null（契约要求 toCastInfo 永不返回 null）。 */
    @Test
    public void toCastInfoNeverReturnsNull() {
        assertNotNull(DashboardMediaCastHost.toCastInfo(null, null));
        assertNotNull(DashboardMediaCastHost.toCastInfo(NowPlaying.empty(), null));
    }
}
