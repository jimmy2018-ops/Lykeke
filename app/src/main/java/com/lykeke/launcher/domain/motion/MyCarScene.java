package com.lykeke.launcher.domain.motion;

import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.data.VendorWriteProbe;
import com.lykeke.launcher.R;

/**
 * "我上车" 场景（domain 层）。
 *
 * <p>场景动作：
 * <ul>
 *   <li>开启空调至 22℃</li>
 *   <li>风量设为 3 档</li>
 *   <li>吹风模式设为吹面</li>
 * </ul>
 *
 * <p><b>失败说明</b>：空调写不进去时返回失败，不伪造成功。
 *
 * {@code void} 的，写通路没开时它只落一条告警、本地值一点不动（写失败不改本地），
 * 日志里三条 {@code 写未生效 字段=tempDriver/tempPassenger/fanSpeed 原因=写通路未开启}，
 * 界面却报「场景已触发」—— 那是<b>假成功</b>。
 * 现改为：每个动作写完后读回本地值，对不上就不算成功（写失败时值恒不变，
 * 所以读回值就是真假的唯一判据）。
 */
final class MyCarScene implements MotionScene {

    public static final String ID = "my_car";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getName() {
        return "我上车";
    }

    @Override
    public String getDescription() {
        return "开启空调至 22℃，风量 3 档";
    }

    @Override
    public int getIconRes() {
        return R.drawable.ic_toolbox_climate;
    }

    @Override
    public MotionScene.MotionSceneResult execute(SceneExecutionContext context) {
        IHvacController hvac = context.getHvacController();
        if (hvac == null) {
            return MotionScene.MotionSceneResult.failure("空调不可用：未接收到真车信号");
        }

        // 记录执行统计
        MotionScene.SceneExecutionStats stats = new MotionScene.SceneExecutionStats();
        stats.recordActionTotal(3);
        int successCount = 0;

        //
        // 实测（emulator-5560）发现风量那一项本来就已经是 3 档——读回值恰好等于目标值，
        // 于是「写失败」被当成「写成了」，仍然是个假成功。
        // {@code HvacController} 的写方法是 {@code void} 的，写失败只落一条告警、
        // 本地值一点都不动，从外面看不出任何异常。
        //
        // <p>写通路开不开是<b>唯一可靠口径</b>（{@code VendorWriteProbe.isOpen()}：
        // 只认用户在本机主动跑过写能力探测且四步全过）；未开时一次写都不可能生效，
        // 直接报失败并说清楚原因，不去碰车上的空调。
        if (!VendorWriteProbe.isOpen()) {
            String why = VendorWriteProbe.reason();
            return MotionScene.MotionSceneResult.failure(
                    "空调写通路未开启" + (why == null || why.isEmpty() ? "" : "：" + why));
        }

        // 动作 1: 设置温度 22.0℃ (220) —— 写后读回核对（写失败时本地值不变）
        try {
            hvac.setTempDriver(220);
            hvac.setTempPassenger(220);
            if (hvac.getTempDriver() == 220 && hvac.getTempPassenger() == 220) {
                successCount++;
            }
        } catch (Exception e) {
            // 仅记录失败，不中断执行
        }

        // 动作 2: 设置风量 3 档
        try {
            hvac.setFanSpeed(3);
            if (hvac.getFanSpeed() == 3) {
                successCount++;
            }
        } catch (Exception e) {
            // 仅记录失败，不中断执行
        }

        // 动作 3: 设置吹风模式为吹面
        try {
            hvac.setBlowingMode(IHvacController.BLOWING_FACE);
            if (hvac.getBlowingMode() == IHvacController.BLOWING_FACE) {
                successCount++;
            }
        } catch (Exception e) {
            // 仅记录失败，不中断执行
        }

        stats.recordActionSuccess(successCount);
        stats.recordActionFailed(3 - successCount);

        if (successCount == 3) {
            return MotionScene.MotionSceneResult.success("空调已设置：22℃，风量 3");
        } else {
            return MotionScene.MotionSceneResult.failure(
                    String.format("空调部分设置失败（成功 %d/%d）", successCount, 3));
        }
    }
}
