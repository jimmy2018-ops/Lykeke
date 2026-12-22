package com.lykeke.launcher.climate;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p>两件事：
 * <ol>
 *   <li><b>下发预设</b>：7 个预设一键组合下发；</li>
 *   <li><b>自定义槽</b>：把当前空调状态存进 3 个槽位，可覆盖、可回读，落盘。</li>
 * </ol>
 *
 * <p><b>不新增指令通道</b>：所有下发都走 {@link IHvacController} 的既有写入口
 * （{@code setPower / setTempDriver / setTempPassenger / setFanSpeed / setAc /
 * setBlowingMode}），与整屏面板、横向快控条是同一条通路、同一个单一真相源。
 * 本类自己一个字段都不存、一个值都不算，只做「取预设 → 逐项下发」。
 *
 * <p><b>落盘</b>：自定义槽每存一次即时 {@code commit()} 同步写入闪存，
 * 熄火即断电不丢。存的是与预设同构的 {@link ClimatePreset}（空调本体六项），
 * 不含座椅与循环——那两类不归「快速模式」管。
 *
 * <p><b>无数据降级</b>：槽位没存过或内容损坏时，回读返回 {@code false}、界面按空槽显示，
 * 不抛异常、不拿演示值冒充已存的档位。
 */
public final class ClimateQuickMode {

    /** 自定义槽的落盘键前缀，后接槽位号。 */
    public static final String SLOT_KEY_PREFIX = "climate_slot_";

    private static final String FIELD_SEP = ";";
    private static final String KV_SEP = "=";
    private static final String KV_POWER = "p";
    private static final String KV_DRIVER_TEMP = "dt";
    private static final String KV_PASSENGER_TEMP = "pt";
    private static final String KV_FAN = "f";
    private static final String KV_AC = "ac";
    private static final String KV_BLOW = "bm";

    private final IHvacController controller;
    private final ISettingsStore storage;

    /**
     * @param controller 空调写入口；为 null 时全部操作返回 false（不崩）
     * @param storage    自定义槽落盘源；为 null 时槽位只存内存、不持久化
     */
    public ClimateQuickMode(IHvacController controller, ISettingsStore storage) {
        this.controller = controller;
        this.storage = storage;
    }

    /**
     * 一键下发第 {@code index} 个预设。
     *
     * @param index 0 ~ {@link ClimatePresets#PRESET_COUNT}-1
     * @return true 表示取到预设并已下发；越界或无控制器返回 false
     */
    public boolean applyPreset(int index) {
        ClimatePreset preset = ClimatePresets.at(index);
        return preset != null && apply(preset);
    }

    /**
     * 把当前空调状态存进指定自定义槽（覆盖已有内容）。
     *
     * @param slot 0 ~ {@link ClimatePresets#CUSTOM_SLOT_COUNT}-1
     * @return true 表示已落盘
     */
    public boolean saveCurrentSlot(int slot) {
        if (!inSlotRange(slot) || controller == null || storage == null) {
            return false;
        }
        ClimateState state = controller.getState();
        ClimatePreset preset = new ClimatePreset(ClimatePreset.NO_NAME, state.power,
                state.driverTemp, state.passengerTemp, state.fanLevel, state.ac, state.blowMode);
        return storage.putString(slotKey(slot), serialize(preset));
    }

    /**
     * 回读指定自定义槽并下发。
     *
     * @param slot 0 ~ {@link ClimatePresets#CUSTOM_SLOT_COUNT}-1
     * @return true 表示槽里有可用数据并已下发；空槽 / 损坏 / 无控制器返回 false
     */
    public boolean recallSlot(int slot) {
        if (!inSlotRange(slot) || controller == null || storage == null) {
            return false;
        }
        String raw = storage.getString(slotKey(slot), null);
        ClimatePreset preset = deserialize(raw);
        return preset != null && apply(preset);
    }

    /** 指定槽位是否存过可用数据。 */
    public boolean hasSlot(int slot) {
        if (!inSlotRange(slot) || storage == null) {
            return false;
        }
        String raw = storage.getString(slotKey(slot), null);
        return raw != null && !raw.isEmpty() && deserialize(raw) != null;
    }

    /** 自定义槽条数。 */
    public int slotCount() {
        return ClimatePresets.CUSTOM_SLOT_COUNT;
    }

    /**
     * 把一份档位组合逐项下发到空调。
     *
     * <p>只走既有写入口，不做任何本地缓存；下发成功与否由 {@link IHvacController}
     * 的既有口径决定（写通路拒绝时本地状态不动）。
     *
     * @return true 表示已向控制器下发；无控制器返回 false
     */
    public boolean apply(ClimatePreset preset) {
        if (preset == null || controller == null) {
            return false;
        }
        controller.setPower(preset.power());
        controller.setTempDriver(HvacController.toTenths(preset.driverTemp()));
        controller.setTempPassenger(HvacController.toTenths(preset.passengerTemp()));
        controller.setFanSpeed(preset.fanLevel());
        controller.setAc(preset.ac());
        controller.setBlowingMode(preset.blowMode());
        return true;
    }

    private static boolean inSlotRange(int slot) {
        return slot >= 0 && slot < ClimatePresets.CUSTOM_SLOT_COUNT;
    }

    private static String slotKey(int slot) {
        return SLOT_KEY_PREFIX + slot;
    }

    /**
     * 序列化成紧凑 {@code k=v} 串。
     *
     * <p>温度存「半步数」整数（22.0 → 44），不用 {@code float} 文本，
     * 绕开个别 locale 下小数点变逗号导致反序列化静默失败的问题。
     */
    private static String serialize(ClimatePreset p) {
        StringBuilder sb = new StringBuilder(48);
        appendFlag(sb, KV_POWER, p.power());
        appendNum(sb, KV_DRIVER_TEMP, tempToHalfSteps(p.driverTemp()));
        appendNum(sb, KV_PASSENGER_TEMP, tempToHalfSteps(p.passengerTemp()));
        appendNum(sb, KV_FAN, p.fanLevel());
        appendFlag(sb, KV_AC, p.ac());
        appendNum(sb, KV_BLOW, p.blowMode());
        return sb.toString();
    }

    private static void appendFlag(StringBuilder sb, String key, boolean value) {
        appendKey(sb, key);
        sb.append(value ? 1 : 0);
    }

    private static void appendNum(StringBuilder sb, String key, int value) {
        appendKey(sb, key);
        sb.append(value);
    }

    private static void appendKey(StringBuilder sb, String key) {
        if (sb.length() > 0) {
            sb.append(FIELD_SEP);
        }
        sb.append(key).append(KV_SEP);
    }

    private static int tempToHalfSteps(float celsius) {
        return Math.round(celsius / ClimateState.TEMP_STEP);
    }

    /**
     * 反序列化；缺字段或数字损坏时返回 {@code null}，由调用方按空槽处理。
     */
    private static ClimatePreset deserialize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String[] parts = raw.split(FIELD_SEP, -1);
        Integer power = numberAt(parts, KV_POWER);
        Integer driverTemp = numberAt(parts, KV_DRIVER_TEMP);
        Integer passengerTemp = numberAt(parts, KV_PASSENGER_TEMP);
        Integer fan = numberAt(parts, KV_FAN);
        Integer ac = numberAt(parts, KV_AC);
        Integer blow = numberAt(parts, KV_BLOW);
        if (power == null || driverTemp == null || passengerTemp == null
                || fan == null || ac == null || blow == null) {
            return null;
        }
        return new ClimatePreset(ClimatePreset.NO_NAME, power != 0,
                halfStepsToTemp(driverTemp), halfStepsToTemp(passengerTemp),
                fan, ac != 0, blow);
    }

    private static float halfStepsToTemp(int halfSteps) {
        return ClimateState.clampTemp(halfSteps * ClimateState.TEMP_STEP);
    }

    /** 取 {@code key=value} 中的整数；找不到或不是整数时返回 {@code null}。 */
    private static Integer numberAt(String[] parts, String key) {
        String prefix = key + KV_SEP;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] != null && parts[i].startsWith(prefix)) {
                try {
                    return Integer.parseInt(parts[i].substring(prefix.length()));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }
        return null;
    }
}
