package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformProbes;

import java.util.List;

/**
 *
 * 加完那个类就 505 行、越过 500 行门槛。派单要求「不许压缩代码，必须拆」，
 * 于是把<b>所有文本行的构造</b>与<b>证据区块的渲染</b>整块搬到这里，
 * {@code ProbePage} 只剩采集 / 对比 / 过滤三件事。
 *
 * <p><b>行工厂为什么收在这里</b>：属性行、差异行、占位提示、证据行原来是同一段
 * 「新建 TextView + 字号 + 边距 + 宽度」写了四遍的调用点，构造逻辑本来就在
 * {@code ProbePage.createRow} 一处。搬出来之后它仍是唯一一处——
 * 页面与证据区块都调 {@link #row}，不各写一份，免得哪天一边改了边距另一边没改。
 *
 * <p><b>只做展示</b>：本类不探测、不读存储、不碰网络；证据结论由
 * {@link ProbeKeyEvidence} 从启动时缓存的那份探测结果译出来，本类只管摆上去。
 */
public final class ProbePageSections {

    /** 证据行字号（sp）：比属性行小一号，三行长句才塞得进半屏。 */
    private static final float EVIDENCE_SP = 12f;

    /** 证据分组标题字号（sp）。 */
    private static final float EVIDENCE_TITLE_SP = 13f;

    /**
     * 一行文本的外壳：字号 13sp、左右 12dp、上下 8dp、宽度撑满。
     *
     * <p>上下文缺失（JVM 单测）或容器为 null 时返回 null，调用方直接跳过——
     * 本页在无 View 环境里也要能被构造，不能因为一个 null 就抛。
     *
     * @param context  宿主 Context
     * @param text     行文本
     * @param colorRes 文字颜色（{@code R.color.fg} / {@code R.color.muted_fg}）
     * @return 行视图；无法创建时 null
     */
    public static TextView row(Context context, String text, int colorRes) {
        if (context == null) {
            return null;
        }
        TextView row = new TextView(context);
        row.setText(text);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        row.setTextColor(context.getResources().getColor(colorRes));
        row.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** dp → px（老车机密度不统一，边距一律走这条换算）。 */
    public static int dp(Context context, int value) {
        if (context == null) {
            return value;
        }
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }


    /**
     * 铺「按键动作可用性」区块：顶部一句说明 + 四个动作各一条证据。
     *
     * （车机屏小、开车的人看不懂类名）。压短不等于删证据——早期迭代取证的结论
     * 全搬到这里，想深究的人在诊断页能看到查了哪几处、查到什么。
     *
     * <p><b>为什么不重新探测</b>：{@link PlatformProbes#create} 拿的是启动时算好的缓存，
     * 打开本页不重扫 {@code PackageManager}、不重连 binder，页面打开速度不受影响。
     *
     * <p><b>证据行为什么可聚焦</b>：证据一句比一句长，600 高的车机屏上必然被截断。
     * 与属性行同一套处理：确认键把整行写进状态行，远距离也看得全。
     *
     * @param container 证据容器（{@code ll_probe_key_evidence}）；null 时整段跳过
     * @param title     区块小标题；null 时不改它的可见性
     * @param context   宿主 Context
     * @param text      取文案的函数（页面传 {@code getString}）；null 时得到空串
     * @param onRowTap  证据行被确认键 / 点击时的回调（页面把整行写进状态行）；可为 null
     */
    public static void renderKeyEvidence(LinearLayout container, View title, Context context,
                                         ProbeKeyEvidence.TextResolver text, RowTap onRowTap) {
        if (container == null) {
            return;
        }
        IPlatformProbe probe = prepareSection(container, title, context, text);
        for (ProbeKeyEvidence.Entry entry : ProbeKeyEvidence.of(probe, text)) {
            addEntry(container, context, entry.title(), entry.lines(), onRowTap);
        }
    }

    /**
     * 铺「车控接口自动发现」区块：顶部一句说明 + 一条证据（查了什么 / 查到什么 / 结论）。
     *
     * 候选全不通时行为与改前完全一样（车控置灰），用户从界面上分不出「试过四条都不通」
     * 和「压根没试」——这一块就是把这个差别写出来：命中第几个、命中的类名是什么。
     *
     * <p><b>为什么不重新探测</b>：{@link PlatformProbes#create} 拿的是启动时算好的缓存，
     * 打开本页不重跑 {@code Class.forName}、不重新 {@code invoke} 工厂，
     * 页面打开速度与改前一致。
     *
     * @param container 证据容器（{@code ll_probe_vendor_evidence}）；null 时整段跳过
     * @param title     区块小标题；null 时不改它的可见性
     * @param context   宿主 Context
     * @param text      取文案的函数（页面传 {@code getString}）；null 时得到空串
     * @param onRowTap  证据行被确认键 / 点击时的回调（页面把整行写进状态行）；可为 null
     */
    public static void renderVendorDiscovery(LinearLayout container, View title, Context context,
                                             ProbeKeyEvidence.TextResolver text, RowTap onRowTap) {
        if (container == null) {
            return;
        }
        IPlatformProbe probe = prepareSection(container, title, context, text);
        for (ProbeVendorEvidence.Entry entry : ProbeVendorEvidence.of(probe, text)) {
            addEntry(container, context, entry.title(), entry.lines(), onRowTap);
        }
    }

    /**
     * 两个证据区块共同的开工动作：清空容器、亮出小标题、铺顶部那句「这里是缓存」。
     *
     * <p>三件事完全一样，各写一遍迟早一边改了另一边没改（比如某天只在按键那半边
     * 加了 {@code removeAllViews}，重进页面就会看到两倍的证据行）。
     *
     * @return 启动时算好的探测结果，永不为 null
     */
    private static IPlatformProbe prepareSection(LinearLayout container, View title, Context context,
                                                 ProbeKeyEvidence.TextResolver text) {
        container.removeAllViews();
        if (title != null) {
            title.setVisibility(View.VISIBLE);
        }
        addNote(container, context, resolve(text, R.string.probe_keys_note));
        return PlatformProbes.create(context);
    }

    /** 证据行被确认键 / 点击时的回调：页面把整行文本丢进状态行。 */
    public interface RowTap {
        /**
         * @param text 被选中的整行文本
         */
        void onRow(String text);
    }

    /**
     * 一条证据：加粗的分组标题 + 三行细节，每行都可聚焦。
     *
     * <p>两个证据区块（按键动作可用性 / 车控接口自动发现）走的是同一段代码：
     * 标题字号、加粗、行间距只在这里定义一次，免得哪天一边改了另一边没跟上。
     * 入参只有「标题文本 + 细节行」，不认具体的 Entry 类型——两个证据类各有自己的 Entry，
     * 渲染侧要的只是那两样东西。
     *
     * @param headText 分组标题；null 时不加标题行
     * @param lines    三行细节；null 时只留标题
     */
    private static void addEntry(LinearLayout container, Context context, String headText,
                                 List<String> lines, RowTap onRowTap) {
        if (headText != null) {
            TextView head = row(context, headText, R.color.fg);
            if (head != null) {
                head.setTypeface(head.getTypeface(), android.graphics.Typeface.BOLD);
                head.setTextSize(TypedValue.COMPLEX_UNIT_SP, EVIDENCE_TITLE_SP);
                container.addView(head);
            }
        }
        if (lines == null) {
            return;
        }
        for (String line : lines) {
            addFocusableRow(container, context, line, onRowTap);
        }
    }

    /** 区块顶部那句「这是启动时算好的缓存」，只读提示，不进焦点链。 */
    private static void addNote(LinearLayout container, Context context, String note) {
        TextView view = row(context, note, R.color.muted_fg);
        if (view == null) {
            return;
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, EVIDENCE_SP);
        container.addView(view);
    }

    /**
     * 一行可聚焦的证据：与属性行同一套观感（{@code bg_item_selector} 的 2dp 焦点描边）。
     *
     * <p>无触摸屏车机上没有可见焦点就等于分不清停在哪一行。
     *
     * setOnClickListener，View 内部会置 clickable），带上 touchFocus 之后手指第一下
     * 只会抢焦点、performClick 被跳过（framework：{@code View.onTouchEvent} 的
     * focusTaken 分支），点一行证据没反应。方控不受影响：{@code focusable="true"}
     * 就足以进焦点遍历，方向键本身也会让窗口退出 touch mode。
     */
    private static void addFocusableRow(LinearLayout container, Context context, final String line,
                                        final RowTap onRowTap) {
        TextView view = row(context, line, R.color.muted_fg);
        if (view == null) {
            return;
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, EVIDENCE_SP);
        view.setBackgroundResource(R.drawable.bg_item_selector);
        view.setFocusable(true);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onRowTap != null) {
                    onRowTap.onRow(line);
                }
            }
        });
        container.addView(view);
    }

    /** 取一句文案；解析器缺失或返回 null 时给空串，界面不出现 null。 */
    private static String resolve(ProbeKeyEvidence.TextResolver text, int resId) {
        if (text == null) {
            return "";
        }
        String value = text.resolve(resId);
        return value == null ? "" : value;
    }

    private ProbePageSections() {
    }
}
