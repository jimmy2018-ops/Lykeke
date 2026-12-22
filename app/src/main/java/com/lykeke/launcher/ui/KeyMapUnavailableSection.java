package com.lykeke.launcher.ui;

import android.view.ViewGroup;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.keys.ICustomKeyManager;
import com.lykeke.launcher.keys.KeyActionCatalog;

import java.util.List;

/**
 * 按键映射页的「这个动作本机做不到」置灰段（UI 表现层）。
 *
 * <p><b>规则没变</b>：探测不通过的动作不进可选清单（列出来就必须能执行），
 * 但必须以置灰行 + 具体原因的形式可见——用户有权知道本机为什么做不到。
 * 每行的原因都来自 {@code strings.xml}，且写明查了什么，不是一句「不支持」了事。
 *
 * <p><b>为什么单独一个类</b>：{@code ui/KeyMapPage} 贴着单文件 500 行门槛。
 * 这一段与「选键 / 选动作 / 全局方控」三段没有共享状态，只读探测结果，抽出来不破边界。
 * 字体 / 配色 / 行距一律取既有令牌，与宿主页同一套观感，本类不另写色板。
 *
 * <p><b>不依赖宿主页</b>：本类只认 {@code Context} 与探测结果，取出可单独构造——
 * 这样「置灰理由文案」在 JVM 单测里能直验，不必先造一个完整页面。
 */
final class KeyMapUnavailableSection {

    private final android.content.Context context;
    /** 置灰行的容器（运行期 addView）。 */
    private final ViewGroup rows;
    /** 置灰段小标题：有置灰动作时才显示，否则整段收起。 */
    private final TextView hint;
    private final IPlatformProbe probe;

    /**
     * @param context 宿主 Context；null 表示 JVM 单测（只验文案，不建视图）
     * @param rows    置灰行容器
     * @param hint    段小标题
     * @param probe   探测结果来源
     */
    KeyMapUnavailableSection(android.content.Context context, ViewGroup rows, TextView hint,
                             IPlatformProbe probe) {
        this.context = context;
        this.rows = rows;
        this.hint = hint;
        this.probe = probe;
    }

    /** 重建整段：先清空，再按探测结果逐条加置灰行。 */
    void render() {
        if (rows == null) {
            return;
        }
        rows.removeAllViews();
        List<Integer> ids = KeyActionCatalog.unavailable(probe);
        if (hint != null) {
            hint.setVisibility(ids.isEmpty() ? View.GONE : View.VISIBLE);
        }
        for (Integer id : ids) {
            rows.addView(row(id.intValue()));
        }
    }

    /**
     * 一行的文案：{@code 动作名：原因}。
     *
     * <p>导航投屏有两种不可用形态（「收不到」与「只能收不能发」），分别给不同的原因——
     * 两句话说清的是不同的事，合并成一句就又不具体了。
     */
    String line(int actionId) {
        return text(R.string.key_map_unavailable_line,
                label(KeyActionCatalog.labelResOf(actionId)), reason(actionId));
    }

    /** 该动作不可用的具体原因；拿不到探测结果时退到「无投屏出口」那句通用说明。 */
    private String reason(int actionId) {
        if (actionId == ICustomKeyManager.ACTION_NAVI_CAST && naviCastIsReadOnly()) {
            return text(R.string.key_map_reason_navi_cast_read_only);
        }
        int resId = KeyActionCatalog.unavailableReasonResOf(actionId);
        return resId == 0 ? "" : text(resId);
    }

    /** 导航投屏是否为「只能收、不能发」——置灰理由不同的唯一判据。 */
    private boolean naviCastIsReadOnly() {
        return probe.naviCastOutlet() == IPlatformProbe.NAVI_CAST_READ_ONLY;
    }

    /**
     * 一行置灰动作：动作名 + 具体原因，<b>不可聚焦、不可点</b>。
     *
     * <p>不可聚焦是刻意的：方向键不该停在一个选不了的行上——那是给无触摸屏车机添堵。
     * 用 {@code setEnabled(false)} 而不是只调透明度，语义与观感一致，
     * 也顺带让无障碍服务把它报成「已禁用」。
     */
    private TextView row(int actionId) {
        TextView row = new TextView(context);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(R.dimen.text_card_body));
        row.setTextColor(context.getResources().getColor(
                ToolboxTileColors.contentTextColorRes(PageNightMode.mode())));
        row.setPadding(PagePanelStyle.panelPaddingPx(context.getResources()), 0,
                PagePanelStyle.panelPaddingPx(context.getResources()), 0);
        row.setText(line(actionId));
        row.setEnabled(false);
        row.setAlpha(FeatureAccess.DISABLED_ALPHA);
        row.setFocusable(false);
        row.setFocusableInTouchMode(false);
        row.setClickable(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = PagePanelStyle.rowGapPx(context.getResources());
        row.setLayoutParams(lp);
        return row;
    }

    /** 资源 id → 文案；无 Context 时返回空串（JVM 单测的既定降级）。 */
    private String text(int resId) {
        return context == null ? "" : context.getString(resId);
    }

    private String text(int resId, Object... args) {
        return context == null ? "" : context.getString(resId, args);
    }

    private String label(int resId) {
        return text(resId);
    }
}
