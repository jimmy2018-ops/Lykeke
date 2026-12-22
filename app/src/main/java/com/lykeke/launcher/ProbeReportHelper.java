package com.lykeke.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.vehicle.Probe;

/**
 * 车辆信号探测结果的渲染助手（UI 层）。
 *
 * <p>把「把一次 {@link Probe.Report} 画成一段纯文本报告」从 {@link MainActivity} 抽出来：
 * 这块代码只管建视图与配色，与探测本身（跑哪些途径、拿到什么）无关，
 * 放在主页里只会挤占版面装配的位置。
 *
 * <p>配色取自 {@code colors.xml} 的既有档位（fg / muted_fg / accent / warn），
 * 不在本类写十六进制魔数；四个值与改版前完全一致，观感不变。
 */
final class ProbeReportHelper {

    /** 标题字号：比正文大一档。 */
    private static final float TITLE_SP = 17f;

    /** 单条发现的名字行。 */
    private static final float FINDING_SP = 14f;

    /** 明细与提示：正文档。 */
    private static final float DETAIL_SP = 12f;

    private ProbeReportHelper() {
    }

    /**
     * 探测进行中的占位。
     *
     * @param context 取文案与配色
     * @param box     结果容器，调用方负责先清空
     */
    static void showRunning(Context context, LinearLayout box) {
        if (context == null || box == null) {
            return;
        }
        addText(context, box, context.getString(R.string.probe_running),
                R.color.muted_fg, FINDING_SP);
    }

    /**
     * 渲染一次完整探测的结果。
     *
     * @param context 取文案与配色
     * @param box     结果容器，本方法会先清空
     * @param report  探测报告
     */
    static void show(Context context, LinearLayout box, Probe.Report report) {
        if (context == null || box == null || report == null) {
            return;
        }
        box.removeAllViews();
        TextView title = addText(context, box, context.getString(R.string.probe_title),
                R.color.fg, TITLE_SP);
        title.setTypeface(null, Typeface.BOLD);

        TextView summary = addText(context, box,
                context.getString(R.string.probe_summary, report.okCount(), report.findings.size(),
                        context.getString(report.gotIdentity ? R.string.probe_yes : R.string.probe_no),
                        context.getString(report.gotSignal ? R.string.probe_yes : R.string.probe_no)),
                report.gotSignal || report.gotIdentity ? R.color.accent : R.color.warn,
                DETAIL_SP);
        summary.setPadding(0, 6, 0, 12);

        addFindings(context, box, report);
        addHint(context, box);
    }

    /** 逐条发现：名字一行、明细一行。 */
    private static void addFindings(Context context, LinearLayout box, Probe.Report report) {
        for (Probe.Finding finding : report.findings) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, 6, 0, 6);

            String mark = finding.ok ? "✓ " : "✗ ";
            addText(context, row, mark + finding.name,
                    finding.ok ? R.color.accent : R.color.fg, FINDING_SP);
            addText(context, row, finding.detail, R.color.muted_fg, DETAIL_SP);
            box.addView(row);
        }
    }

    /** 末尾提示：把结果发回来才能判定车辆信号要不要额外权限。 */
    private static void addHint(Context context, LinearLayout box) {
        TextView hint = addText(context, box, context.getString(R.string.probe_hint),
                R.color.muted_fg, DETAIL_SP);
        hint.setPadding(0, 12, 0, 0);
    }

    /** 建一行文本并挂上父容器，返回它以便调用方补样式。 */
    private static TextView addText(Context context, LinearLayout parent, String text,
                                    int colorRes, float sp) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(ContextCompat.getColor(context, colorRes));
        view.setTextSize(sp);
        if (parent != null) {
            parent.addView(view);
        }
        return view;
    }
}
