package com.lykeke.launcher.tire;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * 胎压编排单测：连接 → AT 初始化 → 读 PID → 解析 → 更新状态机 → 降级。
 *
 * <p>蓝牙与线程全部用假的：{@link Fixture} 里 {@link ObdLink} 是内存里的命令应答表，
 * {@code Worker} 同步执行，{@code Clock} 由用例控制。因此整条链路是确定性的，
 * 不需要真车、真适配器，也不靠 sleep 碰运气。
 */
public class TirePressureReaderTest {

    private static final String ADDRESS = "AA:BB:CC:DD:EE:FF";
    private static final float EPS = 0.001f;

    // ---------------- 降级路径 ----------------

    @Test
    public void missingAddressDegradesWithoutTouchingBluetooth() {
        Fixture f = new Fixture("", true);

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals(TirePressureReader.REASON_NO_ADDRESS, f.reader.reason());
        assertEquals("没配地址就不该发起蓝牙连接", 0, f.link.openCount);
        assertFalse(f.model.isConnected());
        assertAllOffline(f);
    }

    @Test
    public void missingCapabilityDegradesInsteadOfConnecting() {
        Fixture f = new Fixture(ADDRESS, false);

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals(TirePressureReader.REASON_NO_CAPABILITY, f.reader.reason());
        assertEquals(0, f.link.openCount);
    }

    @Test
    public void connectFailureReportsLinkReason() {
        Fixture f = new Fixture(ADDRESS, true);
        f.link.openResult = false;
        f.link.openError = "蓝牙未开启，请先打开车机蓝牙";

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals("蓝牙未开启，请先打开车机蓝牙", f.reader.reason());
        assertFalse(f.model.isConnected());
    }

    @Test
    public void silentAdapterAfterResetDegrades() {
        Fixture f = new Fixture(ADDRESS, true);

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals(TirePressureReader.REASON_INIT_FAILED, f.reader.reason());
        assertTrue(f.link.closed);
    }

    @Test
    public void missingProbeReplyDegradesToDemo() {
        Fixture f = new Fixture(ADDRESS, true);
        f.link.responses.put("ATZ", "ELM327 v1.5");
        f.link.responses.put("ATE0", "OK");
        f.link.responses.put("ATSP0", "OK");

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals(TirePressureReader.REASON_NO_ADAPTER, f.reader.reason());
        assertFalse(f.model.isConnected());
    }

    @Test
    public void unsupportedTirePidsDegradeAfterMissedCycles() {
        Fixture f = new Fixture(ADDRESS, true);
        f.giveHealthyAdapter();
        f.giveTireResponses("NO DATA");

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals(TirePressureReader.REASON_NO_TPMS, f.reader.reason());
        assertAllOffline(f);
        assertFalse(f.link.isOpen());
    }

    @Test
    public void respondedButOutOfRangePidsDegradeWithDistinctReason() {
        Fixture f = new Fixture(ADDRESS, true);
        f.giveHealthyAdapter();
        f.givePerWheelResponses("0A 2C");

        f.reader.start();

        assertEquals(TirePressureReader.STATE_DEMO, f.reader.state());
        assertEquals(TirePressureReader.REASON_OUT_OF_RANGE, f.reader.reason());
        assertAllOffline(f);
    }

    // ---------------- 正常路径 ----------------

    @Test
    public void readsFourWheelsUpdatesModelAndClosesOnStop() {
        Fixture f = new Fixture(ADDRESS, true);
        f.giveHealthyAdapter();
        f.link.responses.put("0222", "62 22 00 DC");     // 2.20 bar
        f.link.responses.put("0223", "62 23 00 E6");     // 2.30 bar
        f.link.responses.put("0224", "62 24 00 E6");     // 2.30 bar
        f.link.responses.put("0225", "62 25 00 DC");     // 2.20 bar

        // 第一轮读完、进等待时抓一次快照，然后收工
        final float[][] midPressures = new float[1][];
        final int[][] midLevels = new int[1][];
        final int[] midState = new int[1];
        final boolean[] midConnected = new boolean[1];
        f.clock.onSleep = new Runnable() {
            @Override
            public void run() {
                midPressures[0] = f.model.pressures();
                midLevels[0] = f.model.levels();
                midState[0] = f.reader.state();
                midConnected[0] = f.model.isConnected();
                f.reader.stop();
            }
        };

        f.reader.start();

        assertNotNull("正常路径必须真的读到一轮", midPressures[0]);
        assertEquals(2.20f, midPressures[0][0], EPS);
        assertEquals(2.30f, midPressures[0][1], EPS);
        assertEquals(2.30f, midPressures[0][2], EPS);
        assertEquals(2.20f, midPressures[0][3], EPS);
        assertEquals(CardStateMapper.TIRE_NORMAL, midLevels[0][0]);
        assertEquals(TirePressureReader.STATE_READING, midState[0]);
        assertTrue(midConnected[0]);
        assertTrue("模型记录了读数时刻", f.model.lastUpdate() > 0L);

        assertEquals(TirePressureReader.STATE_IDLE, f.reader.state());
        assertFalse(f.model.isConnected());
        assertFalse("停止后必须关掉链路", f.link.isOpen());
    }

    @Test
    public void startIsIdempotentWhileRunning() {
        Fixture f = new Fixture(ADDRESS, true);
        f.giveHealthyAdapter();
        f.givePerWheelResponses("00 DC");
        // 会话还在跑的时候再喊一次 start：必须什么都不做，不能重起一条连接
        f.clock.onSleep = new Runnable() {
            @Override
            public void run() {
                f.reader.start();
                f.reader.stop();
            }
        };

        f.reader.start();

        assertEquals(1, f.link.openCount);
    }

    // ---------------- 测试夹具 ----------------

    /** 内存夹具：假链路 + 假能力门 + 同步线程 + 可控时钟。 */
    private static final class Fixture {
        private final FakeLink link = new FakeLink();
        private final TireModel model = new TireModel();
        private final FakeClock clock = new FakeClock();
        private final TirePressureReader reader;

        Fixture(String address, boolean baseCapability) {
            this.reader = new TirePressureReader(new FakeGate(baseCapability), link,
                    new TirePressureReader.Worker() {
                        @Override
                        public void execute(Runnable r) {
                            r.run();
                        }
                    }, clock, model, address, 1L);
        }

        /** AT 命令与探针都正常应答。 */
        void giveHealthyAdapter() {
            link.responses.put("ATZ", "ELM327 v1.5");
            link.responses.put("ATE0", "OK");
            link.responses.put("ATSP0", "OK");
            link.responses.put("0105", "41 05 7B");
        }

        /** 四个轮位统一用同一份应答。 */
        void giveTireResponses(String response) {
            String[] pids = ObdCommand.tirePids();
            for (int i = 0; i < pids.length; i++) {
                link.responses.put(pids[i], response);
            }
        }

        /** 四个轮位各给一份「头对得上、数据字节由 dataHex 指定」的应答。 */
        void givePerWheelResponses(String dataHex) {
            String[] pids = ObdCommand.tirePids();
            for (int i = 0; i < pids.length; i++) {
                link.responses.put(pids[i], ObdCommand.responseHeader(pids[i]) + " " + dataHex);
            }
        }
    }

    /** 命令应答表式的假链路。 */
    private static final class FakeLink implements ObdLink {
        private final Map<String, String> responses = new HashMap<String, String>();
        private boolean openResult = true;
        private String openError;
        private boolean open;
        private boolean closed;
        private int openCount;

        @Override
        public boolean open(String address, long timeoutMs) {
            openCount++;
            open = openResult;
            return openResult;
        }

        @Override
        public String request(String command, long timeoutMs) {
            String response = responses.get(command);
            return response == null ? "" : response;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            open = false;
            closed = true;
        }

        @Override
        public String lastError() {
            return openError;
        }
    }

    private static final class FakeClock implements TirePressureReader.Clock {
        private Runnable onSleep;

        @Override
        public void sleep(long ms) {
            if (onSleep != null) {
                onSleep.run();
            }
        }
    }

    /** 只回答「基础蓝牙能力有没有」的能力门。 */
    private static final class FakeGate implements ICapabilityGate {
        private final boolean base;

        FakeGate(boolean base) {
            this.base = base;
        }

        @Override
        public boolean can(int feature) {
            return base && feature == ICapabilityGate.FEATURE_BASE;
        }

        @Override
        public int sdkInt() {
            return 19;
        }

        @Override
        public String reasonOf(int feature) {
            return "本车机系统版本不支持该功能";
        }

        @Override
        public String unsupportedToast() {
            return "本车机系统版本不支持该功能";
        }
    }

    private static void assertAllOffline(Fixture f) {
        for (int level : f.model.levels()) {
            assertEquals(CardStateMapper.TIRE_OFFLINE, level);
        }
        for (float value : f.model.pressures()) {
            assertTrue(Float.isNaN(value));
        }
    }
}
