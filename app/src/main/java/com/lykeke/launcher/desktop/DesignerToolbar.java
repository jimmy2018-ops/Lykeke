package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：用户实报两条——「桌面小部件怎么增减？好像没办法删除」与
 * 「小部件没办法调大小」。上一轮之前，增删只有「确认键切显隐」这一条路、调大小只有
 * 「长按确认键」这一条路，两者都<b>没有任何屏幕上的入口</b>：触摸屏用户完全找不到，
 * 方向键用户也得先知道有这两个长按。功能在，但用户看不见，等于没有。
 *
 * <p><b>为什么是真实视图而不是画在 Canvas 上</b>：它们要能被方向键遍历到
 * （{@code focusable} + 系统焦点链），还要有按下 / 焦点反馈。自绘就要自己写焦点判定、
 * 自己做无障碍语义，与全工程其它按钮（都是 {@link TextView} + {@code bg_item_selector}）
 * 不一致。这里因此用视图，字母尺寸走 sp，配色走既有令牌，不新增 drawable。
 *
 * <p><b>方向键怎么进来</b>：编辑态里方向键被覆盖层吃走了。焦点链做成一条闭环——
 * 覆盖层选中<b>最后一块</b>磁贴时再按一次下键，焦点落到本工具条的第一个按钮；
 * 在本工具条最上面按上键，焦点回到最后一块磁贴。规则只有这一条，
 * 写在 {@link DesignerOverlayView#stepSelection} 与 {@link #focusFirst()} / {@link #focusLast()}。
 *
 * <p><b>「移除」是什么</b>：磁贴清单由注册表定死（每种模式认哪几张卡是编译期常量），
 * 所以「删掉一张卡」在本工程里的唯一诚实实现就是把它置为未启用——卡从桌面上消失，
 * 用户在「添加」里还能再拿回来。这不是偷懒：真正从注册表删项会让落盘串与老版本解析
 * 对不上，而 {@code DesignerTileCatalog} 的整条兼容策略都建立在「注册表只增不删」上。
 * 按钮文案因此写「移除」而不是「删除」，行为对用户是「这张卡没了」。
 */
final class DesignerToolbar extends LinearLayout {

    /** 按钮高度（dp）：与快捷菜单的行同档，触摸目标够大。 */
    private static final int BUTTON_HEIGHT_DP = 36;

    /** 按钮之间的间距（dp）。 */
    private static final int BUTTON_GAP_DP = 8;

    /** 按钮字号（sp）：比卡片正文小一档，四个字刚好放得下。 */
    private static final float LABEL_SP = 13f;

    /** 工具条离屏幕底边的距离（dp）：让开提示条。 */
    private static final int BOTTOM_MARGIN_DP = 44;

    /** 按钮回调。 */
    interface Listener {
        /** 打开「添加小部件」清单。 */
        void onAddRequested();

        /** 移除当前选中的磁贴（即置为未启用）。 */
        void onRemoveRequested();

        /** 把当前选中的磁贴调大一格（与长按确认键同一个出口）。 */
        void onResizeRequested();
    }

    private final TextView addButton;
    private final TextView removeButton;
    private final TextView resizeButton;

    DesignerToolbar(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        addButton = buildButton(context, R.string.designer_toolbar_add);
        removeButton = buildButton(context, R.string.designer_toolbar_remove);
        resizeButton = buildButton(context, R.string.designer_toolbar_resize);
        addView(addButton, buttonParams(context, 0));
        addView(removeButton, buttonParams(context, 1));
        addView(resizeButton, buttonParams(context, 2));
    }

    /** 挂回调；三个按钮的行为全在覆盖层，本类不碰控制器。 */
    void setListener(final Listener listener) {
        addButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onAddRequested();
                }
            }
        });
        removeButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onRemoveRequested();
                }
            }
        });
        resizeButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onResizeRequested();
                }
            }
        });
    }

    /**
     * 按有没有选中项收敛可用性。
     *
     * <p>没选中时「移除 / 调大小」置灰但仍可见：用户要能看见这两个能力存在，
     * 只是现在没有对象。<b>置灰不隐藏</b>是这一轮的关键——上一条反馈就是「找不到」。
     *
     * @param hasSelection 当前是否选中了某块磁贴
     */
    void setSelectionAvailable(boolean hasSelection) {
        removeButton.setEnabled(hasSelection);
        removeButton.setAlpha(hasSelection ? 1f : 0.45f);
        resizeButton.setEnabled(hasSelection);
        resizeButton.setAlpha(hasSelection ? 1f : 0.45f);
    }

    /** 把焦点给第一个按钮（覆盖层从最后一块磁贴按下键时走这条）。 */
    boolean focusFirst() {
        return addButton.requestFocus();
    }

    /** 焦点是否在本工具条内（覆盖层据此决定要不要让出按键）。 */
    boolean holdsFocus() {
        View focused = findFocus();
        return focused != null && focused != this;
    }

    /**
     * 在覆盖层里的落位参数：贴底居中，让开底部提示条。
     *
     * （本类继承 {@code LinearLayout}，`new LayoutParams(...)` 解析到的就是它）。
     * 覆盖层是 {@code FrameLayout}，收到非 FrameLayout 的布局参数时会走
     * {@code generateLayoutParams} 转换——转换过程把 {@code gravity} 与 {@code bottomMargin}
     * 一起丢掉了。结果就是：<b>本该贴底居中的三个按钮跑到了屏幕左上角</b>，
     * 正好被顶部的编辑状态条压住。触摸用户看得见状态条、看不到按钮，于是「只能靠按键」。
     *
     * <p>实测取证（API 19 模拟器）：{@code uiautomator dump} 里「+ 添加小部件」的
     * bounds 是 {@code [0,0][151,72]}，而布局参数写的明明是 {@code BOTTOM | CENTER_HORIZONTAL}
     * + {@code bottomMargin 44dp}。现在显式给 {@link FrameLayout.LayoutParams}，
     * 类型对上了，gravity 才真的生效。</p>
     *
     * @param width 覆盖层宽（px），未用到但保留给将来的右对齐档
     */
    ViewGroup.LayoutParams layoutParamsFor(int width) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = dp(BOTTOM_MARGIN_DP);
        return params;
    }

    // ---------------- 内部 ----------------

    /** 建一个按钮：文字 + 既有选择器底 + 可获焦。 */
    private static TextView buildButton(Context context, int textRes) {
        TextView button = new TextView(context);
        button.setText(textRes);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_SP);
        button.setTextColor(context.getResources().getColor(R.color.fg));
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setFocusable(true);
        button.setClickable(true);
        button.setBackgroundResource(R.drawable.bg_item_selector);
        return button;
    }

    /** 按钮的布局参数：等宽、固定高、按序号留间距。 */
    private static LayoutParams buttonParams(Context context, int index) {
        LayoutParams params = new LayoutParams(0, dp(context, BUTTON_HEIGHT_DP), 1f);
        if (index > 0) {
            params.leftMargin = dp(context, BUTTON_GAP_DP);
        }
        return params;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private int dp(int value) {
        return dp(getContext(), value);
    }
}
