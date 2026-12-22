package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.EcarxTireSignalSource;
import com.lykeke.launcher.tire.TireModel;

import org.junit.Test;

/**
 * 820A 原生胎压信号源单测（架构文档 §8.3，纯 JVM）。
 *
 * <p>真实反射调 {@code VehicleAPI.get(context).getTireState()} 需 820A 真机验证
 * （com.ecarx.* 类在开发机上不存在）。本测试覆盖可在 JVM 跑通的降级逻辑：
 * <ul>
 *   <li>vehicleApi=null 降级：start() 调 model.enterDemoState()、isReading()=false；</li>
 *   <li>反射失败不崩（非法上下文在构造期被 try-catch 吞掉 → vehicleApi=null）；</li>
 *   <li>幂等（start/stop 重复调用）。</li>
 * </ul>
 */
public class EcarxTireSignalSourceTest {

    /** vehicleApi=null：不启线程、降级演示态、isReading=false，绝不崩。 */
    @Test
    public void startWithoutSdkDegradesToDemoState() {
        TireModel model = new TireModel();
        model.applyReadings(new float[]{2.2f, 2.2f, 2.2f, 2.2f}, System.currentTimeMillis());
        model.setConnected(true);
        assertTrue(model.isConnected());

        EcarxTireSignalSource source = new EcarxTireSignalSource(null, model);
        assertFalse("SDK 不可用应 isReading=false", source.isReading());
        assertFalse("SDK 不可用应 isActive=false", source.isActive());

        // 不能抛异常
        try {
            source.start();
        } catch (RuntimeException e) {
            throw new AssertionError("start() 不应抛异常", e);
        }
        assertFalse(source.isReading());
        assertFalse(source.isActive());
        // 降级演示态：模型四轮离线、连接置 false
        assertFalse(model.isConnected());
    }

    /** 反射失败（非法/不可用上下文）在构造期归零，不崩、正常进降级。 */
    @Test
    public void reflectFailureDoesNotCrashAndDegrades() {
        EcarxTireSignalSource source = new EcarxTireSignalSource(null, new TireModel());
        // 构造完成即 vehicleApi=null；任意调用不崩
        try {
            assertFalse(source.isReading());
            assertFalse(source.isActive());
            source.start();
            assertFalse(source.isReading());
            assertFalse(source.isActive());
            // 降级后给可读原因文案，而非空串
            assertTrue("降级应给可读原因文案", !source.reason().isEmpty());
            source.stop();
        } catch (RuntimeException e) {
            throw new AssertionError("反射失败不应抛异常", e);
        }
    }

    /** 空上下文多次调用结果稳定（幂等 + 廉价）。 */
    @Test
    public void sourceIsIdempotentAndCheapWhenUnavailable() {
        EcarxTireSignalSource source = new EcarxTireSignalSource(null, new TireModel());
        for (int i = 0; i < 5; i++) {
            try {
                source.start(); // 重复 start：CAS 已置位则早退（vehicleApi=null 会复位）
                source.stop();  // 重复 stop：置位打断，不炸
            } catch (RuntimeException e) {
                throw new AssertionError("重复 start/stop 不应抛异常", e);
            }
            assertFalse(source.isReading());
            assertFalse(source.isActive());
        }
    }

    /** starts repeatedly after stop, remains safe (idempotent stop). */
    @Test
    public void repeatedStartStopIsSafe() {
        EcarxTireSignalSource source = new EcarxTireSignalSource(null, new TireModel());
        source.start();
        source.start();
        source.stop();
        source.stop();
        source.start();
        source.stop();
        assertFalse(source.isReading());
        assertFalse(source.isActive());
    }

    /**
     * Bug 1 修复回归：信号源活了再复位（SDK 不可用即线程不起、running 归零），
     * isActive() 必须同步归零，不随 isReading() 误报 true。
     *
     * <p>注：真实读失败降级（vehicleApi 非 null 但反射取压失败）需要 820A 上
     * com.ecarx.* 类才可验证，纯 JVM 无 SDK 只能验证「未启动即降级」路径；
     * pollLoop 的 <b>try-finally 运行时复位 running</b> 逻辑与 vehicleApi=null
     * 分支共用 running 归零语义，二者一致（对齐 TirePressureReader session 范式）。
     */
    @Test
    public void degradedSourceResetsActiveBeforeThreadExit() {
        EcarxTireSignalSource source = new EcarxTireSignalSource(null, new TireModel());
        source.start();
        // SDK 不可用：线程不启、running 归零，isActive/isReading 均应为 false
        assertFalse(source.isActive());
        assertFalse(source.isReading());
    }

    /** reason() 正常态契约：返回空串而不是 null。 */
    @Test
    public void reasonNeverNull() {
        EcarxTireSignalSource source = new EcarxTireSignalSource(null, new TireModel());
        // 构造后未经 start，reason 不应为 null
        assertEquals("reason() 不应返回 null", "", source.reason());
    }


    /**
     * （来源：ecarx.adaptapi.jar PropertyIdString，B 类样本）
     */
    @Test
    public void signalNameConstantsMatchFirmwareEvidence() {
        assertEquals("左前轮信号名", "LeFrntTireMsgP", EcarxTireSignalSource.SIGNAL_LF);
        assertEquals("右前轮信号名", "RiFrntTireMsgP", EcarxTireSignalSource.SIGNAL_RF);
        assertEquals("左后轮信号名", "LeReTireMsgP",   EcarxTireSignalSource.SIGNAL_LR);
        assertEquals("右后轮信号名", "RiReTireMsgP",   EcarxTireSignalSource.SIGNAL_RR);
    }

}