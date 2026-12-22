package com.lykeke.launcher.amap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 高德 HUD 数据桥单测（纯 JVM，差距表 #84）。
 *
 * <p>本类<b>不碰 {@code Bundle}</b>：那是 android.jar 的空实现桩，取不出值。
 * 打的全是 {@link AmapHudBridge} 的纯函数入口 —— 输入 extras 快照，输出结构化对象。
 * 这条分层（{@code AmapBridge} 拍平 Bundle，本类解包）就是为了能在这里打分。
 *
 * <p>覆盖：
 * <ul>
 *   <li>{@link AmapHudBridge#handleTmc} 四形态 + 截断 + 脏值；</li>
 *   <li>{@link AmapHudBridge#handleDriveWay} 三种来源（并列 extra / JSON 串 / 原始字节对）；</li>
 *   <li>字段名只用工程里已经用过的 key —— 「不自己编」这条靠常量与 {@code AmapBridge} 同值钉住。</li>
 * </ul>
 */
public class AmapHudBridgeTest {

    // ================================================================ handleTmc

    @Test
    public void tmcIntArrayIsPassedThrough() {
        assertArrayEquals(new int[]{0, 1, 2, 3}, AmapHudBridge.handleTmc(new int[]{0, 1, 2, 3}));
    }

    @Test
    public void tmcByteArrayIsOneLevelPerByteUnsigned() {
        assertArrayEquals("每字节一个整数，无符号",
                new int[]{255, 0, 128},
                AmapHudBridge.handleTmc(new byte[]{(byte) 0xFF, 0x00, (byte) 0x80}));
    }

    @Test
    public void tmcJsonArrayStringIsParsed() {
        assertArrayEquals(new int[]{0, 1, 2, 3}, AmapHudBridge.handleTmc("[0,1,2,3]"));
    }

    @Test
    public void tmcDelimitedStringSplitsOnAnyNonDigit() {
        assertArrayEquals(new int[]{0, 1, 2, 3}, AmapHudBridge.handleTmc("0,1|2 3"));
    }

    @Test
    public void tmcNegativeValuesSurviveTheDelimitedPath() {
        assertArrayEquals(new int[]{-1, -2}, AmapHudBridge.handleTmc("-1,-2"));
    }

    @Test
    public void tmcIsNotClampedHere() {
        assertArrayEquals("钳制归 hud/Tmc.normalize，本类只做语法解析",
                new int[]{7, -1, 2, 99, 0},
                AmapHudBridge.handleTmc(new int[]{7, -1, 2, 99, 0}));
    }

    @Test
    public void tmcUnusablePayloadsGiveNull() {
        assertNull(AmapHudBridge.handleTmc(null));
        assertNull(AmapHudBridge.handleTmc(""));
        assertNull(AmapHudBridge.handleTmc("   "));
        assertNull(AmapHudBridge.handleTmc(new int[0]));
        assertNull(AmapHudBridge.handleTmc(new byte[0]));
        assertNull("非数字串", AmapHudBridge.handleTmc("abc"));
        assertNull("坏 JSON", AmapHudBridge.handleTmc("[0,1,"));
        assertNull("不认识的形态", AmapHudBridge.handleTmc(Integer.valueOf(3)));
    }

    @Test
    public void tmcOverlongSequenceIsTruncated() {
        int[] raw = new int[100];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = i % 4;
        }

        int[] out = AmapHudBridge.handleTmc(raw);

        assertEquals(AmapHudBridge.MAX_TMC_SEGMENTS, out.length);
        assertEquals("截断保留前缀", 0, out[0]);
    }

    @Test
    public void tmcExactlyAtLimitIsKept() {
        int[] raw = new int[AmapHudBridge.MAX_TMC_SEGMENTS];

        assertEquals(AmapHudBridge.MAX_TMC_SEGMENTS,
                AmapHudBridge.handleTmc(raw).length);
    }

    @Test
    public void tmcMapEntryReadsTheDocumentedKey() {
        Map<String, Object> extras = new LinkedHashMap<String, Object>();
        extras.put(AmapHudBridge.KEY_TMC_SEGMENT, new int[]{2, 2});

        assertArrayEquals(new int[]{2, 2}, AmapHudBridge.handleTmc(extras));
        assertNull("没有这个 key 就当不存在", AmapHudBridge.handleTmc(new LinkedHashMap<String, Object>()));
        assertNull(AmapHudBridge.handleTmc((Map<String, Object>) null));
    }

    // ================================================================ handleDriveWay：并列 extra

    @Test
    public void driveWayFromLaneArrays() {
        Map<String, Object> extras = new LinkedHashMap<String, Object>();
        extras.put(AmapHudBridge.KEY_LANE_COUNT, Integer.valueOf(3));
        extras.put(AmapHudBridge.KEY_LANE_TYPES, new int[]{1, 2, 3});
        extras.put(AmapHudBridge.KEY_LANE_STATUS, new int[]{0, 1, 0});

        AmapHudBridge.Lanes lanes = AmapHudBridge.handleDriveWay(extras);

        assertEquals(3, lanes.count);
        assertArrayEquals(new int[]{1, 2, 3}, lanes.types);
        assertArrayEquals(new int[]{0, 1, 0}, lanes.status);
    }

    @Test
    public void driveWayMissingStatusArrayIsFilledWithZero() {
        Map<String, Object> extras = new LinkedHashMap<String, Object>();
        extras.put(AmapHudBridge.KEY_LANE_COUNT, "2");
        extras.put(AmapHudBridge.KEY_LANE_TYPES, new int[]{4, 5});

        AmapHudBridge.Lanes lanes = AmapHudBridge.handleDriveWay(extras);

        assertEquals("字符串形态的车道数也要认", 2, lanes.count);
        assertArrayEquals(new int[]{0, 0}, lanes.status);
    }

    @Test
    public void driveWayZeroCountIsTreatedAsNoData() {
        Map<String, Object> extras = new LinkedHashMap<String, Object>();
        extras.put(AmapHudBridge.KEY_LANE_COUNT, Integer.valueOf(0));

        assertNull(AmapHudBridge.handleDriveWay(extras));
    }

    @Test
    public void driveWayWithoutAnyKeyIsNull() {
        assertNull(AmapHudBridge.handleDriveWay(new LinkedHashMap<String, Object>()));
        assertNull(AmapHudBridge.handleDriveWay((Map<String, Object>) null));
    }

    // ================================================================ handleDriveWay：JSON 串

    @Test
    public void driveWayFromJsonWithSize() {
        String json = "{\"drive_way_size\":3,"
                + "\"drive_way_lane_back_icon\":[1,2,3],"
                + "\"drive_way_lane_front_icon\":[0,1,0]}";

        AmapHudBridge.Lanes lanes = AmapHudBridge.handleDriveWay(json);

        assertEquals(3, lanes.count);
        assertArrayEquals(new int[]{1, 2, 3}, lanes.types);
        assertArrayEquals(new int[]{0, 1, 0}, lanes.status);
    }

    @Test
    public void driveWayJsonFallsBackToTheOlderNumberField() {
        String json = "{\"drive_way_number\":2,"
                + "\"drive_way_lane_back_icon\":[7,8],"
                + "\"drive_way_lane_front_icon\":[1,1]}";

        assertEquals(2, AmapHudBridge.handleDriveWay(json).count);
    }

    @Test
    public void driveWayJsonFallsBackToArrayLength() {
        String json = "{\"drive_way_lane_back_icon\":[1,2,3,4],"
                + "\"drive_way_lane_front_icon\":[0,0,0,0]}";

        AmapHudBridge.Lanes lanes = AmapHudBridge.handleDriveWay(json);

        assertEquals("没有 size 字段时用数组长度兜底", 4, lanes.count);
        assertArrayEquals(new int[]{1, 2, 3, 4}, lanes.types);
    }

    @Test
    public void driveWayJsonPadsShortArraysAndTruncatesLongOnes() {
        String shortArray = "{\"drive_way_size\":3,"
                + "\"drive_way_lane_back_icon\":[9],"
                + "\"drive_way_lane_front_icon\":[]}";

        AmapHudBridge.Lanes lanes = AmapHudBridge.handleDriveWay(shortArray);

        assertEquals(3, lanes.count);
        assertArrayEquals("短的补 0", new int[]{9, 0, 0}, lanes.types);
        assertArrayEquals(new int[]{0, 0, 0}, lanes.status);

        String longArray = "{\"drive_way_size\":2,"
                + "\"drive_way_lane_back_icon\":[1,2,3,4],"
                + "\"drive_way_lane_front_icon\":[0,1,0,1]}";

        assertEquals("长的截断到 size", 2, AmapHudBridge.handleDriveWay(longArray).count);
    }

    @Test
    public void driveWayUnusableJsonGivesNull() {
        assertNull(AmapHudBridge.handleDriveWay((String) null));
        assertNull(AmapHudBridge.handleDriveWay(""));
        assertNull("不是对象", AmapHudBridge.handleDriveWay("[1,2,3]"));
        assertNull("坏 JSON", AmapHudBridge.handleDriveWay("{not json"));
        assertNull("空对象", AmapHudBridge.handleDriveWay("{}"));
    }

    // ================================================================ handleDriveWay：原始字节

    @Test
    public void driveWayFromRawBytePairs() {
        AmapHudBridge.Lanes lanes = AmapHudBridge.handleDriveWay(new byte[]{1, 0, 2, 1});

        assertEquals("每车道 2 字节", 2, lanes.count);
        assertArrayEquals(new int[]{1, 2}, lanes.types);
        assertArrayEquals(new int[]{0, 1}, lanes.status);
    }

    @Test
    public void driveWayBytesAreUnsigned() {
        AmapHudBridge.Lanes lanes = AmapHudBridge.fromBytes(new byte[]{(byte) 0xFF, (byte) 0x80});

        assertArrayEquals(new int[]{255}, lanes.types);
        assertArrayEquals(new int[]{128}, lanes.status);
    }

    @Test
    public void driveWayOddByteCountDropsTheTrailingByte() {
        AmapHudBridge.Lanes lanes = AmapHudBridge.fromBytes(new byte[]{1, 0, 2});

        assertEquals("3 字节 = 1 条完整车道 + 1 个残字节", 1, lanes.count);
    }

    @Test
    public void driveWayBytesHoldingJsonAreDetected() {
        String json = "{\"drive_way_size\":2,\"drive_way_lane_back_icon\":[5,6]}";
        AmapHudBridge.Lanes lanes = AmapHudBridge.fromBytes(json.getBytes(java.nio.charset.Charset.forName("UTF-8")));

        assertEquals("有些固件把 JSON 塞进 byte[]", 2, lanes.count);
        assertArrayEquals(new int[]{5, 6}, lanes.types);
    }

    @Test
    public void driveWayTooShortBytesGiveNull() {
        assertNull(AmapHudBridge.fromBytes(null));
        assertNull(AmapHudBridge.fromBytes(new byte[0]));
        assertNull(AmapHudBridge.fromBytes(new byte[]{1}));
    }

    // ================================================================ Lanes 值对象

    @Test
    public void lanesIsEmptyCoversNullAndZero() {
        assertTrue(AmapHudBridge.Lanes.isEmpty(null));
        assertFalse(AmapHudBridge.Lanes.isEmpty(AmapHudBridge.fromBytes(new byte[]{1, 0})));
    }

    @Test
    public void lanesToStringHasTheCount() {
        assertTrue(AmapHudBridge.fromBytes(new byte[]{1, 0, 2, 1}).toString().contains("count=2"));
    }

    // ================================================================ 常量与 AmapBridge 同值

    @Test
    public void keysMatchTheConstantsAmapBridgeAlreadyUsed() {
        assertEquals("字段名一个都不许编：与 AmapBridge 同值", "EXTRA_TMC_SEGMENT",
                AmapHudBridge.KEY_TMC_SEGMENT);
        assertEquals("EXTRA_TMC_SEGMENT", AmapBridge.EXTRA_TMC_SEGMENT);
        assertEquals("EXTRA_DRIVE_WAY", AmapBridge.EXTRA_DRIVE_WAY);
        assertEquals("lane_count", AmapHudBridge.KEY_LANE_COUNT);
        assertEquals("lane_types", AmapHudBridge.KEY_LANE_TYPES);
        assertEquals("lane_status", AmapHudBridge.KEY_LANE_STATUS);
        assertEquals("drive_way_size", AmapHudBridge.KEY_DRIVE_WAY_SIZE);
        assertEquals("drive_way_number", AmapHudBridge.KEY_DRIVE_WAY_NUMBER);
        assertEquals("drive_way_lane_back_icon", AmapHudBridge.KEY_LANE_BACK_ICON);
        assertEquals("drive_way_lane_front_icon", AmapHudBridge.KEY_LANE_FRONT_ICON);
        assertEquals(64, AmapHudBridge.MAX_TMC_SEGMENTS);
        assertEquals(AmapBridge.MAX_TMC_SEGMENTS, AmapHudBridge.MAX_TMC_SEGMENTS);
    }

    // ================================================================ snapshot

    @Test
    public void snapshotIsAReadOnlyCopy() {
        Map<String, Object> source = new LinkedHashMap<String, Object>();
        source.put("a", Integer.valueOf(1));

        Map<String, Object> copy = AmapHudBridge.snapshot(source);
        source.put("b", Integer.valueOf(2));

        assertEquals("快照不受后续修改影响", 1, copy.size());
        assertTrue(AmapHudBridge.snapshot(null).isEmpty());
        try {
            copy.put("c", Integer.valueOf(3));
            throw new AssertionError("快照必须是只读的");
        } catch (UnsupportedOperationException expected) {
            // 预期
        }
    }
}
