package com.lykeke.launcher.music;

import com.lykeke.launcher.radio.IRadioLink;
import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioSession;
import com.lykeke.launcher.radio.RadioSnapshot;

/**
 * 收音机连线的假件（测试共用）：把「异步绑定」这段时序做成可脚本推进的。
 *
 * 回调之前」这一段才能复现。真实 {@code RadioServiceClient} 需要 {@code Context} /
 * {@code ServiceConnection} / {@code IBinder}，在 JVM 上跑不起来；而少了这一段，
 * 单测就只能在「已连上」和「永远连不上」两个终态上打转，
 *
 * <p><b>三档行为</b>：
 * <ul>
 *   <li>{@link #NOW}——{@code connect()} 内部当场回调 READY（同步服务的理想情况）；</li>
 *   <li>{@link #LATER}——{@code connect()} 只记下请求，由 {@link #deliverConnected()} 推成功
 *       （真实车机就是这一档：{@code bindService} 异步回调）；</li>
 *   <li>{@link #NEVER}——{@code connect()} 返回 false，一次回调都不发（系统拒绝绑定）。</li>
 * </ul>
 */
final class FakeRadioLink implements IRadioLink {

    /** 绑定的三种结局。 */
    enum Mode {
        /** connect() 内部当场回调 READY。 */
        NOW,
        /** connect() 只发请求，等 {@link #deliverConnected()} / {@link #deliverFailed()} 推进。 */
        LATER,
        /** connect() 当场返回 false，一次回调都不发。 */
        NEVER,
        /** connect() 返回 true，但永远不回调（服务被禁用 / 系统卡住）。 */
        SILENT
    }

    private Mode mode;
    private boolean installed = true;
    private int level = RadioAvailability.LEVEL_IDLE;

    private LevelListener listener;
    private int connectCalls;
    private int disconnectCalls;

    FakeRadioLink(Mode mode) {
        this.mode = mode;
    }

    /** 换行为（同一个假件在一条用例里走完两种结局）。 */
    void mode(Mode next) {
        this.mode = next;
    }

    /** 「本车机没有这个服务」。 */
    void notInstalled() {
        installed = false;
        level = RadioAvailability.LEVEL_UNSUPPORTED;
    }

    @Override
    public boolean installed() {
        return installed;
    }

    @Override
    public int level() {
        return level;
    }

    @Override
    public boolean canControl() {
        return RadioAvailability.canControl(level);
    }

    @Override
    public boolean connect() {
        connectCalls++;
        if (!installed) {
            return false;
        }
        if (mode == Mode.NEVER) {
            return false;
        }
        setLevel(RadioAvailability.LEVEL_IDLE);
        if (mode == Mode.NOW) {
            deliverConnected();
        }
        return true;
    }

    @Override
    public void disconnect() {
        disconnectCalls++;
        setLevel(RadioAvailability.levelOf(installed, false, false));
    }

    @Override
    public RadioSession session() {
        return new RadioSession(null);
    }

    @Override
    public RadioSnapshot readSnapshot() {
        return RadioSnapshot.unavailable();
    }

    @Override
    public void setListener(LevelListener newListener) {
        this.listener = newListener;
    }

    @Override
    public void release() {
        listener = null;
        disconnect();
    }

    // ---------------- 测试推进 ----------------

    /** 模拟 {@code onServiceConnected}：等级推到 READY 并回调。 */
    void deliverConnected() {
        setLevel(RadioAvailability.LEVEL_READY);
    }

    /** 模拟 {@code onServiceConnected} 但描述符不符：等级推到 MISMATCH 并回调。 */
    void deliverMismatch() {
        setLevel(RadioAvailability.LEVEL_MISMATCH);
    }

    /** 模拟服务断开：等级退回 IDLE 并回调。 */
    void deliverIdle() {
        setLevel(RadioAvailability.LEVEL_IDLE);
    }

    /** 当前挂着的回调是不是空的（断言「收口后摘掉回调」）。 */
    boolean listening() {
        return listener != null;
    }

    int connectCalls() {
        return connectCalls;
    }

    int disconnectCalls() {
        return disconnectCalls;
    }

    private void setLevel(int next) {
        level = next;
        LevelListener current = listener;
        if (current != null) {
            current.onLevelChanged(next);
        }
    }
}
