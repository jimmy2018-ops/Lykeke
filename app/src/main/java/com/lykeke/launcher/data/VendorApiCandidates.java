package com.lykeke.launcher.data;

/**
 * 厂商车控 SDK 入口类的候选表（data 层，纯 Java，零 import）。
 *
 * <p><b>为什么单独一个类</b>：候选表是「数据」，逐个试是「算法」，见
 * {@link VendorApiResolver}。两者混在一起，以后加一个候选就得动解析逻辑；
 * 分开后加候选只改本文件里一行数组。且本类零 import，JVM 单测能直接断言表内容与顺序。
 *
 * <p><b>证据强度必须说清，不许混着讲</b>：
 * <ul>
 *   <li>第 1 条 {@code com.ecarx.sdk.vehicle.VehicleAPI} —— <b>已验证</b>：
 *       820A 车机实机取证，车控 SDK 共 35 个类；</li>
 *   <li>第 2/3/4 条 —— <b>命名习惯推测，不是事实</b>：
 *       {@code com.geely.sdk.vehicle.*} 是吉利同集团命名空间，
 *       {@code com.ecarx.xui.adaptapi.vehicle.*} 是既有 adaptapi 同族命名，
 *       第 4 条取的是同厂商另一款车机应用的命名空间前缀。
 *       这三条没有一台车机的反编译证据支撑。</li>
 * </ul>
 *
 * <p><b>但这不是「假设」，是「探测」</b>：四条一律
 * {@code Class.forName} + {@code try-catch}，类不在就是 false，<b>零副作用</b>
 * ——不加载原生库、不连服务、不发广播、不写盘。代价几微秒，收益是万一撞上就能读车控。
 * 我们不断言「某车机一定有这个类」，只说「如果有，就用它」。试不通与现状完全一致（车控置灰），
 * 不会更差。
 *
 * <p><b>顺序是契约</b>：第 1 条命中就停，后面不再试。所以 820A 车机零额外开销。
 *
 * 写通路整条是空的。写方法名同样按候选表逐个试，理由与类名候选完全一致——
 * <b>命名习惯推测，不是事实</b>，靠 {@code getMethod} 的存在性来证伪。
 * 三张表（类名 / 写方法名 / 写权限名）都在本文件，加一条只改一处。
 */
public final class VendorApiCandidates {

    /**
     * 车控 SDK 入口候选，按优先级从高到低。第 1 条是唯一有反编译证据的，
     * 其余三条是命名习惯推测（见类注释）；新增候选只往数组末尾追加，不改既有顺序。
     */
    private static final String[] VEHICLE_API_CLASS_NAMES = {
            VendorTargetRegistry.CLS_VEHICLE_API_ECARX_SDK,
            VendorTargetRegistry.CLS_VEHICLE_API_GEELY_SDK,
            VendorTargetRegistry.CLS_VEHICLE_API_ECARX_XUI,
            VendorTargetRegistry.CLS_VENDOR_A_VEHICLE_API,
    };

    /** 写方法参数类型的代号：单参 {@code int}（内部分级量，如风量档位）。 */
    public static final int KIND_INT = 0;

    /**
     * 写方法参数类型的代号：单参 {@code float}，<b>摄氏度口径</b>。
     *
     * <p><b>口径必须与实现对齐</b>：{@code HvacWrite} 存的是 0.1 ℃ 整数（225 表示 22.5 ℃），
     * 而这里的 {@code float} 形参按摄氏度取值（22.5f）。两者差 10 倍，换算只在
     * {@code VendorWriteMethod#argumentFor(Method, HvacWrite)} 里做一次，
     * 不在别处再除一次，也不下发原始整数。
     */
    public static final int KIND_FLOAT = 1;

    /** 写方法参数类型的代号：单参 {@code boolean}（开关量）。 */
    public static final int KIND_BOOLEAN = 2;

    /**
     * 写方法名候选，下标 = 字段编号 - {@link IHvacWriteChannel.HvacWrite#FIELD_MIN}。
     *
     * <p><b>全部是推测</b>：没有任何一台车机的反编译证据显示过这些 setter
     * （{@code data/EcarxClimateSignalSource} 的注释记的是 820A 上 {@code IHvacState} 只有 getter）。
     * 表的作用是把「猜」收敛成一份可证伪的清单：{@code getMethod} 找得到就用，
     * 找不到就明确报「找不到方法」，不做静默假装。
     */
    private static final String[][] WRITE_METHOD_NAMES = {
            // 1 主驾温度
            {"setTemp", "setDriverTemperature", "setTemperature", "setLeftAreaTemperature"},
            // 2 副驾温度
            {"setTempPassenger", "setPassengerTemperature", "setRightAreaTemperature", "setRightTemp"},
            // 3 风量档位
            {"setFanSpeed", "setFanLevel", "setBlowingLevel", "setWindLevel"},
            // 4 空调总开关
            {"setHvacOn", "setHvacPower", "setPower"},
            // 5 AC 压缩机
            {"setAcOn", "setAc", "setAcSwitch"},
            // 6 AUTO
            {"setAcAutoOn", "setAutoMode", "setAutoOn"},
            // 7 双区同步
            {"setDualOn", "setSyncOn", "setSyncMode"},
            // 8 循环模式
            {"setLoopMode", "setCirculation", "setRecirculation"},
            // 9 前除霜
            {"setFrontDefrosting", "setFrontDefrostOn", "setDefrostFront"},
            // 10 后除霜
            {"setRearDefrosting", "setRearDefrostOn", "setDefrostRear"},
            // 11 吹风模式
            {"setBlowingMode", "setAirFlowMode", "setBlowMode"},
            {"setEcoMode", "setEco", "setEcoOn", "setEnergySaving"},
            {"setMaxAcMode", "setMaxAc", "setMaxAcOn", "setMaxCooling"},
    };

    /**
     * 与 {@link #WRITE_METHOD_NAMES} 逐格对应的参数类型。
     *
     * <p><b>温度只认 {@code float}</b>：{@code int} 形参有两种可能——摄氏度整数（22）或
     * 0.1 ℃ 整数（225）。两者无法从方法签名上区分，猜错会把 22.5 ℃ 下发成 225 ℃。
     * 猜错的代价是<b>真的改了车上的温度</b>，所以宁可少一条候选，也不赌这一把
     * （见共享规则「拿不到依据时明确说无法判定」）。命中的 {@code float} 候选由
     * {@code VendorWriteMethod#argumentFor} 把 0.1 ℃ 整数 ÷10 后再下发，与
     * {@link #KIND_FLOAT} 的摄氏度口径一致。
     */
    private static final int[][] WRITE_PARAM_KINDS = {
            {KIND_FLOAT, KIND_FLOAT, KIND_FLOAT, KIND_FLOAT},
            {KIND_FLOAT, KIND_FLOAT, KIND_FLOAT, KIND_FLOAT},
            {KIND_INT, KIND_INT, KIND_INT, KIND_INT},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN},
            {KIND_BOOLEAN, KIND_INT, KIND_BOOLEAN},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_INT},
            {KIND_INT, KIND_BOOLEAN, KIND_BOOLEAN},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN},
            {KIND_INT, KIND_INT, KIND_INT},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN},
            {KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN, KIND_BOOLEAN},
    };

    /**
     * 写车控可能要求签名的厂商权限名，逐个试。
     *
     * <p><b>同样是推测</b>：{@code ecarx.oem.permission.USER} 只在
     * {@code docs/平台签名说明.md} 的权限清单里出现过（车机厂商权限，平台签名才有），
     * 另外两条按同族命名补的候选。判据只看
     * {@code PackageManager.checkPermission} 的返回值，因此猜错不会误放行——
     * 猜错的后果是「本机写通路一直判不可用」，也就是<b>本轮之前的状态</b>，不会更差。
     */
    private static final String[] WRITE_PERMISSION_NAMES = {
            "ecarx.oem.permission.USER",
            "ecarx.oem.permission.VEHICLE",
            "com.ecarx.permission.VEHICLE_API",
    };

    private VendorApiCandidates() {
    }

    /**
     * 车控 SDK 入口候选类名，按优先级排序。
     *
     * <p>返回副本而不是内部数组：调用方改自己的副本，改不动这张表，
     * 顺序契约也就不会被误伤。
     *
     * @return 候选类名副本，长度恒等于 {@link #vehicleApiCount()}
     */
    public static String[] vehicleApiClassNames() {
        return VEHICLE_API_CLASS_NAMES.clone();
    }

    /**
     * 候选表长度（供解析器循环与单测断言表不为空）。
     *
     * @return 候选条数
     */
    public static int vehicleApiCount() {
        return VEHICLE_API_CLASS_NAMES.length;
    }

    /**
     * 某字段的写方法名候选，按优先级排序。
     *
     * <p>返回副本：调用方（{@link VendorWriteProbe}）拿它逐个 {@code getMethod}，
     * 但改不动这张表。
     *
     * @param field {@link IHvacWriteChannel.HvacWrite#FIELD_MIN} ~
     *              {@link IHvacWriteChannel.HvacWrite#FIELD_MAX} 之一
     * @return 方法名副本；字段越界时返回空数组（调用方据此判「找不到方法」，不抛）
     */
    public static String[] writeMethodNames(int field) {
        String[] names = fieldNames(field);
        return names == null ? new String[0] : names.clone();
    }

    /**
     * 某字段第 {@code index} 个写方法候选的参数类型代号。
     *
     * @param field {@code FIELD_*} 之一
     * @param index 候选下标，越界时返回 {@link #KIND_INT}
     * @return {@link #KIND_INT} / {@link #KIND_FLOAT} / {@link #KIND_BOOLEAN}
     */
    public static int writeParamKind(int field, int index) {
        int row = field - IHvacWriteChannel.HvacWrite.FIELD_MIN;
        if (row < 0 || row >= WRITE_PARAM_KINDS.length) {
            return KIND_INT;
        }
        int[] kinds = WRITE_PARAM_KINDS[row];
        return index < 0 || index >= kinds.length ? KIND_INT : kinds[index];
    }

    /**
     * 写车控可能要求的厂商权限名，按优先级排序。
     *
     * @return 权限名副本，永不为 null
     */
    public static String[] writePermissionNames() {
        return WRITE_PERMISSION_NAMES.clone();
    }

    /** 字段编号 → 候选数组；越界返回 null，由调用方兜底。 */
    private static String[] fieldNames(int field) {
        int row = field - IHvacWriteChannel.HvacWrite.FIELD_MIN;
        if (row < 0 || row >= WRITE_METHOD_NAMES.length) {
            return null;
        }
        return WRITE_METHOD_NAMES[row];
    }
}
