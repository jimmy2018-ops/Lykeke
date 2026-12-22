package com.lykeke.launcher.tire;

import android.content.Context;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.storage.StorageRepository;

/**
 * 胎压模块的本机配置落盘（domain 层）。
 *
 * <p>只存两样东西：OBD 蓝牙适配器地址、胎压分级阈值。
 * 落盘统一走 {@link StorageRepository}，它内部是 {@code commit()} 同步写 ——
 * 车机熄火即断电，异步写会丢配置。
 *
 * <p>阈值默认值直接取自 {@link CardStateMapper} 的四条常量，不另抄一份数字：
 * 本类只负责「用户改过就用用户的，没改过就用卡片族默认值」，判定逻辑仍只有
 * {@link CardStateMapper} 一处。
 */
public final class TireSettings {

    /** OBD 蓝牙适配器（ELM327）的已配对设备地址。 */
    public static final String KEY_OBD_ADDRESS = "tire_obd_address";

    /** 胎压四级阈值，格式 {@code 危险下限,警告下限,正常上限,警告上限}（bar）。 */
    public static final String KEY_THRESHOLDS = "tire_thresholds";

    public static final String KEY_UNIT = "tire_unit";

    /** 未配置地址时返回的空串，避免调用方到处判 null。 */
    public static final String NO_ADDRESS = "";

    /** 阈值文本的分隔符。 */
    private static final String SEPARATOR = ",";

    private TireSettings() {
    }

    // ---------------- OBD 蓝牙地址 ----------------

    /** 已保存的 OBD 地址；未配置返回空串而不是 null。 */
    public static String obdAddress(Context ctx) {
        return trim(store(ctx).getString(KEY_OBD_ADDRESS, NO_ADDRESS));
    }

    /** 写 OBD 地址；传空串表示清除。立即同步落盘。 */
    public static void setObdAddress(Context ctx, String address) {
        store(ctx).putString(KEY_OBD_ADDRESS, trim(address));
    }

    // ---------------- 胎压阈值 ----------------

    /**
     * 当前生效的四条阈值；未配置或存坏了都回退到 {@link CardStateMapper} 的默认常量。
     */
    public static Thresholds thresholds(Context ctx) {
        Thresholds parsed = Thresholds.parse(store(ctx).getString(KEY_THRESHOLDS, ""));
        return parsed != null ? parsed : Thresholds.defaults();
    }

    /**
     * 写入阈值。四条阈值必须构成合法区间（见 {@link Thresholds#isValid()}），
     * 非法整组丢弃、不落盘，免得把「危险下限高于警告下限」这种配置写进闪存。
     *
     * @return true 表示已落盘
     */
    public static boolean setThresholds(Context ctx, Thresholds value) {
        if (value == null || !value.isValid()) {
            return false;
        }
        return store(ctx).putString(KEY_THRESHOLDS, value.toText());
    }

    // ---------------- 显示单位 ----------------

    /**
     *
     * <p><b>出厂默认 bar</b>：老用户升级后看到的数字与从前逐位相同，行为零变化。
     * 存坏了（越界整数、非整数类型）一律回退 bar，不抛异常——单位读错不该让桌面崩。
     *
     * @return {@link CardStateMapper#UNIT_BAR} / {@link CardStateMapper#UNIT_PSI}
     *         / {@link CardStateMapper#UNIT_KPA}
     */
    public static int unit(Context ctx) {
        return unitOf(store(ctx));
    }

    /**
     * 写入显示单位并立即同步落盘。
     *
     * <p>非法单位整笔丢弃、不落盘：写进去再读回来又回退，只会让界面与盘上各说各话。
     *
     * @param unit {@link CardStateMapper#UNIT_BAR} 等三个常量之一
     * @return true 表示已落盘
     */
    public static boolean setUnit(Context ctx, int unit) {
        return writeUnit(store(ctx), unit);
    }

    /**
     * 单位读法（包私有，供 JVM 单测直接注入存储源）。
     *
     * <p>公共入口 {@link #unit(Context)} 与它之后的所有逻辑完全一致：那一句只是
     * 「从 Context 取存储源」，取完就交给这里。这样「存坏了回退 bar」这条判据
     * 能在没有 {@code Context} 的单测里被验证，而不是只能靠读源码确认。
     *
     * @param repository 存储源；null 时返回出厂档
     */
    static int unitOf(StorageRepository repository) {
        if (repository == null) {
            return CardStateMapper.UNIT_BAR;
        }
        int stored = repository.getInt(KEY_UNIT, CardStateMapper.UNIT_BAR);
        return CardStateMapper.isValidUnit(stored) ? stored : CardStateMapper.UNIT_BAR;
    }

    /**
     * 单位写法（包私有，同 {@link #unitOf(StorageRepository)}）。
     *
     * @param repository 存储源；null 时写失败
     * @param unit       目标单位
     * @return true 表示已落盘
     */
    static boolean writeUnit(StorageRepository repository, int unit) {
        if (repository == null || !CardStateMapper.isValidUnit(unit)) {
            return false;
        }
        return repository.putInt(KEY_UNIT, unit);
    }

    // ---------------- 内部 ----------------

    private static StorageRepository store(Context ctx) {
        return StorageRepository.getInstance(ctx);
    }

    private static String trim(String s) {
        return s == null ? NO_ADDRESS : s.trim();
    }

    /**
     * 胎压四级阈值（bar，不可变值对象）。
     *
     * <p>与 {@link CardStateMapper} 的判定顺序一一对应：
     * {@code <危险下限} 或 {@code >警告上限} 为危险；{@code <警告下限} 或
     * {@code >正常上限} 为警告；其余为正常。阈值本身不参与「离线」判定 ——
     * 没有读数就是离线，跟阈值无关。
     */
    public static final class Thresholds {

        /** 危险下限（bar）：严格低于该值判危险。 */
        public final float dangerLowBar;

        /** 警告下限（bar）：严格低于该值判警告。 */
        public final float warnLowBar;

        /** 正常上限（bar）：小于等于该值判正常。 */
        public final float normalHighBar;

        /** 警告上限（bar）：小于等于该值判警告，高于该值判危险。 */
        public final float warnHighBar;

        public Thresholds(float dangerLowBar, float warnLowBar, float normalHighBar, float warnHighBar) {
            this.dangerLowBar = dangerLowBar;
            this.warnLowBar = warnLowBar;
            this.normalHighBar = normalHighBar;
            this.warnHighBar = warnHighBar;
        }

        /** 卡片族默认阈值，取自 {@link CardStateMapper} 的常量。 */
        public static Thresholds defaults() {
            return new Thresholds(CardStateMapper.TIRE_DANGER_LOW_BAR, CardStateMapper.TIRE_WARN_LOW_BAR,
                    CardStateMapper.TIRE_NORMAL_HIGH_BAR, CardStateMapper.TIRE_WARN_HIGH_BAR);
        }

        /** 四条阈值是否构成合法且非退化的区间；NaN 与乱序一律非法。 */
        public boolean isValid() {
            if (Float.isNaN(dangerLowBar) || Float.isNaN(warnLowBar)
                    || Float.isNaN(normalHighBar) || Float.isNaN(warnHighBar)) {
                return false;
            }
            return dangerLowBar > 0f
                    && dangerLowBar < warnLowBar
                    && warnLowBar < normalHighBar
                    && normalHighBar < warnHighBar;
        }

        /** 落盘文本：{@code 危险下限,警告下限,正常上限,警告上限}。 */
        public String toText() {
            return dangerLowBar + SEPARATOR + warnLowBar + SEPARATOR + normalHighBar + SEPARATOR + warnHighBar;
        }

        /**
         * 解析落盘文本；字段数不对、不是数字或区间非法时返回 null，
         * 由调用方回退默认值，不抛异常、不编造阈值。
         */
        public static Thresholds parse(String text) {
            if (text == null) {
                return null;
            }
            String[] parts = text.split(SEPARATOR);
            if (parts.length != 4) {
                return null;
            }
            try {
                Thresholds parsed = new Thresholds(Float.parseFloat(parts[0].trim()),
                        Float.parseFloat(parts[1].trim()),
                        Float.parseFloat(parts[2].trim()),
                        Float.parseFloat(parts[3].trim()));
                return parsed.isValid() ? parsed : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
