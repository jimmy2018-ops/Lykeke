package com.lykeke.launcher.ui;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.tire.TireSettings;

import java.util.Locale;

/**
 * 胎压设置页的编辑草稿（UI 表现层，纯 Java，零 android import，可 JVM 单测）。
 *
 * <p>照 {@code Camera360SettingsDraft} / {@code HudSettingsDraft} 的范式：把
 * 「输入框里的四个数字能不能存」「显示单位和 bar 之间怎么换」从 View 里搬出来，
 * 页面类只做「绑事件 + 刷界面」。
 *
 * <p><b>校验口径只有一处</b>：合法与否一律由 {@link TireSettings.Thresholds#isValid()}
 * 判定，本类<b>不另写一套规则</b>。本类多做的那一点只是「说清是哪一条不对」——
 * 它只在 {@code isValid()} 已经返回 false 之后才跑，用来挑一句人话，
 * 永远不可能把非法值放行（{@link #check} 的成功路径就是 {@code isValid()} 为真）。
 *
 * <p><b>为什么单位换算也放在这里</b>：落盘值恒为 bar（见 {@code TireSettings.KEY_THRESHOLDS}），
 * 界面按 {@code TireSettings.unit()} 显示。若换算写在页面里，「显示」与「存」就会各有
 * 一份口径，测不了也容易分叉；放在本类，一条单测就能钉住「显示出来再存回去还是同一个值」。
 */
public final class TireSettingsDraft {

    /** 四个阈值字段的固定顺序，与 {@link TireSettings.Thresholds} 的构造参数一一对应。 */
    public static final int FIELD_DANGER_LOW = 0;
    public static final int FIELD_WARN_LOW = 1;
    public static final int FIELD_NORMAL_HIGH = 2;
    public static final int FIELD_WARN_HIGH = 3;

    /** 字段数：阈值是四个，不是三个。 */
    public static final int FIELD_COUNT = 4;

    /** 校验通过。 */
    public static final int ERROR_NONE = 0;
    /** 该字段不是有限数字（空串、字母、NaN、Infinity 都算）。 */
    public static final int ERROR_NOT_NUMBER = 1;
    /** 该字段不大于 0。 */
    public static final int ERROR_NOT_POSITIVE = 2;
    /** 该字段不小于下一档（严格递增被破坏，含「相等」）。 */
    public static final int ERROR_ORDER = 3;
    /**
     * 兜底：{@code isValid()} 判非法，但上面三条都没命中。
     *
     * <p>当前的 {@code isValid()} 下走不到这里（正数 + 严格递增就是它的全部条件）；
     * 留这一档是为了哪天 {@code isValid()} 加了新规则时，界面仍能说「没通过校验」
     * 而不是静默失败——那才是真正的坏结果。
     */
    public static final int ERROR_INVALID = 4;

    private final int unit;
    private final String[] fields = new String[FIELD_COUNT];
    private String address;

    /**
     * @param unit       显示单位（{@code CardStateMapper.UNIT_*}）；非法值按 bar
     * @param address    已保存的 OBD 地址；null 按空串
     * @param thresholds 已保存的阈值；null 按出厂默认
     */
    public TireSettingsDraft(int unit, String address, TireSettings.Thresholds thresholds) {
        this.unit = CardStateMapper.isValidUnit(unit) ? unit : CardStateMapper.UNIT_BAR;
        this.address = address == null ? "" : address;
        restoreTo(thresholds == null ? TireSettings.Thresholds.defaults() : thresholds);
    }

    // ---------------- 读 ----------------

    /** 显示单位（恒为三个合法值之一）。 */
    public int unit() {
        return unit;
    }

    /** 单位的显示名（{@code bar} / {@code psi} / {@code kPa}），取自 {@link CardStateMapper} 唯一一处。 */
    public String unitLabel() {
        return CardStateMapper.unitLabel(unit);
    }

    /** OBD 地址的当前输入值（未 trim，保存时由 {@code TireSettings} 自己 trim）。 */
    public String address() {
        return address;
    }

    /**
     * 第 {@code index} 档阈值的显示文本（按当前单位换算后保留一位小数）。
     *
     * @param index 字段下标，越界返回空串
     */
    public String fieldText(int index) {
        return index >= 0 && index < FIELD_COUNT ? fields[index] : "";
    }

    // ---------------- 改 ----------------

    /** 写地址输入值；null 按空串。 */
    public void setAddress(String value) {
        address = value == null ? "" : value;
    }

    /**
     * 写第 {@code index} 档阈值的输入文本；下标越界忽略。
     *
     * <p>不做任何清洗：用户输入什么就存什么，校验留到 {@link #validate()}，
     * 这样「输错了」能被如实指出来，而不是被悄悄改掉。
     */
    public void setFieldText(int index, String text) {
        if (index >= 0 && index < FIELD_COUNT) {
            fields[index] = text == null ? "" : text;
        }
    }

    /** 四个字段回到出厂阈值（不落盘，仍需用户按保存）。 */
    public void restoreDefaults() {
        restoreTo(TireSettings.Thresholds.defaults());
    }

    // ---------------- 校验 ----------------

    /** 用当前四个字段跑一次校验（转发 {@link #check}，规则本体只在那里）。 */
    public Check validate() {
        return check(unit, fields[0], fields[1], fields[2], fields[3]);
    }

    /**
     * 校验四个输入文本并换算成 bar（纯函数，单测直接调它，不碰 View）。
     *
     * <p>成功与否<b>只由 {@link TireSettings.Thresholds#isValid()} 决定</b>；
     * 失败时才继续判断「说哪一句」，因此不存在「本类说合法、isValid 说非法」的分叉。
     *
     * @param unit      显示单位；非法按 bar
     * @param dangerLow 危险下限的输入文本
     * @param warnLow   警告下限的输入文本
     * @param normalHigh 正常上限的输入文本
     * @param warnHigh  警告上限的输入文本
     * @return 校验结果；成功时 {@link Check#thresholds} 是按 bar 存的值
     */
    public static Check check(int unit, String dangerLow, String warnLow,
                              String normalHigh, String warnHigh) {
        int readableUnit = CardStateMapper.isValidUnit(unit) ? unit : CardStateMapper.UNIT_BAR;
        String[] texts = {dangerLow, warnLow, normalHigh, warnHigh};
        float[] bars = new float[FIELD_COUNT];
        for (int i = 0; i < FIELD_COUNT; i++) {
            Float value = parse(texts[i]);
            if (value == null) {
                return Check.failure(ERROR_NOT_NUMBER, i, -1);
            }
            bars[i] = CardStateMapper.convertToBar(value.floatValue(), readableUnit);
        }
        TireSettings.Thresholds candidate = new TireSettings.Thresholds(
                bars[0], bars[1], bars[2], bars[3]);
        if (!candidate.isValid()) {
            return diagnose(bars);
        }
        return Check.success(candidate);
    }

    // ---------------- 内部 ----------------

    /** 用一组阈值填满四个字段（按当前单位换算显示）。 */
    private void restoreTo(TireSettings.Thresholds thresholds) {
        float[] bars = {
                thresholds.dangerLowBar, thresholds.warnLowBar,
                thresholds.normalHighBar, thresholds.warnHighBar,
        };
        for (int i = 0; i < FIELD_COUNT; i++) {
            fields[i] = format(CardStateMapper.convertBarTo(bars[i], unit));
        }
    }

    /** 保留一位小数：psi 与 kPa 的整数部分大，一位小数已经能看清 0.1 档的差别。 */
    private static String format(float value) {
        return String.format(Locale.US, "%.1f", value);
    }

    /**
     * 解析一个输入文本；空串、字母、NaN、Infinity 一律返回 null（= 不是数字）。
     *
     * <p>不用裸 {@code Float.parseFloat}：它接受 {@code "NaN"} / {@code "Infinity"} /
     * {@code "1.8f"} 这些写法，而 {@code NaN} 会让后面的比较全部为 false，
     * 用户看到的会是一句含糊的「没通过校验」。
     */
    private static Float parse(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            float value = Float.parseFloat(trimmed);
            return Float.isNaN(value) || Float.isInfinite(value) ? null : Float.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 已经确定非法，挑一句最贴近的话：先看是不是有值不大于 0，再看哪一对没严格递增。
     *
     * <p>顺序与 {@link TireSettings.Thresholds#isValid()} 的判定顺序一致，
     * 所以两处不会给出互相矛盾的结论。
     */
    private static Check diagnose(float[] bars) {
        for (int i = 0; i < FIELD_COUNT; i++) {
            if (!(bars[i] > 0f)) {
                return Check.failure(ERROR_NOT_POSITIVE, i, -1);
            }
        }
        for (int i = 0; i + 1 < FIELD_COUNT; i++) {
            if (!(bars[i] < bars[i + 1])) {
                return Check.failure(ERROR_ORDER, i, i + 1);
            }
        }
        return Check.failure(ERROR_INVALID, -1, -1);
    }

    /** 一次校验的结论：成功时带按 bar 折算好的值，失败时带「哪一条不对」。 */
    public static final class Check {

        /** 取值见 {@link TireSettingsDraft#ERROR_NONE} 等常量。 */
        public final int code;

        /** 出问题的字段下标（{@link #ERROR_NOT_NUMBER} / {@link #ERROR_NOT_POSITIVE} /
         *  {@link #ERROR_ORDER} 的第一项）；兜底档为 -1。 */
        public final int field;

        /** {@link #ERROR_ORDER} 的第二项（「field 必须小于它」）；其余为 -1。 */
        public final int otherField;

        /** 校验通过时按 bar 折算好的阈值；失败时为 null。 */
        public final TireSettings.Thresholds thresholds;

        private Check(int code, int field, int otherField, TireSettings.Thresholds thresholds) {
            this.code = code;
            this.field = field;
            this.otherField = otherField;
            this.thresholds = thresholds;
        }

        static Check success(TireSettings.Thresholds value) {
            return new Check(ERROR_NONE, -1, -1, value);
        }

        static Check failure(int code, int field, int otherField) {
            return new Check(code, field, otherField, null);
        }

        /** 四个值是否可以直接落盘。 */
        public boolean ok() {
            return code == ERROR_NONE && thresholds != null;
        }
    }
}
