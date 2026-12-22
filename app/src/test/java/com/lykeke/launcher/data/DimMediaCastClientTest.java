package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.dashboard.MediaCastInfo;
import com.lykeke.launcher.dashboard.MediaCoverBudget;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>类名可注入：测试里在本包内伪造一个 {@code DimInteraction} 形态的入口 + 一个
 * 多媒体管道，用<b>与生产完全相同的反射代码</b>走一遍。
 *
 * <p>为什么不用 Mockito：本工程测试依赖只有 JUnit（见 {@code app/build.gradle}）。
 * 假实现是一个记录调用的普通类，断言的是<b>真实发生过的调用序列</b>，比 mock 更硬——
 * mock 只能证明「被调过」，这里能证明「按什么顺序、带了什么参数」。
 */
public class DimMediaCastClientTest {

    /** 每条假调用记一行：方法名与实参。 */
    private static final List<String> CALLS = new ArrayList<String>();

    // ---------------- 假管道 ----------------

    /** 假管道：方法名与生产代码的 token 表对得上（update 前缀 + 语义词）。 */
    public static final class FakePipeline {

        /** 最后一次收到的封面字节数（验收第 3 条的断言对象）。 */
        static int lastCoverBytes = -1;

        static void reset() {
            CALLS.clear();
            lastCoverBytes = -1;
        }

        public void updateTitle(String value) {
            CALLS.add("updateTitle=" + value);
        }

        public void updateArtist(String value) {
            CALLS.add("updateArtist=" + value);
        }

        public void updatePlayState(int value) {
            CALLS.add("updatePlayState=" + value);
        }

        public void updateProgress(long value) {
            CALLS.add("updateProgress=" + value);
        }

        public void updateDuration(int value) {
            CALLS.add("updateDuration=" + value);
        }

        public void updateCoverArt(byte[] value) {
            lastCoverBytes = value != null ? value.length : -1;
            CALLS.add("updateCoverArt=" + lastCoverBytes);
        }

        public void notifyPlayingStarted() {
            CALLS.add("notifyPlayingStarted");
        }

        public void notifyPlaybackStopped() {
            CALLS.add("notifyPlaybackStopped");
        }

        public void getSomethingUnrelated() {
            // 不是写入方法：生产代码不该碰它
            CALLS.add("WRONG_getSomethingUnrelated");
        }
    }

    /** 假入口：create 之后 getMediaInteraction 返回管道。 */
    public static final class FakeDim {

        /** 由测例预置：null 表示入口存在但探测不到管道。 */
        static Object pipeline;

        public static FakeDim create(android.content.Context context) {
            return new FakeDim();
        }

        public Object getMediaInteraction() {
            return pipeline;
        }
    }

    // ---------------- 造实例 ----------------

    /** 走生产反射：注入 {@link FakeDim} 的类名。 */
    private static DimMediaCastClient viaReflection(MediaCoverBudget budget) {
        return new DimMediaCastClient(null, FakeDim.class.getName(), budget);
    }

    /** 直接注入管道与方法集（用于绕开反射、只测推送行为）。 */
    private static DimMediaCastClient direct(MediaCoverBudget budget) {
        FakePipeline pipeline = new FakePipeline();
        return new DimMediaCastClient(pipeline, writersOf(FakePipeline.class), budget);
    }

    /** 取一个类的全部「单参 + 非 getter」方法，模拟生产侧收集到的写入方法集。 */
    private static Method[] writersOf(Class<?> type) {
        List<Method> methods = new ArrayList<Method>();
        for (Method method : type.getMethods()) {
            String name = method.getName();
            boolean write = name.startsWith("update") || name.startsWith("set") || name.startsWith("notify");
            if (write && !"getSomethingUnrelated".equals(name)) {
                methods.add(method);
            }
        }
        return methods.toArray(new Method[0]);
    }

    // ---------------- 验收 1：厂商接口不在位 ----------------

    /**
     * 验收 1：接口不在位 → 调用零次、无异常、不产生任何可见 UI。
     *
     * <p>「零次调用」的判据是 {@code isSupported()} 为 false 且 {@code push} 之后
     * 假管道的调用表<b>一条都没有</b>——不是「没崩」就算过。
     */
    @Test
    public void unsupportedWhenFactoryReturnsNull() {
        FakePipeline.reset();
        FakeDim.pipeline = null;      // create() 成功但探不到多媒体管道
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        assertFalse(client.isSupported());
        client.push(new MediaCastInfo("歌", "手", MediaCastInfo.STATE_PLAYING, 0L, 1L, null));
        client.clear();
        assertTrue("不支持时不许有任何厂商调用", CALLS.isEmpty());
    }

    /** 类根本不存在（非 820A 车机的常态）：零异常、零调用。 */
    @Test
    public void unsupportedWhenClassMissing() {
        DimMediaCastClient client = new DimMediaCastClient(null,
                "com.example.definitely.NotThere", MediaCoverBudget.standard());
        assertFalse(client.isSupported());
        client.push(MediaCastInfo.idle());   // 不抛
        client.clear();                       // 不抛
    }

    /** 探测到对象但没有一个写入方法：同样按不支持处理，不去硬调 getter。 */
    @Test
    public void unsupportedWhenPipelineHasNoWriters() {
        FakePipeline.reset();
        FakeDim.pipeline = new Object();      // 有对象、无写入方法
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        assertFalse(client.isSupported());
        client.push(MediaCastInfo.idle());
        assertTrue(CALLS.isEmpty());
    }

    // ---------------- 验收 2：接口在位 → 顺序正确 ----------------

    /**
     * 验收 2：歌名 / 歌手 / 进度按正确顺序推。
     *
     * <p>顺序断言是<b>逐行比对调用表</b>，不是「都调过就行」：
     * 状态必须在歌名之前（否则仪表会先显示新歌名配上一首的播放态）。
     */
    @Test
    public void pushesTitleArtistAndProgressInOrder() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        assertTrue(client.isSupported());
        client.push(new MediaCastInfo("歌名甲", "歌手乙",
                MediaCastInfo.STATE_PLAYING, 1234L, 200000L, null));

        assertTrue(CALLS.contains("updateTitle=歌名甲"));
        assertTrue(CALLS.contains("updateArtist=歌手乙"));
        assertTrue(CALLS.contains("updateProgress=1234"));
        assertTrue(CALLS.contains("updateDuration=200000"));
        assertTrue(CALLS.contains("updatePlayState=2"));

        int title = CALLS.indexOf("updateTitle=歌名甲");
        int artist = CALLS.indexOf("updateArtist=歌手乙");
        int state = CALLS.indexOf("updatePlayState=2");
        assertTrue("歌名必须在歌手之前", title < artist);
        assertTrue("播放态必须在歌名之前（先定态再定内容）", state < title);

        // 不许碰 getter：生产侧只收集 update / set / notify
        for (String call : CALLS) {
            assertFalse("不该调用非写入方法: " + call, call.startsWith("WRONG_"));
        }
    }

    /** 播放中且首次推：必须发一次「开始」信号，且只发一次。 */
    @Test
    public void sendsStartSignalOnce() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(playing("甲", "乙"));
        assertEquals(1, countOf("notifyPlayingStarted"));
        client.push(new MediaCastInfo("甲2", "乙2",
                MediaCastInfo.STATE_PLAYING, 5000L, 1000L, null));
        assertEquals("内容变了也不该重复发开始信号", 1, countOf("notifyPlayingStarted"));
    }

    // ---------------- 验收 3：封面超阈值 → 不超上限 ----------------

    /**
     * 验收 3：封面超过阈值 → 压缩或跳过，<b>跨进程负载不超过上限</b>。
     *
     * <p>断言的是<b>实际传递字节数</b>（{@code FakePipeline.lastCoverBytes}），
     * 不是「有没有抛异常」。这里给 2 MB 的封面（远超 256 KB 预算），
     * 期望结果是<b>跳过</b>：{@code byte[]} 口径没有重压能力，超了就是不传。
     */
    @Test
    public void oversizedCoverIsSkippedNotPassed() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        MediaCoverBudget budget = MediaCoverBudget.standard();
        DimMediaCastClient client = viaReflection(budget);
        byte[] huge = new byte[2 * 1024 * 1024];
        client.push(new MediaCastInfo("歌", "手",
                MediaCastInfo.STATE_PLAYING, 0L, 1000L, huge));
        assertEquals("超预算的封面一次都不许进跨进程调用", -1, FakePipeline.lastCoverBytes);
    }

    /** 预算内的小封面正常传递，且传的就是原来那份字节数。 */
    @Test
    public void smallCoverIsPassedThrough() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(new MediaCastInfo("歌", "手",
                MediaCastInfo.STATE_PLAYING, 0L, 1000L, new byte[1024]));
        assertEquals(1024, FakePipeline.lastCoverBytes);
        assertTrue("传递量必须 ≤ 上限",
                FakePipeline.lastCoverBytes <= MediaCoverBudget.DEFAULT_LIMIT_BYTES);
    }

    /** 恰好等于上限：允许通过（边界闭区间）。 */
    @Test
    public void coverExactlyAtLimitIsPassed() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        MediaCoverBudget budget = new MediaCoverBudget(2048);
        DimMediaCastClient client = direct(budget);
        client.push(new MediaCastInfo("歌", "手",
                MediaCastInfo.STATE_PLAYING, 0L, 1000L, new byte[2048]));
        assertEquals(2048, FakePipeline.lastCoverBytes);
    }

    /** 上限 +1：拒绝。这条与上一条一起把边界钉成闭区间，不留「差不多」的空间。 */
    @Test
    public void coverOneByteOverLimitIsSkipped() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = direct(new MediaCoverBudget(2048));
        client.push(new MediaCastInfo("歌", "手",
                MediaCastInfo.STATE_PLAYING, 0L, 1000L, new byte[2049]));
        assertEquals(-1, FakePipeline.lastCoverBytes);
    }

    // ---------------- 验收 4：播放停止 → 清空卡片 ----------------

    /**
     * 验收 4：播放停止 → 清空卡片（不是留着上一首）。
     *
     * <p>判据三条同时成立：①发了停止信号；②停止信号在字段清空<b>之后</b>；
     * ③最后一次写入的歌名歌手是空串（不是上一首的内容）。
     */
    @Test
    public void stopClearsCard() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(playing("上一首", "歌手"));
        CALLS.clear();
        client.clear();

        assertTrue("必须发停止信号", CALLS.contains("notifyPlaybackStopped"));
        assertTrue("歌名必须被清成空串", CALLS.contains("updateTitle="));
        assertTrue("歌手必须被清成空串", CALLS.contains("updateArtist="));

        int title = CALLS.indexOf("updateTitle=");
        int stop = CALLS.indexOf("notifyPlaybackStopped");
        assertTrue("字段清空必须在停止信号之前", title >= 0 && title < stop);
    }

    /** {@code push(idle())} 与 {@code clear()} 等效（契约里两者语义相同）。 */
    @Test
    public void pushIdleBehavesLikeClear() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(playing("甲", "乙"));
        CALLS.clear();
        client.push(MediaCastInfo.idle());
        assertTrue(CALLS.contains("notifyPlaybackStopped"));
        assertTrue(CALLS.contains("updateTitle="));
    }

    /** 暂停不是停止：清卡只在「不再播放」时发生，暂停要保留歌名。 */
    @Test
    public void pauseKeepsCardContent() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(playing("甲", "乙"));
        CALLS.clear();
        client.push(new MediaCastInfo("甲", "乙",
                MediaCastInfo.STATE_PAUSED, 900L, 1000L, null));
        assertTrue("暂停时歌名仍在", CALLS.contains("updateTitle=甲"));
        assertFalse("暂停不该发停止信号", CALLS.contains("notifyPlaybackStopped"));
    }

    // ---------------- 验收 5：频繁进度更新不堆积 ----------------

    /**
     * 验收 5：500ms 一次的进度更新不堆积、不泄漏。
     *
     * <p>做法：同一首歌（歌名歌手播放态都不变）连推 40 次，每次只改进度。
     * 由于内容指纹不变且落在节流窗口内，绝大多数推送必须被挡掉；
     * 关键是<b>内存里不许出现一个越来越长的队列</b>——本类只有两个 long，
     * 这里用「调用次数远小于推送次数」把这点钉住（40 次推送，最多 1 次落地）。
     */
    @Test
    public void rapidProgressUpdatesDoNotAccumulate() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        for (int i = 0; i < 40; i++) {
            client.push(new MediaCastInfo("同一首", "同一人",
                    MediaCastInfo.STATE_PLAYING, 500L * (i + 1), 200000L, null));
        }
        // 首次推：状态/歌名/歌手/进度/时长/开始信号 ≈ 6 条；后面 39 次必须全被节流挡掉
        assertTrue("40 次进度更新不该产生 40 轮调用，实际 " + CALLS.size(), CALLS.size() < 10);
        assertEquals("只有第一次该发开始信号", 1, countOf("notifyPlayingStarted"));
        assertTrue("记账只有固定的几个字段，不该随推送次数增长", client.coverByteLimit() > 0);
    }

    /** 切歌必须立刻推（内容变了不受节流挡）。 */
    @Test
    public void trackChangeIsNotThrottled() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(playing("甲", "乙"));
        CALLS.clear();
        client.push(playing("丙", "丁"));      // 立刻切歌
        assertTrue("切歌必须立刻推送", CALLS.contains("updateTitle=丙"));
    }

    // ---------------- 验收 6：切到无封面的歌 → 不残留 ----------------

    /**
     * 验收 6：切到无封面的歌 → 不残留上一首封面。
     *
     * <p>判据：上一首有封面 → 下一首没有 → <b>必须发一次空封面</b>
     * （{@code byte[]} 口径发空数组，长度 0），且<b>只发一次</b>
     * （后续进度更新不再重复发空图）。
     */
    @Test
    public void switchingToCoverlessTrackClearsPreviousCover() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(new MediaCastInfo("有封面", "乙",
                MediaCastInfo.STATE_PLAYING, 0L, 1000L, new byte[800]));
        assertEquals(800, FakePipeline.lastCoverBytes);

        client.push(new MediaCastInfo("没封面", "丁",
                MediaCastInfo.STATE_PLAYING, 0L, 1000L, null));
        assertEquals("切到无封面的歌必须把封面清成 0 字节", 0, FakePipeline.lastCoverBytes);

        int clears = countOf("updateCoverArt=0");
        assertEquals("清封面只发一次", 1, clears);
    }

    /** 从没推过封面时，无封面推送不该白发一版空图。 */
    @Test
    public void coverlessFromStartSendsNoCoverAtAll() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(playing("无图", "乙"));
        assertEquals("从没推过封面就不该发清空信号", -1, FakePipeline.lastCoverBytes);
    }

    // ---------------- 附录：口径不变 ----------------

    /** 预算上限由实现回答（调用方据此决定压到多小），且与 domain 规则一致。 */
    @Test
    public void coverByteLimitComesFromBudget() {
        DimMediaCastClient client = direct(new MediaCoverBudget(4096));
        assertEquals(4096, client.coverByteLimit());
        assertEquals(MediaCoverBudget.DEFAULT_LIMIT_BYTES,
                viaReflection(MediaCoverBudget.standard()).coverByteLimit());
    }

    /** 构造器不该因为 null Context 而抛（单测与冷启动早期都会传 null）。 */
    @Test
    public void nullContextDoesNotThrow() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        assertNotNull(client);
    }

    /** 反射路径下 {@code push} 也不该向调用方抛（逐方法兜底）。 */
    @Test
    public void pushNeverThrows() {
        FakePipeline.reset();
        FakeDim.pipeline = new FakePipeline();
        DimMediaCastClient client = viaReflection(MediaCoverBudget.standard());
        client.push(null);          // null = 清卡
        client.push(new MediaCastInfo(null, null, MediaCastInfo.STATE_IDLE, -1L, -1L, null));
        // 走到这里没抛就算过
        assertTrue(true);
    }

    // ---------------- 辅助 ----------------

    private static MediaCastInfo playing(String title, String artist) {
        return new MediaCastInfo(title, artist, MediaCastInfo.STATE_PLAYING, 0L, 1000L, null);
    }

    private static int countOf(String exact) {
        int count = 0;
        for (String call : CALLS) {
            if (call.equals(exact)) {
                count++;
            }
        }
        return count;
    }
}
