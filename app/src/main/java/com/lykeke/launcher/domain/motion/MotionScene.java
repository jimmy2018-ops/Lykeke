package com.lykeke.launcher.domain.motion;

/**
 * 动效场景契约（domain 层）。
 *
 * <p>一个场景 = 一组动作按顺序/并发执行。场景本身不实现具体车控，
 * 只调用现有能力（空调/日夜/音乐/Dock）。
 *
 * <p>失败要说清楚（例：没接真车信号→写明「空调写不进去」，不伪造成功）。
 */
public interface MotionScene {

    /** 场景稳定标识，供唯一识别与配置落盘。 */
    String getId();

    /** 场景名字（用户可见）。 */
    String getName();

    /** 场景描述（用户可见）。 */
    String getDescription();

    /** 场景图标资源 ID（自绘矢量，取自 ic_toolbox_*）。 */
    int getIconRes();

    /**
     * 执行场景。
     *
     * @param context 场景执行上下文，提供现有能力的访问接口
     * @return 执行结果，包含成功/失败详情
     */
    MotionSceneResult execute(SceneExecutionContext context);

    /**
     * 场景执行结果。
     */
    final class MotionSceneResult {
        private final boolean success;
        private final String message;
        private final SceneExecutionStats stats;

        public MotionSceneResult(boolean success, String message, SceneExecutionStats stats) {
            this.success = success;
            this.message = message;
            this.stats = stats;
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }

        public SceneExecutionStats getStats() {
            return stats;
        }

        public static MotionSceneResult success() {
            return new MotionSceneResult(true, "场景执行成功", new SceneExecutionStats());
        }

        public static MotionSceneResult success(String message) {
            return new MotionSceneResult(true, message, new SceneExecutionStats());
        }

        public static MotionSceneResult failure(String message) {
            return new MotionSceneResult(false, message, new SceneExecutionStats());
        }
    }

    /**
     * 场景执行统计。
     */
    final class SceneExecutionStats {
        private int actionsTotal = 0;
        private int actionsSuccess = 0;
        private int actionsFailed = 0;

        public void recordActionTotal(int count) {
            this.actionsTotal = count;
        }

        public void recordActionSuccess(int count) {
            this.actionsSuccess = count;
        }

        public void recordActionFailed(int count) {
            this.actionsFailed = count;
        }

        public int getActionsTotal() {
            return actionsTotal;
        }

        public int getActionsSuccess() {
            return actionsSuccess;
        }

        public int getActionsFailed() {
            return actionsFailed;
        }

        public float getSuccessRate() {
            if (actionsTotal == 0) return 1.0f;
            return (float) actionsSuccess / actionsTotal;
        }
    }
}
