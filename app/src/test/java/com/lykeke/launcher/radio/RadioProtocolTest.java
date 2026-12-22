package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么这是「协议打包 / 解包」的测试</b>：真正的 {@code Parcel} 是 native 对象，
 * JVM 上既构造不出来也调不动。所以协议的形状被两刀切开：一刀是「写哪些 int / 怎么解回包」，
 * 落在 {@link RadioCall} 与 {@link RadioReply}（纯 Java，本测试直接验）；
 * 另一刀是「真的 transact」，落在 {@link RadioWire} 的实现里。
 * 本轮验收要求的「假 Binder」就是 {@link FakeRadioWire}——它记下<b>每一次被要求的调用</b>
 * （码 + 形参）并按脚本回包，于是「调频一次发的到底是码 4 带 98000 还是码 8」
 * 这类问题可以在 JVM 上逐条钉死，而不必起一台车机。
 *
 * <p>四条不变量（错了都是真车上的实际故障）：
 * <ol>
 *   <li><b>码号不许漂</b>：与 `docs/收音机协议取证.md` 的序号逐条对齐；</li>
 *   <li><b>形参个数不许猜</b>：无参方法一个 int 都不许多写，单 int 方法只写一个；</li>
 *   <li><b>回包只认 1 为真</b>：把频率 87500 当 true、或把 0 当成功，都会谎报结果；</li>
 *   <li><b>失败绝不抛</b>：线缆回 null / 服务不在时，每个方法都是返回结果的普通调用。</li>
 * </ol>
 */
public class RadioProtocolTest {

    // ---------------- 1. 码号与文档逐条对齐 ----------------

    @Test
    public void everyTransactionCodeMatchesTheForensicsDoc() {
        assertEquals("码 1 openRadioAsync", 1, RadioProtocol.TX_OPEN_RADIO);
        assertEquals("码 2 closeRadio", 2, RadioProtocol.TX_CLOSE_RADIO);
        assertEquals("码 3 setBandAsync", 3, RadioProtocol.TX_SET_BAND);
        assertEquals("码 4 setFrequency", 4, RadioProtocol.TX_SET_FREQUENCY);
        assertEquals("码 5 seekAsync", 5, RadioProtocol.TX_SEEK);
        assertEquals("码 6 scanAsync", 6, RadioProtocol.TX_SCAN);
        assertEquals("码 7 stopSeekOrScanAsync", 7, RadioProtocol.TX_STOP_SEEK_OR_SCAN);
        assertEquals("码 8 tuneAsync", 8, RadioProtocol.TX_TUNE);
        assertEquals("码 9 toNextStation", 9, RadioProtocol.TX_NEXT_STATION);
        assertEquals("码 12 getBand", 12, RadioProtocol.TX_GET_BAND);
        assertEquals("码 13 getFrequency", 13, RadioProtocol.TX_GET_FREQUENCY);
        assertEquals("码 14 getScanStationsList", 14, RadioProtocol.TX_GET_SCAN_STATIONS);
        assertEquals("码 15 getCollectionStationsList", 15,
                RadioProtocol.TX_GET_COLLECTION_STATIONS);
        assertEquals("码 16 getRadioStationsNameList", 16, RadioProtocol.TX_GET_NAME_STATIONS);
        assertEquals("码 17 play", 17, RadioProtocol.TX_PLAY);
        assertEquals("码 18 pause", 18, RadioProtocol.TX_PAUSE);
        assertEquals("码 19 addCollectionStation", 19, RadioProtocol.TX_ADD_COLLECTION);
        assertEquals("码 20 getRadioStatus", 20, RadioProtocol.TX_GET_STATUS);
    }

    @Test
    public void codesAreUniqueAndPositive() {
        List<Integer> seen = new ArrayList<Integer>();
        for (int code : RadioProtocol.ALL_CODES) {
            assertTrue("码必须是正整数: " + code, code > 0);
            assertFalse("码不许重复: " + code, seen.contains(Integer.valueOf(code)));
            seen.add(Integer.valueOf(code));
        }
        assertEquals("本工程会调的码有 18 个（不含取描述符那一条，也不含轮播 10/11）",
                18, RadioProtocol.ALL_CODES.length);
    }

    /** 码 10 / 11（轮播）刻意不接：本工程只做手动控制，登记了没人调的码就是死代码。 */
    @Test
    public void carouselCodesAreDeliberatelyAbsent() {
        for (int code : RadioProtocol.ALL_CODES) {
            assertFalse("轮播码 10 不许出现在 ALL_CODES 里", code == 10);
            assertFalse("轮播码 11 不许出现在 ALL_CODES 里", code == 11);
        }
    }

    /** 回包是列表的三个码必须被认出来，否则会按 int 解、把条目数当返回值。 */
    @Test
    public void listCodesAreTheThreeStationQueries() {
        assertTrue(RadioProtocol.isListCode(RadioProtocol.TX_GET_SCAN_STATIONS));
        assertTrue(RadioProtocol.isListCode(RadioProtocol.TX_GET_COLLECTION_STATIONS));
        assertTrue(RadioProtocol.isListCode(RadioProtocol.TX_GET_NAME_STATIONS));
        assertFalse("码 13 回的是一个 int", RadioProtocol.isListCode(RadioProtocol.TX_GET_FREQUENCY));
        assertFalse("码 17 回的是一个 int", RadioProtocol.isListCode(RadioProtocol.TX_PLAY));
        assertFalse(RadioProtocol.isListCode(RadioProtocol.TX_ADD_COLLECTION));
    }


    @Test
    public void directionConstantsMatchTheForensicsDoc() {
        assertEquals("FORWARD（下一台）是 0", 0, RadioProtocol.DIRECTION_FORWARD);
        assertEquals("BACKWARD（上一台）是 1", 1, RadioProtocol.DIRECTION_BACKWARD);
        assertNotEquals("两档不许同值，否则上一台与下一台变成同一个动作",
                RadioProtocol.DIRECTION_FORWARD, RadioProtocol.DIRECTION_BACKWARD);
    }

    /** 界面习惯的 ±1 必须稳定地翻成 0 / 1，不许出现「按下一页往回走」。 */
    @Test
    public void positiveDeltaMeansForward() {
        assertEquals(RadioProtocol.DIRECTION_FORWARD, RadioProtocol.directionOf(1));
        assertEquals(RadioProtocol.DIRECTION_FORWARD, RadioProtocol.directionOf(0));
        assertEquals(RadioProtocol.DIRECTION_BACKWARD, RadioProtocol.directionOf(-1));
        assertEquals(RadioProtocol.DIRECTION_BACKWARD, RadioProtocol.directionOf(-5));
    }

    @Test
    public void bindingContractMatchesTheDoc() {
        assertEquals("com.ecarx.radio.service", RadioProtocol.PKG);
        assertEquals("com.ecarx.radio.service.RadioService", RadioProtocol.SERVICE);
        assertEquals("android.intent.action.START_XCRADIO_SERVICE", RadioProtocol.ACTION);
        assertEquals("android.intent.category.XCRadio", RadioProtocol.CATEGORY);
        assertEquals("com.ecarx.radio.service.IRadioSvc", RadioProtocol.DESCRIPTOR);
    }

    /** 描述符必须与包名一致：写错一个字符，服务端 enforceInterface 直接抛。 */
    @Test
    public void descriptorIsNamespacedUnderThePackage() {
        assertTrue(RadioProtocol.DESCRIPTOR.startsWith(RadioProtocol.PKG + "."));
        assertTrue(RadioProtocol.SERVICE.startsWith(RadioProtocol.PKG + "."));
        assertTrue("取描述符的特殊码是 AOSP 的 INTERFACE_TRANSACTION",
                RadioProtocol.TX_INTERFACE == 0x5F4E5446);
    }

    // ---------------- 2. 打包：形参个数与内容 ----------------

    @Test
    public void noArgCallWritesNoInts() {
        RadioCall call = RadioCall.of(RadioProtocol.TX_GET_STATUS);
        assertEquals(RadioProtocol.TX_GET_STATUS, call.code);
        assertEquals(0, call.argCount());
        assertEquals(0, call.payload().length);
    }

    @Test
    public void singleArgCallWritesExactlyOneInt() {
        RadioCall call = RadioCall.of(RadioProtocol.TX_SET_FREQUENCY, 98000);
        assertEquals(RadioProtocol.TX_SET_FREQUENCY, call.code);
        assertEquals(1, call.argCount());
        assertEquals(98000, call.arg());
        assertEquals(1, call.payload().length);
        assertEquals(98000, call.payload()[0]);
    }

    /** 形参是副本：调用方改不到协议参数。 */
    @Test
    public void payloadIsDefensiveCopy() {
        RadioCall call = RadioCall.of(RadioProtocol.TX_SET_BAND, 1);
        int[] first = call.payload();
        first[0] = 99;
        assertEquals("改副本不许影响原值", 1, call.arg());
    }

    /** 频率是 kHz 的整数，不能是浮点：8750 与 87500 差一个数量级。 */
    @Test
    public void frequencyTravelsAsIntegerKilohertz() {
        RadioCall call = RadioCall.of(RadioProtocol.TX_SET_FREQUENCY, RadioBand.FM_MAX);
        assertEquals("108.0 MHz 必须是 108000 而不是 108 或 108.0",
                108000, call.arg());
    }

    // ---------------- 3. 解包：回包只认 1 为真 ----------------

    @Test
    public void replyOnlyTreatsOneAsTrue() {
        assertTrue(RadioReply.of(1).booleanValue());
        assertFalse("0 是失败", RadioReply.of(0).booleanValue());
        assertFalse("负数是失败", RadioReply.of(-1).booleanValue());
        assertFalse("2 不是协议里的值，不许当真", RadioReply.of(2).booleanValue());
    }

    @Test
    public void replyKeepsRawValueForGetters() {
        assertEquals(87500, RadioReply.of(87500).intValue());
        assertEquals(RadioBand.AM_ID, RadioReply.of(RadioBand.AM_ID).intValue());
        assertEquals(RadioStatus.PLAYING, RadioReply.of(RadioStatus.PLAYING).intValue());
    }

    // ---------------- 4. 读快照：三连读 ----------------

    /**
     * 一条完整快照要三次 transact（码 12 / 13 / 20），
     * 且顺序固定：先波段、再频率、最后状态。
     */
    @Test
    public void readSnapshotAsksBandThenFrequencyThenStatus() {
        final int[] replies = {RadioBand.FM_ID, 98000, RadioStatus.PLAYING};
        final int[] index = {0};
        RadioWire wire = new RadioWire() {
            @Override
            public RadioReply transact(RadioCall call) {
                return RadioReply.of(replies[index[0]++]);
            }

            @Override
            public boolean descriptorMatches() {
                return true;
            }

            @Override
            public RadioReply transactWithCallback(int code) {
                return RadioReply.of(1);
            }

            @Override
            public List<RadioStation> transactStations(RadioCall call) {
                return new ArrayList<RadioStation>();
            }
        };
        RadioSnapshot snapshot = new RadioSession(wire).readSnapshot();

        assertTrue(snapshot.valid);
        assertEquals(3, index[0]);
        assertEquals(RadioBand.FM_ID, snapshot.bandId);
        assertEquals(98000, snapshot.frequency);
        assertEquals(RadioStatus.PLAYING, snapshot.status);
        assertEquals("FM", snapshot.bandName());
        assertEquals("98.0 MHz", snapshot.frequencyText());
        assertEquals("播放中", snapshot.statusText());
    }

    /** 任何一读失败 → 整条快照判无效，不拼半真半假的值。 */
    @Test
    public void anyFailedReadInvalidatesTheWholeSnapshot() {
        RadioSession broken = new RadioSession(new FakeRadioWire() {
            {
                nextReply = null;
            }
        });
        RadioSnapshot snapshot = broken.readSnapshot();

        assertFalse("三读都失败时必须整条无效", snapshot.valid);
        assertEquals(RadioSnapshot.NO_FREQUENCY, snapshot.frequency);
        assertEquals(RadioStatus.UNKNOWN, snapshot.status);
        assertEquals("—", snapshot.frequencyText());
    }

    /** 线缆为 null（没绑上 / 服务不在）时也是返回不可用快照，不抛。 */
    @Test
    public void nullWireYieldsUnavailableSnapshot() {
        RadioSession session = new RadioSession(null);
        assertFalse(session.connected());
        assertFalse(session.readSnapshot().valid);
        assertFalse(session.openRadio().ok);
        assertFalse(session.play().ok);
        assertFalse(session.stepFrequency(1).ok);
        assertFalse(session.togglePlay().ok);
    }

    // ---------------- 5. 基本操作：调频 ----------------

    /**
     *
     * 实际是「用户设了 87.55、听到的是 87.50」——界面显示成对齐后的值，
     * 用户以为输入生效了。现在按服务端判据本地先校验，不合法就一次 transact 都不发，
     * 并给出具体原因（不在格上，而不是笼统的「失败」）。
     */
    @Test
    public void setFrequencyRejectsOffGridValuesWithoutTouchingTheWire() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        RadioResult result = session.setFrequency(RadioBand.FM_ID, 87550);

        assertFalse("87550 不在 100 的格上，必须拒绝", result.ok);
        assertFalse("要给一句人话原因", result.reason.isEmpty());
        assertTrue("原因要说清是「不在格上」而不是笼统失败: " + result.reason,
                result.reason.contains("格") || result.reason.contains("一档"));
        assertTrue("被拒时一次 transact 都不许发", wire.calls.isEmpty());
    }

    /** 合法频率原样发出去，一个 kHz 都不许改。 */
    @Test
    public void setFrequencySendsLegalValuesVerbatim() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.setFrequency(RadioBand.FM_ID, 87500).ok);
        assertEquals(RadioProtocol.TX_SET_FREQUENCY, wire.lastCode());
        assertEquals("只写 1 个 int", 1, wire.lastArgCount());
        assertEquals(87500, wire.lastArg());

        assertTrue(session.setFrequency(RadioBand.AM_ID, 999).ok);
        assertEquals("AM 的 9 kHz 格上，原样发", 999, wire.lastArg());
    }

    @Test
    public void setFrequencyRejectsOutOfRangeValuesWithoutTouchingTheWire() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        RadioResult tooHigh = session.setFrequency(RadioBand.FM_ID, 200000);
        assertFalse(tooHigh.ok);
        assertTrue("要说清是高于上限: " + tooHigh.reason, tooHigh.reason.contains("上限"));

        RadioResult tooLow = session.setFrequency(RadioBand.AM_ID, 1);
        assertFalse(tooLow.ok);
        assertTrue("要说清是低于下限: " + tooLow.reason, tooLow.reason.contains("下限"));

        assertTrue("两次都该被拦在本地", wire.calls.isEmpty());
    }

    @Test
    public void setFrequencyRejectsUnknownBandWithoutTouchingTheWire() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioResult result = new RadioSession(wire).setFrequency(7, 98000);

        assertFalse(result.ok);
        assertFalse(result.reason.isEmpty());
        assertTrue("波段非法时一次 transact 都不许发", wire.calls.isEmpty());
    }

    /** 上下调频：先读波段与当前频率，再发一个新频率。 */
    @Test
    public void stepFrequencyReadsThenWrites() {
        FakeRadioWire wire = new FakeRadioWire() {
            @Override
            public RadioReply transact(RadioCall call) {
                calls.add(call);
                if (call.code == RadioProtocol.TX_GET_BAND) {
                    return RadioReply.of(RadioBand.FM_ID);
                }
                if (call.code == RadioProtocol.TX_GET_FREQUENCY) {
                    return RadioReply.of(98000);
                }
                return RadioReply.of(1);
            }
        };
        RadioSession session = new RadioSession(wire);

        assertTrue(session.stepFrequency(1).ok);
        assertEquals("上一格 +100 kHz", 98100, wire.lastArg());

        assertTrue(session.stepFrequency(-1).ok);
        assertEquals("下一格 -100 kHz", 97900, wire.lastArg());
    }

    /** 调频到头不绕回：顶到 108000 再上仍停在那里。 */
    @Test
    public void stepFrequencyStopsAtBandEdges() {
        FakeRadioWire wire = new FakeRadioWire() {
            @Override
            public RadioReply transact(RadioCall call) {
                calls.add(call);
                if (call.code == RadioProtocol.TX_GET_BAND) {
                    return RadioReply.of(RadioBand.FM_ID);
                }
                if (call.code == RadioProtocol.TX_GET_FREQUENCY) {
                    return RadioReply.of(RadioBand.FM_MAX);
                }
                return RadioReply.of(1);
            }
        };
        new RadioSession(wire).stepFrequency(1);
        assertEquals(RadioBand.FM_MAX, wire.lastArg());
    }

    // ---------------- 6. 基本操作：切波段 ----------------

    /**
     * 切波段连发两条：先码 3（波段），再码 4（新波段的默认频率）。
     *
     * <p>第二条不是多余的：服务端切波段只换波段、频率保留原值，
     * FM 98000 落在 AM 区间外，界面上会出现一个 AM 不可能有的频率。
     */
    @Test
    public void setBandSendsBandThenResetsFrequency() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioResult result = new RadioSession(wire).setBand(RadioBand.AM_ID);

        assertTrue(result.ok);
        assertEquals("共两条指令", 2, wire.calls.size());
        assertEquals(RadioProtocol.TX_SET_BAND, wire.calls.get(0).code);
        assertEquals(RadioBand.AM_ID, wire.calls.get(0).arg());
        assertEquals(RadioProtocol.TX_SET_FREQUENCY, wire.calls.get(1).code);
        assertEquals("AM 的默认落点就是它的下限", RadioBand.AM_MIN, wire.calls.get(1).arg());
    }

    /** 切波段被拒时不补发频率：否则会出现「波段没换、频率却换成了另一个波段的值」。 */
    @Test
    public void rejectedBandSwitchDoesNotWriteFrequency() {
        FakeRadioWire wire = new FakeRadioWire() {
            {
                nextReply = Integer.valueOf(0);
            }
        };
        assertFalse(new RadioSession(wire).setBand(RadioBand.AM_ID).ok);
        assertEquals(1, wire.calls.size());
        assertEquals(RadioProtocol.TX_SET_BAND, wire.lastCode());
    }

    @Test
    public void cycleBandWrapsBetweenFmAndAm() {
        assertEquals("FM 切下一个是 AM", RadioBand.AM_ID,
                RadioSession.nextBand(RadioBand.FM_ID, 1));
        assertEquals("AM 切下一个回到 FM", RadioBand.FM_ID,
                RadioSession.nextBand(RadioBand.AM_ID, 1));
        assertEquals("FM 切上一个是 AM", RadioBand.AM_ID,
                RadioSession.nextBand(RadioBand.FM_ID, -1));
    }

    @Test
    public void cycleBandReadsCurrentBandFirst() {
        FakeRadioWire wire = new FakeRadioWire() {
            @Override
            public RadioReply transact(RadioCall call) {
                calls.add(call);
                if (call.code == RadioProtocol.TX_GET_BAND) {
                    return RadioReply.of(RadioBand.FM_ID);
                }
                return RadioReply.of(1);
            }
        };
        assertTrue(new RadioSession(wire).cycleBand(1).ok);
        assertEquals("先读波段", RadioProtocol.TX_GET_BAND, wire.calls.get(0).code);
        assertEquals("再切到 AM", RadioProtocol.TX_SET_BAND, wire.calls.get(1).code);
        assertEquals(RadioBand.AM_ID, wire.calls.get(1).arg());
    }

    // ---------------- 7. 播放 / 暂停 ----------------

    @Test
    public void playAndPauseUseTheirOwnCodes() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.play().ok);
        assertEquals(RadioProtocol.TX_PLAY, wire.lastCode());
        assertEquals("码 17 不带参数", 0, wire.lastArgCount());

        assertTrue(session.pause().ok);
        assertEquals(RadioProtocol.TX_PAUSE, wire.lastCode());
        assertEquals("码 18 不带参数", 0, wire.lastArgCount());
    }

    /** 播放 / 暂停切换按状态决定发哪一条，不靠本地记一个 boolean。 */
    @Test
    public void togglePlayDecidesByTheStatusItJustRead() {
        FakeRadioWire playing = new FakeRadioWire() {
            @Override
            public RadioReply transact(RadioCall call) {
                calls.add(call);
                if (call.code == RadioProtocol.TX_GET_STATUS) {
                    return RadioReply.of(RadioStatus.PLAYING);
                }
                return RadioReply.of(1);
            }
        };
        new RadioSession(playing).togglePlay();
        assertEquals("正在播就发暂停", RadioProtocol.TX_PAUSE, playing.lastCode());

        FakeRadioWire paused = new FakeRadioWire() {
            @Override
            public RadioReply transact(RadioCall call) {
                calls.add(call);
                if (call.code == RadioProtocol.TX_GET_STATUS) {
                    return RadioReply.of(RadioStatus.PAUSED);
                }
                return RadioReply.of(1);
            }
        };
        new RadioSession(paused).togglePlay();
        assertEquals("停着就发播放", RadioProtocol.TX_PLAY, paused.lastCode());
    }

    // ---------------- 8. 开关机（码 1 / 2）----------------

    /**
     * 开关机走的是「带回调位」那条路，且回调写 null。
     *
     * <p>这是本轮对「开关机需回调 Binder」那条风险的处置：用 null 回调，
     * 既满足协议的形参个数，又不需要实现厂商的回调接口。
     */
    @Test
    public void openAndCloseGoThroughTheCallbackPath() {
        FakeRadioWire wire = new FakeRadioWire();
        RadioSession session = new RadioSession(wire);

        assertTrue(session.openRadio().ok);
        assertTrue(session.closeRadio().ok);
        assertEquals("两条都走回调位", 2, wire.callbackCalls.size());
        assertEquals(Integer.valueOf(RadioProtocol.TX_OPEN_RADIO), wire.callbackCalls.get(0));
        assertEquals(Integer.valueOf(RadioProtocol.TX_CLOSE_RADIO), wire.callbackCalls.get(1));
        assertTrue("回调路径不许混进普通调用", wire.calls.isEmpty());
    }

    // ---------------- 9. 失败语义 ----------------

    /** 线缆回 null = 没有响应，必须落到 failed 而不是 ok，且不抛。 */
    @Test
    public void nullReplyIsAFailureNotAnException() {
        FakeRadioWire wire = new FakeRadioWire();
        wire.nextReply = null;
        RadioResult result = new RadioSession(wire).play();

        assertFalse(result.ok);
        assertFalse(result.reason.isEmpty());
    }

    /** 对方回 0 = 明确拒绝；reason 要能说清是「车机拒绝了」而不是「没连上」。 */
    @Test
    public void zeroReplyIsReportedAsRejected() {
        FakeRadioWire wire = new FakeRadioWire();
        wire.nextReply = Integer.valueOf(0);
        RadioResult result = new RadioSession(wire).setFrequency(RadioBand.FM_ID, 98000);

        assertFalse(result.ok);
        assertTrue("被拒的说明必须与「没响应」不同: " + result.reason,
                result.reason.contains("拒绝"));
    }
}
