package com.lykeke.launcher.hud;

import android.content.Context;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * HUD 配置实现（domain 层，P2-1，对应 docs/ARCHITECTURE.md §2.11）。
 *
 * <p>补的是这一段缺口：{@link HudSettings} 的 {@code setSppAddress} / {@code setBleAddress}
 * 原本全工程零调用方，而 {@code desktop/HudHost.start()} 第一句就是「没地址就返回」，
 * 于是桌面上的 HUD 永远不连接。本类把「用户在设置页选的设备」真正落盘，
 * 桌面据此自动连。
 *
 * <p><b>不另存一份地址</b>：两个地址全部经 {@link AddressPort} 委托给既有
 * {@link HudSettings} 读写，本类只新增一个自动连开关。
 * 落盘仍走 {@link StorageRepository}（内部 {@code commit()} 同步写），熄火断电不丢配置。
 *
 * <p><b>校验唯一口径</b>：{@link #isValidAddress(String)} 是全工程唯一的 MAC 格式判定，
 * 设置页与保存入口都调它，不允许第二份。非法输入 {@link #save} 返回 false，
 * 且<b>一个字段都不写</b>（先全部校验，再统一写）。
 *
 * <p><b>选路唯一口径</b>：{@link #channelOf} 与 {@code HudController} 的选路判定同序
 * （BLE 优先 + 能力门 + 回落 SPP），设置页预览与 {@link #effectiveChannel()} 都走它。
 *
 * <p>日志：本类不打日志。蓝牙地址属可识别信息，一旦进日志就没法回收。
 */
public final class HudSettingsStore implements IHudSettings {

    /** 落盘 key：桌面是否自动连接 HUD。键缺失按 true —— 老用户升级不能因为新开关断掉自动连。 */
    public static final String KEY_AUTO_CONNECT = "hud_auto_connect";

    /** 合法 MAC：6 组 2 位十六进制、冒号分隔，大小写都认。 */
    private static final Pattern ADDRESS = Pattern.compile("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$");

    /** 地址读写出口：生产实现转手给 {@link HudSettings}，单测换成内存桩。 */
    public interface AddressPort {
        /** 已保存的 SPP 地址，未配置返回空串。 */
        String sppAddress();

        /** 已保存的 BLE 地址，未配置返回空串。 */
        String bleAddress();

        /**
         * 写 SPP 地址，空串表示清除。
         *
         * @return true 已落盘；false 写失败（调用方须据此告知用户，不能当成功）
         */
        boolean setSppAddress(String address);

        /**
         * 写 BLE 地址，空串表示清除。
         *
         * @return true 已落盘；false 写失败
         */
        boolean setBleAddress(String address);
    }

    private final AddressPort addresses;
    private final ISettingsStore storage;
    private final ICapabilityGate gate;

    /**
     * @param addresses 地址读写出口，不可为 null
     * @param storage   配置存取口（自动连开关），不可为 null
     * @param gate      能力门；null 视为不支持 BLE，与 {@code HudController} 同口径
     */
    public HudSettingsStore(AddressPort addresses, ISettingsStore storage, ICapabilityGate gate) {
        if (addresses == null || storage == null) {
            throw new IllegalArgumentException("HUD 配置需要地址出口与存储口");
        }
        this.addresses = addresses;
        this.storage = storage;
        this.gate = gate;
    }

    /**
     * 生产装配：地址走既有 {@link HudSettings}，开关走数据层存储，能力门取进程单例。
     *
     * @param context 任意 Context，内部只取应用上下文
     */
    public static HudSettingsStore create(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("HUD 配置需要 Context");
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new HudSettingsStore(new ContextAddressPort(app),
                SettingsStores.adapt(StorageRepository.getInstance(app)),
                CapabilityGate.getInstance());
    }

    // ---------------- 读写 ----------------

    @Override
    public HudConfig load() {
        return new HudConfig(addresses.sppAddress(), addresses.bleAddress(),
                storage.getBoolean(KEY_AUTO_CONNECT, true));
    }

    @Override
    public boolean save(HudConfig config) {
        if (config == null) {
            return false;
        }
        String spp = normalizeAddress(config.sppAddress);
        String ble = normalizeAddress(config.bleAddress);
        if (!isBlankOrValid(spp) || !isBlankOrValid(ble)) {
            return false;
        }
        // 三次写入都可能各自失败（StorageRepository 的 putXxx 是 boolean），
        // 必须逐项累积而不是只返回最后一次：否则地址写成功、开关写失败时，
        // 界面会收到 true 以为什么都成了，实际开关值是旧的。
        boolean ok = addresses.setSppAddress(spp);
        ok &= addresses.setBleAddress(ble);
        ok &= storage.putBoolean(KEY_AUTO_CONNECT, config.autoConnect);
        return ok;
    }

    @Override
    public void clear() {
        addresses.setSppAddress("");
        addresses.setBleAddress("");
        // 删键而不是写 true：下次读到的是默认值，行为与「从未配置过」完全一致
        storage.remove(KEY_AUTO_CONNECT);
    }

    @Override
    public int effectiveChannel() {
        return channelOf(load(), gate);
    }

    // ---------------- 选路（唯一口径） ----------------

    /**
     * 按配置与能力门回答「会走哪条通道」，与 {@code HudController} 的选路同序：
     * 有能力 + 有 BLE 地址 → BLE；否则有 SPP 地址 → SPP；都没有 → NONE。
     *
     * 原先直接问系统能力 {@code FEATURE_HUD_BLE}，跳过业务台账——
     * 登记号 1002 因此零生产消费。两层分工：业务功能点回答「这一档能力在这个功能上
     * 要不要用」，系统能力回答「这台车有没有」。将来若要在某平台上禁用 BLE 这一档
     * （而版本仍够），改台账即可，不必再找本方法。
     *
     * @param config 配置快照，null 当作全空
     * @param gate   能力门，null 当作不支持 BLE
     */
    public static int channelOf(HudConfig config, ICapabilityGate gate) {
        if (config == null) {
            return CHANNEL_NONE;
        }
        boolean bleCapable = gate != null
                && FeatureAccess.canOpen(FeatureFlags.FEATURE_HUD_BLE, gate);
        if (bleCapable && !config.bleAddress.isEmpty()) {
            return CHANNEL_BLE;
        }
        return config.sppAddress.isEmpty() ? CHANNEL_NONE : CHANNEL_SPP;
    }

    // ---------------- 推送后记住设备 ----------------

    /**
     * 工具箱里当场推送成功后调用：把这台设备记成 HUD 配置，桌面下次可见时据此自动连。
     *
     * <p>原来选完就丢，是「配了永远不连」的一半原因。工具箱的推送固定走 SPP，
     * 所以写 SPP 地址并<b>清掉 BLE 地址</b> —— 一台 HUD 只走一条通道，留着旧 BLE 地址
     * 会让桌面优先连到另一台设备，跟用户刚推的这台对不上。
     *
     * <p>自动连开关沿用用户当前设置，本方法不擅自打开或关掉。
     *
     * @param settings 配置契约；null 时什么都不做
     * @param address  刚推送成功的设备地址；非法时静默跳过，不写脏配置
     * @return true 已写入；false 未写（入参为空或地址非法）
     */
    public static boolean rememberPushedDevice(IHudSettings settings, String address) {
        if (settings == null || !isValidAddress(address)) {
            return false;
        }
        IHudSettings.HudConfig now = settings.load();
        return settings.save(new IHudSettings.HudConfig(address, "", now.autoConnect));
    }

    // ---------------- 校验（唯一口径） ----------------

    /**
     * 地址是否是 {@code AA:BB:CC:DD:EE:FF} 形态。
     *
     * <p>不做 trim、不把空串当合法：空串表示「未配置」，由调用方自己决定怎么处理。
     *
     * @param address 待校验地址，null 返回 false
     */
    public static boolean isValidAddress(String address) {
        return address != null && ADDRESS.matcher(address).matches();
    }

    /** 保存入口用：空串合法（未配置），非空必须过 {@link #isValidAddress}。 */
    private static boolean isBlankOrValid(String address) {
        return address.isEmpty() || isValidAddress(address);
    }

    /** 统一大写后落盘，避免同一台设备因大小写不同被当成两个地址。 */
    public static String normalizeAddress(String address) {
        return address == null ? "" : address.trim().toUpperCase(Locale.US);
    }

    /** 生产地址出口：全部转手给既有的 {@link HudSettings}，本类不缓存任何地址。 */
    private static final class ContextAddressPort implements AddressPort {

        private final Context context;

        ContextAddressPort(Context context) {
            this.context = context;
        }

        @Override
        public String sppAddress() {
            return HudSettings.sppAddress(context);
        }

        @Override
        public String bleAddress() {
            return HudSettings.bleAddress(context);
        }

        /**
         * 转手给 {@link HudSettings#setSppAddress}，再用回读确认是否真的写进去了。
         *
         * <p>为什么回读而不是改 {@link HudSettings} 的签名：那是既有公开面（{@code HudHost}
         * 等已在用），派单明令不许动。回读是唯一能不越界又拿到「写成功没有」事实的办法；
         * 底层是 {@code commit()} 同步写，写完立刻读必然拿到新值，不存在读到旧值的窗口。
         */
        @Override
        public boolean setSppAddress(String address) {
            HudSettings.setSppAddress(context, address);
            return same(HudSettings.sppAddress(context), address);
        }

        @Override
        public boolean setBleAddress(String address) {
            HudSettings.setBleAddress(context, address);
            return same(HudSettings.bleAddress(context), address);
        }

        /** 回读比对：两边都按落盘口径归一化（trim + 大写）后再比。 */
        private static boolean same(String readBack, String written) {
            return normalizeAddress(readBack).equals(normalizeAddress(written));
        }
    }
}
