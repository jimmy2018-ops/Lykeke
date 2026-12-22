package com.lykeke.launcher.climate;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p>3 个记忆槽，用户把当前四路加热 / 通风档位存进槽位，之后可回读；存取都即时落盘，
 * 熄火即断电不丢。槽位可覆盖（再存一次即替换）。
 *
 * <p><b>调用走现有座椅信号出口</b>：回读时通过 {@link IHvacController#setSeatHeat} /
 * {@link IHvacController#setSeatVent} 下发，与整屏面板的座椅档位是同一条通路，
 * <b>不新增任何指令通道</b>。
 *
 * {@link ISeatWriteChannel#isOpen()} 的检查——读通路能用不代表写通路开着，
 * 两者都开才允许存取座椅记忆，否则界面置灰并给出"写通路未开启"原因。
 * 信号源缺失时 {@link #unavailableReason()} 给出"本机没有座椅加热通风信号"，
 * 界面据此置灰。不静默失败、不假装存进去了。
 */
public final class SeatMemoryStore {

    /** 记忆槽位数。 */
    public static final int SLOT_COUNT = 3;

    /** 记忆的落盘键前缀，后接槽位号。 */
    public static final String SLOT_KEY_PREFIX = "seat_memory_";

    private static final String FIELD_SEP = ";";
    private static final String KV_SEP = "=";
    private static final String KV_HEAT_DRIVER = "hd";
    private static final String KV_HEAT_PASSENGER = "hp";
    private static final String KV_VENT_DRIVER = "vd";
    private static final String KV_VENT_PASSENGER = "vp";

    private final IHvacController controller;
    private SeatSignalSource seatSource;
    private ISeatWriteChannel seatWriteChannel;
    private final ISettingsStore storage;

    /**
     * @param controller       座椅写入口；为 null 时下发一律不生效
     * @param seatSource       座椅信号源；为 null 时按不可用处理
     * @param storage          槽位落盘源；为 null 时槽位只存内存、不持久化
     */
    public SeatMemoryStore(IHvacController controller, SeatSignalSource seatSource,
                           ISettingsStore storage) {
        this.controller = controller;
        this.seatSource = seatSource != null ? seatSource : SeatSignalSource.UNAVAILABLE;
        this.seatWriteChannel = ISeatWriteChannel.CLOSED;
        this.storage = storage;
    }

    /** 本机是否具备座椅信号且写通路已开。 */
    public boolean isAvailable() {
        return seatSource.isReady() && seatWriteChannel.isOpen();
    }

    /**
     * 换装座椅信号源（将来探到真实座椅通道后注入）。
     *
     * @param source 新信号源；null 回落到 {@link SeatSignalSource#UNAVAILABLE}
     */
    public void setSignalSource(SeatSignalSource source) {
        this.seatSource = source != null ? source : SeatSignalSource.UNAVAILABLE;
    }

    /** 座椅信号缺失时给人话原因；可用时返回空串。 */
    public String unavailableReason() {
        if (isAvailable()) {
            return "";
        }
        if (!seatSource.isReady()) {
            return "本机没有座椅加热通风信号";
        }
        return "座椅写通路未开启";
    }

    /**
     *
     * @param channel 新写通路；null 回落到 {@link ISeatWriteChannel#CLOSED}
     */
    public void setSeatWriteChannel(ISeatWriteChannel channel) {
        this.seatWriteChannel = channel != null ? channel : ISeatWriteChannel.CLOSED;
    }

    /**
     * 把当前四路加热 / 通风档位存进指定槽位（覆盖已有内容）。
     *
     * @param slot 0 ~ {@link #SLOT_COUNT}-1
     * @return true 表示已落盘
     */
    public boolean saveCurrent(int slot) {
        if (!inRange(slot) || !isAvailable() || storage == null || controller == null) {
            return false;
        }
        ClimateState state = controller.getState();
        SeatMemory memory = new SeatMemory(state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger);
        return storage.putString(slotKey(slot), serialize(memory));
    }

    /**
     * 回读指定槽位并下发到座椅。
     *
     * @param slot 0 ~ {@link #SLOT_COUNT}-1
     * @return true 表示槽里有可用数据并已下发；空槽 / 损坏 / 无控制器 / 不可用时返回 false
     */
    public boolean recall(int slot) {
        if (!inRange(slot) || !isAvailable() || storage == null || controller == null) {
            return false;
        }
        String raw = storage.getString(slotKey(slot), null);
        SeatMemory memory = deserialize(raw);
        return memory != null && apply(memory);
    }

    /** 指定槽位是否存过可用数据。 */
    public boolean hasSlot(int slot) {
        if (!inRange(slot) || storage == null) {
            return false;
        }
        String raw = storage.getString(slotKey(slot), null);
        return raw != null && !raw.isEmpty() && deserialize(raw) != null;
    }

    /**
     * 把一份加热 / 通风档位下发到既有座椅出口。
     *
     * @return true 表示已向控制器下发；无控制器返回 false
     */
    public boolean apply(SeatMemory memory) {
        if (memory == null || controller == null) {
            return false;
        }
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, memory.heatDriver());
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, memory.heatPassenger());
        controller.setSeatVent(ClimateState.ZONE_DRIVER, memory.ventDriver());
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, memory.ventPassenger());
        return true;
    }

    private static boolean inRange(int slot) {
        return slot >= 0 && slot < SLOT_COUNT;
    }

    private static String slotKey(int slot) {
        return SLOT_KEY_PREFIX + slot;
    }

    private static String serialize(SeatMemory m) {
        return KV_HEAT_DRIVER + KV_SEP + m.heatDriver()
                + FIELD_SEP + KV_HEAT_PASSENGER + KV_SEP + m.heatPassenger()
                + FIELD_SEP + KV_VENT_DRIVER + KV_SEP + m.ventDriver()
                + FIELD_SEP + KV_VENT_PASSENGER + KV_SEP + m.ventPassenger();
    }

    /** 反序列化；缺字段或数字损坏时返回 {@code null}，由调用方按空槽处理。 */
    private static SeatMemory deserialize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        Integer[] values = new Integer[4];
        String[] keys = {KV_HEAT_DRIVER, KV_HEAT_PASSENGER, KV_VENT_DRIVER, KV_VENT_PASSENGER};
        String[] parts = raw.split(FIELD_SEP, -1);
        for (int i = 0; i < parts.length && i < keys.length; i++) {
            String prefix = keys[i] + KV_SEP;
            if (parts[i] != null && parts[i].startsWith(prefix)) {
                values[i] = parseInt(parts[i].substring(prefix.length()));
            }
        }
        for (int i = 0; i < values.length; i++) {
            if (values[i] == null) {
                return null;
            }
        }
        return new SeatMemory(values[0], values[1], values[2], values[3]);
    }

    private static Integer parseInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
