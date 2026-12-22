package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.data.EcarxClimateSignalSource;
import com.lykeke.launcher.test.InMemorySharedPreferences;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Test;

/**
 * 820A 空调只读信号源单测（架构文档 §8，纯 JVM）。
 *
 * <p>真实 SDK 调用（vehicleApi 非 null 时反射调 getHvacState 各 getter）需 820A 真机验证，
 * 无法在 JVM 单测里触发（com.ecarx.* 类在开发机上不存在）。本测试覆盖可在 JVM 跑通的降级逻辑：
 * <ul>
 *   <li>非 820A / SDK 未就绪：isReady()=false、readState()=null；</li>
 *   <li>注入未就绪源时 readState()=null、ClimateState 保持演示值；</li>
 *   <li>反射失败的降级：构造收到无法解析的上下文时 readState() 返回 null 不崩。</li>
 * </ul>
 * <p>注：TIER 升级是 domain 既有语义——注入任何非 Noop 源即升 TIER_LIVE
 * （见 HvacControllerTest.injectedSignalSourceRaisesToLiveTier），本测试不断言 TIER。
 * 生产路径依赖 HvacController 双重探测：gate=false 时不注入源，从而保证不升 LIVE。
 */
public class EcarxClimateSignalSourceTest {

    // ---- 非 820A / SDK 未就绪：实例拿不到，isReady=false、readState=null ----

    @Test
    public void sourceIsNotReadyWhenSdkUnavailable() {
        // 反射失败 → vehicleApi=null → isReady()=false
        EcarxClimateSignalSource source = new EcarxClimateSignalSource(null);
        assertFalse(source.isReady());
        assertNull(source.readState());
    }

    @Test
    public void readStateNullWhenNotReadyKeepsDemoModelValue() {
        StorageRepository storage = new StorageRepository(new InMemorySharedPreferences());
        ClimateModel model = new ClimateModel(storage);
        ClimateState demo = model.getState();
        assertEquals(ClimateState.demo(), demo);

        // 注入一个演示态不变的 mock 源：readState() 恒返回 null，模型保持演示态
        model.setSignalSource(new ClimateModel.ClimateSignalSource() {
            @Override
            public ClimateState readState() {
                return null;
            }
        });

        // 模型没有被真实信号 `commit` 覆盖 → 依然是演示态初始值
        assertEquals(ClimateState.demo(), model.getState());
    }

    @Test
    public void injectingEcarxSourceKeepsDemoWhenNotReady() {
        // 真实注入路径：EcarxClimateSignalSource(null) 不 ready，模型依旧演示态
        StorageRepository storage = new StorageRepository(new InMemorySharedPreferences());
        ClimateModel model = new ClimateModel(storage);
        EcarxClimateSignalSource notReady = new EcarxClimateSignalSource(null);

        model.setSignalSource(notReady);
        assertSame(notReady, model.getSignalSource());
        assertFalse(notReady.isReady());
        assertNull(notReady.readState());
        // readState()=null → setSignalSource 内不会 commit → 保持原演示态
        assertEquals(ClimateState.demo(), model.getState());
    }

    // ---- 反射失败降级：helper 对空/非法目标一律返回 null 不崩 ----

    @Test
    public void reflectHelpersReturnNullOnBrokenTarget() {
        // 用 JVM 反射版本调用私有/缺失方法不可测（方法名写死），
        // 这里验证对外契约：不可用源 readState() 永远不抛异常（无论入参）
        EcarxClimateSignalSource source = new EcarxClimateSignalSource(null);
        // 断言不抛异常，且返回 null / false
        try {
            assertFalse(source.isReady());
            assertNull(source.readState());
        } catch (RuntimeException e) {
            throw new AssertionError("readState() 不应抛异常", e);
        }
    }

    @Test
    public void sourceIsIdempotentAndCheapWhenUnavailable() {
        EcarxClimateSignalSource source = new EcarxClimateSignalSource(null);
        // 多次调用结果稳定，不崩
        for (int i = 0; i < 5; i++) {
            assertFalse(source.isReady());
            assertNull(source.readState());
        }
    }
}