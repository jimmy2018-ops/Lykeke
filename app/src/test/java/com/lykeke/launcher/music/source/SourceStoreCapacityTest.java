package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SourceStore} 容量回归：已识别来源达到 MAX_SOURCES 后仍保留 preserved 未识别条目。
 *
 * <p>职责分工：本文件只测「满额 + preserved」三种场景（bug fix 回归）；
 * 其余 CRUD / JSON / 坏数据 / preserved 基础行为在 {@link SourceStoreTest} 中。
 */
public class SourceStoreCapacityTest {

    private static SourceConfig subsonic(String address) {
        return new SourceConfig(SourceKind.SUBSONIC, "家里NAS", address, 4040, "me", "pw");
    }

    /** 旧未知条目原文（enabled:false + 未知扩展 + 嵌套对象数组 + 混淆 secret），用于逐字节比对。 */
    private static final String SAMBA_FRAGMENT =
            "{\"kind\":\"samba\",\"name\":\"旧NAS\",\"address\":\"nas.local\","
                    + "\"port\":445,\"user\":\"u\",\"secret\":\"ob1.AA==:xY\",\"auth\":\"\","
                    + "\"enabled\":false,\"domain\":\"WORK\",\"note\":{\"a\":1,\"b\":[2,3]}}";

    private static void assertNoSambaExposed(SourceStore store, int expectedRecognized) {
        assertEquals("已识别条数应与预期一致", expectedRecognized, store.size());
        for (SourceConfig config : store.all()) {
            assertFalse("all() 不该暴露 samba 条目", "samba".equals(config.kind().id()));
        }
    }

    /**
     * 盘上已识别来源恰好 MAX_SOURCES 条，其后跟一条未识别 kind（disabled / 嵌套扩展 / 编码 secret）：
     * add/update/remove 其他已识别来源时，未识别条目原文必须原样保留在盘上。
     */
    @Test
    public void preservedSurvivesAtMaxSourcesCap() {
        FakeSourceStore media = new FakeSourceStore();
        StringBuilder sb = new StringBuilder("{\"version\":1,\"sources\":[");
        for (int k = 0; k < SourceStore.MAX_SOURCES; k++) {
            if (k > 0) sb.append(',');
            sb.append("{\"kind\":\"subsonic\",\"name\":\"nas").append(k)
              .append("\",\"address\":\"192.168.0.").append(k)
              .append("\",\"port\":4040,\"user\":\"u\",\"secret\":\"\",\"auth\":\"token\",\"enabled\":true}");
        }
        sb.append(',').append(SAMBA_FRAGMENT).append("]}");
        media.setRaw(SourceStore.KEY, sb.toString());
        SourceStore store = new SourceStore(media);

        assertEquals(SourceStore.MAX_SOURCES, store.size());
        assertNoSambaExposed(store, SourceStore.MAX_SOURCES);

        SourceConfig updated = new SourceConfig(SourceKind.SUBSONIC, "nas0-新",
                "192.168.0.0", 4040, "u2", "p2");
        assertTrue("update 应成功", store.update(updated));
        assertTrue("update 后 preserved 应仍在盘上",
                media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));

        assertTrue("remove 应成功", store.remove(new SourceConfig(
                SourceKind.SUBSONIC, "nas0-新", "192.168.0.0", 4040, "u2", "p2")));
        assertEquals(SourceStore.MAX_SOURCES - 1, store.size());
        assertTrue("remove 后 preserved 应仍在盘上",
                media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));

        assertTrue("add 应成功", store.add(subsonic("newhost.local")));
        assertEquals(SourceStore.MAX_SOURCES, store.size());
        assertTrue("add 后 preserved 应仍在盘上",
                media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
    }

    /**
     * 盘上已识别来源达到 MAX_SOURCES，add 多一条被拒时，不能写盘丢 preserved。
     */
    @Test
    public void rejectedAddAtMaxCapDoesNotLosePreserved() {
        FakeSourceStore media = new FakeSourceStore();
        StringBuilder sb = new StringBuilder("{\"version\":1,\"sources\":[");
        for (int k = 0; k < SourceStore.MAX_SOURCES; k++) {
            if (k > 0) sb.append(',');
            sb.append("{\"kind\":\"subsonic\",\"name\":\"n").append(k)
              .append("\",\"address\":\"10.0.0.").append(k)
              .append("\",\"port\":4040,\"user\":\"u\",\"secret\":\"\",\"auth\":\"token\",\"enabled\":true}");
        }
        sb.append(',').append(SAMBA_FRAGMENT).append("]}");
        media.setRaw(SourceStore.KEY, sb.toString());
        SourceStore store = new SourceStore(media);

        assertFalse("add 应被拒绝", store.add(subsonic("overflow.local")));
        assertTrue("add 被拒后 preserved 应仍在盘上",
                media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
    }

    /**
     * clear() 在 MAX_SOURCES + preserved 场景下仍显式清空，之后 add 恢复正常，幂等重复 clear 不写盘。
     */
    @Test
    public void clearAtMaxCapIsExplicitAndIdempotent() {
        FakeSourceStore media = new FakeSourceStore();
        StringBuilder sb = new StringBuilder("{\"version\":1,\"sources\":[");
        for (int k = 0; k < SourceStore.MAX_SOURCES; k++) {
            if (k > 0) sb.append(',');
            sb.append("{\"kind\":\"subsonic\",\"name\":\"n").append(k)
              .append("\",\"address\":\"10.0.1.").append(k)
              .append("\",\"port\":4040,\"user\":\"u\",\"secret\":\"\",\"auth\":\"token\",\"enabled\":true}");
        }
        sb.append(',').append(SAMBA_FRAGMENT).append("]}");
        media.setRaw(SourceStore.KEY, sb.toString());
        SourceStore store = new SourceStore(media);

        store.clear();
        assertFalse("clear 后 preserved 应从盘上消失",
                media.raw(SourceStore.KEY).contains("samba"));
        assertTrue("clear 后 sources 为空数组",
                media.raw(SourceStore.KEY).contains("\"sources\":[]"));
        assertTrue("clear 后 all() 为空", store.isEmpty());

        int writesAfterClear = media.writes();
        store.clear();
        assertEquals("二次 clear 不应写盘", writesAfterClear, media.writes());

        assertTrue("clear 后 add 应成功", store.add(subsonic("fresh.local")));
        assertEquals(1, store.size());
    }
}
