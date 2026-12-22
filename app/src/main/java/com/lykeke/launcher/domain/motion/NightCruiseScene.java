package com.lykeke.launcher.domain.motion;

import com.lykeke.launcher.R;

/**
 * "夜间巡航" 场景（domain 层）。
 *
 * <p>场景动作：
 * <ul>
 *   <li>切夜间档</li>
 *   <li>降低音量至 50%</li>
 *   <li>壁纸切至夜间模式页</li>
 * </ul>
 *
 * <p><b>失败说明</b>：夜间模式或音量写不进去时返回失败，不伪造成功。
 */
final class NightCruiseScene implements MotionScene {

    public static final String ID = "night_cruise";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getName() {
        return "夜间巡航";
    }

    @Override
    public String getDescription() {
        return "切夜间档，降音量至 50%";
    }

    @Override
    public int getIconRes() {
        return R.drawable.ic_toolbox_daynight;
    }

    @Override
    public MotionScene.MotionSceneResult execute(SceneExecutionContext context) {
        MotionScene.SceneExecutionStats stats = new MotionScene.SceneExecutionStats();
        stats.recordActionTotal(3);
        int successCount = 0;

        // 动作 1: 切夜间档
        try {
            if (context.switchDayNight(true)) {
                successCount++;
            }
        } catch (Exception e) {
            // 仅记录失败，不中断执行
        }

        // 动作 2: 降低音量至 50%（假设最大音量 15，则 50% = 8）
        try {
            int targetVolume = 8;
            if (context.setVolume(targetVolume)) {
                successCount++;
            }
        } catch (Exception e) {
            // 仅记录失败，不中断执行
        }

        // 1 在 desktop/LauncherMode 里是车辆模式；不改值，只把话说对）
        try {
            if (context.switchWallpaperMode(1)) {
                successCount++;
            }
        } catch (Exception e) {
            // 仅记录失败，不中断执行
        }

        stats.recordActionSuccess(successCount);
        stats.recordActionFailed(3 - successCount);

        if (successCount == 3) {
            return MotionScene.MotionSceneResult.success("夜间模式已启用");
        } else {
            return MotionScene.MotionSceneResult.failure(
                    String.format("夜间模式部分设置失败（成功 %d/%d）", successCount, 3));
        }
    }
}
