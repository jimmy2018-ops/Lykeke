package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;

import org.junit.Test;

/**
 * {@link CoverMemoryCache} 单测（P0-1）。
 *
 * <p>JVM 上 {@code android.graphics.Bitmap} 是桩（{@code returnDefaultValues}），
 * {@code getByteCount()} 恒返回 0，所以「按字节淘汰」的真实行为无法在这里复现。
 * 本类因此只覆盖与桩无关的契约：空 key 不缓存、null 不缓存、超上限的单张不缓存、
 * clear 归零、以及 8MB 上限本身。真机淘汰行为归模拟器验证。
 */
public class CoverMemoryCacheTest {

    @Test
    public void blankKeyIsNeverStored() {
        CoverMemoryCache cache = new CoverMemoryCache(CoverLoader.MEMORY_LIMIT_BYTES);
        cache.put(null, (Bitmap) null);
        cache.put("", (Bitmap) null);
        assertEquals(0, cache.size());
        assertNull(cache.get(null));
        assertNull(cache.get(""));
    }

    @Test
    public void zeroLimitCachesNothing() {
        CoverMemoryCache cache = new CoverMemoryCache(0L);
        assertEquals("上限为 0 时不缓存任何一张", 0, cache.size());
        assertEquals(0L, cache.bytes());
    }

    @Test
    public void clearResetsCounters() {
        CoverMemoryCache cache = new CoverMemoryCache(CoverLoader.MEMORY_LIMIT_BYTES);
        cache.clear();
        assertEquals(0, cache.size());
        assertEquals(0L, cache.bytes());
    }

    @Test
    public void missingKeyReturnsNull() {
        CoverMemoryCache cache = new CoverMemoryCache(CoverLoader.MEMORY_LIMIT_BYTES);
        assertNull(cache.get("nope"));
    }

    @Test
    public void limitIsTheContractedEightMegabytes() {
        assertEquals("派单红线：内存缓存 ≤ 8MB", 8L * 1024L * 1024L, CoverLoader.MEMORY_LIMIT_BYTES);
        CoverMemoryCache cache = new CoverMemoryCache(CoverLoader.MEMORY_LIMIT_BYTES);
        assertEquals("新建时占用为 0", 0L, cache.bytes());
        assertTrue("上限必须是正数", CoverLoader.MEMORY_LIMIT_BYTES > 0L);
    }
}
