package com.lykeke.launcher.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>它为什么单独一个类</b>：{@code ui/ProbePage} 已经贴着 500 行门槛
 * 拆出来的边界很干净：{@code ProbePage} 只管「采集 / 对比 / 过滤」，
 * 本类只管「一次真写的确认、执行与回述」。
 *
 * <p><b>分层：本类零 {@code data/} import</b>（{@code ARCHITECTURE.md} §1.2 红线）。
 * 需要外部能力的地方全部走构造注入的 {@link IHvacWritePort}，实现放在组合根
 * （{@code ProbeWriteBridge}，与 {@code VendorProbeEntry} 同包）。
 * 本类里没有一行 {@code Class.forName}，也没有一个 {@code data/} 类名。
 *
 * <p><b>三条安全红线落在哪</b>：
 * <ol>
 *   <li><b>只在用户主动触发时发生</b>：本类唯一的入口是 {@link #bind} 挂上去的点击回调，
 *       没有定时器、没有广播、没有启动期自动调用；</li>
 *   <li><b>必须先过确认弹窗</b>：点按钮只弹窗，确认后才进 {@link #run}；</li>
 *   <li><b>行驶状态未知时禁止</b>：真写前问 {@link IHvacWritePort#parked()}，
 *       未知一律按行驶处理，直接回一句「不执行」。</li>
 * </ol>
 *
 * <ol>
 *   <li>值从 {@link IHvacWritePort#currentPowerValue()} 取，<b>不写死 0</b>；</li>
 *   <li>取不到（演示态 / 信号源这一秒没读到）就<b>不做第 ④ 步</b>，只回一句说明——
 *       宁可测不出写能力，也不拿一个编出来的值去改车；</li>
 *   <li>确认框文案说的「写回它现在的值」因此与代码行为一致（不改车的体感）。</li>
 * </ol>
 * 判定链整条在 {@link ProbeWriteSteps}（纯逻辑），本类只做弹框与文案。
 *
 * <p><b>本类不碰反射</b>：与 {@code ProbeVendorEvidence} 同一口径。
 *
 * <p><b>无触摸屏</b>：确认框用系统 {@link AlertDialog}（API 1+），两个按钮天然可获焦，
 * 方向键 + 确认键即可走完；不用自绘浮层，也不依赖坐标点击。
 */
public final class ProbeWriteAction {

    /** 宿主页：弹确认框要一个 Activity 级 Context 才稳（页面自身 Context 未必是 Activity）。 */
    private final Context context;

    /** 结果回述出口：页面把这句话写进状态行。 */
    private final Report report;

    /** 车控写能力出口（构造注入）；null 时本类所有动作都是空操作。 */
    private final IHvacWritePort port;

    /** 结果按钮；为 null 时本类不接点击。 */
    private View button;

    /**
     * @param context 宿主 Context（实际弹框时取其可用的 Activity 形态，见 {@link #showConfirm}）
     * @param report  结果回述出口；null 时只执行、不回述
     * @param port    车控写能力出口；null 时按钮恒置灰、点不出任何动作
     */
    public ProbeWriteAction(Context context, Report report, IHvacWritePort port) {
        this.context = context;
        this.report = report;
        this.port = port;
    }

    /**
     * 把入口按钮接上：点击只做一件事——弹确认框。
     *
     * <p>按钮的初始可用性在这里顺手定一次（{@link #refreshEnabled()}）。
     *
     * @param button 页面上的「测试写能力」按钮；null 时本类不再挂点击
     */
    public void bind(View button) {
        this.button = button;
        if (button == null) {
            return;
        }
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showConfirm();
            }
        });
        refreshEnabled();
    }

    /**
     * 刷新按钮可用性：只有「静态三步已过」才允许点。
     *
     * <p>静态三步（类在 / 方法在 / 权限过）是纯只读探测，可以在页面打开时顺手跑一次；
     * 第 ④ 步真写必须等用户点确认，因此本方法<b>只</b>问
     * {@link IHvacWritePort#staticReady()} 那一路。点了按钮之后才会再跑一次带真写的。
     *
     * <p>由 {@link #bind} 在挂点击时调一次；外部没有第二个调用点——
     * 页面每次打开都是新实例，因此不需要「用户回到页面时再刷一次」。
     */
    private void refreshEnabled() {
        if (button == null) {
            return;
        }
        boolean staticReady = port != null && port.staticReady();
        button.setEnabled(staticReady);
        button.setAlpha(staticReady ? 1f : 0.5f);
    }

    // ---------------- 确认与执行 ----------------

    /** 弹确认框：正面按钮才真写，负面与返回键都只是关掉。 */
    private void showConfirm() {
        if (context == null) {
            report(R.string.probe_write_result_fail, "没有上下文");
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.probe_write_title)
                .setMessage(R.string.probe_write_confirm)
                .setPositiveButton(R.string.probe_write_confirm_ok,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                run();
                            }
                        })
                .setNegativeButton(R.string.probe_write_confirm_cancel, null)
                .show();
    }

    /**
     * 真写一次（用户在确认框里点了正面按钮）。
     *
     * <p>判定链整条在 {@link ProbeWriteSteps}（纯逻辑、可 JVM 单测），本方法只负责
     * 把结论翻成界面文案。这样「写死一个值」的错误能在没有设备时被单测挡住——
     *
     * <p>顺序不可换：驻车确证 → 取车上此刻的真值 → 写回同一个值 → 回述。
     * 任何一步不过都只回述原因，不重试、不猜值。
     */
    void run() {
        if (context == null) {
            report(R.string.probe_write_result_fail, "没有上下文");
            return;
        }
        ProbeWriteSteps.Result result = ProbeWriteSteps.run(port, new Runnable() {
            @Override
            public void run() {
                reportText(R.string.probe_write_running);
            }
        });
        switch (result.outcome) {
            case DONE:
                reportText(R.string.probe_write_result_ok);
                setEnabled(false);
                return;
            case NOT_PARKED:
                reportText(R.string.probe_write_not_parked);
                return;
            case NO_CURRENT:
                reportText(R.string.probe_write_no_current);
                return;
            default:
                report(R.string.probe_write_result_fail, result.reason);
        }
    }

    // ---------------- 回述 ----------------

    /** 结果出口：页面实现成「写进状态行」。 */
    public interface Report {
        /**
         * @param text 已经成句的最终文本
         */
        void onWriteReport(String text);
    }

    /** 带资源 id 的回述（无参）。 */
    private void reportText(int textRes) {
        if (report == null) {
            return;
        }
        report.onWriteReport(context == null ? "" : context.getString(textRes));
    }

    /** 带一个占位符的回述。 */
    private void report(int textRes, Object arg) {
        if (report == null) {
            return;
        }
        report.onWriteReport(context == null ? "" : context.getString(textRes, arg));
    }

    /** 按钮置灰（写成功之后不必再测一次）。 */
    private void setEnabled(boolean enabled) {
        if (button != null) {
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : 0.5f);
        }
    }

    /** 让状态行也能当回述出口用的小工具：{@code TextView} 版本。 */
    public static Report into(final TextView statusLine) {
        return new Report() {
            @Override
            public void onWriteReport(String text) {
                if (statusLine != null) {
                    statusLine.setText(text);
                }
            }
        };
    }
}
