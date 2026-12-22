package com.lykeke.launcher.climate;

import android.content.Context;

import com.lykeke.launcher.data.EcarxSeatWriteChannel;
import com.lykeke.launcher.data.HvacWriteChannelImpl;
import com.lykeke.launcher.data.Hvac800Ids;
import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 空调同步框架实现（domain 层）。
 *
 * <p>本类是空调面板的唯一业务入口，三件事：
 * <ol>
 *   <li><b>状态</b>：温度 / 风量 / 吹风模式 / 内外循环 / 前后除霜 / 四座椅档位。
 *       14 个与 {@link ClimateState} 重合的字段直接委托给既有的
 *       {@link ClimateModel}（单一真相源，落盘、钳制、同步联动都在那里），
 *       本类不复制一份同样的字段。只有 {@code ClimateState} 尚未收录的
 *       <b>吹风模式</b>由本类自己保存。</li>
 *   <li><b>分档</b>：用 {@link ICapabilityGate#can(int)} 判定基础能力
 *       （{@link ICapabilityGate#FEATURE_BASE}），算出 {@link #getTier()}。
 *       不可用时面板整体置灰并给出 {@link #unavailableReason()}，不做静默失灵。</li>
 *   <li><b>同步</b>：监听 {@link ClimateModel} 的变更并统一广播给界面，
 *       真实信号源注入后（{@link ClimateModel#setSignalSource}）自动升到
 *       {@link #TIER_LIVE}，本类接口与界面都不用改。</li>
 * </ol>
 *
 * 面板改动从不落到车上。现在写方法统一走 {@link IHvacWriteChannel}：通路开了才真下发，
 * 没开就明确拒绝。**顺序是「先下发、成功才改本地」**——失败时本地一个字都不动，
 * 因此不存在需要回滚的中间态，也就不可能出现「界面显示改了、车上没改」的脏状态。
 * 反射一行都不在本类（分层红线）：字段编号 → 厂商方法名的映射在
 * {@code data/HvacWriteChannelImpl} 里，本类只说「哪个字段、什么值」。
 *
 * {@link ISeatWriteChannel}（{@code CarPropertyManager.setProperty} 路径，
 * 与空调的 setter 候选表不同型）。顺序与空调写一致：先下发、成功才改本地；
 * 失败只落一条告警，本地一个字不动。能力门（{@code FEATURE_CAR_CONTROL}）不开时
 * 注入 {@link ISeatWriteChannel#CLOSED}，写一律被拒，不伪造成功。
 *
 * 前两个是全新的状态字段，第三个从本类搬到 {@link ClimateState}（原来存在
 * {@link #KEY_BLOWING_MODE} 这个孤立 key 上，与其余空调状态不在一份快照里）。
 * 三者的写操作走<b>与其他字段完全同一套反射候选表</b>（{@code VendorApiCandidates}
 * 的字段 12 / 13 / 11），一个旁路都没有。
 *
 * <p><b>「不支持」要能被看见</b>：{@link #partAvailable(int)} 判「这一档在本机能不能真下发」，
 * 判据是「基础能力门可用 + 该字段的写方法确实存在」。界面据此置灰并给出
 * {@link #partReason(int)}，<b>置灰不隐藏</b>——藏起来会让用户以为本工程没做这一档。
 *
 * <p>老车机约束：每次状态变更都由 {@link ClimateModel} 走 commit() 同步落盘，
 * 熄火断电不丢。本类除失败告警外不写日志、不做任何网络外联。
 */
public final class HvacController implements IHvacController {

    public static final String KEY_BLOWING_MODE = "hvac_blowing_mode";

    /** 写失败时的日志 tag（只写字段名与原因，不写车辆标识）。 */
    private static final String TAG = "HvacWrite";

    /** 能力门不可用时的兜底文案（能力门对象缺失，无法问它要文案）。 */
    private static final String REASON_NO_GATE = "能力探测不可用，空调面板已置灰";

    private static volatile HvacController instance;

    /** 状态真相源：温度 / 风量 / 循环 / 除霜 / 座椅档位与落盘全在它那里。 */
    private final ClimateModel model;

    /** 能力门；为 null 视为不可用，防止漏注入时误开功能。 */
    private final ICapabilityGate gate;

    /** 只用于保存吹风模式；为 null 时退化为纯内存（演示态）。 */
    private final StorageRepository storage;

    /** 基础能力是否可用，构造时算一次。 */
    private final boolean supported;

    /**
     *
     * <p>类型是 {@link IHvacWriteChannel} 而不是实现类：本类属业务层，
     * 只认接口，反射与厂商 SDK 全在 {@code data/} 那一侧。
     */
    private final IHvacWriteChannel writeChannel;

    /**
     * 与空调写通路不同型。为 {@link ISeatWriteChannel#CLOSED} 时所有座椅写均被拒，
     * 返回"写通路未开启"，本地状态不动。
     */
    private final ISeatWriteChannel seatWriteChannel;

    private final List<HvacListener> listeners = new CopyOnWriteArrayList<HvacListener>();

    /** 把模型的变更转成界面回调；只注册一次，不随界面增删监听器重复注册。 */
    private final IClimateModel.ClimateListener bridge = new IClimateModel.ClimateListener() {
        @Override
        public void onClimateChanged(ClimateState state) {
            notifyChanged();
        }
    };

    /**
     * 座椅写通路默认为 {@link ISeatWriteChannel#CLOSED}。
     */
    public HvacController(ClimateModel model, ICapabilityGate gate, StorageRepository storage,
                          IHvacWriteChannel writeChannel) {
        this(model, gate, storage, writeChannel, ISeatWriteChannel.CLOSED);
    }

    /**
     *
     * @param model            状态真相源，为 null 时新建一个纯内存模型（演示态、不落盘）
     * @param gate             能力门，为 null 视为不可用
     * @param storage          旧吹风模式 key 的读取与清理用，可为 null
     * @param writeChannel     写通路，为 null 时所有写操作都在下发前被拒（本地状态不动）
     * @param seatWriteChannel 座椅写通路，为 null / CLOSED 时座椅写一律被拒
     */
    public HvacController(ClimateModel model, ICapabilityGate gate, StorageRepository storage,
                          IHvacWriteChannel writeChannel, ISeatWriteChannel seatWriteChannel) {
        this.model = model != null ? model : new ClimateModel();
        this.gate = gate;
        this.storage = storage;
        this.supported = gate != null && gate.can(ICapabilityGate.FEATURE_BASE);
        this.writeChannel = writeChannel;
        this.seatWriteChannel = seatWriteChannel != null ? seatWriteChannel : ISeatWriteChannel.CLOSED;
        migrateLegacyBlowingMode();
        this.model.addListener(bridge);
    }

    /**
     *
     * <p><b>为什么要有这一步</b>：那个 key 是「空调状态里唯一一个不在快照里的字段」，
     * （下次开机回到吹面）。搬完立刻删旧 key，避免下次开机又搬一遍把用户后来的选择顶掉。
     *
     * <p>只在快照仍是出厂吹风档时才搬：快照里已经有用户选的档位，说明新版本写过，
     * 以新版本为准。
     */
    private void migrateLegacyBlowingMode() {
        if (storage == null) {
            return;
        }
        int legacy = storage.getInt(KEY_BLOWING_MODE, ClimateState.BLOW_FACE);
        if (ClimateState.clampBlow(legacy) == ClimateState.BLOW_FACE) {
            return;     // 没存过 / 存的本来就是吹面：没有可搬的东西
        }
        if (model.getState().blowMode == ClimateState.BLOW_FACE) {
            model.setBlowMode(legacy);
        }
        storage.remove(KEY_BLOWING_MODE);
    }

    /**
     * 进程内单例：空调状态在多入口之间必须是同一份。
     *
     * @param context 为空时退化为纯演示态（不落盘）
     */
    public static HvacController getInstance(Context context) {
        if (instance == null) {
            synchronized (HvacController.class) {
                if (instance == null) {
                    ISeatWriteChannel seatCh = context != null
                            ? new EcarxSeatWriteChannel(context)
                            : ISeatWriteChannel.CLOSED;
                    instance = new HvacController(
                            ClimateModel.getInstance(context),
                            CapabilityGate.getInstance(),
                            context != null ? StorageRepository.getInstance(context) : null,
                            context != null ? new HvacWriteChannelImpl(context) : null,
                            seatCh);
                }
            }
        }
        return instance;
    }

    // ---------------- 分档 ----------------

    @Override
    public int getTier() {
        if (!supported) {
            return TIER_UNSUPPORTED;
        }
        return model.isDemoMode() ? TIER_DEMO : TIER_LIVE;
    }

    @Override
    public String unavailableReason() {
        if (supported) {
            return "";
        }
        return gate != null ? gate.reasonOf(ICapabilityGate.FEATURE_BASE) : REASON_NO_GATE;
    }

    // ---------------- 读 ----------------

    @Override
    public ClimateState getState() {
        return model.getState();
    }

    @Override
    public int getTempDriver() {
        return toTenths(model.getState().driverTemp);
    }

    @Override
    public int getTempPassenger() {
        return toTenths(model.getState().passengerTemp);
    }

    @Override
    public int getFanSpeed() {
        return model.getState().fanLevel;
    }

    @Override
    public int getBlowingMode() {
        return model.getState().blowMode;
    }

    @Override
    public boolean isEco() {
        return model.getState().eco;
    }

    @Override
    public boolean isMaxAc() {
        return model.getState().maxAc;
    }

    @Override
    public int getCirculation() {
        return model.getState().circulation ? CIRCULATION_INNER : CIRCULATION_OUTER;
    }

    @Override
    public boolean isDefrostFront() {
        return model.getState().defrostFront;
    }

    @Override
    public boolean isDefrostRear() {
        return model.getState().defrostRear;
    }


    /**
     * 所有写操作的唯一通道。
     *
     * <p><b>顺序不可换</b>：先下发，成功才改本地。反过来做（先改本地再下发）在失败时
     * 必须把整份快照倒回去，而 {@link ClimateModel} 的 setter 各有钳制与吸附，
     * 倒回原值不等于回到原状；先下发就没有「倒」这一步。
     *
     * <p><b>失败不留脏状态</b>：{@code send} 返回非 null 时本地一个字都不改，
     * 只落一条告警——界面因此停在旧值，与车上真实状态一致。
     *
     * @param field 要下发的字段，{@code IHvacWriteChannel.HvacWrite.FIELD_*} 之一
     * @param value 新值（布尔类字段用 1 / 0，温度用 0.1 ℃ 整数）
     * @param apply 下发成功后才执行的本地状态变更
     */
    private void write(int field, int value, Runnable apply) {
        if (!supported) {
            return;
        }
        String failure = writeChannel == null
                ? "写通路未接入" : writeChannel.send(new IHvacWriteChannel.HvacWrite(field, value));
        if (failure != null) {
            AppLog.w(TAG, "写未生效 字段=" + fieldNameOf(field) + " 原因=" + failure);
            return;
        }
        apply.run();
    }

    /** 布尔 → 契约里的整数值（1 开 / 0 关）；换算只在这一处。 */
    private static int flag(boolean on) {
        return on ? 1 : 0;
    }

    /** 字段编号的人话名；未知给「未知字段」（只用于日志，不进界面）。 */
    private static String fieldNameOf(int field) {
        return new IHvacWriteChannel.HvacWrite(field, 0).fieldName();
    }

    @Override
    public void setTempDriver(final int temp) {
        write(IHvacWriteChannel.HvacWrite.FIELD_TEMP_DRIVER, temp, new Runnable() {
            @Override
            public void run() {
                model.setDriverTemp(fromTenths(temp));
            }
        });
    }

    @Override
    public void setTempPassenger(final int temp) {
        write(IHvacWriteChannel.HvacWrite.FIELD_TEMP_PASSENGER, temp, new Runnable() {
            @Override
            public void run() {
                model.setPassengerTemp(fromTenths(temp));
            }
        });
    }

    @Override
    public void setFanSpeed(final int speed) {
        write(IHvacWriteChannel.HvacWrite.FIELD_FAN_SPEED, speed, new Runnable() {
            @Override
            public void run() {
                model.setFanLevel(speed);
            }
        });
    }

    @Override
    public void setPower(final boolean on) {
        write(IHvacWriteChannel.HvacWrite.FIELD_POWER, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setPower(on);
            }
        });
    }

    @Override
    public void setAc(final boolean on) {
        write(IHvacWriteChannel.HvacWrite.FIELD_AC, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setAc(on);
            }
        });
    }

    @Override
    public void setAuto(final boolean on) {
        write(IHvacWriteChannel.HvacWrite.FIELD_AUTO, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setAuto(on);
            }
        });
    }

    @Override
    public void setSync(final boolean on) {
        write(IHvacWriteChannel.HvacWrite.FIELD_SYNC, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setSync(on);
            }
        });
    }

    /**
     *
     * <p>先通过 {@link ISeatWriteChannel} 下发到车辆，成功（返回 null）才改本地快照。
     * 通路关闭时 {@link ISeatWriteChannel#CLOSED} 拒绝写并返回"写通路未开启"，
     * 本地状态不动——界面停在旧值，与车上一致。
     */
    @Override
    public void setSeatHeat(final int zone, final int level) {
        if (!supported) {
            return;
        }
        final int clamped = ClimateState.clampSeatLevel(level);
        String failure = seatWriteChannel.set(Hvac800Ids.SEAT_HEAT, zone, clamped);
        if (failure != null) {
            AppLog.w(TAG, "座椅加热写未生效 zone=" + zone + " 原因=" + failure);
            return;
        }
        model.setSeatHeat(zone, clamped);
    }

    /**
     *
     * <p>逻辑与 {@link #setSeatHeat} 对称，只换属性 ID 为 {@link Hvac800Ids#SEAT_VENT}。
     */
    @Override
    public void setSeatVent(final int zone, final int level) {
        if (!supported) {
            return;
        }
        final int clamped = ClimateState.clampSeatLevel(level);
        String failure = seatWriteChannel.set(Hvac800Ids.SEAT_VENT, zone, clamped);
        if (failure != null) {
            AppLog.w(TAG, "座椅通风写未生效 zone=" + zone + " 原因=" + failure);
            return;
        }
        model.setSeatVent(zone, clamped);
    }

    @Override
    public void toggleAc() {
        setAc(!model.getState().ac);
    }

    @Override
    public void toggleCirculation() {
        final boolean inner = !model.getState().circulation;
        write(IHvacWriteChannel.HvacWrite.FIELD_CIRCULATION, flag(inner), new Runnable() {
            @Override
            public void run() {
                model.setCirculation(inner);
            }
        });
    }

    @Override
    public void toggleDefrostFront() {
        final boolean on = !model.getState().defrostFront;
        write(IHvacWriteChannel.HvacWrite.FIELD_DEFROST_FRONT, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setDefrostFront(on);
            }
        });
    }

    @Override
    public void toggleDefrostRear() {
        final boolean on = !model.getState().defrostRear;
        write(IHvacWriteChannel.HvacWrite.FIELD_DEFROST_REAR, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setDefrostRear(on);
            }
        });
    }

    /**
     * 吹风模式：走与其他字段完全同一条写通路（字段 11），成功后落进快照。
     *
     * <p><b>最大制冷开启期间拒绝改吹风模式</b>：那段时间吹风由最大制冷锁死在吹面
     * （规则在 {@link ClimateState} 的构造期），界面也会把这一档置灰；这里再挡一次，
     * 免得别处的调用方绕过界面把状态改成自相矛盾的样子。
     */
    @Override
    public void setBlowingMode(final int mode) {
        if (!supported || model.getState().maxAc) {
            return;
        }
        final int clamped = clampBlowing(mode);
        if (clamped == model.getState().blowMode) {
            return;
        }
        write(IHvacWriteChannel.HvacWrite.FIELD_BLOWING_MODE, clamped, new Runnable() {
            @Override
            public void run() {
                model.setBlowMode(clamped);
            }
        });
    }

    @Override
    public void setEco(final boolean on) {
        if (!supported || on == model.getState().eco) {
            return;
        }
        write(IHvacWriteChannel.HvacWrite.FIELD_ECO, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setEco(on);
            }
        });
    }

    @Override
    public void setMaxAc(final boolean on) {
        if (!supported || on == model.getState().maxAc) {
            return;
        }
        write(IHvacWriteChannel.HvacWrite.FIELD_MAX_AC, flag(on), new Runnable() {
            @Override
            public void run() {
                model.setMaxAc(on);
            }
        });
    }


    /**
     * 这一档在本机能不能真下发。
     *
     * <p>判据两条，缺一不可：
     * <ol>
     *   <li>基础能力门可用（整块空调面板的先决条件）；</li>
     *   <li>该字段的厂商写方法确实存在——由 {@link IHvacWriteChannel#hasMethod(int)} 回答，
     *       反射探测在 data 层，本类一行 {@code Class.forName} 都不写。</li>
     * </ol>
     *
     * <p><b>为什么不是「试一次写看看成不成」</b>：那是拿用户的车做实验。
     * 方法在不在是纯查表，零副作用；写成不成要真改车上的设定。
     */
    @Override
    public boolean partAvailable(int part) {
        if (!supported || !isKnownPart(part)) {
            return false;
        }
        return writeChannel != null && writeChannel.hasMethod(fieldOf(part));
    }

    @Override
    public String partReason(int part) {
        if (!supported) {
            return unavailableReason();
        }
        if (!isKnownPart(part)) {
            return "档位编号不认识：" + part;
        }
        if (writeChannel == null) {
            return "写通路未接入";
        }
        if (writeChannel.hasMethod(fieldOf(part))) {
            return "";
        }
        return "该车型不支持：" + fieldNameOf(fieldOf(part));
    }

    /** 档位编号是否认识。 */
    private static boolean isKnownPart(int part) {
        return part == PART_ECO || part == PART_MAX_AC || part == PART_BLOW;
    }

    /** 档位 → 字段编号；只在这一个地方换算。 */
    private static int fieldOf(int part) {
        if (part == PART_ECO) {
            return IHvacWriteChannel.HvacWrite.FIELD_ECO;
        }
        if (part == PART_MAX_AC) {
            return IHvacWriteChannel.HvacWrite.FIELD_MAX_AC;
        }
        return IHvacWriteChannel.HvacWrite.FIELD_BLOWING_MODE;
    }

    // ---------------- 监听 ----------------

    @Override
    public void addListener(HvacListener l) {
        if (l == null) {
            return;
        }
        listeners.add(l);
        // 新注册者立刻拿到当前状态，界面不必再自己拉一次
        l.onHvacChanged();
    }

    @Override
    public void removeListener(HvacListener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    private void notifyChanged() {
        for (HvacListener l : listeners) {
            l.onHvacChanged();
        }
    }

    // ---------------- 内部：换算与落盘 ----------------

    /**
     * 摄氏度 → 0.1 ℃ 整数；22.5 ℃ → 225。
     *
     * <p>界面的旋钮回调拿到的是浮点温度，必须转成契约里的整数口径；
     * 换算规则只放在这里一处，界面不自己写 {@code Math.round(c * 10)}。
     */
    public static int toTenths(float celsius) {
        return Math.round(celsius * 10f);
    }

    /** 0.1 ℃ 整数 → 摄氏度；钳制与 0.5 ℃ 吸附由 {@link ClimateModel} 负责。 */
    private static float fromTenths(int tenths) {
        return tenths / 10f;
    }

    /**
     * 吹风模式钳制到 {@link #BLOWING_FACE} ~ {@link #BLOWING_DEFROST}。
     *
     * <p>实现直接委托 {@link ClimateState#clampBlow(int)}：钳制规则只写一处，
     * 快照与控制器不会各拦一个边界。
     */
    static int clampBlowing(int mode) {
        return ClimateState.clampBlow(mode);
    }
}
