package com.lykeke.launcher.data;

/**
 *
 * <p><b>它解决什么问题</b>：{@code climate/HvacController} 的十几个写方法以前只改本地 model，
 * 一行都不碰厂商接口——{@code supported} 只是构造时算出来的本地布尔，
 * <b>写通路整条是空的</b>。现在写操作一律先过本接口：通就真下发，不通就明确拒绝，不做静默失灵。
 *
 * <p><b>为什么放在 data 层</b>：实现要 {@code Class.forName} + {@code Method.invoke}
 * 去敲厂商 SDK（碰系统），属平台适配职责。{@code climate/HvacController} 只认这个接口，
 * <b>自己不写一行反射</b>；{@code domain/CapabilityGate} 更是连本接口都不认识。
 *
 * <p><b>降级语义只有两种</b>：
 * <ul>
 *   <li>通路已开启 → {@link #send(HvacWrite)} 真下发；返回 {@code null} 表示这一次写<b>成功了</b>；</li>
 *   <li>通路未开启 → {@link #send(HvacWrite)} 一律拒绝并回一条人话原因，
 *       调用方据此把本地 model 恢复原值，不留脏状态。</li>
 * </ul>
 * 「成功」为什么用「返回 {@code null}」表达而不是 {@code boolean}：失败时必须带原因，
 * 成功时没有原因可带。用一个可空字符串表达，调用方想忽略原因也只需判一次 null，
 * 不必再调第二个方法去取「上次为什么失败」——那种写法在并发下必然对不上。
 *
 * <p><b>本接口不带任何「打开写通路」的方法</b>：通路开不开由 {@link VendorWriteProbe} 的四步探测
 * 说了算，会话期间只读。调用方拿不到「自己给自己开权限」的口子，这是安全红线的实现方式之一。
 *
 * <p><b>线程</b>：实现必须是线程安全的；{@link #isOpen()} 与 {@link #send(HvacWrite)}
 * 之间允许被别的线程插进来，调用方不得假设两者看到同一个瞬间。
 */
public interface IHvacWriteChannel {

    /**
     * 这条写通路此刻是否已开启。
     *
     * <p>开启的<b>唯一</b>条件：用户在本机主动跑过一次写能力探测且四步全过
     * （类在 / 写方法在 / 静态判权限通过 / 真调一次没抛）。任何一步不过、或还没探过，
     * 恒为 false——启动、后台、行驶中都不会自己变 true。
     *
     * @return true 表示可以真下发
     */
    boolean isOpen();

    /**
     * 下发一次空调写操作。
     *
     * @param write 要写的字段与新值；为 null 视为调用方写错，直接拒绝
     * @return {@code null} 表示这一次真的写成了；非 null 是「这次没写成」的人话原因，
     *         调用方必须据此回滚本地状态
     */
    String send(HvacWrite write);

    /**
     *
     * <p><b>为什么单独一个方法</b>：界面要回答「这一档这台车有没有」，判据是「写方法在不在」，
     * 而不是「试写一次成不成」——后者是拿用户的车做实验。查在不在是纯反射查表，
     * 零副作用、不加载原生库、不写盘。
     *
     * <p>本默认实现返回 false：任何没能力回答这个问题的实现（含测试替身）
     * 都按「不支持」收口，界面因此置灰而不是假装能点。
     *
     * @param field {@code FIELD_*} 之一；越界同样返回 false
     * @return true 表示这个字段确实有可用的厂商写方法
     */
    default boolean hasMethod(int field) {
        return false;
    }

    /**
     * 一次空调写操作的描述（纯数据，无行为）。
     *
     * <p>用「字段 + 值」而不是「一个 Runnable」：跨层的契约得能被单测逐格断言，
     * 而 {@code Runnable} 只能靠「跑没跑」来观察，测不出「拿错字段」这类错。
     * 也刻意不引 {@code climate/} 包的任何类型——data 不认识 climate 的枚举与常量，
     * 字段编号由本类自己定，映射只在 {@code climate/HvacController} 一侧做一次。
     */
    final class HvacWrite {

        /**
         * 主驾温度，值单位 0.1 ℃（220 表示 22.0 ℃）。
         *
         * <p><b>跨层只说 0.1 ℃ 整数，换算只在 data 层做一次</b>：厂商写方法形参是 float 时
         * 口径是摄氏度，因此下发前必须先 ÷10（225 → 22.5f）。换算写在
         * {@code VendorWriteMethod#argumentFor(Method, HvacWrite)} 里，探测与真写两个调用点共用；
         * 谁在自己那一侧另做一遍，就会出现「同一个 225 一处当 22.5 ℃、一处当 225 ℃」。
         */
        public static final int FIELD_TEMP_DRIVER = 1;

        /** 副驾温度，值单位 0.1 ℃；换算口径同 {@link #FIELD_TEMP_DRIVER}。 */
        public static final int FIELD_TEMP_PASSENGER = 2;

        /** 风量档位 0 ~ 7。 */
        public static final int FIELD_FAN_SPEED = 3;

        /** 空调总开关，非 0 为开。 */
        public static final int FIELD_POWER = 4;

        /** AC 压缩机开关，非 0 为开。 */
        public static final int FIELD_AC = 5;

        /** AUTO 开关，非 0 为开。 */
        public static final int FIELD_AUTO = 6;

        /** 双区同步开关，非 0 为开。 */
        public static final int FIELD_SYNC = 7;

        /** 循环模式，非 0 为内循环。 */
        public static final int FIELD_CIRCULATION = 8;

        /** 前除霜开关，非 0 为开。 */
        public static final int FIELD_DEFROST_FRONT = 9;

        /** 后除霜开关，非 0 为开。 */
        public static final int FIELD_DEFROST_REAR = 10;

        /** 吹风模式，取值与 {@code IHvacController.BLOWING_*} 同口径。 */
        public static final int FIELD_BLOWING_MODE = 11;

        public static final int FIELD_ECO = 12;

        public static final int FIELD_MAX_AC = 13;

        /** 字段编号下限，与 {@link #FIELD_TEMP_DRIVER} 同值。 */
        public static final int FIELD_MIN = FIELD_TEMP_DRIVER;

        /** 字段编号上限，与 {@link #FIELD_MAX_AC} 同值。 */
        public static final int FIELD_MAX = FIELD_MAX_AC;

        /**
         * 字段名表，下标 = 字段编号 - {@link #FIELD_MIN}。
         *
         * <p>为什么用查表而不是 {@code switch}：十几个分支的 {@code switch} 圈复杂度正好越过
         * 本工程「单函数 ≤ 10」的门槛；而且查表只有一处下标换算，
         * 加字段时改一行数组、边界由 {@link #FIELD_MAX} 自动跟上。
         */
        private static final String[] FIELD_NAMES = {
                "tempDriver", "tempPassenger", "fanSpeed", "power", "ac", "auto",
                "sync", "circulation", "defrostFront", "defrostRear", "blowingMode",
                "eco", "maxAc",
        };

        private final int field;
        private final int value;

        /**
         * @param field {@code FIELD_*} 之一
         * @param value 新值；布尔类字段用 1 / 0，温度用 0.1 ℃ 整数
         */
        public HvacWrite(int field, int value) {
            this.field = field;
            this.value = value;
        }

        /** 字段编号，{@code FIELD_*} 之一。 */
        public int field() {
            return field;
        }

        /** 新值。 */
        public int value() {
            return value;
        }

        /** 字段编号是否在 {@link #FIELD_MIN} ~ {@link #FIELD_MAX} 范围内。 */
        public boolean isKnownField() {
            return field >= FIELD_MIN && field <= FIELD_MAX;
        }

        /**
         * 字段名（诊断日志与单测断言用）；未知字段返回 {@code "unknown"}，绝不抛。
         *
         * <p>刻意<b>不</b>把厂商 SDK 的方法名混进来：本类是跨层契约，说的是「哪个字段」，
         * 至于这个字段在 SDK 里叫 {@code setTemp} 还是 {@code setDriverTemperature}，
         * 那是 {@link VendorApiCandidates} 的事，别处不重复。
         */
        public String fieldName() {
            if (!isKnownField()) {
                return "unknown";
            }
            return FIELD_NAMES[field - FIELD_MIN];
        }
    }
}
