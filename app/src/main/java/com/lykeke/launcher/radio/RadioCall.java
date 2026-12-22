package com.lykeke.launcher.radio;

/**
 * 一次调用请求的编解码（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>为什么把「写哪些 int」单独拎出来</b>：Binder 调用的形状是固定的两段——
 * 先 {@code writeInterfaceToken(DESCRIPTOR)}，再按协议写参数。第二段就是本类管的事：
 * 0 个、1 个或 2 个 int。把它抽成纯函数以后，单个方法的「该写什么」能在 JVM 上用假 Binder
 * 逐条钉死，不必为了验证「码 19 写 2 个 int」去起一台车机或造一个 {@code Parcel}
 * （{@code Parcel} 是 native 对象，JVM 单测里拿不到）。
 *
 * <p><b>不猜参数个数</b>：每个方法的参数形状都来自 `docs/收音机协议取证.md` §3 / §4 / §9
 * 的观察（码 4 读 1 个 int、码 6 不读参数、码 19 读 1 个 int + 1 个 int……），
 * {@code addCollectionStation(int frequency, boolean operate)}，布尔在线上就是一个 int。
 */
public final class RadioCall {

    /** 调用序号（{@link RadioProtocol} 里的 {@code TX_*}）。 */
    public final int code;

    /** 形参：0 / 1 / 2 个 int；空数组表示该方法不读参数。 */
    private final int[] payload;

    private RadioCall(int code, int[] payload) {
        this.code = code;
        this.payload = payload;
    }

    /** 无参调用（码 6 / 7 / 12 / 13 / 14 / 15 / 16 / 17 / 18 / 20）。 */
    public static RadioCall of(int code) {
        return new RadioCall(code, new int[0]);
    }

    /** 单 int 入参调用（码 3 / 4 / 5 / 8 / 9）。 */
    public static RadioCall of(int code, int arg) {
        return new RadioCall(code, new int[]{arg});
    }

    /**
     * 双 int 入参调用（码 19 专属：频率 + 收藏标志）。
     *
     * <p>布尔不在本类里表达成 {@code boolean}：协议线上它就是一个 int，
     * 在 {@link #payload()} 里提前展开，线缆层才不会出现「这里要不要再转一次」的分支。
     * 想给布尔值请用 {@link #addCollection(int, boolean)}。
     *
     * @param code 调用序号
     * @param arg0 第一个 int
     * @param arg1 第二个 int
     */
    public static RadioCall of(int code, int arg0, int arg1) {
        return new RadioCall(code, new int[]{arg0, arg1});
    }

    /**
     * 码 19 的专用构造：频率 + 「加收藏还是取消」。
     *
     * @param frequency 频率（kHz）
     * @param add       true 写 1（加收藏）、false 写 0（取消）；协议只认这两个值
     */
    public static RadioCall addCollection(int frequency, boolean add) {
        return of(RadioProtocol.TX_ADD_COLLECTION, frequency, add ? 1 : 0);
    }

    /**
     * 参数区要写的 int 序列（接口描述符之后）。
     *
     * <p>返回的是副本：协议参数是「本次调用的事实」，调用方改不动它。
     *
     * @return 0 / 1 / 2 个 int 的新数组
     */
    public int[] payload() {
        return payload.clone();
    }

    /** 本调用要写几个 int（0 / 1 / 2）。 */
    public int argCount() {
        return payload.length;
    }

    /** 第一个 int 形参；无参调用返回 0（调用方应先查 {@link #argCount()}）。 */
    public int arg() {
        return payload.length == 0 ? 0 : payload[0];
    }

    /**
     * 第二个 int 形参；不足两个时返回 0。
     *
     * @return 第二个形参
     */
    public int arg2() {
        return payload.length < 2 ? 0 : payload[1];
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("RadioCall{code=");
        text.append(code);
        for (int value : payload) {
            text.append(", ").append(value);
        }
        return text.append('}').toString();
    }
}
