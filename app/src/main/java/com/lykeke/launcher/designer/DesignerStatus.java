package com.lykeke.launcher.designer;

/**
 *
 * <p><b>为什么不是一个 boolean</b>：状态条要显示「失败 + 原因」。只回一个 false
 * 时界面只能写「保存失败」，用户无法判断是闪存写不进、还是这份配置本身没被接受，
 * 也就无从处理。三档结论恰好覆盖真实的三条分支：
 * <ul>
 *   <li>{@link #saved()}：已落盘且回读一致；</li>
 *   <li>{@link #writeFailed()}：写盘返回失败（闪存只读 / 空间不足）；</li>
 *   <li>{@link #cancelled()}：用户主动放弃，没有写盘。</li>
 * </ul>
 *
 * <p>文案在构造时就固定下来，界面不再拼字符串——同一个结论在两处拼文案，
 * 迟早出现「状态条说失败、Toast 说成功」。
 */
public final class DesignerStatus {

    /** 三档结论。 */
    public enum Kind {

        /** 已保存并回读一致。 */
        SAVED,

        /** 写盘失败（返回值 false）。 */
        WRITE_FAILED,

        /** 回读对不上（写进去了但读回来不是那个值）。 */
        READ_BACK_MISMATCH,

        /** 用户放弃本次编辑。 */
        CANCELLED
    }

    /** 保存成功的读数。 */
    public static final String TEXT_SAVED = "已保存";

    private final Kind kind;
    private final String text;

    private DesignerStatus(Kind kind, String text) {
        this.kind = kind;
        this.text = text;
    }

    /** 已保存且回读一致。 */
    public static DesignerStatus saved() {
        return new DesignerStatus(Kind.SAVED, TEXT_SAVED);
    }

    /**
     * 写盘失败。
     *
     * @param reason 原因（中文，由调用方按现场给出）；空串时补一句通用说明
     */
    public static DesignerStatus writeFailed(String reason) {
        return new DesignerStatus(Kind.WRITE_FAILED, "保存失败：" + orDefault(reason));
    }

    /**
     * 回读对不上。
     *
     * @param reason 原因（中文）；空串时补一句通用说明
     */
    public static DesignerStatus readBackMismatch(String reason) {
        return new DesignerStatus(Kind.READ_BACK_MISMATCH, "保存失败：" + orDefault(reason));
    }

    /** 用户放弃本次编辑（没有写盘，不算失败）。 */
    public static DesignerStatus cancelled() {
        return new DesignerStatus(Kind.CANCELLED, "已放弃本次修改");
    }

    /** 结论档位。 */
    public Kind kind() {
        return kind;
    }

    /** 界面读数（中文）。 */
    public String text() {
        return text;
    }

    /** 是否真的落盘成功。 */
    public boolean isSaved() {
        return kind == Kind.SAVED;
    }

    /**
     * 是否为失败（写盘失败或回读不符）。
     *
     * <p>「用户放弃」不算失败：用户主动选择不保存是正常操作，标红会让人以为出了问题。
     */
    public boolean failed() {
        return kind == Kind.WRITE_FAILED || kind == Kind.READ_BACK_MISMATCH;
    }

    /** 空白原因兜底：宁可给一句通用说明，也不在状态条上留半句「保存失败：」。 */
    private static String orDefault(String reason) {
        return reason == null || reason.trim().length() == 0 ? "写入未成功" : reason.trim();
    }
}
