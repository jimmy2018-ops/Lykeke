package com.lykeke.launcher.climate;

import com.lykeke.launcher.R;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>单一常量表</b>：全部预设只在这里定义一次。预设值不再散落在界面、业务或文案里，
 * 否则「同一个预设两处各写一遍」会出现改一处漏一处的两份真相。
 *
 * <p>7 条按使用场景排列，每条都是「温度 / 风量 / 压缩机 / 吹风模式」的一个组合：
 * <ul>
 *   <li>强冷：最冷一档 + 最大风量，压缩机开、吹面；</li>
 *   <li>凉快：常规制冷，舒适风量、吹面吹脚；</li>
 *   <li>强热：最热一档 + 最大风量，关压缩机、吹脚；</li>
 *   <li>暖和：常规制热，舒适风量、吹面吹脚；</li>
 *   <li>除霜：固定除霜档，风量抬高、吹风除霜；</li>
 *   <li>通风：不开压缩机、只换气；</li>
 *   <li>经济：省电档，风量压到低档。</li>
 * </ul>
 *
 * <p>本表是<b>只读</b>的：调用方拿 {@link #all()} / {@link #at(int)} 取值，
 * 表本身不提供增删改，避免运行时把预设改得与展示对不上。
 */
public final class ClimatePresets {

    /** 预设条数。 */
    public static final int PRESET_COUNT = 7;

    /** 自定义槽条数。 */
    public static final int CUSTOM_SLOT_COUNT = 3;

    private static final List<ClimatePreset> PRESETS = Collections.unmodifiableList(Arrays.asList(
            new ClimatePreset(R.string.hvac_preset_cool_strong, true, 18.0f, 18.0f, 7,
                    true, ClimateState.BLOW_FACE),
            new ClimatePreset(R.string.hvac_preset_cool_comfort, true, 22.0f, 22.0f, 3,
                    true, ClimateState.BLOW_FACE_FEET),
            new ClimatePreset(R.string.hvac_preset_warm_strong, true, 28.0f, 28.0f, 7,
                    false, ClimateState.BLOW_FEET),
            new ClimatePreset(R.string.hvac_preset_warm_comfort, true, 24.0f, 24.0f, 4,
                    false, ClimateState.BLOW_FACE_FEET),
            new ClimatePreset(R.string.hvac_preset_defrost, true, 22.0f, 22.0f, 5,
                    false, ClimateState.BLOW_DEFROST),
            new ClimatePreset(R.string.hvac_preset_vent, true, 22.0f, 22.0f, 3,
                    false, ClimateState.BLOW_FACE),
            new ClimatePreset(R.string.hvac_preset_eco, true, 24.0f, 24.0f, 2,
                    true, ClimateState.BLOW_FACE)
    ));

    private ClimatePresets() {
    }

    /** 全部预设（只读，顺序即展示顺序）。 */
    public static List<ClimatePreset> all() {
        return PRESETS;
    }

    /** 预设条数。 */
    public static int count() {
        return PRESETS.size();
    }

    /**
     * 取第 {@code index} 个预设（0 起）。
     *
     * @param index 序号
     * @return 对应预设；越界返回 {@code null}
     */
    public static ClimatePreset at(int index) {
        if (index < 0 || index >= PRESETS.size()) {
            return null;
        }
        return PRESETS.get(index);
    }

    /** 自定义槽条数（与 {@link #CUSTOM_SLOT_COUNT} 同值，供界面直接取）。 */
    public static int customSlotCount() {
        return CUSTOM_SLOT_COUNT;
    }
}
