package com.lykeke.launcher.domain.motion;

import com.lykeke.launcher.climate.IHvacController;

/**
 * 动效场景管理器（domain 层）。
 *
 * <p>单例，负责场景的注册、查找和执行。
 */
public final class MotionSceneManager {

    private static MotionSceneManager instance;

    private final MotionScene[] registeredScenes;

    private MotionSceneManager() {
        // 注册所有内置场景
        this.registeredScenes = new MotionScene[]{
                new MyCarScene(),
                new NightCruiseScene()
        };
    }

    public static synchronized MotionSceneManager getInstance() {
        if (instance == null) {
            instance = new MotionSceneManager();
        }
        return instance;
    }

    /**
     * 获取所有已注册的场景。
     *
     * @return 场景数组
     */
    public MotionScene[] getAllScenes() {
        return registeredScenes;
    }

    /**
     * 按 ID 查找场景。
     *
     * @param id 场景 ID
     * @return 场景实例；未找到返回 null
     */
    public MotionScene findSceneById(String id) {
        if (id == null) {
            return null;
        }
        for (MotionScene scene : registeredScenes) {
            if (id.equals(scene.getId())) {
                return scene;
            }
        }
        return null;
    }

    /**
     * 执行指定场景。
     *
     * @param id 场景 ID
     * @param context 执行上下文
     * @return 执行结果
     */
    public MotionScene.MotionSceneResult executeScene(String id, SceneExecutionContext context) {
        MotionScene scene = findSceneById(id);
        if (scene == null) {
            return MotionScene.MotionSceneResult.failure("场景不存在: " + id);
        }
        return scene.execute(context);
    }

    /**
     * 获取场景总数。
     *
     * @return 场景数量
     */
    public int getSceneCount() {
        return registeredScenes.length;
    }
}
