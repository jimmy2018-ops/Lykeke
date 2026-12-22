package com.lykeke.launcher.domain.ambient;

import static org.junit.Assert.assertNotNull;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 测试用的 Fake 适配器。
 * 允许配置能力、返回值和延迟。
 */
public class FakeAmbientLightAdapter implements IAmbientLightAdapter {

    private AmbientCapabilities capabilities;
    private WriteReply nextWriteReply;

    /** 写入门闩：非 null 时 write* 先 countDown 通知「已进入」再阻塞等待它（确定性并发测试用）。 */
    private CountDownLatch writeEntered;
    private CountDownLatch writeGate;

    /** 写调用次数（所有功能合计）。 */
    private final AtomicInteger writeTotalCount = new AtomicInteger(0);

    private final AtomicInteger writeMasterPowerCount = new AtomicInteger(0);
    private final AtomicInteger writeColorCount = new AtomicInteger(0);
    private final AtomicInteger writeBrightnessCount = new AtomicInteger(0);
    private final AtomicInteger writeZonePowerCount = new AtomicInteger(0);
    private final AtomicInteger writeMusicSyncCount = new AtomicInteger(0);

    public FakeAmbientLightAdapter() {
        // 默认返回 EMPTY capabilities（待测试方覆盖）
        capabilities = AmbientCapabilities.EMPTY;
        nextWriteReply = WriteReply.of(CommandOutcome.NOT_IMPLEMENTED, null);
    }

    public void setCapabilities(AmbientCapabilities capabilities) {
        this.capabilities = capabilities;
    }

    public void setNextWriteReply(WriteReply reply) {
        this.nextWriteReply = reply;
    }

    /**
     * 让写调用阻塞在门闩上（确定性并发测试；不用 sleep）。
     *
     * @param entered 进入 write* 时 countDown（可为 null）
     * @param gate    等待它放行（可为 null）
     */
    public void setWriteGate(CountDownLatch entered, CountDownLatch gate) {
        this.writeEntered = entered;
        this.writeGate = gate;
    }

    public int getWriteTotalCount() {
        return writeTotalCount.get();
    }

    public int getWriteMasterPowerCount() {
        return writeMasterPowerCount.get();
    }

    public int getWriteColorCount() {
        return writeColorCount.get();
    }

    public int getWriteBrightnessCount() {
        return writeBrightnessCount.get();
    }

    public int getWriteZonePowerCount() {
        return writeZonePowerCount.get();
    }

    public int getWriteMusicSyncCount() {
        return writeMusicSyncCount.get();
    }

    @Override
    public AdapterStatus status() {
        return AdapterStatus.PENDING;
    }

    @Override
    public AmbientCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public WriteReply writeMasterPower(CommandTicket ticket, boolean on) {
        assertNotNull(ticket);
        writeMasterPowerCount.incrementAndGet();
        return enterGateAndReturn(nextWriteReply);
    }

    @Override
    public WriteReply writeColor(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value) {
        assertNotNull(ticket);
        assertNotNull(zone);
        assertNotNull(value);
        writeColorCount.incrementAndGet();
        return enterGateAndReturn(nextWriteReply);
    }

    @Override
    public WriteReply writeBrightness(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value) {
        assertNotNull(ticket);
        assertNotNull(zone);
        assertNotNull(value);
        writeBrightnessCount.incrementAndGet();
        return enterGateAndReturn(nextWriteReply);
    }

    @Override
    public WriteReply writeZonePower(CommandTicket ticket, AmbientZoneId zone, boolean on) {
        assertNotNull(ticket);
        assertNotNull(zone);
        writeZonePowerCount.incrementAndGet();
        return enterGateAndReturn(nextWriteReply);
    }

    @Override
    public WriteReply writeMusicSync(CommandTicket ticket, DomainIntValue mode) {
        assertNotNull(ticket);
        assertNotNull(mode);
        writeMusicSyncCount.incrementAndGet();
        return enterGateAndReturn(nextWriteReply);
    }

    @Override
    public ReadReply readMasterPower(CommandTicket ticket) {
        return ReadReply.unavailable("not implemented in test adapter");
    }

    @Override
    public ReadReply readColor(CommandTicket ticket, AmbientZoneId zone) {
        return ReadReply.unavailable("not implemented in test adapter");
    }

    @Override
    public ReadReply readBrightness(CommandTicket ticket, AmbientZoneId zone) {
        return ReadReply.unavailable("not implemented in test adapter");
    }

    @Override
    public ReadReply readZonePower(CommandTicket ticket, AmbientZoneId zone) {
        return ReadReply.unavailable("not implemented in test adapter");
    }

    private WriteReply enterGateAndReturn(WriteReply reply) {
        writeTotalCount.incrementAndGet();
        CountDownLatch entered = writeEntered;
        if (entered != null) {
            entered.countDown();
        }
        CountDownLatch gate = writeGate;
        if (gate != null) {
            try {
                if (!gate.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("write gate never released");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return reply;
    }
}
