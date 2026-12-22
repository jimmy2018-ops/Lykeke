package com.lykeke.launcher.tire;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * ELM327 AT 命令与 PID 响应解析单测（纯 JVM，不碰蓝牙）。
 *
 * <p>覆盖：初始化命令序列、轮位与 PID 的对应、响应头推导、正常读数解析、
 * 多 ECU 多行取首行、越界与非法的处理、NO DATA / 无响应 / 畸形行的兜底。
 */
public class ObdCommandTest {

    private static final float EPS = 0.001f;

    // ---------------- 命令与 PID ----------------

    @Test
    public void initSequenceIsResetEchoOffProtocolAuto() {
        assertArrayEquals(new String[]{"ATZ", "ATE0", "ATSP0"}, ObdCommand.initSequence());
    }

    @Test
    public void initSequenceIsDefensiveCopy() {
        String[] first = ObdCommand.initSequence();
        first[0] = "ATX";

        assertEquals("ATZ", ObdCommand.initSequence()[0]);
    }

    @Test
    public void tirePidsMapToWheelsInCardOrder() {
        assertArrayEquals(new String[]{"0222", "0223", "0224", "0225"}, ObdCommand.tirePids());
        assertEquals(0, ObdCommand.wheelOfPid("0222"));
        assertEquals(3, ObdCommand.wheelOfPid("0225"));
        assertEquals(-1, ObdCommand.wheelOfPid("0105"));
        assertEquals(-1, ObdCommand.wheelOfPid(null));
        assertTrue(ObdCommand.isTirePid("0224"));
        assertFalse(ObdCommand.isTirePid("0226"));
    }

    @Test
    public void responseHeaderFollowsMode() {
        assertEquals("6222", ObdCommand.responseHeader("0222"));
        assertEquals("4105", ObdCommand.responseHeader("0105"));
        assertNull(ObdCommand.responseHeader("0322"));
        assertNull(ObdCommand.responseHeader("02"));
        assertNull(ObdCommand.responseHeader("0Z22"));
        assertNull(ObdCommand.responseHeader(null));
    }

    // ---------------- 胎压解析 ----------------

    @Test
    public void parsesTwoByteKpaResponseIntoBar() {
        Float bar = ObdCommand.parseTirePressureBar("62 22 00 DC", "0222");

        assertNotNull(bar);
        assertEquals(2.20f, bar.floatValue(), EPS);
    }

    @Test
    public void parsesResponseWithEchoPromptAndCrLf() {
        Float bar = ObdCommand.parseTirePressureBar("0222\r62 22 00 E6\r\r>", "0222");

        assertNotNull(bar);
        assertEquals(2.30f, bar.floatValue(), EPS);
    }

    @Test
    public void takesFirstDataLineOfMultiEcuReply() {
        Float bar = ObdCommand.parseTirePressureBar("62 22 00 DC\r62 22 05 DC\r>", "0222");

        assertNotNull(bar);
        assertEquals(2.20f, bar.floatValue(), EPS);
    }

    @Test
    public void acceptsRangeBoundaries() {
        assertEquals(0.5f, ObdCommand.parseTirePressureBar("62 22 00 32", "0222").floatValue(), EPS);
        assertEquals(6.0f, ObdCommand.parseTirePressureBar("62 22 02 58", "0222").floatValue(), EPS);
    }

    @Test
    public void rejectsOutOfRangeValuesInsteadOfFaking() {
        assertNull("26.04 bar 明显越界，宁可不显示", ObdCommand.parseTirePressureBar("62 22 0A 2C", "0222"));
        assertNull("0 kPa 是传感器无读数", ObdCommand.parseTirePressureBar("62 22 00 00", "0222"));
        assertNull(ObdCommand.parseTirePressureBar("62 22 02 59", "0222"));
    }

    @Test
    public void rejectsNoDataEmptyAndMalformed() {
        assertNull(ObdCommand.parseTirePressureBar("NO DATA", "0222"));
        assertNull(ObdCommand.parseTirePressureBar("SEARCHING...\rNO DATA\r>", "0222"));
        assertNull(ObdCommand.parseTirePressureBar("?", "0222"));
        assertNull(ObdCommand.parseTirePressureBar("", "0222"));
        assertNull(ObdCommand.parseTirePressureBar(null, "0222"));
        assertNull(ObdCommand.parseTirePressureBar("0222", "0222"));
        assertNull(ObdCommand.parseTirePressureBar("62 22 ZZ ZZ", "0222"));
        assertNull("只有 1 个数据字节时无法判定", ObdCommand.parseTirePressureBar("62 22 0D", "0222"));
    }

    @Test
    public void rejectsMismatchedPid() {
        assertNull(ObdCommand.parseTirePressureBar("62 23 00 DC", "0222"));
        assertNull("模式 01 的 PID 不属于胎压", ObdCommand.parseTirePressureBar("41 05 7B", "0105"));
    }

    // ---------------- 响应判定 ----------------

    @Test
    public void matchesPidOnlyForPositiveReplyWithData() {
        assertTrue(ObdCommand.matchesPid("41 05 7B", "0105"));
        assertTrue(ObdCommand.matchesPid("0105\r41 05 7B\r>", "0105"));
        assertFalse("只有响应头没有数据字节，不算认这条 PID",
                ObdCommand.matchesPid("41 05", "0105"));
        assertFalse(ObdCommand.matchesPid("NO DATA", "0105"));
        assertFalse(ObdCommand.matchesPid("", "0105"));
        assertFalse(ObdCommand.matchesPid("41 05 7B", "0110"));
    }

    @Test
    public void aliveAndErrorDistinguishAdapterStates() {
        assertTrue(ObdCommand.isAlive("ELM327 v1.5"));
        assertTrue(ObdCommand.isAlive("OK"));
        assertTrue("还在搜协议也算适配器活着", ObdCommand.isAlive("SEARCHING...\rNO DATA"));
        assertFalse(ObdCommand.isAlive("NO DATA"));
        assertFalse(ObdCommand.isAlive(""));
        assertFalse(ObdCommand.isAlive(null));

        assertTrue(ObdCommand.isError(""));
        assertTrue(ObdCommand.isError("NO DATA"));
        assertTrue(ObdCommand.isError("UNABLE TO CONNECT"));
        assertTrue(ObdCommand.isError("?"));
        assertFalse(ObdCommand.isError("OK"));
        assertFalse(ObdCommand.isError("ELM327 v1.5"));
    }
}
