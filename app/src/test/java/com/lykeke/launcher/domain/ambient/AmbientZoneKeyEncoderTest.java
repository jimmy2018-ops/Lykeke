package com.lykeke.launcher.domain.ambient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * Zone 键编码器单元测试。
 * 验证 UTF-16 code unit → 4 位小写十六进制编码规则（ARCHITECTURE.md §2.24.5A）。
 */
public class AmbientZoneKeyEncoderTest {

    @Test
    public void encodeLowercaseLatin() {
        // "a" → code unit=97(0x61) → "0x0061"
        assertEquals("0x0061", ZoneKeyEncoder.encode("a"));
        assertEquals("0x0061", ZoneKeyEncoder.encode("abc"));
        // "z" → code unit=122(0x7a) → "0x007a"
        assertEquals("0x007a", ZoneKeyEncoder.encode("z"));
    }

    @Test
    public void encodeUppercaseLatin() {
        // "A" → code unit=65(0x41) → "0x0041"
        assertEquals("0x0041", ZoneKeyEncoder.encode("A"));
        assertEquals("0x005a", ZoneKeyEncoder.encode("Z"));
    }

    @Test
    public void encodeChinese() {
        // "中" → code unit=20013(0x4e2d) → "0x4e2d"
        assertEquals("0x4e2d", ZoneKeyEncoder.encode("中"));
        // "国" → code unit=22269(0x56fd) → "0x56fd"
        assertEquals("0x56fd", ZoneKeyEncoder.encode("国"));
    }

    @Test
    public void encodeNumber() {
        // "0" → code unit=48(0x30) → "0x0030"
        assertEquals("0x0030", ZoneKeyEncoder.encode("0"));
        // "9" → code unit=57(0x39) → "0x0039"
        assertEquals("0x0039", ZoneKeyEncoder.encode("9"));
    }

    @Test
    public void encodeSpecialChars() {
        // "_" → code unit=95(0x5f) → "0x005f"
        assertEquals("0x005f", ZoneKeyEncoder.encode("_"));
        // " " (space) → code unit=32(0x20) → "0x0020"
        assertEquals("0x0020", ZoneKeyEncoder.encode(" "));
    }

    @Test
    public void encodeEmptyStringThrows() {
        try {
            ZoneKeyEncoder.encode("");
            fail("Expected IllegalArgumentException for empty string");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("zoneKey must not be null or empty"));
        }
    }

    @Test
    public void encodeNullThrows() {
        try {
            ZoneKeyEncoder.encode(null);
            fail("Expected IllegalArgumentException for null");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("zoneKey must not be null or empty"));
        }
    }

    @Test
    public void decodeLowercaseLatin() {
        assertEquals("a", ZoneKeyEncoder.decode("0x0061"));
        assertEquals("z", ZoneKeyEncoder.decode("0x007a"));
    }

    @Test
    public void decodeUppercaseLatin() {
        assertEquals("A", ZoneKeyEncoder.decode("0x0041"));
        assertEquals("Z", ZoneKeyEncoder.decode("0x005a"));
    }

    @Test
    public void decodeChinese() {
        assertEquals("中", ZoneKeyEncoder.decode("0x4e2d"));
        assertEquals("国", ZoneKeyEncoder.decode("0x56fd"));
    }

    @Test
    public void decodeRoundTrip() {
        String[] testKeys = {"a", "Z", "中", "国", "0", "_", " "};
        for (String key : testKeys) {
            String encoded = ZoneKeyEncoder.encode(key);
            String decoded = ZoneKeyEncoder.decode(encoded);
            assertEquals(key, decoded);
        }
    }

    @Test
    public void decodeInvalidPrefix() {
        try {
            ZoneKeyEncoder.decode("x0061");
            fail("Expected IllegalArgumentException for missing 0x prefix");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("must start with '0x'"));
        }
    }

    @Test
    public void decodeInvalidHex() {
        try {
            ZoneKeyEncoder.decode("0xZZZZ");
            fail("Expected IllegalArgumentException for invalid hex");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Invalid hex"));
        }
    }

    @Test
    public void decodeNullThrows() {
        try {
            ZoneKeyEncoder.decode(null);
            fail("Expected IllegalArgumentException for null");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("must start with '0x'"));
        }
    }
}
