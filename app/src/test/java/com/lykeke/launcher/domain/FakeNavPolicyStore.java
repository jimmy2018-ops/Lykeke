package com.lykeke.launcher.domain;

/**
 *
 * <p><b>为什么单独一个文件</b>：它守的是一整套系统设置的行为（拒绝写入 / 读失败 / 写后回读抽风 /
 * 写后立刻断电），与业务用例是两件事；塞在用例类里会把那个类撑过单文件 500 行门槛，
 * 也让人读用例时先读五十行替身。字段全部包内可见，用例直接摆布。
 *
 * <p><b>字段语义（谁都不能写反）</b>：
 * <ul>
 *   <li>{@link #deny} / {@link #denyRemaining} —— 系统拒绝写入（没有 {@code WRITE_SECURE_SETTINGS}），
 *       后者只拒接下来几次，用来模拟「第一次成功、第二次被拒」；</li>
 *   <li>{@link #acceptButIgnore} —— 写调用返回 true，值却没落地（固件吞掉写入）；</li>
 *   <li>{@link #failRead} —— 读**一直**失败；</li>
 *   <li>{@link #failNextRead} —— 只让下一次读失败；</li>
 *   <li>{@link #failReadRightAfterWrite} —— 刚写完的那一次读失败（回读抽风）；</li>
 *   <li>{@link #onWrite} —— 写入落地之后立刻回调，用例拿它模拟「写系统之后断电」。</li>
 * </ul>
 */
final class FakeNavPolicyStore implements INavPolicyStore {

    /** 系统里当前的 {@code policy_control} 整串；null 表示这个键不存在。 */
    String value;

    /** 系统拒绝写入（没有 {@code WRITE_SECURE_SETTINGS}）。 */
    boolean deny;

    /** 写调用返回 true，值却没落地。 */
    boolean acceptButIgnore;

    /** 读一直失败。 */
    boolean failRead;

    /** 只让下一次读失败。 */
    boolean failNextRead;

    /** 写之后的**下一次读**失败（精确模拟回读抽风）。 */
    boolean failReadRightAfterWrite;

    /** 刚写过，下一次读要失败。 */
    boolean justWrote;

    /** 那一次失败的读，正在报 {@link #lastReadSucceeded()}。 */
    boolean pendingFail;

    /** 只拒接下来这几次写入（之后恢复可写）。 */
    int denyRemaining;

    /** 写入系统之后立刻回调（模拟断电）。 */
    Runnable onWrite;

    /** 真正落地的写入次数。 */
    int writes;

    @Override
    public String read() {
        if (justWrote) {
            justWrote = false;
            pendingFail = true;
            return null;
        }
        if (failNextRead) {
            failNextRead = false;
            pendingFail = true;
            return null;
        }
        if (failRead) {
            return null;
        }
        return value;
    }

    @Override
    public boolean lastReadSucceeded() {
        if (pendingFail) {
            pendingFail = false;
            return false;
        }
        if (failRead) {
            return false;
        }
        return true;
    }

    @Override
    public boolean write(String next) {
        if (denyRemaining > 0) {
            denyRemaining--;
            return false;
        }
        if (deny) {
            return false;
        }
        writes++;
        if (failReadRightAfterWrite) {
            justWrote = true;
        }
        if (acceptButIgnore) {
            return true;
        }
        value = next;
        if (onWrite != null) {
            onWrite.run();
        }
        return true;
    }
}
