package com.lykeke.launcher.radio;

/**
 * 一次调用的返回值解码（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>回包只有一个 int</b>：取证观察到的全部 20 个 transaction 都是
 * 「{@code writeNoException()} 之后写 1 个 int」。布尔型方法写 0/1，
 * 取值型方法直接写取值——所以解码只有两种用法：{@link #booleanValue()} 与
 * {@link #intValue()}。分不清这两者就会把「频率 87500」误当成 true。
 *
 * <p><b>只认 1 为真</b>：{@code !value} 之类的写法把 2 也当假、把 -1 当真；
 * 协议只声明 0/1，其余值一律按失败处理，宁可当没做成也不谎报成功。
 */
public final class RadioReply {

    /** 原始 int。 */
    public final int raw;

    private RadioReply(int raw) {
        this.raw = raw;
    }

    /** 包一个回包。 */
    public static RadioReply of(int raw) {
        return new RadioReply(raw);
    }

    /**
     * 布尔型方法的结论。
     *
     * @return 仅当原始值为 1 时返回 true
     */
    public boolean booleanValue() {
        return raw == 1;
    }

    /** 取值型方法的结论（频率 / 波段 id / 状态码）。 */
    public int intValue() {
        return raw;
    }

    @Override
    public String toString() {
        return "RadioReply{" + raw + "}";
    }
}
