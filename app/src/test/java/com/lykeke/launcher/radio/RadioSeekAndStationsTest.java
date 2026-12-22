package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>为什么从 {@link RadioProtocolTest} 拆出来</b>：那一套守的是「码号不许漂、形参个数
 * 不许猜」这类协议形状；本套守的是<b>新增的九个码各自怎么用</b>——方向怎么翻、
 * 哪个码走列表那条路、码 19 的两个 int 谁在前。两者出错的后果完全不同，
 * 混在一个类里既会撞 500 行门槛，也让「改搜台」要跑一遍码号断言的噪音。
 *
 * <p><b>四条不变量</b>（每条错了都是真车上的实际故障）：
 * <ol>
 *   <li><b>方向不许反</b>：{@code +1} 必须发 FORWARD(0)，{@code -1} 必须发 BACKWARD(1)，</li>
 *   <li><b>列表码不许走 int 那条路</b>：走错会把条目数当成成败，</li>
 *   <li><b>码 19 的布尔在线上是一个 int</b>：写 1 加、写 0 取消，位置在频率之后，</li>
 *   <li><b>不合法输入不许发出去</b>：收藏一个不在格上的频点，服务端会静默塞一条垃圾记录。</li>
 * </ol>
 */
public class RadioSeekAndStationsTest {
    // ---------------- 10. 搜台 / 扫描 / 微调（码 5 / 6 / 7 / 8）----------------

    /** 码 5：方向按 ±1 翻成 0 / 1，形参只有一个 int。 */
    @Test
    public void seekSendsTheProtocolDirectionAsOneInt() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.seek(1).ok);
        assertEquals("搜下一台走码 5", RadioProtocol.TX_SEEK, wire.lastCode());
        assertEquals(1, wire.lastArgCount());
        assertEquals("下一台 = FORWARD = 0", RadioProtocol.DIRECTION_FORWARD, wire.lastArg());

        assertTrue(session.seek(-1).ok);
        assertEquals("搜上一台也走码 5", RadioProtocol.TX_SEEK, wire.lastCode());
        assertEquals("上一台 = BACKWARD = 1", RadioProtocol.DIRECTION_BACKWARD, wire.lastArg());
    }

    /** 码 6 / 7：无参。多写一个 int 服务端就会按别的分支读，直接崩。 */
    @Test
    public void scanAndStopWriteNoArguments() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.scan().ok);
        assertEquals(RadioProtocol.TX_SCAN, wire.lastCode());
        assertEquals("码 6 不读参数", 0, wire.lastArgCount());

        assertTrue(session.stopSeekOrScan().ok);
        assertEquals(RadioProtocol.TX_STOP_SEEK_OR_SCAN, wire.lastCode());
        assertEquals("码 7 不读参数", 0, wire.lastArgCount());
    }

    /** 码 8：按方向微调，形参是一个 int。 */
    @Test
    public void tuneSendsTheProtocolDirection() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.tune(1).ok);
        assertEquals(RadioProtocol.TX_TUNE, wire.lastCode());
        assertEquals(1, wire.lastArgCount());
        assertEquals(RadioProtocol.DIRECTION_FORWARD, wire.lastArg());

        session.tune(-1);
        assertEquals(RadioProtocol.DIRECTION_BACKWARD, wire.lastArg());
    }

    // ---------------- 11. 下一存台（码 9）----------------

    /**
     * 码 9 仍然按协议发，但被拒时给专属说明。
     *
     * <p>观察到的固件里这个方法只有一句「not implement」再 return false，
     * 因此 0 是必然结果。用「车机拒绝了该操作」会让用户去等电话挂断。
     */
    @Test
    public void nextStationExplainsThatTheFirmwareDoesNotImplementIt() {
        FakeRadioWire wire = new FakeRadioWire() {
            {
                nextReply = Integer.valueOf(0);
            }
        };
        RadioResult result = new RadioSession(wire).toNextStation(1);

        assertEquals("先按协议发码 9", RadioProtocol.TX_NEXT_STATION, wire.lastCode());
        assertEquals(1, wire.lastArgCount());
        assertEquals(RadioProtocol.DIRECTION_FORWARD, wire.lastArg());

        assertFalse(result.ok);
        assertTrue("要说清是固件没实现: " + result.reason,
                result.reason.contains("没有实现"));
        assertFalse("不许复用「车机拒绝」那句", result.reason.contains("拒绝了该操作"));
    }

    // ---------------- 12. 站点表（码 14 / 15 / 16）----------------

    /** 三个码各走各的路，且都<b>不</b>走 {@code transact}（那条路只解一个 int）。 */
    @Test
    public void stationListsUseTheListPath() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        session.scanStations();
        assertEquals(RadioProtocol.TX_GET_SCAN_STATIONS, wire.listCalls.get(0).code);
        session.collectionStations();
        assertEquals(RadioProtocol.TX_GET_COLLECTION_STATIONS, wire.listCalls.get(1).code);
        session.namedStations();
        assertEquals(RadioProtocol.TX_GET_NAME_STATIONS, wire.listCalls.get(2).code);

        assertTrue("列表码不许混进 transact——那条路只解一个 int", wire.calls.isEmpty());
    }

    @Test
    public void stationListsReadNoArguments() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);
        session.scanStations();
        assertEquals("码 14 不读参数", 0, wire.listCalls.get(0).argCount());
    }

    /** 线缆回 null 时给空表，不是 null——调用方不必到处判空。 */
    @Test
    public void stationListIsNeverNull() {
        FakeRadioWire wire = new FakeRadioWire() {
            {
                nextStations = null;
            }
        };
        assertTrue(new RadioSession(wire).scanStations().isEmpty());
    }

    /** 没绑上时三张表都是空表。 */
    @Test
    public void stationListsOnNullWireAreEmpty() {
        RadioSession session = new RadioSession(null);
        assertTrue(session.scanStations().isEmpty());
        assertTrue(session.collectionStations().isEmpty());
        assertTrue(session.namedStations().isEmpty());
    }

    // ---------------- 13. 收藏（码 19）----------------

    /** 码 19 写两个 int：频率 + 布尔（1 加 / 0 取消）。 */
    @Test
    public void addCollectionWritesFrequencyThenBoolean() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.addCollection(RadioBand.FM_ID, 98000).ok);
        assertEquals(RadioProtocol.TX_ADD_COLLECTION, wire.lastCode());
        assertEquals("码 19 要写 2 个 int", 2, wire.lastArgCount());
        assertEquals(98000, wire.lastArg());
        assertEquals("加收藏写 1", 1, wire.calls.get(wire.calls.size() - 1).arg2());

        assertTrue(session.setCollection(RadioBand.FM_ID, 98000, false).ok);
        assertEquals("取消收藏写 0", 0, wire.calls.get(wire.calls.size() - 1).arg2());
        assertEquals("两个 int 都要写", 2, wire.lastArgCount());
    }

    /** 越界 / 不合步进的频点不许进收藏表：服务端不报错，只会塞一条谁也调不到的记录。 */
    @Test
    public void collectionRejectsIllegalFrequenciesLocally() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertFalse(session.addCollection(RadioBand.FM_ID, 87550).ok);
        assertFalse(session.addCollection(RadioBand.FM_ID, 200000).ok);
        assertFalse(session.addCollection(7, 98000).ok);
        assertTrue("三次都该被拦在本地", wire.calls.isEmpty());
    }
}
