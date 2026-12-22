package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;

import org.junit.Before;
import org.junit.Test;

/**
 * 高德地图车机版广播协议解析单元测试。
 * 验证导航引导信息、车道线指示及日夜模式协议解包。
 */
public class AmapBridgeTest {

    private AmapBridge bridge;

    @Before
    public void setUp() {
        bridge = new AmapBridge(null);
    }

    @Test
    public void testDayNightModeDispatch() {
        final int[] receivedMode = new int[]{-1};
        bridge.registerGuideListener(new IAmapBridge.GuideListener() {
            @Override
            public void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {}

            @Override
            public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {}

            @Override
            public void onDayNightModeChanged(int dayNightMode) {
                receivedMode[0] = dayNightMode;
            }
        });

        // 切换夜间
        bridge.dispatchDayNightDirect(1);
        assertEquals(1, receivedMode[0]);

        // 切换日间
        bridge.dispatchDayNightDirect(0);
        assertEquals(0, receivedMode[0]);
    }

    @Test
    public void testGuideInfoDispatch() {
        final String[] cur = new String[1];
        final String[] next = new String[1];
        final int[] icon = new int[1];
        final int[] dist = new int[1];
        final int[] time = new int[1];

        bridge.registerGuideListener(new IAmapBridge.GuideListener() {
            @Override
            public void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {
                cur[0] = curRoad;
                next[0] = nextRoad;
                icon[0] = iconType;
                dist[0] = remainDist;
                time[0] = remainTime;
            }

            @Override
            public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {}

            @Override
            public void onDayNightModeChanged(int dayNightMode) {}
        });

        bridge.dispatchGuideDirect("天目山路", "学院路", 9, 300, 1500, 180);

        assertEquals("天目山路", cur[0]);
        assertEquals("学院路", next[0]);
        assertEquals(9, icon[0]);
        assertEquals(1500, dist[0]);
        assertEquals(180, time[0]);
    }

    @Test
    public void testDriveWayJsonParsing() {
        final int[] count = new int[1];
        final int[][] types = new int[1][];
        final int[][] status = new int[1][];

        bridge.registerGuideListener(new IAmapBridge.GuideListener() {
            @Override
            public void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {}

            @Override
            public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
                count[0] = laneCount;
                types[0] = laneTypes;
                status[0] = laneStatus;
            }

            @Override
            public void onDayNightModeChanged(int dayNightMode) {}
        });

        String sampleJson = "{\"drive_way_size\":3,\"drive_way_lane_back_icon\":[1,2,3],\"drive_way_lane_front_icon\":[0,1,0]}";
        bridge.parseDriveWayJson(sampleJson);

        assertEquals(3, count[0]);
        assertNotNull(types[0]);
        assertNotNull(status[0]);
        assertEquals(1, types[0][0]);
        assertEquals(2, types[0][1]);
        assertEquals(3, types[0][2]);
        assertEquals(0, status[0][0]);
        assertEquals(1, status[0][1]);
        assertEquals(0, status[0][2]);
    }

    @Test
    public void testDriveWayBytesParsing() {
        final int[] count = new int[1];
        final int[][] types = new int[1][];
        final int[][] status = new int[1][];

        bridge.registerGuideListener(new IAmapBridge.GuideListener() {
            @Override
            public void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {}

            @Override
            public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
                count[0] = laneCount;
                types[0] = laneTypes;
                status[0] = laneStatus;
            }

            @Override
            public void onDayNightModeChanged(int dayNightMode) {}
        });

        // 2 车道：每车道 2 字节（type, status）
        byte[] rawBytes = new byte[]{1, 0, 2, 1};
        bridge.parseDriveWayBytes(rawBytes);

        assertEquals(2, count[0]);
        assertEquals(1, types[0][0]);
        assertEquals(0, status[0][0]);
        assertEquals(2, types[0][1]);
        assertEquals(1, status[0][1]);
    }
}
