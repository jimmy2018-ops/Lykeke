package com.lykeke.launcher.radio;

/**
 * 车机收音机服务的 Binder 协议常量（业务领域层，纯常量，零 {@code android.*}）。
 *
 * <p><b>序号取自对原生服务的观察，非厂商 SDK。</b>
 * 全部数值来自 `docs/收音机协议取证.md` 第 2 / 3 / 9 节：绑定 action、接口描述符、
 * transaction code 与方向枚举，都是对固件里该服务对外行为的观察记录，**不是**厂商接口定义文件；
 * 本工程不带、不 import 任何 {@code com.ecarx.*} 类型，调用一律走
 * {@code IBinder.transact(code, data, reply, 0)} 自己组 {@code Parcel}。
 *
 * <p><b>为什么常量单独一个类</b>：协议是「别人定的事实」，实现是「我们怎么用」。
 * 分开以后，改实现不必回头看常量，核对协议也不必读 Parcel 代码；
 * 单测能只对着本类钉死「码号不许被悄悄改掉」。
 *
 * 因为缺方向语义与 {@code IFrequency} 的 Parcel 定义而没写。取证文档 §9 补齐这两项之后，
 * 这些码全部接入，本类的 {@link #ALL_CODES} 因此从 9 条变成 18 条。
 *
 * <p><b>方向常量为什么不另建一个类</b>：厂商那个方向枚举的名字不能用（项目红线：
 * 不许新建同名厂商类），但数值是协议事实。它只有两个值、只服务于码 5 / 8 / 9，
 * 放进本类与码号挨着，读的人一眼就能对上「发哪个码带哪个方向」。
 */
public final class RadioProtocol {

    /** 目标包名（车机预装的收音机服务宿主）。 */
    public static final String PKG = "com.ecarx.radio.service";

    /** 服务类名；{@code Intent.setClassName} 用它显式绑定。 */
    public static final String SERVICE = "com.ecarx.radio.service.RadioService";

    /** 绑定 action：{@code android.intent.action.START_XCRADIO_SERVICE}。 */
    public static final String ACTION = "android.intent.action.START_XCRADIO_SERVICE";

    /** 绑定 category：{@code android.intent.category.XCRadio}。 */
    public static final String CATEGORY = "android.intent.category.XCRadio";

    /**
     * 接口描述符：{@code com.ecarx.radio.service.IRadioSvc}。
     *
     * <p>必须原样写进请求 {@code Parcel} 的 {@code writeInterfaceToken}——服务端
     * 每个分支第一句都是 {@code data.enforceInterface(DESCRIPTOR)}，写错直接抛异常。
     */
    public static final String DESCRIPTOR = "com.ecarx.radio.service.IRadioSvc";

    // ---- 方向参数（码 5 / 8 / 9 共用，取证文档 §9.2）----

    /**
     * 向前：码 5 里是「搜下一个台」，码 8 里是「往上调一格」，码 9 里是「下一个已存台」。
     *
     * <p>观察到的服务端枚举名叫 FORWARD、值是 0；服务实现里 {@code FORWARD} 走
     * {@code nSeekForward()} / {@code nAdjustFrequency(0)}，即「往后走、频率变大」。
     */
    public static final int DIRECTION_FORWARD = 0;

    /** 向后：与 {@link #DIRECTION_FORWARD} 相反的一档，值 1。 */
    public static final int DIRECTION_BACKWARD = 1;

    /**
     * 把「界面上的正负方向」翻成协议方向值。
     *
     * <p>界面与播放器习惯用 {@code +1 / -1}（下一首 / 上一首），协议只认 0 / 1。
     * 这个映射全工程只写这一处：写成两处就会出现「播放键往右走、搜台往左走」的错位。
     *
     * @param delta 正数表示向后（下一台 / 下一首），负数表示向前（上一台）
     * @return {@link #DIRECTION_FORWARD} 或 {@link #DIRECTION_BACKWARD}
     */
    public static int directionOf(int delta) {
        return delta >= 0 ? DIRECTION_FORWARD : DIRECTION_BACKWARD;
    }

    // ---- 调用序号（Binder transaction code）----

    /**
     * 码 1 {@code openRadioAsync}：写 1 个回调 Binder → 返 1 个 int（0/1）。
     *
     * <p>本工程写的是<b>null Binder</b>。观察到的服务实现在该方法里第一句就是
     * {@code if (cb != null) register(cb)}，null 是被容忍的合法形态；
     * 这样我们既不需要实现厂商的回调接口，也不会收到任何跨进程事件
     * （没有回调对象就没有回调线程与生命周期问题）。
     */
    public static final int TX_OPEN_RADIO = 1;

    /** 码 2 {@code closeRadio}：写 1 个 null 回调 Binder → 返 1 个 int（0/1）。 */
    public static final int TX_CLOSE_RADIO = 2;

    /** 码 3 {@code setBandAsync}：写 1 个 int（波段 id）→ 返 1 个 int（0/1）。 */
    public static final int TX_SET_BAND = 3;

    /** 码 4 {@code setFrequency}：写 1 个 int（频率 kHz）→ 返 1 个 int（0/1）。 */
    public static final int TX_SET_FREQUENCY = 4;

    /**
     * 码 5 {@code seekAsync}：写 1 个 int（{@link #DIRECTION_FORWARD} / {@link #DIRECTION_BACKWARD}）
     * → 返 1 个 int（0/1）。
     *
     * <p><b>这是真搜台</b>：服务端走 {@code nSeekForward()} / {@code nSeekBackward()}，
     */
    public static final int TX_SEEK = 5;

    /** 码 6 {@code scanAsync}：不写参数 → 返 1 个 int（0/1）。全频段扫描，终点由服务端定。 */
    public static final int TX_SCAN = 6;

    /** 码 7 {@code stopSeekOrScanAsync}：不写参数 → 返 1 个 int（0/1）。停止码 5 / 6 的动作。 */
    public static final int TX_STOP_SEEK_OR_SCAN = 7;

    /**
     * 码 8 {@code tuneAsync}：写 1 个 int（方向）→ 返 1 个 int（0/1）。
     *
     * <p>与码 5 的区别：本码是<b>按方向微调一格</b>（服务端 {@code nAdjustFrequency(方向)}），
     * 不搜索信号；码 5 是搜下一个台。前者可预期、后者看台位。
     */
    public static final int TX_TUNE = 8;

    /**
     * 码 9 {@code toNextStation}：写 1 个 int（方向）→ 返 1 个 int（0/1）。
     *
     * <p><b>本车机固件上这个方法是个空实现</b>：观察到的实现只有一句日志
     * {@code "toNextStation not implement"} 再 {@code return false}，没有任何业务动作。
     * 本工程仍然按协议把它接上（协议在那里，别的固件可能实现了），但被拒时给的是
     * 专属说明「车机上的『跳到下一个已存台』没有实现」，不笼统说「操作失败」——
     * 否则用户会反复按，以为是信号问题。
     */
    public static final int TX_NEXT_STATION = 9;

    /** 码 12 {@code getBand}：不写参数 → 返 1 个 int（波段 id）。 */
    public static final int TX_GET_BAND = 12;

    /** 码 13 {@code getFrequency}：不写参数 → 返 1 个 int（频率 kHz）。 */
    public static final int TX_GET_FREQUENCY = 13;

    /**
     * 码 14 {@code getScanStationsList}：不写参数 → 返 {@code List<IFrequency>}。
     *
     * <p>回包<b>不是</b>一个 int，是 {@code writeTypedList} 的条目序列（见
     * {@link RadioStations}）。解错这一段会把频率当成 true、把列表长度当成状态码。
     */
    public static final int TX_GET_SCAN_STATIONS = 14;

    /** 码 15 {@code getCollectionStationsList}：不写参数 → 返 {@code List<IFrequency>}（收藏）。 */
    public static final int TX_GET_COLLECTION_STATIONS = 15;

    /** 码 16 {@code getRadioStationsNameList}：不写参数 → 返 {@code List<IFrequency>}（带名字的台表）。 */
    public static final int TX_GET_NAME_STATIONS = 16;

    /** 码 17 {@code play}：不写参数 → 返 1 个 int（0/1）。 */
    public static final int TX_PLAY = 17;

    /** 码 18 {@code pause}：不写参数 → 返 1 个 int（0/1）。 */
    public static final int TX_PAUSE = 18;

    /**
     * 码 19 {@code addCollectionStation}：写 2 个 int（频率 kHz + 布尔）→ 返 1 个 int（0/1）。
     *
     * <p>布尔在线上是 int：观察到的服务端读法是 {@code data.readInt() != 0}，
     * 因此添加写 1、取消写 0，写别的值都等于「取消」。
     */
    public static final int TX_ADD_COLLECTION = 19;

    /** 码 20 {@code getRadioStatus}：不写参数 → 返 1 个 int（状态码）。 */
    public static final int TX_GET_STATUS = 20;

    /** Binder 约定的「取接口描述符」特殊码（AOSP {@code INTERFACE_TRANSACTION}）。 */
    public static final int TX_INTERFACE = 0x5F4E5446;

    /**
     * 本工程会调到的全部码，供单测逐个校验取值范围与互不相同。
     *
     * <p><b>码 10 / 11（轮播）不在这里</b>：轮播是「到点自动换台」，本工程只做手动控制，
     * 接了也没有界面去关它，属于登记了没人调的码。完整序号表仍在上面的取证文档里。
     */
    public static final int[] ALL_CODES = {
            TX_OPEN_RADIO, TX_CLOSE_RADIO, TX_SET_BAND, TX_SET_FREQUENCY,
            TX_SEEK, TX_SCAN, TX_STOP_SEEK_OR_SCAN, TX_TUNE, TX_NEXT_STATION,
            TX_GET_BAND, TX_GET_FREQUENCY, TX_GET_SCAN_STATIONS,
            TX_GET_COLLECTION_STATIONS, TX_GET_NAME_STATIONS,
            TX_PLAY, TX_PAUSE, TX_ADD_COLLECTION, TX_GET_STATUS
    };

    /**
     * 回包是「站点列表」而不是一个 int 的那几个码。
     *
     * <p>线缆层靠它分流：解错会把列表头当成返回值（码 14 的第一个 int 是条目数）。
     */
    private static final int[] LIST_CODES = {
            TX_GET_SCAN_STATIONS, TX_GET_COLLECTION_STATIONS, TX_GET_NAME_STATIONS
    };

    /**
     * 这个码的回包是不是站点列表。
     *
     * @param code 调用序号
     * @return {@link #LIST_CODES} 里的三个码返回 true
     */
    public static boolean isListCode(int code) {
        for (int listCode : LIST_CODES) {
            if (listCode == code) {
                return true;
            }
        }
        return false;
    }

    /** 工具类不实例化。 */
    private RadioProtocol() {
    }
}
