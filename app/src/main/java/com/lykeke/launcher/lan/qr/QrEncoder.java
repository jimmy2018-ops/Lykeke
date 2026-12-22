package com.lykeke.launcher.lan.qr;

/**
 * 二维码编码器对外入口（纯 Java，零 Android 依赖，可 JVM 单测）。
 *
 * <p><b>能力范围（有意收窄）</b>：字节模式 + 版本 1~10 + 纠错级别 M。局域网地址只有 ASCII，
 * 版本 2 就装得下；不支持数字 / 字母数字 / 汉字模式，不做 ECI，不做结构化追加。
 * 装不下或入参为空一律返回 {@code null}，由调用方决定「不出码」。
 *
 * <p><b>为什么自己写而不引 zxing</b>：本工程零第三方依赖（只有 OkHttp / Gson / AndroidX），
 * 引 zxing 会让 APK 涨 1MB+，还要在开源合规清单里多登记一份许可证。二维码的编码规则是
 * 公开规范（ISO/IEC 18004），自己实现 200 行即可覆盖「把一条 http 地址变成能扫的码」。
 *
 * <p><b>输出</b>：{@link QrCode} 只给模块矩阵与尺寸，不碰 Bitmap——
 * 画图的活儿在 {@link QrBitmapRenderer}，测试因此不需要 Android 运行环境。
 *
 * <p><b>用前提醒</b>：编码器写得对自己看不出来（「像二维码」很容易），
 * 有疑问时用 {@code QrRenderTest} 那种「把矩阵读回来」的方式验证，别靠眼睛。
 */
public final class QrEncoder {

    private QrEncoder() {
    }

    /** 排好的二维码：模块矩阵 + 版本 + 掩码号。 */
    public static final class QrCode {

        /** 一行的模块数（不含静区）。 */
        public final int size;

        /** 版本号（1~10）。 */
        public final int version;

        /** 选中的掩码号（0~7），排查用。 */
        public final int mask;

        /** {@code modules[row][col]}，{@code true} 为深色。 */
        private final boolean[][] modules;

        QrCode(int size, int version, int mask, boolean[][] modules) {
            this.size = size;
            this.version = version;
            this.mask = mask;
            this.modules = modules;
        }

        /** 该模块是不是深色；越界当作浅色（画图时不会因此抛异常）。 */
        public boolean isDark(int row, int col) {
            if (row < 0 || row >= size || col < 0 || col >= size) {
                return false;
            }
            return modules[row][col];
        }
    }

    /**
     * 把文本编成二维码。
     *
     * @param text 待编码文本（局域网地址）
     * @return 排好的码；文本为空或超出本实现容量（版本 10 / 216 字节）时返回 {@code null}
     */
    public static QrCode encode(String text) {
        byte[] raw = QrDataEncoder.bytesOf(text);
        if (raw == null) {
            return null;
        }
        int version = QrVersion.smallestFor(raw.length);
        if (version == 0) {
            return null;                       // 太长了：调用方自己决定显示文字地址就好
        }
        int[] codewords = QrDataEncoder.finalCodewords(text, version);
        if (codewords == null) {
            return null;
        }
        QrMatrix.Result result = QrMatrix.build(codewords, version);
        if (result == null) {
            return null;
        }
        int size = QrVersion.sizeOf(version);
        return new QrCode(size, version, result.mask, result.modules);
    }

    /** 本实现最多能装的字节数（版本 10 / 纠错 M）。 */
    public static int maxTextBytes() {
        return QrVersion.maxByteCapacity(QrVersion.MAX_VERSION);
    }
}
